package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public final class StartupReadinessTest {
  public static class Probe extends MainActivity {
    int deliveries; Uri deliveredUri;
    @Override void dispatchReadyActivityResult(int request,int result,Intent data) {
      if (request == 73 && result == Activity.RESULT_OK) {
        deliveries++; deliveredUri = data.getData();
      } else super.dispatchReadyActivityResult(request,result,data);
    }
  }
  @Test public void destroyingUnchangedStatePreservesTheOlderDurableRecoveryCopy() throws Exception {
    Context app=RuntimeEnvironment.getApplication();
    android.content.SharedPreferences prefs=app.getSharedPreferences("destroy-checkpoint",0);
    GameRepository repository=new GameRepository(prefs);
    try {
      Game previous=new Game(), paused=new Game();
      previous.scores[0]=5;paused.scores[0]=7;
      assertTrue(repository.save(previous,0,true));
      assertTrue(repository.save(paused,0,true));
      assertTrue(repository.saveFinalLifecycle(paused,0));
      assertEquals(5,GameStateJournal.decodeStored(prefs.getString("game_backup",""),0).scores[0]);
      assertTrue(repository.save(paused,0,true));
      assertEquals(7,GameStateJournal.decodeStored(prefs.getString("game_backup",""),0).scores[0]);
      paused.scores[0]=8;
      assertTrue(repository.saveFinalLifecycle(paused,0));
      assertEquals(8,repository.restore(0).scores[0]);
    } finally { repository.close(); }
  }

  @Test public void openingDuringPendingWriteKeepsMainResponsiveAndRestoresOnlyLiveGame() throws Exception {
    Context app = RuntimeEnvironment.getApplication();
    Game live = new Game(), rehearsal = new Game();
    live.scores[0] = 9; rehearsal.scores[0] = 2;
    GamePersistence.Lease seed = GamePersistence.acquire(app, () -> {});
    assertTrue(seed.save(rehearsal, true, 0, true));
    GamePersistence persistence = ReflectionHelpers.getField(seed, "repository");
    GameRepository repository = ReflectionHelpers.getField(persistence, "live");
    ExecutorService writer = ReflectionHelpers.getField(repository, "writer");
    CountDownLatch entered = new CountDownLatch(1), unblock = new CountDownLatch(1);
    AtomicBoolean fallback = new AtomicBoolean();
    writer.submit(() -> {
      entered.countDown();
      try { if (!unblock.await(10, TimeUnit.SECONDS)) fallback.set(true); }
      catch (InterruptedException interruption) { Thread.currentThread().interrupt(); fallback.set(true); }
    });
    assertTrue(entered.await(3, TimeUnit.SECONDS));
    assertTrue(seed.save(live, false, 0, false));
    seed.release();
    ActivityController<Probe> controller = Robolectric.buildActivity(Probe.class);
    Bundle prior = new Bundle(); prior.putBoolean("localMode", true);
    boolean resumed = false;
    try {
      controller.create(prior).start().resume();
      resumed = true;
      Probe activity = controller.get();
      assertFalse("Activity startup must not wait behind a pending durable write", fallback.get());
      assertNull("game controls must not appear with placeholder data", activity.root);
      Uri pending = Uri.parse("content://test.provider/fixture");
      activity.onActivityResult(73,Activity.RESULT_OK,new Intent().setData(pending));
      assertEquals("result kept while controls are inactive",0,activity.deliveries);
      Bundle deferred = new Bundle();
      controller.saveInstanceState(deferred).pause().stop().destroy();
      resumed = false;
      Probe retired = activity;
      controller = Robolectric.buildActivity(Probe.class);
      controller.create(deferred).start().resume();
      resumed = true;
      activity = controller.get();
      assertFalse("replacement must also stay responsive",fallback.get());
      assertNull("replacement must wait for real data",activity.root);
      unblock.countDown();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
      while (activity.root == null && System.nanoTime() < deadline) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(5);
      }
      assertNotNull("game controls become active after restore", activity.root);
      assertFalse(activity.localMode);
      assertEquals(9, activity.game.scores[0]);
      assertEquals("Legacy save is still available and isolated",2,activity.persistence.restore(true,0).scores[0]);
      assertEquals(1,activity.deliveries);
      assertEquals(pending,activity.deliveredUri);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertEquals("result delivered exactly once",1,activity.deliveries);
      assertEquals("retired screen receives nothing",0,retired.deliveries);
    } finally {
      unblock.countDown();
      if (resumed) controller.pause().stop();
      controller.destroy();
    }
  }
}
