package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import java.util.UUID;
/** Exclusive, acknowledged ATT lane. All calls and completions run on MiniBle.h. */
final class FirmwareBleLink {
 static final UUID ID=UUID.fromString("91510017-19aa-4410-b503-74da6065c010");
 static final String LEGACY_OTA_REFUSED="Лампа відхилила передавання через Bluetooth (код 5). Відкрийте «Оновлення» → «Оновити з файлу .brota». Файли USB_ONLY призначені лише для USB.";
 interface Reply{void received(byte[] status);}
 interface Failure{void failed(String why);}
 final MiniBle host;final BluetoothGatt session;final BluetoothGattCharacteristic c;final Failure failure;
 final int nonce=new java.security.SecureRandom().nextInt();
 boolean draining;
 final Runnable drainTimeout=()->finishDrain(257);
 // Cancel only the consumer. Keep exclusive ownership until Android returns
 // the one outstanding ATT callback, or retire the uncertain session.
 boolean finishDrain(int status){
  if(!draining)return false;
  draining=false;
  boolean same=host.gatt==session&&host.ota==this;
  boolean reset=same&&status!=0;
  host.record("OTA drain seq="+seq+" status="+status);
  clearLane(same&&!reset&&host.ready);
  if(reset){host.stage="OTA · завершення запиту";host.connectionFailure(257);}
  return true;
 }
 boolean priorityRequested=false;
 boolean active=true,awaitWrite=false,awaitRead=false;int mtu=23,seq=0,writeRetries=0,readRetries=0,writeStarts=0,readStarts=0;long deadline;long exchangeTimeoutMs=45000;
 byte[] sent;Reply reply,bootProbe;Runnable mtuReady;
 final Runnable commandTimeout=new Runnable(){public void run(){if(active&&reply!=null)fail("Bluetooth: немає відповіді · команда "+(sent==null?0:sent[1]&255)+" · пакет "+seq);}};
 FirmwareBleLink(MiniBle h,Failure f){host=h;failure=f;session=h.gatt;c=session.getService(MiniBle.SERVICE).getCharacteristic(ID);}
 static boolean available(MiniBle h){return h.ready&&h.gatt!=null&&h.gatt.getService(MiniBle.SERVICE)!=null&&h.gatt.getService(MiniBle.SERVICE).getCharacteristic(ID)!=null;}
 static FirmwareBleLink acquire(MiniBle h,Failure f){
  return acquire(h,f,true);
 }
 static FirmwareBleLink acquire(MiniBle h,Failure f,boolean highPriority){
  if(UpdateCoordinator.apkBusy(h.context)||!available(h)||h.ota!=null||h.busy||h.awaitingAck||h.pendingChanges()||h.soundTransfer!=null)return null;
  FirmwareBleLink l=new FirmwareBleLink(h,f);h.ota=l;h.busy=true;h.h.removeCallbacks(h.flushLater);if(highPriority)l.requestTransferPriority();return l;
 }
 // A successful return means the request was submitted, not that new radio
 // parameters took effect. Use the documented API; no hidden callbacks/resets.
 void requestTransferPriority(){
  try{priorityRequested=session.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH);host.record("OTA PRIORITY HIGH requested="+priorityRequested);}
  catch(Exception e){host.record("OTA PRIORITY HIGH unavailable="+e.getClass().getSimpleName());}
 }
 void restorePriority(){
  if(!priorityRequested)return;priorityRequested=false;
  if(host.gatt!=session||!host.ready)return;
  try{boolean ok=session.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_BALANCED);host.record("OTA PRIORITY BALANCED requested="+ok);}
  catch(Exception e){host.record("OTA PRIORITY BALANCED unavailable="+e.getClass().getSimpleName());}
 }
 void mtu(Runnable done){
  if(!valid())return;if(mtuReady!=null||reply!=null||bootProbe!=null||awaitWrite||awaitRead){fail("Bluetooth: операція вже триває");return;}
  mtuReady=done;boolean ok=false;try{ok=session.requestMtu(247);}catch(Exception ignored){}
  if(!ok){mtuReady=null;done.run();return;}
  host.h.postDelayed(new Runnable(){public void run(){if(active&&mtuReady!=null)fail("Bluetooth не відповів на узгодження пакета. Підключіться знову");}},10000);
 }
 void mtuDone(int value,int code){if(mtuReady!=null&&finishDrain(code))return;if(!active)return;if(code==0)mtu=Math.max(23,Math.min(247,value));host.record("OTA MTU="+mtu+" maxPayload="+chunk()+" maxFrame="+(chunk()+4));if(mtuReady!=null){Runnable r=mtuReady;mtuReady=null;r.run();}}
 // Pixel trace: 164-byte metadata write succeeded; first 244-byte image
 // write returned17 then133. Keep every test-build frame <=132 bytes.
 // This is a transport-size workaround, not proof of which BLE stack failed.
 static final int MAX_PAYLOAD=128;
 int chunk(){return Math.min(MAX_PAYLOAD,mtu-7);}
 void exchange(int op,byte[] payload,Reply next){
  if(!active||reply!=null||bootProbe!=null||mtuReady!=null||awaitRead||awaitWrite){fail("Передавання зайняте");return;}
  if(payload.length>chunk()){fail("Завеликий Bluetooth пакет");return;}
  seq=(seq+1)&65535;sent=new byte[4+payload.length];sent[0]=(byte)0xb7;sent[1]=(byte)op;sent[2]=(byte)seq;sent[3]=(byte)(seq>>8);System.arraycopy(payload,0,sent,4,payload.length);
  writeRetries=readRetries=writeStarts=readStarts=0;reply=next;host.record("OTA exchange op="+op+" seq="+seq+" bytes="+sent.length);deadline=android.os.SystemClock.elapsedRealtime()+exchangeTimeoutMs;write();
  host.h.removeCallbacks(commandTimeout);if(active&&reply!=null)host.h.postDelayed(commandTimeout,exchangeTimeoutMs);
 }
 void write(){
  if(!valid()||awaitRead||awaitWrite)return;
  try{
   awaitWrite=true;
   boolean started;
   if(android.os.Build.VERSION.SDK_INT>=33)started=session.writeCharacteristic(c,sent.clone(),BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT)==BluetoothStatusCodes.SUCCESS;
   else{c.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);c.setValue(sent);started=session.writeCharacteristic(c);}
   if(started){writeStarts=0;return;}
   awaitWrite=false;
   if(++writeStarts<=2){host.record("OTA retry WRITE start seq="+seq);host.h.postDelayed(retryWrite,150L*writeStarts);}
   else fail("Bluetooth не почав запис");
  }catch(Exception e){awaitWrite=false;fail("Помилка Bluetooth: "+e.getClass().getSimpleName());}
 }
 void wrote(int code){
  if(!active||!awaitWrite)return;if(finishDrain(code))return;awaitWrite=false;
  host.record("OTA WRITE seq="+seq+" status="+code);
  if(host.retireFailedAtt(code))return;
  if(code==17&&writeRetries<2){
   // Lamp's bleCommand deduplicates the exact frame by epoch + seq + bytes.
   // Never advance seq, payload, file offset or the updater on a failed write.
   int delay=350*(++writeRetries);host.record("OTA retry WRITE seq="+seq+" attempt="+writeRetries+" delay="+delay);
   host.h.postDelayed(retryWrite,delay);return;
  }
  if(code!=0){fail("Bluetooth відхилив запис: "+code+" · пакет "+seq);return;}read();
 }
 final Runnable retryWrite=new Runnable(){public void run(){if(active&&reply!=null)write();}};
 final Runnable retryRead=new Runnable(){public void run(){if(active&&(reply!=null||bootProbe!=null))read();}};
 void read(){
  if(!valid()||awaitRead||awaitWrite)return;
  try{
   awaitRead=true;
   if(session.readCharacteristic(c)){readStarts=0;return;}
   awaitRead=false;
   if(++readStarts<=2){host.record("OTA retry READ start seq="+seq);host.h.postDelayed(retryRead,150L*readStarts);}
   else fail("Bluetooth не почав читання");
  }catch(Exception e){awaitRead=false;fail("Не вдалося прочитати підтвердження");}
 }
 void readBootIdentity(Reply next){
  if(!valid())return;if(reply!=null||bootProbe!=null||mtuReady!=null||awaitRead||awaitWrite){fail("Bluetooth: операція вже триває");return;}
  readRetries=readStarts=0;bootProbe=next;
  read();
  if(active)host.h.postDelayed(bootTimeout,5000);
 }
 final Runnable bootTimeout=new Runnable(){public void run(){
  if(bootProbe==null)return;
  fail("Лампа не відповіла на перевірку запущеного образу");
 }};
 void readDone(byte[]b,int code){
  if(!active||!awaitRead)return;if(finishDrain(code))return;awaitRead=false;
  host.record("OTA READ seq="+seq+" status="+code+" bytes="+(b==null?-1:b.length));
  if(host.retireFailedAtt(code))return;
  if(code==17&&readRetries<2){
   int delay=350*(++readRetries);host.record("OTA retry READ seq="+seq+" attempt="+readRetries+" delay="+delay);
   host.h.postDelayed(retryRead,delay);return;
  }
  if(code!=0){fail("Bluetooth відхилив читання: "+code+" · пакет "+seq);return;}
  if(bootProbe!=null){
   Reply next=bootProbe;bootProbe=null;host.h.removeCallbacks(bootTimeout);
   next.received(code==0?b:null);return;
  }
  int operation=sent==null?-1:sent[1]&255;
  switch(FirmwareAck.classify(b,nonce,seq,operation)){
   case FirmwareAck.MALFORMED:fail("Невірне підтвердження оновлення");return;
   case FirmwareAck.WAIT:
    if(android.os.SystemClock.elapsedRealtime()>deadline){fail("Немає підтвердження запису");return;}
    host.h.postDelayed(new Runnable(){public void run(){if(active&&reply!=null)read();}},50);return;
   case FirmwareAck.REJECTED:
    rejected(operation==1&&b[4]==5?LEGACY_OTA_REFUSED:
        "Лампа відхилила оновлення ("+(b[4]&255)+"). Перевірте APP і стан пристрою");
    return;
   default:break;
  }
  host.ackTime=android.os.SystemClock.elapsedRealtime();host.h.removeCallbacks(commandTimeout);Reply r=reply;reply=null;if(r!=null)r.received(b);
 }
 boolean valid(){if(!active)return false;if(host.gatt!=session||!host.ready){fail("Зв’язок перервано. Повторіть оновлення після підключення");return false;}return true;}
 // Do not hand a session with a still-outstanding Android callback to a new lane.
 boolean outstanding(){return awaitWrite||awaitRead||mtuReady!=null;}
 void clearLane(boolean flush){
  draining=false;host.h.removeCallbacks(drainTimeout);
  active=false;host.h.removeCallbacks(commandTimeout);host.h.removeCallbacks(bootTimeout);host.h.removeCallbacks(retryWrite);host.h.removeCallbacks(retryRead);
  awaitWrite=awaitRead=false;bootProbe=null;reply=null;mtuReady=null;
  if(host.ota==this){host.ota=null;host.busy=false;host.ackTime=android.os.SystemClock.elapsedRealtime();if(flush&&host.gatt==session)host.flush();}
 }
 // A confirmed reset must not flush settings to the board before disconnect.
 void releaseAfterReset(){if(active){restorePriority();clearLane(false);}}
 void release(){
  if(!active)return;
  if(draining)return;
  restorePriority();
  if(outstanding()&&host.gatt==session&&host.ota==this){
   int op=sent==null?-1:sent[1]&255;
   // A cancelled mutation or MTU negotiation leaves unknown peer state.
   // Only the read-only hello/status/cache probes can be drained in place.
   if(mtuReady!=null||bootProbe!=null||(op!=16&&op!=17&&op!=25)){
    clearLane(false);host.stage="OTA · скасування команди "+op;host.connectionFailure(257);return;
   }
   draining=true;reply=null;bootProbe=null;
   host.h.removeCallbacks(commandTimeout);host.h.removeCallbacks(bootTimeout);
   host.h.removeCallbacks(retryRead);host.h.removeCallbacks(retryWrite);
   host.record("OTA drain pending seq="+seq);
   host.h.postDelayed(drainTimeout,8000L);
   return;
  }
  clearLane(true);
 }
 // A refusal that carries our nonce and sequence came over a working ATT lane:
 // release the lane, keep the GATT session (no reconnect, no 257 reset).
 void rejected(String why){
  if(!active)return;host.record("OTA REJECTED "+why);
  restorePriority();clearLane(true);
  failure.failed(why);
 }
 void fail(String why){
  if(finishDrain(257))return;
  if(!active)return;host.record("OTA FAIL "+why);
  restorePriority();clearLane(false);
  if(host.gatt==session){host.stage="OTA · "+why;host.connectionFailure(257);}
  failure.failed(why);
 }
 void disconnected(){if(!active)return;if(draining){clearLane(false);return;}priorityRequested=false;clearLane(false);failure.failed("Зв’язок перервано. Якщо лампа перезапустилася, підключіться знову");}
}
