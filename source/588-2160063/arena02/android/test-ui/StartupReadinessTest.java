package com.quizbuzzer.kolyademo;

import android.content.Context;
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
  @Test public void openingDuringPendingWriteKeepsMainResponsiveAndRestoresBothDomains() throws Exception {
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
      try { if (!unblock.await(6, TimeUnit.SECONDS)) fallback.set(true); }
      catch (InterruptedException interruption) { Thread.currentThread().interrupt(); fallback.set(true); }
    });
    assertTrue(entered.await(3, TimeUnit.SECONDS));
    assertTrue(seed.save(live, false, 0, false));
    seed.release();
    ActivityController<MainActivity> controller = Robolectric.buildActivity(MainActivity.class);
    Bundle prior = new Bundle(); prior.putBoolean("localMode", true);
    boolean resumed = false;
    try {
      controller.create(prior).start().resume();
      resumed = true;
      MainActivity activity = controller.get();
      assertFalse("Activity startup must not wait behind a pending durable write", fallback.get());
      assertNull("game controls must not appear with placeholder data", activity.root);
      unblock.countDown();
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
      while (activity.root == null && System.nanoTime() < deadline) {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(5);
      }
      assertNotNull("game controls become active after restore", activity.root);
      assertTrue(activity.localMode);
      assertNotNull(activity.localBackup);
      assertEquals(9, activity.localBackup.scores[0]);
      assertEquals(2, activity.game.scores[0]);
    } finally {
      unblock.countDown();
      if (resumed) controller.pause().stop();
      controller.destroy();
    }
  }
}
