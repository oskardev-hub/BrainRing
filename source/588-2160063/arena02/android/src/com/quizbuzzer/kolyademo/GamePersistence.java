package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

/** One ordered writer per persistence domain per process. Screen leases cannot outlive their owner.
 * A restore crosses the same queue as saves, so a previous screen's pending writes cannot race it. */
final class GamePersistence {
 private static GamePersistence instance;
 private final Context context;
 private final Handler main=new Handler(Looper.getMainLooper());
 private final GameRepository live,rehearsal;
 private Lease owner;
 private long revision;
 interface PairRestored{
  void done(Game live,Exception liveError,Game rehearsal,Exception rehearsalError);
 }
 static final class Lease{
  private final GamePersistence repository;
  private final long id;
  private Runnable onFailure;
  private long restoreGeneration;
  private Lease(GamePersistence r,long id,Runnable failure){repository=r;this.id=id;onFailure=failure;}
  boolean owns(){return repository.owner==this;}
  boolean mayResumePractice(){return owns()&&repository.rehearsal.mayHaveSnapshot();}
  Game restore(boolean local,long now)throws Exception{if(!owns())throw new IllegalStateException("Retired game owner");return repository.store(local).restore(now);}
  void restorePairAsync(boolean includeRehearsal,long now,PairRestored callback){
   if(!owns())return;
   final long generation=++restoreGeneration;
   final class Results {
    Game live,rehearsal;
    Exception liveError,rehearsalError;
    boolean liveReady,rehearsalReady=!includeRehearsal;
    boolean current(){return owns()&&restoreGeneration==generation;}
    void deliver(){if(current()&&liveReady&&rehearsalReady)callback.done(live,liveError,rehearsal,rehearsalError);}
   }
   Results r=new Results();
   java.util.concurrent.Executor mainDelivery=task->repository.main.post(task);
   repository.live.restoreAsync(now,mainDelivery,(value,error)->{
    if(!r.current())return;
    r.live=value;r.liveError=error;r.liveReady=true;r.deliver();
   });
   if(includeRehearsal)repository.rehearsal.restoreAsync(now,mainDelivery,(value,error)->{
    if(!r.current())return;
    r.rehearsal=value;r.rehearsalError=error;r.rehearsalReady=true;r.deliver();
   });
  }
  boolean save(Game game,boolean local,long now,boolean wait){return owns()&&repository.store(local).save(game,now,wait);}
  boolean saveFinalLifecycle(Game game,boolean local,long now){return owns()&&repository.store(local).saveFinalLifecycle(game,now);}
  boolean saveRules(Game game,boolean local,long now){return owns()&&repository.store(local).saveRules(game,now);}
  boolean flush(boolean local){return owns()&&repository.store(local).flush();}
  void release(){if(owns())repository.owner=null;onFailure=null;}
 }
 private GamePersistence(Context context){
  this.context=context;
  Runnable failure=new Runnable(){public void run(){main.post(new Runnable(){public void run(){Lease l=owner;if(l!=null&&l.onFailure!=null)l.onFailure.run();}});}};
  live=new GameRepository(context.getSharedPreferences("demo",0),failure);
  rehearsal=new GameRepository(context.getSharedPreferences("rehearsal",0),failure);
 }
 static Lease acquire(Context context,Runnable failure){
  Context app=context.getApplicationContext();
  if(instance==null||instance.context!=app){if(instance!=null)instance.shutdown();instance=new GamePersistence(app);}
  if(instance.owner!=null)instance.owner.release();
  instance.owner=new Lease(instance,++instance.revision,failure);return instance.owner;
 }
 private GameRepository store(boolean local){return local?rehearsal:live;}
 private void shutdown(){if(owner!=null)owner.release();main.removeCallbacksAndMessages(null);live.close();rehearsal.close();}
}
