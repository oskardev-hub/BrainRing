package com.quizbuzzer.kolyademo;
import android.bluetooth.*;import android.os.*;import android.content.Context;import java.util.*;
import java.nio.charset.StandardCharsets;
/** Arena BLE tunnel against a simulated lamp that follows ArenaRuntime.cpp TunnelCallbacks. */
public final class ArenaTunnelTest {
 static int checks;static void check(boolean x,String why){checks++;if(!x)throw new AssertionError(why);}
 static final class Lamp{
  java.io.ByteArrayOutputStream req=new java.io.ByteArrayOutputStream();boolean submitted,busy;byte[] reply;int cursor,status;String last;int busyReads;
  void write(byte[]p){
   if(p[0]==4){cursor=(int)Math.min(ArenaTunnel.u32(p,1),reply==null?0:reply.length);return;}
   if(submitted||busy)return;
   if(p[0]==1)req.reset();
   req.write(p,1,p.length-1);
   if(p[0]==3){submitted=true;}
  }
  byte[] raw;byte[] rawAnswer;
  void service(String answer,int code){raw=req.toByteArray();last=new String(raw,StandardCharsets.UTF_8);submitted=false;reply=rawAnswer!=null?rawAnswer:answer.getBytes(StandardCharsets.UTF_8);status=code;cursor=0;}
  byte[] read(){
   byte[]f=new byte[244];int n=11;
   f[0]=(byte)(busy||submitted?1:reply!=null?2:0);f[1]=(byte)status;f[2]=(byte)(status>>8);
   int total=reply==null?0:reply.length;for(int i=0;i<4;i++){f[3+i]=(byte)(total>>(8*i));f[7+i]=(byte)(cursor>>(8*i));}
   if(f[0]==2){int take=Math.min(total-cursor,244-11);System.arraycopy(reply,cursor,f,11,take);cursor+=take;n+=take;}
   return Arrays.copyOf(f,n);
  }
 }
 static class Env extends Context implements MiniBle.Listener{
  MiniBle h;BluetoothGatt g;BluetoothGattCharacteristic c;Lamp lamp=new Lamp();int seen;
  Env(){Handler.reset();h=new MiniBle(this,this);g=new BluetoothGatt(h.callbacks);g.service=new BluetoothGattService(MiniBle.SERVICE);c=new BluetoothGattCharacteristic(ArenaTunnel.ID);g.service.add(c);h.gatt=g;h.ready=true;h.physicalConnected=true;h.busy=false;h.negotiatedMtu=247;}
  public void status(String s){}public void snapshot(int[]v){}public void settings(byte[]v){}public void devices(List<BluetoothDevice>d){}public void hardware(int a,boolean b,int c,int d){}
  /** Deliver ATT completions the way Android would, with the lamp answering. */
  void pump(String answer,int code,int serviceAfterReads){
   for(int guard=0;guard<2000;guard++){
    Handler.advance(0);
    if(g.writes.size()>seen){byte[]w=g.writes.get(seen++);lamp.write(w);g.cb.onCharacteristicWrite(g,c,0);continue;}
    if(g.reading!=null){g.reading=null;if(lamp.submitted&&lamp.busyReads++>=serviceAfterReads)lamp.service(answer,code);g.cb.onCharacteristicRead(g,c,lamp.read(),0);continue;}
    if(h.arena==null&&h.arenaCalls.isEmpty())return;
    Handler.advance(100);
   }
   throw new AssertionError("tunnel did not settle");
  }
 }
 static void changedDuringCall(boolean reading) {
  Env e=new Env();final int[] results={0};
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/devices",null,(status,body)->{
   check(status==0,"invalidated Arena request cannot return success");results[0]++;
  });
  if(reading){
   e.g.cb.onCharacteristicWrite(e.g,e.c,0);Handler.advance(0);
   e.g.cb.onCharacteristicWrite(e.g,e.c,0);Handler.advance(0);
   check(e.g.reading==e.c,"read in flight");
  }
  int writes=e.g.writes.size(),reads=e.g.reads;
  e.g.cb.onServiceChanged(e.g);Handler.advance(0);
  check(e.g.discoveries==0 && e.h.busy,"service discovery waits for the Arena ATT completion");
  if(reading)e.g.cb.onCharacteristicRead(e.g,e.c,new byte[]{2,(byte)200,0,0,0,0,0,0,0,0,0},0);
  else e.g.cb.onCharacteristicWrite(e.g,e.c,0);
  Handler.advance(0);
  check(e.g.discoveries==1 && !e.g.disconnected && e.h.arena==null && results[0]==1,
      "invalidated call fails once and the same GATT rediscovers");
  check(e.g.writes.size()==writes && e.g.reads==reads,"no further ATT frames on stale handles");
 }
 static void changedBetweenFrames(){
  Env e=new Env();final int[] results={0};
  ArenaTunnel.Reply report=(status,body)->{check(status==0,"old request must fail");results[0]++;};
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/devices",null,report);
  ArenaTunnel.call(e.h,"POST","/arena/api/v2/cmd","{}",report);
  e.g.cb.onCharacteristicWrite(e.g,e.c,17);Handler.advance(0);
  check(!e.h.arena.outstanding(),"waiting for retry, not an ATT callback");
  e.g.cb.onServiceChanged(e.g);Handler.advance(0);
  check(e.g.discoveries==1 && !e.g.disconnected && e.h.arena==null && results[0]==2,
      "invalidate queued commands and scheduled retry without waiting for a callback");
  Handler.advance(500);
  check(e.g.writes.size()==1 && results[0]==2,"discard stale retry and never replay queued command");
 }
 static void changedWithoutCompletion(){
  Env e=new Env();final int[] results={0};
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/devices",null,(s,b)->results[0]++);
  e.g.cb.onServiceChanged(e.g);Handler.advance(ArenaTunnel.CALL_TIMEOUT_MS+10);
  check(e.g.disconnected && e.g.discoveries==0 && results[0]==1,"lost callback retires GATT on bounded timeout");
  e.g.cb.onCharacteristicWrite(e.g,e.c,0);Handler.advance(0);
  check(e.g.writes.size()==1 && results[0]==1,"late callback cannot revive a retired request");
 }
 public static void main(String[]args){
  changedDuringCall(false);changedDuringCall(true);
  changedBetweenFrames();changedWithoutCompletion();
  // 0) Classic firmware exposes the same UUID as a read-only diagnostics page: not a tunnel.
  {Env r=new Env();check(ArenaTunnel.available(r.h),"writable 91510021 is the Arena tunnel");r.c.properties=android.bluetooth.BluetoothGattCharacteristic.PROPERTY_READ;check(!ArenaTunnel.available(r.h),"read-only 91510021 (classic diagnostics) is not used as a tunnel");}
  // 1) Small request, large reply spanning several reads.
  Env e=new Env();final String[] got={null};final int[] code={-1};
  StringBuilder big=new StringBuilder("{\"devices\":[");for(int i=0;i<60;i++)big.append("{\"id\":").append(i).append(",\"name\":\"Комп’ютер ").append(i).append("\"},");big.append("{}]}");
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/devices",null,(s,b)->{code[0]=s;got[0]=b;});
  check(e.h.arena!=null&&e.h.busy,"lane holds MiniBle.busy while on air");
  e.pump(big.toString(),200,3);
  check(code[0]==200&&big.toString().equals(got[0]),"multi-read UTF-8 reply reassembled exactly");
  check("GET /arena/api/v2/devices".equals(e.lamp.last),"request line framed as METHOD path");
  check(e.h.arena==null&&!e.h.busy,"lane released");
  check((e.g.writes.get(0)[0]==1)&&(e.g.writes.get(e.g.writes.size()-1)[0]==3),"begin ... submit frames");
  // 2) Large body is split into frames within the ATT budget.
  e=new Env();StringBuilder body=new StringBuilder();for(int i=0;i<300;i++)body.append("абв");
  ArenaTunnel.call(e.h,"POST","/arena/api/v2/cmd",body.toString(),(s,b)->{code[0]=s;got[0]=b;});
  e.pump("{\"ok\":true}",200,0);
  check(("POST /arena/api/v2/cmd\n"+body).equals(e.lamp.last),"multi-frame body reassembled by the lamp");
  for(byte[]w:e.g.writes)check(w.length<=1+ArenaTunnel.MAX_PAYLOAD,"frame within payload ceiling");
  check(code[0]==200&&got[0].contains("ok"),"reply delivered once");
  // 3) Not the BLE owner: the lamp keeps nothing -> bounded failure, status 0.
  e=new Env();code[0]=-1;
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/pairing",null,(s,b)->{code[0]=s;got[0]=b;});
  final Env silent=e;
  for(int guard=0;guard<200&&code[0]<0;guard++){Handler.advance(0);if(silent.g.writes.size()>silent.seen){silent.seen++;silent.g.cb.onCharacteristicWrite(silent.g,silent.c,0);}else if(silent.g.reading!=null){silent.g.reading=null;silent.g.cb.onCharacteristicRead(silent.g,silent.c,new byte[11],0);}else Handler.advance(100);}
  check(code[0]==0&&e.h.arena==null&&!e.h.busy,"ignored request fails cleanly and releases the lane");
  // 4) A lost read moves the cursor: the phone seeks back and still gets exact bytes.
  e=new Env();code[0]=-1;
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/history",null,(s,b)->{code[0]=s;got[0]=b;});
  final Env lossy=e;boolean dropped=false;
  for(int guard=0;guard<500&&code[0]<0;guard++){
   Handler.advance(0);
   if(lossy.g.writes.size()>lossy.seen){lossy.lamp.write(lossy.g.writes.get(lossy.seen++));lossy.g.cb.onCharacteristicWrite(lossy.g,lossy.c,0);}
   else if(lossy.g.reading!=null){lossy.g.reading=null;if(lossy.lamp.submitted)lossy.lamp.service(big.toString(),200);byte[]f=lossy.lamp.read();
    if(!dropped&&f[0]==2&&lossy.lamp.cursor>=233){dropped=true;f=lossy.lamp.read();} // first data frame lost in the air
    lossy.g.cb.onCharacteristicRead(lossy.g,lossy.c,f,0);}
   else Handler.advance(50);
  }
  check(dropped&&code[0]==200&&big.toString().equals(got[0]),"cursor seek recovers a lost read frame");
  // 5) Busy BLE: request waits, then fails after the queue timeout without touching GATT.
  e=new Env();e.h.busy=true;code[0]=-1;
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/pairing",null,(s,b)->{code[0]=s;});
  Handler.advance(ArenaTunnel.QUEUE_TIMEOUT_MS+500);
  check(code[0]==0&&e.g.writes.isEmpty(),"busy transport is never preempted");
  // 6) Disconnect during a request reports once and drops queued calls.
  e=new Env();final int[] calls={0};
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/pairing",null,(s,b)->calls[0]++);
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/devices",null,(s,b)->calls[0]++);
  e.h.disconnect();Handler.advance(20000);
  check(calls[0]==2&&e.h.arena==null&&e.h.arenaCalls.isEmpty(),"disconnect completes every call exactly once");
  // 7) No tunnel characteristic (old firmware): immediate, explicit failure.
  e=new Env();e.g.service=new BluetoothGattService(MiniBle.SERVICE);code[0]=-1;
  ArenaTunnel.call(e.h,"GET","/arena/api/v2/hello",null,(s,b)->{code[0]=s;got[0]=b;});
  check(code[0]==0&&got[0].contains("Arena"),"old firmware reported, nothing written");
  // 8) Byte-exact lane (scenario chunks): a body and a reply cut inside multi-byte
  //    characters travel unchanged; text decoding would replace them with U+FFFD.
  e=new Env();byte[] text="ґєїщ🎯ґєїщ".getBytes(StandardCharsets.UTF_8);
  final byte[] cutBody=Arrays.copyOf(text,5),cutReply=Arrays.copyOfRange(text,1,text.length-1);
  e.lamp.rawAnswer=cutReply;final byte[][] raw={null};final int[] rawCode={-1};
  ArenaTunnel.call(e.h,"PUT","/arena/api/v2/scenario?id=x&offset=0",cutBody,(s,b,err)->{rawCode[0]=s;raw[0]=b;});
  e.pump("",200,0);
  byte[] head="PUT /arena/api/v2/scenario?id=x&offset=0\n".getBytes(StandardCharsets.UTF_8);
  check(Arrays.equals(Arrays.copyOfRange(e.lamp.raw,head.length,e.lamp.raw.length),cutBody)&&Arrays.equals(Arrays.copyOf(e.lamp.raw,head.length),head),"raw request body arrives byte-exact");
  check(rawCode[0]==200&&Arrays.equals(raw[0],cutReply),"raw reply delivered byte-exact");
  System.out.println("PASS "+checks+" Arena BLE tunnel checks: framing, multi-read reassembly, cursor recovery, owner refusal, busy lane, disconnect, byte-exact chunks");
 }
}
