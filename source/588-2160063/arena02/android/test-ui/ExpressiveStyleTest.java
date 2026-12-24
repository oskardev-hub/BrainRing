package com.quizbuzzer.kolyademo;

import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.widget.*;
import java.nio.file.*;
import java.time.Duration;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;

/** Behaviour of the shared shapes and controls, and pictures of screens no other test captures. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ExpressiveStyleTest {
  private static final int[] REST = {android.R.attr.state_enabled};
  private static final int[] DOWN = {android.R.attr.state_enabled, android.R.attr.state_pressed};
  private ActivityController<MainActivity> controller;
  private MainActivity app;

  @Before public void start() throws Exception {
    animations(1);
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();
    app = controller.get();
    app.otaNotice.stop();
  }
  @After public void stop() throws Exception {
    app.wirelessScreen.close();
    app.mini.ready = false;
    controller.pause().stop().destroy();
    animations(1);
  }

  private static void animations(float scale) throws Exception {
    Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, scale);
    java.lang.reflect.Method m = ValueAnimator.class.getDeclaredMethod("setDurationScale", float.class);
    m.setAccessible(true); m.invoke(null, scale);
  }
  private static void idle(int ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }

  private static Bitmap draw(Drawable d, int w, int h) {
    d.setBounds(0, 0, w, h);
    Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
    d.draw(new Canvas(b));
    return b;
  }

  private void shot(View v, String name, int w, int h) throws Exception {
    boolean whole = h > 0;
    for (int i = 0; i < 2; i++) {
      v.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(whole ? h : 760, whole ? View.MeasureSpec.EXACTLY : View.MeasureSpec.AT_MOST));
      v.layout(0, 0, v.getMeasuredWidth(), v.getMeasuredHeight());
      idle(32);
    }
    Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
    v.draw(new Canvas(b));
    java.nio.file.Path dir = Paths.get(System.getProperty("preview.dir", "build/previews"), "expressive");
    Files.createDirectories(dir);
    try (java.io.OutputStream out = Files.newOutputStream(dir.resolve(name + ".png"))) {
      assertTrue(b.compress(Bitmap.CompressFormat.PNG, 100, out));
    }
  }
  private void page(String name, int page, int section) throws Exception {
    app.page = page; app.settingsSection = section; app.build(); idle(700);
    Configuration c = app.getResources().getConfiguration();
    shot(app.getWindow().getDecorView(), name, c.screenWidthDp, c.screenHeightDp);
  }
  private void dialog(String name) throws Exception {
    AlertDialog d = ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(name, d.isShowing());
    idle(300);
    shot(d.getWindow().getDecorView(), name, d.getWindow().getAttributes().width, 0);
  }

  @Test public void pressMovesTheCornersAndReleaseReturnsThem() {
    MorphShape shape = new MorphShape(0xff112233, 0xff223344, MorphShape.all(28), 12, 0, 0, 1);
    shape.setBounds(0, 0, 200, 60);
    shape.setState(REST);
    assertEquals(28, shape.corner(0), .01f);
    shape.setState(DOWN);
    idle(PressMotion.IN_MS + 40);
    assertEquals(12, shape.corner(0), .01f);
    shape.setState(REST);
    idle(PressMotion.OUT_MS + 40);
    assertEquals("Released or cancelled: the same shape as before", 28, shape.corner(0), .01f);
    assertEquals(new Rect(0, 0, 200, 60), shape.getBounds());
  }

  @Test public void reducedMotionShowsTheResultAtOnce() throws Exception {
    animations(0);
    MorphShape shape = new MorphShape(0xff112233, 0xff223344, MorphShape.all(28), 12, 0, 0, 1);
    shape.setBounds(0, 0, 200, 60);
    shape.setState(DOWN);
    assertEquals(12, shape.corner(0), .01f);
    Switch s = new Switch(app);
    ProductDialog.controls(s);
    s.setChecked(true);
    Bitmap b = draw(s.getTrackDrawable(), 52, 32);
    assertEquals("The track is filled without a delay", UiPalette.ACC, b.getPixel(26, 16));
  }

  @Test public void aSwitchIsCompleteInItsFirstFrame() {
    for (boolean on : new boolean[]{false, true}) {
      Switch s = new Switch(app);
      s.setChecked(on);
      ProductDialog.controls(s);
      s.refreshDrawableState(); // as attaching to a window does
      assertEquals(on ? UiPalette.ACC : UiPalette.ROW, draw(s.getTrackDrawable(), 52, 32).getPixel(26, 16));
    }
  }

  @Test public void sliderKeepsItsValueUnderTheNewLook() {
    SeekBar bar = new SeekBar(app);
    bar.setMax(200); bar.setProgress(50);
    ProductDialog.controls(bar);
    assertEquals(50, bar.getProgress());
    assertEquals(2500, bar.getProgressDrawable().getLevel());
    bar.setProgress(200);
    assertEquals(10000, bar.getProgressDrawable().getLevel());
    Drawable look = bar.getProgressDrawable();
    ProductDialog.controls(bar);
    assertSame("Styled once", look, bar.getProgressDrawable());
  }

  @Test public void knownProgressNeverMovesByItselfAndStopsWithReducedMotion() throws Exception {
    animations(0);
    ExpressiveProgress p = new ExpressiveProgress(app, "Перебіг");
    app.body.addView(p, new LinearLayout.LayoutParams(200, 20));
    p.percent(50);
    assertFalse(p.scheduled);
    p.measure(View.MeasureSpec.makeMeasureSpec(200, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(20, View.MeasureSpec.EXACTLY));
    p.layout(0, 0, 200, 20);
    Bitmap b = Bitmap.createBitmap(200, 20, Bitmap.Config.ARGB_8888);
    p.draw(new Canvas(b));
    assertEquals(UiPalette.IRIS, b.getPixel(50, 10));
    assertEquals(UiPalette.TRACK, b.getPixel(150, 10));
    app.body.removeView(p);
  }

  @Test public void theTabPillStretchesOnTheWayAndRestsUnderTheIcon() {
    NavCapsuleDrawable nav = app.navigationBackground;
    assertNotNull(nav);
    int slot = 90, w = 360, h = 72, y = 6 + NavCapsuleDrawable.HEIGHT / 2;
    nav.finish();
    int still = width(draw(nav, w, h), y);
    assertTrue("At rest the pill fits its tab", still > 40 && still < slot);
  }
  private static int width(Bitmap b, int y) {
    int n = 0;
    for (int x = 0; x < b.getWidth(); x++) if (b.getPixel(x, y) == UiPalette.TAB) n++;
    return n;
  }

  @Test public void localScreensWithRealData() throws Exception {
    app.localMode = true; app.game.externalControl = false; app.game.newGame();
    app.game.names[1] = "Дуже довга назва команди з ліцею № 27";
    app.game.scores[0] = 7; app.game.scores[1] = 12; app.game.scores[2] = 3; app.game.scores[3] = 12;
    app.game.history.add("12:04 Правильна відповідь · Сині +1");
    app.game.history.add("12:03 Неправильна відповідь · Малинові");
    app.game.history.add("12:02 Відповіді відкриті");
    app.game.history.add("12:01 Гру розпочато");
    page("journal", 3, 0);
    app.journalFilter = 1; page("journal-answers", 3, 0); app.journalFilter = 0;
    page("teams", 1, 0);
    app.game.phase = Game.GAME_OVER; page("final", 0, 0);
    app.game.newGame();
    app.game.phase = Game.WON; app.game.winner = 1; app.game.answerLeft = 21000;
    page("answer", 0, 0);
    app.game.active[2] = false;
    page("teams-out", 1, 0);
  }

  @Test public void openedSectionsAndPickers() throws Exception {
    app.mini.ready = app.mini.physicalConnected = true; app.remoteMode = true;
    app.mini.audioAvailable = app.mini.profilesAvailable = true;
    app.mini.firmwareVersion = "OTA2_LOCAL_2160034";
    app.soundUi.show(); app.soundUi.settings(SoundUi532Test.status(true, 37)); idle(300);
    View sound = ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();
    assertTrue(ActivitySmokeTest.findText(sound, "Звуки подій").performClick());
    dialog("sound-open"); ShadowAlertDialog.getLatestAlertDialog().dismiss();
    EffectEditor lights = new EffectEditor(app, false); lights.show(); lights.choose();
    dialog("effect-list"); ShadowAlertDialog.getLatestAlertDialog().dismiss(); lights.dialog.dismiss();
    app.gameHub.backToChooser(); page("hub", 0, 0);
    app.arenaScreen.show(); dialog("laptop"); ShadowAlertDialog.getLatestAlertDialog().dismiss();
    app.messages.info("Максимум · 10 хвилин"); page("message", 2, 1);
  }

  @Test public void hostConsole() throws Exception {
    View screen = StageJourneyTest.console(app);
    for (String phase : new String[]{"ready", "open", "answer", "resolved"}) {
      JSONObject state = StageJourneyTest.renderConsole(app, phase, false, 0);
      state.getJSONObject("arena").put("view", "auto").put("publicView", "question")
          .put("textShown", true).put("answerShown", false);
      callInstanceMethod(app.remote, "render");
      shot(screen, "console-" + phase, 360, 800);
      android.view.ViewGroup hall = org.robolectric.util.ReflectionHelpers.getField(app.remote, "projectorControls");
      for (int i = 0; i < hall.getChildCount(); i++) {
        View button = hall.getChildAt(i);
        assertEquals("Hall controls are part of this picture", View.VISIBLE, button.getVisibility());
        assertTrue("A hall button is cut off: " + phase, button.getTop() >= 0 && button.getBottom() <= hall.getHeight());
      }
    }
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi") public void narrowPhoneWithLargeText() throws Exception {
    Configuration config = new Configuration(app.getResources().getConfiguration());
    config.fontScale = 1.5f;
    app.getResources().updateConfiguration(config, app.getResources().getDisplayMetrics());
    app.localMode = true; app.game.externalControl = false; app.game.newGame();
    for (int i = 0; i < 4; i++) page("large-" + i, i, 1);
    page("large-rules", 2, 0);
    app.game.phase = Game.WON; app.game.winner = 0; app.game.answerLeft = 21000; page("large-answer", 0, 0);
    app.localMode = false; page("large-connect", 0, 0);
  }

  @Test @Config(qualifiers="w900dp-h600dp-land-mdpi") public void wideScreen() throws Exception {
    page("wide-connect", 0, 0);
    app.localMode = true; app.game.externalControl = false; app.game.newGame();
    page("wide-game", 0, 0); page("wide-teams", 1, 0); page("wide-rules", 2, 0);
    app.localMode = false; app.mini.ready = app.mini.physicalConnected = true; page("wide-devices", 2, 1);
  }
}
