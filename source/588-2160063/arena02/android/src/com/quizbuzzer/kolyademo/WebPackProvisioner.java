package com.quizbuzzer.kolyademo;

import android.os.SystemClock;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/**
 * Bible Arena, «Покоління 12–18» and the scenario screens do not fit into the lamp's firmware
 * image: the lamp keeps them in its own file system and the APK carries the exact bytes.
 * Earlier builds uploaded them only from the in-app web console, so a computer opened first
 * showed «Відкрийте пульт у застосунку…» and no way forward. Now the phone provisions the lamp by
 * itself as soon as it sees the lamp on Wi‑Fi: it requests browser access for itself, approves that
 * request over its own Bluetooth link (no dialog: it is this phone's request), uploads the pack and
 * revokes the temporary access again.
 */
final class WebPackProvisioner {
 enum State { IDLE, WORKING, READY, OLD_FIRMWARE, MISMATCH, FULL, FAILED }

 private static final long CLAIM_WINDOW_MS=25000, RETRY_MS=30000;
 private static final int ATTEMPTS=4;
 private final MainActivity host;
 private final ThreadPoolExecutor io=new ThreadPoolExecutor(1,1,5,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
 private final SecureRandom random=new SecureRandom();
 private String address="";
 private int attempts;
 private long retryAt;
 private volatile boolean running;
 private volatile int expected=-1;
 private volatile boolean refused;
 private long selfId;
 State state=State.IDLE;

 WebPackProvisioner(MainActivity host){this.host=host;io.allowCoreThreadTimeOut(true);}

 /** Main thread, from the regular ticker. Cheap when there is nothing to do. */
 void maybeStart(String ip,boolean approvalFlow){
  if(running||ip.isEmpty()||!approvalFlow||host.destroyed||!host.foreground||host.mini==null||!host.mini.connected())return;
  if(!ip.equals(address)){address=ip;attempts=0;retryAt=0;state=State.IDLE;}
  if(state==State.READY||state==State.OLD_FIRMWARE||state==State.MISMATCH)return;
  long now=SystemClock.elapsedRealtime();
  if(now<retryAt||attempts>=ATTEMPTS)return;
  attempts++;running=true;expected=-1;refused=false;selfId=0;state=State.WORKING;
  host.arenaScreen.renderNetwork();
  final String target=ip;
  try{io.execute(()->run(target));}catch(java.util.concurrent.RejectedExecutionException busy){running=false;retryAt=now+RETRY_MS;}
 }

 /** Main thread: true when the pending browser request shown by the lamp is this phone's own. */
 boolean owns(BrowserAccessFrame pending){
  return running&&pending!=null&&expected>=1000&&pending.comparison==expected;
 }
 void approving(long id){selfId=id;}
 /** Main thread: the lamp refused to approve (full list, storage) — give up this attempt. */
 void approvalFailed(int value){
  refused=true;
  if(value==BrowserAccessFrame.FULL)state=State.FULL;
 }
 boolean unsettled(){return !running&&state!=State.READY&&state!=State.OLD_FIRMWARE&&state!=State.MISMATCH&&attempts<ATTEMPTS&&SystemClock.elapsedRealtime()>=retryAt;}
 void linkLost(){address="";attempts=0;retryAt=0;if(!running)state=State.IDLE;}

 String label(){
  switch(state){
   case WORKING:return "Екрани турніру: передаємо в лампу…";
   case READY:return "Екрани турніру й «Покоління 12–18» готові";
   case OLD_FIRMWARE:return "Екрани турніру: оновіть прошивку лампи";
   case MISMATCH:return "Екрани турніру: версії застосунку й лампи різні — оновіть обидва";
   case FULL:return "Екрани турніру: відкличте один старий браузер, щоб передати їх у лампу";
   case FAILED:return "Екрани турніру ще не передано · повторимо автоматично";
   default:return "";
  }
 }

 private void run(String ip){
  ArenaWebPackSync.Result result;
  try{
   byte[][] candidates={
    ArenaWebPackSync.read(host.getAssets().open(ArenaWebPackSync.ASSET)),
    optional(ArenaWebPackSync.RELEASE53_ASSET),optional(ArenaWebPackSync.PREVIOUS_ASSET),optional(ArenaWebPackSync.OLDEST_ASSET)};
   result=ArenaWebPackSync.sync(candidates,new ArenaWebPackSync.Lamp(){
    @Override public ArenaOperatorLan.Reply status()throws IOException{return ArenaOperatorLan.webPackStatus(ip);}
    @Override public ArenaOperatorLan.Reply upload(byte[] bytes)throws IOException{
     String cookie=pair(ip);
     if(cookie==null)throw new IOException("access not granted");
     return ArenaOperatorLan.uploadWebPack(ip,cookie,bytes);
    }
   },()->running&&host.mini!=null&&host.mini.connected());
  }catch(IOException missingAsset){result=ArenaWebPackSync.Result.UNAVAILABLE;}
  final ArenaWebPackSync.Result done=result;
  host.handler.post(()->finish(ip,done));
 }

 private void finish(String ip,ArenaWebPackSync.Result result){
  running=false;expected=-1;
  if(selfId!=0){host.arenaScreen.revokeQuietly(selfId);selfId=0;}
  if(!ip.equals(address))return;
  switch(result){
   case READY:state=State.READY;break;
   case UNSUPPORTED:state=State.OLD_FIRMWARE;break;
   case INCOMPATIBLE:state=State.MISMATCH;break;
   default:if(state!=State.FULL)state=State.FAILED;retryAt=SystemClock.elapsedRealtime()+RETRY_MS;
  }
  host.arenaScreen.renderNetwork();
 }

 /** IO thread: ask the lamp for access, let the Bluetooth owner approve it, then claim the cookie. */
 private String pair(String ip)throws IOException{
  byte[] raw=new byte[16];random.nextBytes(raw);
  StringBuilder hex=new StringBuilder(32);for(byte b:raw)hex.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
  final String proof=hex.toString();
  JSONObject asked=json(ArenaOperatorLan.call(ip,false,"POST",ArenaOperatorLan.API+"pair","","mode=request&proof="+proof,""));
  if(asked==null||!"waiting".equals(asked.optString("res"))){if(asked!=null&&"full".equals(asked.optString("res")))host.handler.post(()->state=State.FULL);return null;}
  expected=asked.optInt("code",-1);
  host.handler.post(host.arenaScreen::pollAccessSoon);
  long until=SystemClock.elapsedRealtime()+CLAIM_WINDOW_MS;
  while(running&&!refused&&SystemClock.elapsedRealtime()<until){
   try{Thread.sleep(800);}catch(InterruptedException stop){return null;}
   ArenaOperatorLan.Reply claim=ArenaOperatorLan.call(ip,false,"POST",ArenaOperatorLan.API+"pair","","mode=claim&proof="+proof,"");
   if(claim.status==200)return claim.cookie!=null&&claim.cookie.matches("[0-9a-f]{32}")?claim.cookie:proof;
   JSONObject body=json(claim);
   String res=body==null?"":body.optString("res");
   if("denied".equals(res)||"expired".equals(res))return null;
  }
  return null;
 }
 private static JSONObject json(ArenaOperatorLan.Reply reply){
  try{return new JSONObject(new String(reply.body,java.nio.charset.StandardCharsets.UTF_8));}catch(Exception invalid){return null;}
 }
 private byte[] optional(String name){
  try{return ArenaWebPackSync.read(host.getAssets().open(name));}catch(IOException missing){return null;}
 }
}
