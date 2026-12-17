package com.quizbuzzer.kolyademo;
import android.content.SharedPreferences;
import java.util.concurrent.*;
final class GameRepository {
 private final SharedPreferences preferences;
 private final ExecutorService writer=Executors.newSingleThreadExecutor();
 private final Runnable onFailure;
 private final Object queueLock=new Object();
 private int pending;
 private String confirmedSnapshot;
 private <T> Future<T> enqueue(Callable<T> task){
  synchronized(queueLock){
   pending++;
   try{return writer.submit(()->{
    try{return task.call();}
    finally{synchronized(queueLock){pending--;}}
   });}catch(RuntimeException rejected){pending--;throw rejected;}
  }
 }
 GameRepository(SharedPreferences preferences){this(preferences,null);}
 GameRepository(SharedPreferences preferences,Runnable onFailure){this.preferences=preferences;this.onFailure=onFailure;}
 /** A menu hint only: never decode a snapshot or wait for the writer on the UI thread.
  * A pending save or a recovery copy must keep the resume route available. */
 boolean mayHaveSnapshot(){
  synchronized(queueLock){if(pending>0)return true;}
  return preferences.contains("game")||preferences.contains("game_backup");
 }
 boolean save(Game game,long now,boolean wait){
  return save(game,now,wait,false,false);
 }
 boolean saveRules(Game game,long now){return save(game,now,true,true,false);}
 boolean saveFinalLifecycle(Game game,long now){return save(game,now,true,false,true);}
 private boolean save(Game game,long now,boolean wait,boolean appliedRules,boolean finalLifecycle){
  try{
   final String snapshot=GameCodec.encode(game,now);
   final String current = finalLifecycle ? preferences.getString("game","") : null;
   Future<Boolean> result;
   synchronized(queueLock){
    // The lifecycle shortcut cannot cross either a queued write or a restore.
    if(finalLifecycle&&!writer.isShutdown()&&pending==0&&snapshot.equals(confirmedSnapshot)&&snapshot.equals(current))return true;
    result=enqueue(new Callable<Boolean>(){public Boolean call()throws Exception{
    boolean committed=false;
    try{
    String prior=preferences.getString("game",""),backup=preferences.getString("game_backup","");
    // Android can update its in-memory preference map even when the durable
    // commit returns false. A later restore must still see the last good pair.
    SharedPreferences.Editor rollback=preferences.edit();
    if(preferences.contains("game"))rollback.putString("game",prior);else rollback.remove("game");
    if(preferences.contains("game_backup"))rollback.putString("game_backup",backup);else rollback.remove("game_backup");
    if(appliedRules){
     if(preferences.contains("userRules"))rollback.putString("userRules",preferences.getString("userRules",""));else rollback.remove("userRules");
     if(preferences.contains("userRulesPending"))rollback.putBoolean("userRulesPending",preferences.getBoolean("userRulesPending",false));else rollback.remove("userRulesPending");
    }
    if(!prior.isEmpty())try{GameStateJournal.decodeStored(prior,now);backup=prior;}catch(Exception ignored){}
    SharedPreferences.Editor edit=preferences.edit().putString("game",snapshot).putString("game_backup",backup);
    if(appliedRules)edit.remove("userRules").remove("userRulesPending");
    boolean ok=false;
    try{ok=edit.commit();}
    finally{if(!ok)try{rollback.commit();}catch(RuntimeException ignored){}}
    committed=ok;
    if(!ok&&!wait&&onFailure!=null)onFailure.run();
    return ok;
    }catch(Exception failure){if(!wait&&onFailure!=null)onFailure.run();throw failure;}
    finally{synchronized(queueLock){confirmedSnapshot=committed?snapshot:null;}}
   }});
   }
   return !wait||result.get();
  }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}
  catch(Exception failure){return false;}
 }
 private Game restoreOnWriter(long now)throws Exception{
  String raw=preferences.getString("game",""),backup=preferences.getString("game_backup","");
  if(raw.isEmpty()&&backup.isEmpty())return null;
  try{return GameStateJournal.restore(raw,backup,now);}
  catch(Exception failure){preferences.edit().putString("recovery_copy",raw).putString("recovery_backup",backup).commit();throw failure;}
 }
 Game restore(long now)throws Exception{
  try{return enqueue(()->restoreOnWriter(now)).get();}
  catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}
 }
 interface Restored { void done(Game game,Exception failure); }
 void restoreAsync(long now,Executor delivery,Restored result){
  enqueue(()->{
   Game game=null;Exception failure=null;
   try{game=restoreOnWriter(now);}catch(Exception problem){failure=problem;}
   final Game restored=game;final Exception error=failure;
   delivery.execute(()->result.done(restored,error));
   return null;
  });
 }
 boolean flush(){try{return enqueue(new Callable<Boolean>(){public Boolean call(){return true;}}).get();}
 catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}catch(Exception failure){return false;}}
 void close(){writer.shutdown();}
}
