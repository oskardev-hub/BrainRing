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
  try{
   final String snapshot=GameCodec.encode(game,now);
   Future<Boolean> result=writer.submit(new Callable<Boolean>(){public Boolean call()throws Exception{
    try{
    String prior=preferences.getString("game",""),backup=preferences.getString("game_backup","");
    if(!prior.isEmpty())try{GameStateJournal.decodeStored(prior,now);backup=prior;}catch(Exception ignored){}
    boolean ok=preferences.edit().putString("game",snapshot).putString("game_backup",backup).commit();
    if(!ok&&!wait&&onFailure!=null)onFailure.run();
    return ok;
    }catch(Exception failure){if(!wait&&onFailure!=null)onFailure.run();throw failure;}
   }});
   return !wait||result.get();
  }catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}
  catch(Exception failure){return false;}
 }
 Game restore(long now)throws Exception{
  try{return writer.submit(new Callable<Game>(){public Game call()throws Exception{
   String raw=preferences.getString("game",""),backup=preferences.getString("game_backup","");
   if(raw.isEmpty()&&backup.isEmpty())return null;
   try{return GameStateJournal.restore(raw,backup,now);}
   catch(Exception failure){preferences.edit().putString("recovery_copy",raw).putString("recovery_backup",backup).commit();throw failure;}
  }}).get();}
  catch(InterruptedException interrupted){Thread.currentThread().interrupt();throw interrupted;}
 }
 boolean flush(){try{return writer.submit(new Callable<Boolean>(){public Boolean call(){return true;}}).get();}
 catch(InterruptedException interrupted){Thread.currentThread().interrupt();return false;}catch(Exception failure){return false;}}
 void close(){writer.shutdown();}
}
