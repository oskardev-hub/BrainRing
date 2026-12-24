package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.SystemClock;
import android.widget.LinearLayout;
import org.json.JSONArray;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;
import android.content.res.Configuration;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.annotation.LooperMode;
import org.robolectric.annotation.SQLiteMode;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Native views, real activity, simulated observations. No Wi-Fi or Bluetooth calls leave the test. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class StageJourneyTest {
  private ActivityController<MainActivity> controller;
  private MainActivity app;

  @Before public void start() {
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app = controller.get();
    app.otaNotice.stop();
  }

  @After public void close() {
    app.mini.ready = app.mini.physicalConnected = false;
    controller.pause().stop().destroy();
  }

  private void layout(int width, int height) {
    View root = (View) app.root.getParent();
    root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, width, height);
    root.getViewTreeObserver().dispatchOnPreDraw();
  }

  private TextView find(String title) {
    TextView v = ActivitySmokeTest.findText(app.root, title);
    assertNotNull(title, v);
    return v;
  }

  private static TextView contains(View view, String text) {
    if (view.getVisibility() != View.VISIBLE) return null;
    if (view instanceof TextView && ((TextView) view).getText().toString().contains(text))
      return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) {
        TextView found = contains(group.getChildAt(i), text);
        if (found != null) return found;
      }
    }
    return null;
  }

  private void hub() {
    app.mini.ready = app.mini.physicalConnected = true;
    app.mini.busy = true;
    app.remoteMode = true;
    app.game.externalControl = true;
    app.gameHub.backToChooser();
    assertTrue(app.gameHub.showing());
  }

  private void wifi(boolean connected) throws Exception {
    app.mini.observeLampWifi(new JSONObject().put("wifiSta", connected)
        .put("wifiConfigured", true).put("ip", connected ? "192.168.0.40" : ""));
  }

  private void largeText() {
    Configuration config = new Configuration(app.getResources().getConfiguration());
    config.fontScale = 1.8f;
    app.getResources().updateConfiguration(config, app.getResources().getDisplayMetrics());
    app.onConfigurationChanged(config);
  }

  private static int top(View view) {
    int[] xy = new int[2];
    view.getLocationOnScreen(xy);
    return xy[1];
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void firstRunActionStaysReachableWhileReadingHelp() {
    largeText();
    layout(320, 640);
    TextView connect = find("Знайти лампу");
    int first = top(connect);
    assertNull(contains(app.root,"Спробувати без лампи"));
    find("Як підключити лампу").performClick();
    layout(320, 640);
    assertEquals("Help must not move the pinned action", first, top(connect));
    assertTrue(top(connect) >= 0 && top(connect) + connect.getHeight() <= 640);
    assertTrue(connect.getHeight() >= app.dp(48));
    assertTrue(find("Згорнути підказки").isClickable());
    assertTrue("Opened help reveals the first step", top(find("Увімкніть лампу")) < top(connect));
    app.mainScroll.scrollTo(0,10_000);
    TextView last=find("PIN лампи через USB");
    assertTrue("Last step stays above the dock",top(last)+last.getHeight()<=top(connect));
    assertFalse(app.localMode);
    assertTrue(app.mini.commands.isEmpty());
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void largeTextStillIdentifiesQuestionAndAllTabs() {
    largeText();
    app.localMode = true;
    app.game.externalControl = false;
    app.game.round = 314;
    app.build();
    layout(320,640);
    assertNotNull(find("Питання 314"));
    assertEquals(0, app.brandTitle.getLayout().getEllipsisCount(0));
    View navigation = app.root.getChildAt(app.root.getChildCount() - 1);
    for (String name : MainActivity.NAV_LABELS) {
      TextView tab = ActivitySmokeTest.findText(navigation, name);
      assertNotNull(name, tab);
      assertEquals(name, 0, tab.getLayout().getEllipsisCount(0));
    }
    assertTrue(top(app.questionLimit) + app.questionLimit.getHeight() <= top(app.hero));
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void confirmedLampAnswerKeepsBothVerdictsVisibleAtLargeText() {
    largeText();
    hub();
    ((FloatingPageLayout)app.root).insets(0,24,0,26);
    int[] board={Game.OPEN,0,9,10,0,0,12,1,100,255,255,255,255,1,15,0,0,824,38};
    app.mini.boardSnapshot=board;
    app.mini.listener.snapshot(board);
    app.render();
    find("Продовжити").performClick();
    layout(320,640);
    assertEquals(Game.OPEN,app.game.phase);
    assertTrue(app.teamInstruction.isShown());
    assertFalse(app.localMode);
    app.mainScroll.scrollBy(0,32);
    int y=app.mainScroll.getScrollY();
    app.render();
    layout(320,640);
    assertEquals("A tick must not pull the list back",y,app.mainScroll.getScrollY());
    board[0]=Game.WON;board[1]=1;board[4]=30000;
    app.mini.listener.snapshot(board);
    app.render();
    layout(320,640);
    int navTop=top(app.root.getChildAt(app.root.getChildCount()-1));
    assertEquals(0,app.game.winner);
    assertEquals(38,app.game.round);
    assertTrue(app.decisionRow.isShown());
    assertTrue(top(app.no)+app.no.getHeight()<=navTop);
    assertTrue(app.yes.getHeight()>=app.dp(48));
    assertTrue(app.no.getHeight()>=app.dp(48));
    assertTrue(app.mini.commands.isEmpty());
  }

  @Test public void chooserReactsToNetworkLossAndRecoveryWithoutReplacingButtons() throws Exception {
    hub();
    TextView start = find("Почати");
    TextView guide = find("Ноутбук і проєктор"), remote = find("Відкрити пульт");
    layout(360,800);
    int guideTop=top(guide),remoteTop=top(remote);
    wifi(true);
    assertNotNull(contains(app.root, "Лампа в мережі Wi‑Fi"));
    wifi(false);
    assertNotNull(contains(app.root, "Лампа поза мережею"));
    assertTrue("Clarify why the lamp is connected but Wi-Fi is not",app.headerBadge.getText().toString().contains("Bluetooth"));
    assertNull(contains(app.root, "Лампа в мережі Wi‑Fi"));
    layout(360,800);
    assertEquals(guideTop,top(guide));
    assertEquals(remoteTop,top(remote));
    wifi(true);
    assertNotNull(contains(app.root, "Лампа в мережі Wi‑Fi"));
    app.mini.lampNetwork.observedAt = app.now() - 19_000;
    app.render();
    assertNull(contains(app.root, "Лампа в мережі Wi‑Fi"));
    assertNull(contains(app.root, "Лампа поза мережею"));
    assertSame(start, find("Почати"));
    start.performClick();
    assertTrue(app.dashboardReady);
    assertNotNull(app.primary);
  }

  @Test public void liveBoardKeepsQuestionAndScoreWithoutStartingANewQuestion() {
    hub();
    app.game.round=99;
    app.game.phase=Game.WON;
    app.game.scores[0]=12;
    app.render();
    assertNotNull(find("Почати"));
    assertNull(contains(app.root,"Питання 99 на лампі"));
    int[] board={Game.OPEN,0,9,10,0,0,12,1,100,255,255,255,255,1,15,0,0,824,38};
    app.mini.boardSnapshot=board;
    app.mini.listener.snapshot(board);
    app.render();
    assertNotNull(contains(app.root,"Питання 38 на лампі"));
    assertEquals("Гра триває",app.brandTitle.getText().toString());
    int before=app.mini.commands.size();
    find("Продовжити").performClick();
    assertTrue(app.dashboardReady);
    assertEquals(38,app.game.round);
    assertEquals(Game.OPEN,app.game.phase);
    assertEquals(12,app.game.scores[0]);
    assertEquals(before,app.mini.commands.size());
    app.gameHub.backToChooser();
    board[0]=Game.GAME_OVER;
    app.mini.listener.snapshot(board);
    app.render();
    assertEquals("Гру завершено",app.brandTitle.getText().toString());
    find("До підсумків").performClick();
    assertEquals(Game.GAME_OVER,app.game.phase);
    assertEquals(12,app.game.scores[0]);
    assertEquals(before,app.mini.commands.size());
  }

  @Test public void checkingButtonsDoesNotStartAGameOrRebindAnything() {
    hub();
    app.game.scores[0]=14;
    find("Кнопки й заряд").performClick();
    assertNotNull(app.wirelessScreen.dialog);
    assertTrue(app.wirelessScreen.dialog.isShowing());
    assertTrue(app.gameHub.showing());
    assertEquals(14,app.game.scores[0]);
    for(byte[] p:app.mini.commands)assertNotEquals("No game action",0x55,p[0]&255);
    app.wirelessScreen.dialog.dismiss();
  }

  @Test public void projectorGuideUsesTheLiveNetworkAndHidesItsPassword() throws Exception {
    hub();
    find("Ноутбук і проєктор").performClick();
    AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(dialog);
    View guide = dialog.getWindow().getDecorView();
    assertNotNull(contains(guide, "Екран залу"));
    LampHotspot hotspot = app.mini.hotspot;
    hotspot.known = hotspot.up = true;
    hotspot.ssid = "ROOM-DEMO";
    hotspot.password = "sample-only";
    hotspot.observedAt = app.now();
    app.mini.listener.lampNetworkChanged();
    assertNotNull(contains(guide, "ROOM-DEMO"));
    assertNotNull(contains(guide, LampHotspot.ADDRESS + "/arena"));
    assertNull(contains(guide, "sample-only"));
    contains(guide,"Показати пароль").performClick();
    assertNotNull(contains(guide, "sample-only"));
    app.arenaScreen.backgrounded();
    assertNull(contains(guide, "sample-only"));
    contains(guide,"Показати пароль").performClick();
    hotspot.reset();
    wifi(true);
    assertNull(contains(guide, "sample-only"));
    assertNull(contains(guide, LampHotspot.ADDRESS + "/arena"));
    assertNotNull(contains(guide, "192.168.0.40/arena"));
    wifi(false);
    assertNull(contains(guide, "192.168.0.40/arena"));
    assertNotNull(contains(guide, "Налаштувати Wi‑Fi"));
    dialog.dismiss();
  }

  @Test public void noWifiHostReturnsToLaptopStepInsteadOfOpeningAPhoneRemote() {
    hub();
    find("Ноутбук і проєктор").performClick();
    AlertDialog guide = ShadowAlertDialog.getLatestAlertDialog();
    contains(guide.getWindow().getDecorView(), "Налаштувати Wi‑Fi").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    WifiScreen wifi = app.wifiScreen;
    assertTrue(wifi.dialog.isShowing());
    assertFalse(wifi.webButton.isEnabled());
    byte[] response = WifiScreenTest.status(3);
    app.mini.observeLampWifi(response);
    app.mini.listener.settings(response);
    assertTrue(wifi.webButton.isEnabled());
    assertEquals("Далі: ноутбук і проєктор", ((TextView)wifi.webButton).getText().toString());
    wifi.webButton.performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(app.remote.visible());
    AlertDialog next = ShadowAlertDialog.getLatestAlertDialog();
    assertNotSame(guide,next);
    assertTrue(next.isShowing());
    View content=next.getWindow().getDecorView();
    assertNotNull(contains(content,"192.168.1.20/arena"));
    assertNotNull(contains(content,"Екран залу"));
    assertNull(contains(content, "Налаштувати Wi‑Fi"));
    next.dismiss();
  }

  @Test public void privateConsoleLosesItsPreviousAddressOnMetadataOnlyWifiLoss() throws Exception {
    hub();
    app.wifiScreen.showForArena();
    WifiScreen wifi=app.wifiScreen;
    byte[] response=WifiScreenTest.status(3);
    app.mini.observeLampWifi(response);
    app.mini.listener.settings(response);
    assertEquals("",wifi.webUrl);
    assertTrue(wifi.webButton.isEnabled());
    wifi(true);
    assertEquals("192.168.0.40",wifi.actualIp);
    wifi(false);
    assertEquals("",wifi.actualIp);
    assertFalse(wifi.webButton.isEnabled());
    wifi.webButton.performClick();
    assertFalse(app.remote.visible());
    wifi.close();
  }

  @Test public void changedConnectionCannotReuseAnOldWebButton() {
    hub();
    app.wifiScreen.showForArena();
    WifiScreen wifi = app.wifiScreen;
    byte[] response = WifiScreenTest.status(3);
    app.mini.observeLampWifi(response);
    app.mini.listener.settings(response);
    assertEquals("Відкрити пульт",((TextView)wifi.webButton).getText().toString());
    assertTrue(wifi.webButton.isEnabled());
    app.mini.connectionGeneration++;
    wifi.buttons();
    assertFalse(wifi.webButton.isEnabled());
    wifi.webButton.performClick();
    assertFalse(app.remote.visible());
    assertTrue(wifi.dialog.isShowing());
    wifi.close();
  }

  @Test public void practiceTeachesTheButtonActionOnlyWhenTheRoundIsOpen() {
    app.localMode = true;
    app.game.externalControl = false;
    app.game.sound = false;
    app.game.newGame();
    app.build();
    assertEquals(View.GONE, app.teamInstruction.getVisibility());
    app.primary.performClick();
    assertEquals(Game.OPEN, app.game.phase);
    assertEquals(View.VISIBLE, app.teamInstruction.getVisibility());
    assertTrue(app.teamInstruction.getText().toString().contains("Торкніться"));
    app.tiles[0].performClick();
    assertEquals(View.GONE, app.teamInstruction.getVisibility());
    assertTrue(app.pause.getMinHeight() >= app.dp(48));
    assertTrue(app.finish.getMinHeight() >= app.dp(48));
    assertTrue(app.yes.getContentDescription().toString().contains(app.game.names[0]));
  }

  @Test public void finalScoresHandleTiesAndChangesAndOpenHistoryWithoutReset() {
    app.localMode = true;
    app.game.externalControl = false;
    app.game.newGame();
    app.game.scores[0] = 5;
    app.game.scores[1] = 5;
    app.game.scores[2] = -2;
    app.game.active[3] = false;
    app.game.endGame(app.now());
    app.build();
    find("Нічия");
    find("1. " + app.game.names[0]);
    find("1. " + app.game.names[1]);
    find("3. " + app.game.names[2]);
    assertNull(contains(app.root, app.game.names[3]));
    app.game.scores[1] = 8;
    app.render();
    find("Перемога: " + app.game.names[1]);
    find("2. " + app.game.names[0]);
    find("Історія гри").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(3, app.page);
    assertEquals(8, app.game.scores[1]);
    assertEquals(Game.GAME_OVER, app.game.phase);
  }

  @Test public void aThreeDigitQuestionFitsTheStandardHeader() {
    app.localMode = true;
    app.game.externalControl = false;
    app.game.round = 314;
    app.build();
    layout(360, 800);
    assertEquals(0, app.brandTitle.getLayout().getEllipsisCount(0));
    assertTrue(app.brandTitle.getLayout().getLineWidth(0) <= app.brandTitle.getWidth());
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void switchingModeStartsAtTheTopNotThePreviousHelpPosition() {
    largeText();
    layout(320,640);
    find("Як підключити лампу").performClick();
    layout(320,640);
    app.mainScroll.scrollTo(0, 10_000);
    assertTrue(app.mainScroll.getScrollY() > 0);
    hub();
    layout(320,640);
    assertEquals(0, app.mainScroll.getScrollY());
    app.mainScroll.scrollTo(0, 10_000);
    find("Почати").performClick();
    layout(320,640);
    assertEquals(0, app.mainScroll.getScrollY());
  }

  @Test public void resultHistoryCanGoBackToTheSameGame() {
    app.localMode = true;
    app.game.externalControl = false;
    app.game.newGame();
    app.game.scores[0] = 8;
    app.game.endGame(app.now());
    app.build();
    find("Історія гри").performClick();
    assertEquals(3, app.page);
    find("До підсумків").performClick();
    assertEquals(0, app.page);
    assertEquals(8, app.game.scores[0]);
    assertEquals(Game.GAME_OVER, app.game.phase);
  }

  // Inflate the real console without open(), its HTTP polling loop or a network.
  static View console(MainActivity app) {
    callInstanceMethod(app.remote, "connectTo", from(String.class, "192.168.0.40"), from(int.class,-1));
    // A synthetic approved host, not a session opened on a real lamp.
    setField(getField(app.remote,"lamp"), "token", "00000000000000000000000000000000");
    View screen = callInstanceMethod(app.remote, "buildScreen");
    Dialog dialog = new Dialog(app, android.R.style.Theme_Material_NoActionBar);
    dialog.setContentView(screen);
    dialog.show();
    setField(app.remote, "dialog", dialog);
    return screen;
  }

  static JSONObject renderConsole(MainActivity app, String phase, boolean revealed, long age) throws Exception {
    long now = SystemClock.elapsedRealtime();
    JSONObject arena = new JSONObject().put("q",0).put("session",1).put("player",0)
        .put("title","Велика гра").put("state","running").put("phase",phase)
        .put("timer",new JSONObject().put("running", "answer".equals(phase) || "open".equals(phase)).put("left",30_000))
        .put("answerShown", revealed).put("textShown",false).put("price",2);
    JSONArray teams = new JSONArray().put(new JSONObject().put("name","Сині").put("color","#0077dd").put("score",4))
        .put(new JSONObject().put("name","Бурштинові").put("color","#ffbb00").put("score",3));
    JSONObject state = new JSONObject().put("rev",1).put("boot",1).put("mode","arena")
        .put("arena", arena).put("teams", teams);
    setField(app.remote, "state", state);
    setField(app.remote, "lastOk", now - age);
    setField(app.remote, "stateAt", now - age);
    setField(app.remote, "question", new JSONObject().put("text","Яка планета найближча до Сонця?").put("answer","Меркурій"));
    callInstanceMethod(app.remote, "render");
    return state;
  }

  @Test public void remoteStatesWhoCanSeeAnAnswerAndDisablesStaleActions() throws Exception {
    View screen = console(app);
    renderConsole(app,"ready",false,0);
    assertNotNull(contains(screen,"лише для ведучого"));
    assertTrue(contains(screen,"Показати відповідь залу").isEnabled());
    contains(screen,"Показати відповідь залу").performClick();
    AlertDialog consent = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(consent);
    assertNotNull(contains(consent.getWindow().getDecorView(),"побачать усі гравці"));
    assertFalse((boolean)getField(app.remote,"busy"));
    consent.dismiss();
    renderConsole(app,"answer",true,0);
    assertNull(contains(screen,"лише для ведучого"));
    assertNotNull(contains(screen,"відкрито для залу"));
    assertTrue(contains(screen,"Сховати відповідь від залу").isEnabled());
    assertTrue(contains(screen,"Правильно").isEnabled());
    assertTrue(contains(screen,"+10 с").isEnabled());
    renderConsole(app,"answer",true,5000);
    assertNull(contains(screen,"відкрито для залу"));
    assertNotNull(contains(screen,"показ у залі не підтверджено"));
    assertFalse(contains(screen,"Правильно").isEnabled());
    assertFalse(contains(screen,"+10 с").isEnabled());
    assertFalse(((TextView)getField(app.remote,"timer")).isShown());
    LinearLayout scores = getField(app.remote,"scores");
    assertFalse(((LinearLayout)scores.getChildAt(0)).getChildAt(0).isClickable());
    renderConsole(app,"answer",true,0);
    assertTrue(contains(screen,"Правильно").isEnabled());
    assertTrue(contains(screen,"+10 с").isEnabled());
  }

  @Test public void missingFirstRemoteResponseOffersRetryNotAnEmptyScoreboard() {
    View screen = console(app);
    setField(app.remote, "openedAt", SystemClock.elapsedRealtime() - 10_000);
    callInstanceMethod(app.remote,"render");
    TextView retry = contains(screen,"Немає зв’язку з лампою");
    assertNotNull(retry);
    assertTrue(retry.isClickable());
    assertNull(contains(screen,"торкніться команди"));
  }

  @Test public void manualNetworkGuideDoesNotExposeOrPersistThePassword() {
    hub();
    LampHotspot spot = app.mini.hotspot;
    spot.known = spot.up = true;
    spot.ssid = "ROOM-DEMO";
    spot.password = "sample-only";
    spot.observedAt = app.now();
    callInstanceMethod(app.remote,"manualHotspot",from(String.class,spot.ssid),from(int.class,-1));
    AlertDialog guide = ShadowAlertDialog.getLatestAlertDialog();
    View screen = guide.getWindow().getDecorView();
    assertNull(contains(screen,"sample-only"));
    contains(screen,"Показати пароль").performClick();
    assertNotNull(contains(screen,"sample-only"));
    app.remote.backgrounded();
    assertNull(contains(screen,"sample-only"));
    contains(screen,"Налаштування Wi‑Fi").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertTrue("Need the same dialog after returning from Settings",guide.isShowing());
    guide.dismiss();
  }

  @Test public void malformedWinnerNeverRendersThePreviousVerdict() {
    app.localMode = true;
    app.game.externalControl = false;
    app.game.newGame();
    app.build();
    app.game.open(app.now());
    app.tap(0);
    assertTrue(app.decisionRow.isShown());
    for (int id : new int[]{-1, app.game.teamCount, Game.MAX_TEAMS}) {
      app.game.winner = id;
      for (int phase : new int[]{Game.WON, Game.EXPIRED, Game.DONE}) {
        app.game.phase = phase;
        app.render();
        assertFalse(app.decisionRow.isShown());
        assertFalse(app.timerDial.isShown());
        assertEquals(id,app.game.winner);
      }
    }
  }

  @Test public void scrollDoesNotClickThroughTheBottomDock() {
    // Inline lamp action moves with the page; the bottom navigation does not.
    layout(360,800);
    assertTrue(top(app.primary) + app.primary.getHeight() <= top(find("Як підключити лампу")));
    assertNoClickThrough(app.root.getChildAt(app.root.getChildCount() - 1));
    // Cancelling takes the place of the connect button instead of jumping to the dock.
    int before=top(app.primary);
    app.mini.scanning=true;
    app.build();
    layout(360,800);
    assertEquals(before,top(app.primary));
    app.mini.scanning=false;
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void dockedConnectionActionDoesNotLeakTapsAtLargeType() {
    largeText();
    layout(320,640);
    assertSame(app.root,app.primary.getParent());
    assertNull(contains(app.root,"Спробувати без лампи"));
    assertNoClickThrough(app.primary);
  }

  private void assertNoClickThrough(View dock) {
    long t = app.now();
    android.view.MotionEvent down = android.view.MotionEvent.obtain(t,t,
        android.view.MotionEvent.ACTION_DOWN, 42, top(dock) - top(app.mainScroll) + 1, 0);
    try {
      assertFalse("Hidden controls must not react to touches", app.mainScroll.dispatchTouchEvent(down));
    } finally { down.recycle(); }
  }

  @Test public void retryWaitsForDismissAndOffersPairingWithoutAStaleLampAddress() {
    View screen = console(app);
    Dialog old = getField(app.remote, "dialog");
    old.setOnDismissListener(ignored -> setField(app.remote,"dialog",null));
    app.getSharedPreferences("arena-local",0).edit().remove("ip").commit();
    setField(app.remote,"openedAt", SystemClock.elapsedRealtime() - 10_000);
    callInstanceMethod(app.remote,"render");
    contains(screen,"Немає зв’язку з лампою").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    AlertDialog prompt = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(prompt);
    assertTrue(prompt.isShowing());
    assertNotNull(contains(prompt.getWindow().getDecorView(),"Ввести адресу вручну"));
    prompt.dismiss();
  }

  @Test public void manualAndNumericQuestionsUseActionsSupportedByTheLamp() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"entry",false,0);
    JSONObject arena = state.getJSONObject("arena");
    arena.put("type","numeric").put("textShown",false);
    setField(app.remote,"question",new JSONObject().put("text","Скільки?").put("target",0));
    callInstanceMethod(app.remote,"render");
    assertNotNull(contains(screen,"Оцінювання на ноутбуці"));
    assertFalse(((TextView)getField(app.remote,"primary")).isShown());
    assertEquals("0",((TextView)getField(app.remote,"answerText")).getText().toString());
    assertNotNull(contains(screen,"Показати питання залу"));

    arena.put("phase","open").put("type","buzzer").put("rules",new JSONObject().put("buzzer",false));
    state.getJSONArray("teams").getJSONObject(1).put("eligible",false);
    callInstanceMethod(app.remote,"render");
    assertTrue(contains(screen,"Оберіть команду").performClick());
    AlertDialog team = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(team);
    assertEquals(1,team.getListView().getAdapter().getCount());
    assertEquals("Сині",team.getListView().getAdapter().getItem(0).toString());
    team.dismiss();
  }

  @Test public void pauseStopsEveryScoringPathAndConsultationUsesTheCorrectTimer() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"answer",true,0);
    JSONObject arena = state.getJSONObject("arena");
    arena.put("consult",new JSONObject().put("running",true).put("left",12_000));
    callInstanceMethod(app.remote,"render");
    TextView clock = getField(app.remote,"timer");
    assertEquals("12",clock.getText().toString());
    arena.put("paused",true);
    callInstanceMethod(app.remote,"render");
    assertNull(contains(screen,"+10 с"));
    assertNull(contains(screen,"Правильно"));
    assertNull(contains(screen,"торкніться команди"));
    assertNull(contains(screen,"Сховати відповідь від залу"));
    assertNotNull(contains(screen,"Продовжити гру"));
  }

  @Test public void aNewQuestionCancelsAnOutstandingRevealConfirmation() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"open",false,0);
    contains(screen,"Показати відповідь залу").performClick();
    AlertDialog confirmation = ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(confirmation.isShowing());
    state.put("rev",2).getJSONObject("arena").put("q",1);
    callInstanceMethod(app.remote,"checkConfirm");
    assertFalse(confirmation.isShowing());
    assertFalse((boolean)getField(app.remote,"busy"));
  }

  @Test public void remoteDockRespectsSystemBarsExactlyOnce() throws Exception {
    View screen = console(app);
    android.view.WindowInsets bars = new android.view.WindowInsets.Builder()
        .setInsets(android.view.WindowInsets.Type.systemBars(),android.graphics.Insets.of(3,26,4,22)).build();
    screen.dispatchApplyWindowInsets(bars);
    screen.dispatchApplyWindowInsets(bars);
    assertEquals(36,screen.getPaddingTop());
    assertEquals(34,screen.getPaddingBottom());
    assertEquals(19,screen.getPaddingLeft());
    assertEquals(20,screen.getPaddingRight());
  }

  @Test public void correctionConfirmationIdentifiesTheExactRecordThenExpires() throws Exception {
    console(app);
    JSONObject state = renderConsole(app,"resolved",false,0);
    JSONObject entry = new JSONObject().put("kind","adjust").put("seq",37)
        .put("team",0).put("delta",2).put("q",0).put("undoable",true);
    state.getJSONObject("arena").put("journal",new JSONArray().put(entry));
    callInstanceMethod(app.remote,"moreActions");
    AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
    android.widget.ListView items = menu.getListView();
    int row = -1;
    for (int n = 0; n < items.getCount(); n++) {
      if (items.getItemAtPosition(n).toString().contains("Скасувати зміну · Сині")) row = n;
    }
    assertTrue(row >= 0);
    items.performItemClick(null,row,row);
    AlertDialog confirm = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(contains(confirm.getWindow().getDecorView(),"запис №37"));
    assertNotNull(contains(confirm.getWindow().getDecorView(),"Сині · Корекція +2"));
    state.put("rev",2);
    callInstanceMethod(app.remote,"checkConfirm");
    assertFalse(confirm.isShowing());
    assertFalse((boolean)getField(app.remote,"busy"));
  }

  static JSONObject boardState(JSONObject state) throws Exception {
    JSONObject current = new JSONObject().put("kind","board").put("title","Обери тему")
        .put("columns",new JSONArray().put("Історія").put("Музика"));
    JSONArray blocks = new JSONArray().put(current).put(new JSONObject().put("kind","sequence"));
    JSONArray questions = new JSONArray()
        .put(new JSONArray().put("mystery").put(0).put(0).put(0).put(875).put("?").put(true))
        .put(new JSONArray().put("normal").put(0).put(1).put(0).put(10));
    return state.getJSONObject("arena").put("q",-1).put("player",-1).put("phase","idle")
        .put("timer",new JSONObject().put("running",false)).put("block",0).put("chooser",1)
        .put("header",new JSONObject().put("blocks",blocks))
        .put("questions",questions).put("status",new JSONArray().put(0).put(0));
  }

  @Test public void boardMatchesHallLabelsAndKnowsWhenTheRoundEnds() throws Exception {
    View screen = console(app);
    JSONObject arena = boardState(renderConsole(app,"idle",false,0));
    callInstanceMethod(app.remote,"render");
    assertNull(contains(screen,"875"));
    TextView hidden = contains(screen,"?");
    assertNotNull(hidden);
    assertTrue(hidden.isEnabled());
    assertFalse(hidden.getContentDescription().toString().contains("875"));
    assertNotNull(contains(screen,"Обирає: Бурштинові"));
    assertNotNull(contains(screen,"10"));
    arena.put("status",new JSONArray().put(1).put(2));
    callInstanceMethod(app.remote,"render");
    assertNull(contains(screen,"Оберіть питання"));
    assertNull(contains(screen,"ОБЕРІТЬ ПИТАННЯ"));
    assertNotNull(contains(screen,"Усі питання цього поля зіграно"));
    assertNotNull(contains(screen,"Наступний раунд"));
  }

  @Test public void malformedBoardNeverOffersToPlayOrFinishAnUnknownCell() throws Exception {
    View screen = console(app);
    JSONObject arena = boardState(renderConsole(app,"idle",false,0));
    arena.put("status",new JSONArray().put(1).put(JSONObject.NULL));
    callInstanceMethod(app.remote,"render");
    assertNull(contains(screen,"Наступний раунд"));
    assertNull(contains(screen,"Завершити гру"));
    assertNotNull(contains(screen,"Перевірте поле на ноутбуці"));
    assertEquals(0,((LinearLayout)getField(app.remote,"picker")).getChildCount());
  }

  @Test public void missingPackageAfterRestartShowsReadOnlyScoresInsteadOfTheOldQuestion() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"answer",false,0);
    state.getJSONObject("arena").put("packageMissing",true).put("technical",true).put("paused",true);
    callInstanceMethod(app.remote,"render");
    assertNotNull(contains(screen,"Питання гри недоступні"));
    assertNull(contains(screen,"Продовжити гру"));
    assertNull(contains(screen,"Меркурій"));
    assertNull(contains(screen,"Правильно"));
    assertNull(contains(screen,"торкніться команди"));
    assertNotNull(contains(screen,"Сині"));
    callInstanceMethod(app.remote,"moreActions");
    AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
    assertEquals(1,menu.getListView().getCount());
    menu.dismiss();
  }

  @Test public void finishedConsoleRanksActiveTeamsWithoutChangingTheirIds() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"resolved",false,0);
    state.getJSONObject("arena").put("state","finished");
    JSONArray teams = state.getJSONArray("teams");
    teams.getJSONObject(0).put("score",-1);
    teams.put(new JSONObject().put("name","Друзі").put("score",3));
    teams.put(new JSONObject().put("name","Гості").put("score",100).put("active",false));
    callInstanceMethod(app.remote,"render");
    assertNotNull(contains(screen,"1. Бурштинові"));
    assertNotNull(contains(screen,"1. Друзі"));
    assertNotNull(contains(screen,"3. Сині"));
    assertNull(contains(screen,"Гості"));
    assertNull(contains(screen,"торкніться команди"));
    assertEquals("Сині",teams.getJSONObject(0).getString("name"));
    assertFalse(((TextView)getField(app.remote,"primary")).isShown());
  }

  @Test public void oldScoreCardCannotOpenAnEditForANewerRound() throws Exception {
    console(app);
    JSONObject state = renderConsole(app,"answer",false,0);
    LinearLayout scores = getField(app.remote,"scores");
    View old = ((LinearLayout)scores.getChildAt(0)).getChildAt(0);
    assertTrue(old.isClickable());
    state.put("rev",2).getJSONObject("arena").put("q",1);
    callInstanceMethod(app.remote,"render");
    old.performClick();
    assertNull(getField(app.remote,"confirmDialog"));
    ((LinearLayout)scores.getChildAt(0)).getChildAt(0).performClick();
    assertNotNull(getField(app.remote,"confirmDialog"));
  }

  @Test public void inactiveRespondentAndUnknownRevealStateDoNotEnableActions() throws Exception {
    View screen = console(app);
    JSONObject state = renderConsole(app,"answer",false,0);
    state.getJSONArray("teams").getJSONObject(0).put("active",false);
    state.getJSONObject("arena").put("textShown",JSONObject.NULL).put("answerShown",JSONObject.NULL);
    callInstanceMethod(app.remote,"render");
    assertFalse(contains(screen,"Правильно").isEnabled());
    assertNull(contains(screen,"Показати питання залу"));
    assertNull(contains(screen,"Показати відповідь залу"));
    assertNotNull(contains(screen,"показ у залі не підтверджено"));
  }

  @Test public void falseStartUsesUkrainianPoints() {
    Game g = app.game;
    g.falseStartPoint = true;
    int[] penalties = {1, 2, 5, 11, 21, 23};
    String[] labels = {"бал","бали","балів","балів","бал","бали"};
    for (int i=0; i<penalties.length; i++) {
      g.falseStartPenalty = penalties[i];
      assertTrue(GameScreen.falseStartHint(g,0).contains("−"+penalties[i]+" "+labels[i]+"."));
    }
  }

  @Test public void nonClickableNoticeDoesNotPassTouchesToScrolledContent() {
    FloatingPageLayout root = new FloatingPageLayout(app);
    root.configure(16,12,8);
    root.insets(0,40,0,24);
    EdgeFadeScrollView scroll = new EdgeFadeScrollView(app);
    View content = new View(app);
    content.setClickable(true);
    scroll.addView(content,new android.widget.FrameLayout.LayoutParams(-1,1400));
    root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
    View notice = new View(app);
    root.addView(notice,new LinearLayout.LayoutParams(-1,64));
    root.setTopNotice(notice);
    root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));
    root.layout(0,0,360,800);
    scroll.scrollTo(0,240);
    long t = app.now();
    android.view.MotionEvent down = android.view.MotionEvent.obtain(t,t,
        android.view.MotionEvent.ACTION_DOWN,42,notice.getBottom()-1,0);
    try {
      assertFalse("Content behind the notice must stay inactive",scroll.dispatchTouchEvent(down));
      down.setLocation(42,notice.getBottom()+1);
      assertTrue("Content immediately after it remains active",scroll.dispatchTouchEvent(down));
    } finally { down.recycle(); }
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void shortAnswerIsVisibleBeforeProjectorToolsWithLargeText() throws Exception {
    largeText();
    View screen = console(app);
    renderConsole(app,"answer",false,0);
    screen.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));
    screen.layout(0,0,320,640);
    screen.getViewTreeObserver().dispatchOnPreDraw();
    View answer = contains(screen,"Меркурій");
    android.widget.ScrollView scroll = getField(app.remote,"scroll");
    assertNotNull(answer);
    assertTrue(answer.getHeight() > 0);
    android.graphics.Rect answerRect = new android.graphics.Rect();
    answer.getDrawingRect(answerRect);
    scroll.offsetDescendantRectToMyCoords(answer,answerRect);
    assertTrue("Show the answer before secondary controls: " + answerRect.bottom + " vs " + scroll.getHeight(),
        answerRect.bottom <= scroll.getHeight());
    View projector = contains(screen,"Показати питання залу");
    assertNotNull(projector);
    android.graphics.Rect projectorRect = new android.graphics.Rect();
    projector.getDrawingRect(projectorRect);
    scroll.offsetDescendantRectToMyCoords(projector,projectorRect);
    assertTrue(answerRect.bottom <= projectorRect.top);
    assertNotNull(contains(screen,"Показати відповідь залу"));
  }

  @Test public void prolongedOutageLeavesOnlyRetryNotStaleProjectorActions() throws Exception {
    View screen = console(app);
    renderConsole(app,"answer",true,10_000);
    assertNotNull(contains(screen,"Спробувати ще раз"));
    assertNotNull(contains(screen,"показ у залі не підтверджено"));
    assertNull(contains(screen,"Показати питання залу"));
    assertNull(contains(screen,"Сховати відповідь від залу"));
    assertNull(contains(screen,"Правильно"));
    renderConsole(app,"answer",true,0);
    assertNull(contains(screen,"Спробувати ще раз"));
    assertTrue(contains(screen,"Сховати відповідь від залу").isEnabled());
  }

  private android.net.ConnectivityManager connectivity() {
    return (android.net.ConnectivityManager) app.getApplicationContext().getSystemService(
        android.content.Context.CONNECTIVITY_SERVICE);
  }

  private android.net.ConnectivityManager.NetworkCallback joinLamp(String id) {
    hub();
    // The application requests the simulated network via Android APIs. Keep
    // remote state polling offline even after a successful fake callback.
    ((java.util.concurrent.ThreadPoolExecutor) getField(app.remote, "io")).shutdownNow();
    LampHotspot spot = app.mini.hotspot;
    spot.known = spot.up = true;
    spot.ssid = "BrainRing-" + id;
    spot.password = "sample-only";
    spot.observedAt = SystemClock.elapsedRealtime();
    java.util.Set<android.net.ConnectivityManager.NetworkCallback> initial =
        new java.util.HashSet<>(Shadows.shadowOf(connectivity()).getNetworkCallbacks());
    app.remote.joinLampNetworkByRequest();
    java.util.Set<android.net.ConnectivityManager.NetworkCallback> requested =
        new java.util.HashSet<>(Shadows.shadowOf(connectivity()).getNetworkCallbacks());
    requested.removeAll(initial);
    assertEquals("One app-scoped request for the lamp network", 1, requested.size());
    return requested.iterator().next();
  }

  @Test @Config(sdk = {32,35})
  public void remoteReleasesOnlyItsOwnHotspotOnExit() {
    android.net.ConnectivityManager.NetworkCallback request = joinLamp("A");
    android.net.Network route = org.robolectric.shadows.ShadowNetwork.newInstance(333);
    request.onAvailable(route);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    Dialog panel = getField(app.remote, "dialog");
    assertNotNull(panel);
    assertTrue(panel.isShowing());
    assertSame(route, LampWifiJoin.network());
    app.remote.backgrounded();
    assertSame("The active game keeps the session", route, LampWifiJoin.network());
    app.remote.foregrounded();
    panel.dismiss();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse("No retained hotspot callback after backing out",
        Shadows.shadowOf(connectivity()).getNetworkCallbacks().contains(request));
    assertNull(LampWifiJoin.network());
    request.onAvailable(route);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertNull("Late callbacks cannot restore an old lamp route", LampWifiJoin.network());
    assertFalse(app.remote.visible());
  }

  @Test @Config(sdk = {32,35})
  public void closingActivityReleasesHotspotWithoutWaitingForDismiss() {
    android.net.ConnectivityManager.NetworkCallback request = joinLamp("B");
    request.onAvailable(org.robolectric.shadows.ShadowNetwork.newInstance(334));
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertNotNull(LampWifiJoin.network());
    app.remote.destroy();
    assertNull("No process-global lamp route after activity shutdown", LampWifiJoin.network());
    assertFalse(Shadows.shadowOf(connectivity()).getNetworkCallbacks().contains(request));
  }

  @Test @Config(sdk = {32,35})
  public void cancelledJoinCannotOpenRemoteWithAQueuedAnswer() {
    android.net.ConnectivityManager.NetworkCallback request = joinLamp("C");
    AlertDialog waiting = getField(app.remote, "connectDialog");
    request.onAvailable(org.robolectric.shadows.ShadowNetwork.newInstance(335));
    waiting.dismiss(); // OnDismiss is posted behind onAvailable.
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse("Cancelled waiting dialog stays closed", app.remote.visible());
    assertFalse(Shadows.shadowOf(connectivity()).getNetworkCallbacks().contains(request));
    assertNull(LampWifiJoin.network());
  }

  @Test @Config(sdk = {32,35})
  public void oldControllerCannotWithdrawItsSuccessorOrRepublishItsRoute() {
    android.net.ConnectivityManager.NetworkCallback old = joinLamp("Old");
    android.net.Network initial = org.robolectric.shadows.ShadowNetwork.newInstance(336);
    old.onAvailable(initial);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertSame(initial, LampWifiJoin.network());
    int[] replies = {0};
    LampWifiJoin fresh = LampWifiJoin.join(app, "BrainRing-Next", "sample-next",
        (ok, reason) -> { assertTrue(ok); replies[0]++; });
    try {
      assertFalse(Shadows.shadowOf(connectivity()).getNetworkCallbacks().contains(old));
      assertNull(LampWifiJoin.network());
      android.net.Network next = org.robolectric.shadows.ShadowNetwork.newInstance(337);
      fresh.onAvailable(next);
      app.remote.destroy();
      old.onUnavailable();
      old.onAvailable(initial);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertSame(next, LampWifiJoin.network());
      fresh.onLost(next);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertNull(LampWifiJoin.network());
      fresh.onAvailable(next);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      assertSame(next, LampWifiJoin.network());
      assertEquals("Route recovery must not reopen the console", 1, replies[0]);
    } finally {
      fresh.release();
    }
  }
}
