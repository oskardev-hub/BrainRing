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
 static final class Lease{
  private final GamePersistence repository;
  private final long id;
  private Runnable onFailure;
  private long restoreGeneration;
  private Lease(GamePersistence r,long id,Runnable failure){repository=r;this.id=id;onFailure=failure;}
  boolean owns(){return repository.owner==this;}
  Game restore(boolean local,long now)throws Exception{if(!owns())throw new IllegalStateException("Retired game owner");return repository.store(local).restore(now);}
  void restoreLiveAsync(long now,GameRepository.Restored callback){
   if(!owns())return;
   final long generation=++restoreGeneration;
   repository.live.restoreAsync(now,task->repository.main.post(task),(value,error)->{
    if(owns()&&restoreGeneration==generation)callback.done(value,error);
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
