package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class HostGameFlowTest {
  @Test public void undoConfirmationCannotUndoANewerAction() {
    try (org.robolectric.android.controller.ActivityController<MainActivity> activity =
        StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())) {
      MainActivity app = activity.get(); app.localMode = true; app.game.externalControl = false;
      app.game.adjustScore(0, 3, app.now()); app.confirmUndo();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog(); assertTrue(dialog.isShowing());
      app.game.adjustScore(1, 7, app.now()); Game latest = app.game.undoState();
      dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertEquals(3, app.game.scores[0]); assertEquals(7, app.game.scores[1]); assertSame(latest, app.game.undoState());
      app.confirmUndo(); ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertEquals(3, app.game.scores[0]); assertEquals(0, app.game.scores[1]); assertFalse(app.game.canUndo());
    }
  }
  @Test public void timerAppearsOnlyDuringTimedPhases() {
    try (org.robolectric.android.controller.ActivityController<MainActivity> activity =
        StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())) {
      MainActivity app = activity.get();
      app.localMode = true;
      app.game.externalControl = false;
      app.game.waitSeconds = 10;
      app.build();
      assertEquals(View.GONE, app.timerDial.getVisibility());
      assertEquals(View.VISIBLE, app.hint.getVisibility());

      app.primary.performClick();
      assertEquals(Game.OPEN, app.game.phase);
      assertEquals(View.VISIBLE, app.timerDial.getVisibility());
      assertEquals(View.GONE, app.meter.getVisibility());

      app.tap(0);
      assertEquals(Game.WON, app.game.phase);
      assertEquals(View.VISIBLE, app.meter.getVisibility());
      app.judge(true);
      assertEquals(1, app.game.scores[0]);
      assertEquals(Game.READING, app.game.phase);
      assertEquals(View.GONE, app.timerDial.getVisibility());
    }
  }

  @Test public void verdictFollowsTheQueueWithoutReusingATouchOnTheNextTeam() {
    try (org.robolectric.android.controller.ActivityController<MainActivity> activity =
        StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())) {
      MainActivity app = activity.get();
      app.localMode = true; app.game = new Game(); app.game.useQueue = true;
      app.game.question = "Перша частина питання\nДруга частина\nОстання частина";
      app.build();
      assertTrue(app.caption.getMaxLines() < 0 || app.caption.getMaxLines() >= 3);
      app.primary.performClick(); app.tap(0); app.tap(1);
      assertEquals(0, app.game.winner);
      assertNotNull(ActivitySmokeTest.findText(app.decisionRow, app.game.names[0]));
      assertNotNull(ActivitySmokeTest.findText(app.decisionRow, app.clock.getText().toString()));
      assertTrue(app.yes.getContentDescription().toString().contains(app.game.names[0]));
      // The lamp or a timer can move to the next team before Android
      // dispatches the click for a finger already on the verdict button.
      long now = app.now();
      android.view.MotionEvent down = android.view.MotionEvent.obtain(
          now, now, android.view.MotionEvent.ACTION_DOWN, 1f, 1f, 0);
      try { app.yes.dispatchTouchEvent(down); } finally { down.recycle(); }
      app.game.wrong(app.now()); app.render();
      assertEquals(1, app.game.winner);
      assertNotNull(ActivitySmokeTest.findText(app.decisionRow, app.game.names[1]));
      assertTrue(app.no.getContentDescription().toString().contains(app.game.names[1]));
      app.yes.performClick();
      assertEquals(0, app.game.scores[1]);
      assertEquals(Game.WON, app.game.phase);
      app.yes.performClick();
      assertEquals(1, app.game.scores[1]);
      assertEquals(View.GONE, app.decisionRow.getVisibility());
    }
  }

  @Test public void consoleMovesExtraTeamsAndPricesToAdditionalRows() {
    assertEquals(1, RemoteConsole.gridColumns(320, 1f, 144, 4));
    assertEquals(2, RemoteConsole.gridColumns(412, 1f, 144, 4));
    assertEquals(1, RemoteConsole.gridColumns(412, 1.5f, 144, 4));
    assertEquals(3, RemoteConsole.gridColumns(320, 1f, 80, 6));
    assertEquals(4, RemoteConsole.gridColumns(412, 1f, 80, 6));
    assertEquals(6, RemoteConsole.gridColumns(1200, 1f, 80, 6));
  }

  @Test public void newGameConfirmationCannotResetAnAlreadyStartedGame() {
    try (org.robolectric.android.controller.ActivityController<MainActivity> activity =
        StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())) {
      MainActivity app = activity.get();
      app.localMode = true;
      app.game.externalControl = false;
      app.game.endGame(app.now());
      app.build();
      app.confirmNewGame();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(dialog.isShowing());

      app.game.newGame();
      app.game.open(app.now());
      dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      assertEquals(Game.OPEN, app.game.phase);
    }
  }
}
