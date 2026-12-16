package com.quizbuzzer.kolyademo;
import android.content.SharedPreferences;
import java.util.concurrent.*;
final class GameRepository {
 private final SharedPreferences preferences;
 private final ExecutorService writer=Executors.newSingleThreadExecutor();
 private final Runnable onFailure;
 GameRepository(SharedPreferences preferences){this(preferences,null);}
 GameRepository(SharedPreferences preferences,Runnable onFailure){this.preferences=preferences;this.onFailure=onFailure;}
 boolean save(Game game,long now,boolean wait){
  return save(game,now,wait,false);
 }
 boolean saveRules(Game game,long now){return save(game,now,true,true);}
 private boolean save(Game game,long now,boolean wait,boolean appliedRules){
  try{
   final String snapshot=GameCodec.encode(game,now);
   Future<Boolean> result=writer.submit(new Callable<Boolean>(){public Boolean call()throws Exception{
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
    if(!ok&&!wait&&onFailure!=null)onFailure.run();
    return ok;
    }catch(Exception failure){if(!wait&&onFailure!=null)onFailure.run();throw failure;}
   }});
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
  try{return writer.submit(()->restoreOnWriter(now)).get();}
  catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}
 }
 interface Restored { void done(Game game,Exception failure); }
 void restoreAsync(long now,Executor delivery,Restored result){
  writer.execute(()->{
   Game game=null;Exception failure=null;
   try{game=restoreOnWriter(now);}catch(Exception problem){failure=problem;}
   final Game restored=game;final Exception error=failure;
   delivery.execute(()->result.done(restored,error));
  });
 }
 boolean flush(){try{return writer.submit(new Callable<Boolean>(){public Boolean call(){return true;}}).get();}
 catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}catch(Exception failure){return false;}}
 void close(){writer.shutdown();}
}
