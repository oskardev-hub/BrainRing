package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.UUID;
/**
 * Bible Arena API over BLE (characteristic 91510021). The lamp treats the
 * current BLE owner as the trusted operator: it approves computers, revokes
 * them and mints the phone's own LAN token. One request at a time; the lane is
 * exclusive like FirmwareBleLink and holds MiniBle.busy only while a request is
 * on the air. All calls and completions run on MiniBle.h.
 *
 * Write frames: 0x01 begin, 0x02 more, 0x03 submit (each followed by request
 * bytes "METHOD /path?query\nbody"), 0x04 + u32 LE = seek reply cursor.
 * Read frame: [state 0 idle|1 busy|2 reply][status u16][total u32][offset u32][data].
 */
final class ArenaTunnel {
 static final UUID ID=UUID.fromString("91510021-19aa-4410-b503-74da6065c010");
 static final int MAX_REQUEST=8*1024-2,MAX_PAYLOAD=120;
 static final long CALL_TIMEOUT_MS=8000,QUEUE_TIMEOUT_MS=10000;
 interface Reply{void done(int status,String body);}
 /** Byte-exact variant: chunked scenario transfers may split a UTF-8 character. */
 interface Raw{void done(int status,byte[] body,String error);}
 static final class Call{
  final String method,path;final byte[] body;final Reply reply;final Raw raw;final long queued;
  Call(String m,String p,byte[] b,Reply r,Raw w,long at){method=m;path=p;body=b;reply=r;raw=w;queued=at;}
  byte[] bytes(){
   byte[] head=(method+" "+path+(body==null?"":"\n")).getBytes(StandardCharsets.UTF_8);
   if(body==null)return head;byte[] all=new byte[head.length+body.length];
   System.arraycopy(head,0,all,0,head.length);System.arraycopy(body,0,all,head.length,body.length);return all;
  }
  void ok(int code,byte[] data){if(raw!=null)raw.done(code,data,null);else reply.done(code,new String(data,StandardCharsets.UTF_8));}
  void fail(String why){if(raw!=null)raw.done(TRANSPORT,null,why);else reply.done(TRANSPORT,why);}
 }
 final MiniBle host;final BluetoothGatt session;final BluetoothGattCharacteristic c;final Call call;
 final byte[] request;int sentBytes=0,frames=0,writeRetries=0,readRetries=0,idleReads=0;
 boolean active=true,awaitWrite=false,awaitRead=false,submitted=false;byte[] frame;
 java.io.ByteArrayOutputStream reply=new java.io.ByteArrayOutputStream();int total=-1,status=0;long deadline;
 private ArenaTunnel(MiniBle h,Call call){host=h;session=h.gatt;c=session.getService(MiniBle.SERVICE).getCharacteristic(ID);this.call=call;request=call.bytes();}

 // Classic lamps expose 91510021 as a READ-only diagnostics page: only a writable
 // characteristic is the Arena tunnel, otherwise polling would hit the link every few seconds.
 static boolean available(MiniBle h){if(!h.ready||h.gatt==null)return false;android.bluetooth.BluetoothGattService s=h.gatt.getService(MiniBle.SERVICE);android.bluetooth.BluetoothGattCharacteristic c=s==null?null:s.getCharacteristic(ID);
  return writable(c);}
 static boolean writable(BluetoothGattCharacteristic c){
  return c!=null && (c.getProperties() & (BluetoothGattCharacteristic.PROPERTY_WRITE |
      BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE))!=0;
 }
 static boolean idle(MiniBle h){return h.ota==null&&h.arena==null&&!h.busy&&!h.awaitingAck&&!h.pendingChanges()&&h.soundTransfer==null;}
 /** Queue a request; reply always arrives exactly once (status 0 = transport failure). */
 static void call(MiniBle h,String method,String path,String body,Reply r){
  h.arenaCalls.addLast(new Call(method,path,body==null?null:body.getBytes(StandardCharsets.UTF_8),r,null,android.os.SystemClock.elapsedRealtime()));pump(h);
 }
 static void call(MiniBle h,String method,String path,byte[] body,Raw r){
  h.arenaCalls.addLast(new Call(method,path,body,null,r,android.os.SystemClock.elapsedRealtime()));pump(h);
 }
 static final int TRANSPORT=0;
 static void pump(final MiniBle h){
  h.h.removeCallbacks(h.arenaPump);
  while(!h.arenaCalls.isEmpty()){
   Call next=h.arenaCalls.peekFirst();long now=android.os.SystemClock.elapsedRealtime();
   if(!available(h)){h.arenaCalls.pollFirst();next.fail("Лампа не підключена або прошивка без Arena");continue;}
   if(next.bytes().length>MAX_REQUEST){h.arenaCalls.pollFirst();next.fail("Запит завеликий для Bluetooth");continue;}
   if(!idle(h)){
    if(now-next.queued>QUEUE_TIMEOUT_MS){h.arenaCalls.pollFirst();next.fail("Bluetooth зайнятий іншою операцією");continue;}
    h.h.postDelayed(h.arenaPump,150);return;
   }
   h.arenaCalls.pollFirst();
   ArenaTunnel t=new ArenaTunnel(h,next);h.arena=t;h.busy=true;h.h.removeCallbacks(h.flushLater);t.start();return;
  }
 }
 int chunk(){return Math.max(16,Math.min(MAX_PAYLOAD,host.negotiatedMtu-4));}
 void start(){deadline=android.os.SystemClock.elapsedRealtime()+CALL_TIMEOUT_MS;host.h.postDelayed(timeout,CALL_TIMEOUT_MS);host.record("ARENA "+call.method+" "+call.path+" bytes="+request.length);nextFrame();}
 final Runnable timeout=new Runnable(){public void run(){if(active)fail("Лампа не відповіла через Bluetooth");}};
 final Runnable retryWrite=new Runnable(){public void run(){if(active)write();}};
 final Runnable retryRead=new Runnable(){public void run(){if(active)read();}};
 void nextFrame(){
  int take=Math.min(chunk(),request.length-sentBytes);
  // The first frame (0x01) always carries data; when it holds the whole request an empty 0x03 submits it.
  int type=frames==0?1:(sentBytes+take>=request.length?3:2);
  frame=new byte[1+take];frame[0]=(byte)type;System.arraycopy(request,sentBytes,frame,1,take);
  writeRetries=0;write();
 }
 void write(){
  if(!valid()||awaitWrite||awaitRead)return;
  try{
   awaitWrite=true;host.operationAt=android.os.SystemClock.elapsedRealtime();boolean started;
   if(android.os.Build.VERSION.SDK_INT>=33)started=session.writeCharacteristic(c,frame.clone(),BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
   else{c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);c.setValue(frame);started=session.writeCharacteristic(c);}
   if(started)return;
   awaitWrite=false;
   if(++writeRetries<=3)host.h.postDelayed(retryWrite,150L*writeRetries);else fail("Bluetooth не почав запис");
  }catch(Exception e){awaitWrite=false;fail("Помилка Bluetooth: "+e.getClass().getSimpleName());}
 }
 void wrote(int code){
  if(!active||!awaitWrite)return;awaitWrite=false;
  if(host.retireFailedAtt(code))return;
  if(host.serviceRefresh){servicesChanged();return;}
  if(code==17&&writeRetries<2){host.h.postDelayed(retryWrite,350L*(++writeRetries));return;}
  if(code!=0){fail("Bluetooth відхилив запис: "+code);return;}
  int type=frame[0];
  if(type==4){read();return;}
  sentBytes+=frame.length-1;frames++;
  if(type==3){submitted=true;read();return;}
  if(sentBytes>=request.length){frame=new byte[]{3};writeRetries=0;write();return;}
  nextFrame();
 }
 void read(){
  if(!valid()||awaitWrite||awaitRead)return;
  try{
   awaitRead=true;host.operationAt=android.os.SystemClock.elapsedRealtime();
   if(session.readCharacteristic(c))return;
   awaitRead=false;
   if(++readRetries<=3)host.h.postDelayed(retryRead,150L*readRetries);else fail("Bluetooth не почав читання");
  }catch(Exception e){awaitRead=false;fail("Помилка Bluetooth: "+e.getClass().getSimpleName());}
 }
 static int u16(byte[]b,int at){return (b[at]&255)|((b[at+1]&255)<<8);}
 static long u32(byte[]b,int at){return (b[at]&255L)|((b[at+1]&255L)<<8)|((b[at+2]&255L)<<16)|((b[at+3]&255L)<<24);}
 void readDone(byte[] b,int code){
  if(!active||!awaitRead)return;awaitRead=false;
  if(host.retireFailedAtt(code))return;
  if(host.serviceRefresh){servicesChanged();return;}
  if(code==17&&readRetries<3){host.h.postDelayed(retryRead,350L*(++readRetries));return;}
  if(code!=0||b==null||b.length<11){fail("Bluetooth відхилив читання: "+code);return;}
  readRetries=0;int state=b[0]&255;
  if(state==1){host.h.postDelayed(retryRead,60);return;}
  if(state!=2){
   // The lamp keeps nothing for us: not the BLE owner, or the request was dropped.
   if(++idleReads<4){host.h.postDelayed(retryRead,100);return;}
   fail("Лампа не прийняла запит (потрібне підключення з підпискою на стан)");return;
  }
  status=u16(b,1);long all=u32(b,3),at=u32(b,7);
  if(all>256*1024){fail("Завелика відповідь лампи");return;}
  total=(int)all;
  if(at!=reply.size()){ // a lost or retried read moved the cursor: seek back to what we have
   long have=reply.size();frame=new byte[]{4,(byte)have,(byte)(have>>8),(byte)(have>>16),(byte)(have>>24)};writeRetries=0;write();return;
  }
  reply.write(b,11,b.length-11);
  if(reply.size()>=total){byte[] got=reply.toByteArray();finish(status,got.length==total?got:java.util.Arrays.copyOf(got,total));return;}
  read();
 }
 boolean valid(){if(!active)return false;if(host.gatt!=session||!host.ready){fail("Зв’язок перервано");return false;}return true;}
 boolean outstanding(){return awaitWrite||awaitRead;}
 // A retry timer can be cancelled immediately. An accepted ATT request still
 // owns this GATT until its matching callback or the existing call timeout.
 void servicesChanged(){
  if(!active||outstanding())return;
  fail("Сервіси лампи змінилися. Перевірте стан гри перед повторною дією.");
  if(host.gatt==session&&host.serviceRefresh)host.rediscoverServices(session);
 }
 private void clear(){
  active=false;host.h.removeCallbacks(timeout);host.h.removeCallbacks(retryWrite);host.h.removeCallbacks(retryRead);
  boolean retire=outstanding()&&host.gatt==session;awaitWrite=awaitRead=false;
  if(host.arena==this){host.arena=null;host.busy=false;host.ackTime=android.os.SystemClock.elapsedRealtime();}
  if(retire){host.record("ARENA retire pending ATT callback");host.connectionFailure(257);}
  else if(host.gatt==session&&host.ready){host.flush();host.h.post(host.arenaPump);}
 }
 void finish(int code,byte[] body){if(!active)return;host.record("ARENA reply status="+code+" bytes="+body.length);clear();call.ok(code,body);}
 void fail(String why){if(!active)return;host.record("ARENA FAIL "+why);clear();call.fail(why);}
 void disconnected(){
  if(!active)return;active=false;host.h.removeCallbacks(timeout);host.h.removeCallbacks(retryWrite);host.h.removeCallbacks(retryRead);awaitWrite=awaitRead=false;
  call.fail("Зв’язок перервано");
 }
 static void dropQueued(MiniBle h){while(!h.arenaCalls.isEmpty())h.arenaCalls.pollFirst().fail("Зв’язок перервано");}
}
