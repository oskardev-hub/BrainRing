package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.EditText;
import java.io.*;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Exercise the real phone remote. All HTTP traffic terminates in a memory socket. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class LiveStageFlowTest {
  private ActivityController<MainActivity> controller;
  private MainActivity app;
  private View screen;
  private JSONObject state, arena;
  private ArenaOperatorLan.Route previous;
  private final BlockingQueue<String> sent = new LinkedBlockingQueue<>();
  private final CountDownLatch hold = new CountDownLatch(1), received = new CountDownLatch(1);
  private volatile String delayed, followUp, questionReply, pairReply;
  private final java.util.concurrent.atomic.AtomicInteger questionReads=new java.util.concurrent.atomic.AtomicInteger();
  private volatile String commandReply="{\"ok\":true}";
  private volatile int commandStatus=200, followUpStatus=200, delayedStatus=200;

  @Before public void start() throws Exception {
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app = controller.get(); app.otaNotice.stop();
    previous = ArenaOperatorLan.route;
    ArenaOperatorLan.route = address -> new LocalReply();
    screen = StageJourneyTest.console(app);
    // Test-only string, accepted by the parser; no credentials are loaded.
    setField(getField(app.remote,"lamp"), "token", "00000000000000000000000000000000");
    state = StageJourneyTest.renderConsole(app,"answer",false,0);
    state.put("persist", new JSONObject().put("ok",true).put("pending",false));
    arena = state.getJSONObject("arena").put("view","auto");
  }

  @After public void close() throws Exception {
    hold.countDown();
    ((Dialog)getField(app.remote,"dialog")).dismiss();
    setField(app.remote,"dialog",null);
    ThreadPoolExecutor pool = getField(app.remote,"io");
    pool.shutdownNow();
    assertTrue(pool.awaitTermination(3,TimeUnit.SECONDS));
    ArenaOperatorLan.route = previous;
    controller.pause().stop().destroy();
  }

  private void render() { callInstanceMethod(app.remote,"render"); }
  private TextView find(View root, String word) {
    if (root.getVisibility() != View.VISIBLE) return null;
    if (root instanceof TextView && ((TextView)root).getText().toString().contains(word)) return (TextView)root;
    if (root instanceof ViewGroup) {
      ViewGroup group = (ViewGroup)root;
      for (int i=0;i<group.getChildCount();i++) {
        TextView item = find(group.getChildAt(i),word);
        if (item != null) return item;
      }
    }
    return null;
  }
  private TextView shown(String word) {
    TextView found = find(screen,word);
    assertNotNull("Missing: "+word,found);
    return found;
  }
  private AlertDialog confirm() {
    AlertDialog d = getField(app.remote,"confirmDialog");
    assertNotNull(d); assertTrue(d.isShowing());
    return d;
  }
  private JSONObject posted() throws Exception {
    // Native AlertDialog posts button listeners through its Handler.
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    String body = sent.poll(3,TimeUnit.SECONDS);
    assertNotNull(body);
    JSONObject command = new JSONObject(body);
    assertEquals(1,command.getLong("session"));
    assertEquals(1,command.getLong("boot"));
    assertEquals(1,command.getLong("expectedRev"));
    return command;
  }

  @Test public void handoffCarriesCurrentScoreAndHallSceneWithoutPredictingTheVerdict() throws Exception {
    arena.put("textShown",true).put("publicView","question");
    render();
    shown("Рахунок: 4 бали"); shown("Зал · питання");
    arena.put("paused",true).put("technical",true).put("publicView","pause");
    arena.getJSONObject("timer").put("running",false).put("left",7800);
    render();
    shown("Відповідає: Сині · 4 бали"); shown("Зал · пауза");
    assertNull(find(screen,"Правильно"));
    arena.put("view","blank").put("publicView","blank"); render();
    shown("Зал · чорний екран"); assertNull(find(screen,"Зал · пауза"));
    arena.put("view","auto").put("publicView","question").put("paused",false).put("technical",false);
    render();
    shown("Правильно").performClick();
    shown("Надсилаємо…");
    assertFalse(shown("Правильно").isEnabled());
    assertNull(find(screen,"Питання завершено"));
    assertEquals("judge",posted().getString("op"));
    assertTrue(sent.isEmpty());
  }

  @Test public void aSecondPowerLossShowsTheConfirmedScoreNotAnotherJudgement() throws Exception {
    JSONObject entry = new JSONObject().put("seq",12).put("kind","award").put("q",0).put("team",0).put("delta",100);
    arena.put("phase","resolved").put("player",-1).put("journal",new JSONArray().put(entry))
        .put("paused",true).put("technical",true).put("publicView","pause");
    arena.getJSONObject("timer").put("running",false).put("left",0);
    state.getJSONArray("teams").getJSONObject(0).put("score",400);
    render();
    shown("Питання завершено");shown("Сині · 400 балів");shown("Зал · пауза");
    assertNull(find(screen,"Правильно"));assertNull(find(screen,"Скасувати зміну"));
    assertTrue(shown("Продовжити гру").isEnabled());
    entry.put("q",1);render();assertNull(find(screen,"Сині · 400 балів"));
    entry.put("q",0).put("undone",true);render();assertNull(find(screen,"Сині · 400 балів"));
    assertTrue(sent.isEmpty());
  }

  @Test public void aViewerSeesTheSameClockButCannotDriveTheRoundOrResume() throws Exception {
    arena.put("publicView","question").put("textShown",true);state.put("readOnly",true);
    render();
    shown("Лише перегляд");shown("Зал · питання");
    assertTrue(((TextView)getField(app.remote,"timer")).isShown());
    assertFalse(shown("Правильно").isEnabled());assertFalse(shown("+10 с").isEnabled());
    assertFalse(RemotePresentation.permitted(state,"judge"));
    state.remove("readOnly");arena.put("readOnly",true).put("paused",true).put("publicView","pause");
    render();
    assertFalse(shown("Продовжити гру").isEnabled());
    assertFalse(RemotePresentation.permitted(state,"session.resume"));
    assertTrue(sent.isEmpty());
  }

  @Test public void revokedAccessImmediatelyDropsThePrivateAnswerAndConfirmation() throws Exception {
    arena.put("textShown",true).put("publicView","question");render();
    shown("Показати відповідь залу").performClick();
    AlertDialog reveal=confirm();
    followUpStatus=401;followUp="{}";
    callInstanceMethod(app.remote,"poll");
    RehearsalScreenTest.await(()->!(Boolean)getField(app.remote,"polling"));
    assertNull(getField(app.remote,"state"));
    assertFalse(reveal.isShowing());assertNull(find(screen,"Меркурій"));
    assertNull(find(screen,"Правильно"));assertNull(find(screen,"Зал · питання"));
    assertTrue(sent.isEmpty());
  }

  private void startHeldPoll(String body) throws Exception {
    arena.put("textShown",true).put("publicView","question");
    render();
    assertTrue(shown("Правильно").isEnabled());
    shown("Зал · питання");
    delayed=body;
    callInstanceMethod(app.remote,"poll");
    assertTrue(received.await(3,TimeUnit.SECONDS));
  }

  private void advanceClock(long ms) {
    org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(ms));
    render();
  }

  private void expectStale() {
    assertFalse(shown("Правильно").isEnabled());
    shown("Зал · стан невідомий");
  }

  private void finishPoll() throws Exception {
    hold.countDown();
    RehearsalScreenTest.await(()->!(Boolean)getField(app.remote,"polling"));
  }

  @Test public void lateFullStateDoesNotRestoreTheVerdictOrTheHallUntilAFreshPoll() throws Exception {
    arena.put("textShown",true).put("publicView","question");
    long last=(Long)getField(app.remote,"lastOk");
    startHeldPoll(new JSONObject(state.toString()).put("rev",2).toString());
    advanceClock(4150); expectStale();
    finishPoll(); expectStale();
    assertEquals(last,(long)(Long)getField(app.remote,"lastOk"));
    assertEquals(1,((JSONObject)getField(app.remote,"state")).getInt("rev"));
    followUp=new JSONObject(state.toString()).put("rev",3).toString();
    callInstanceMethod(app.remote,"poll"); finishPoll();
    assertEquals(3,((JSONObject)getField(app.remote,"state")).getInt("rev"));
    assertTrue(shown("Правильно").isEnabled()); shown("Зал · питання");
    assertTrue(sent.isEmpty());
  }

  @Test public void sameAtTheDeadlineDoesNotExtendFreshnessButATimelySameDoes() throws Exception {
    startHeldPoll("{\"same\":true}");
    advanceClock(3500); expectStale();
    finishPoll(); expectStale();
    followUp="{\"same\":true}";
    callInstanceMethod(app.remote,"poll"); finishPoll();
    assertTrue(shown("Правильно").isEnabled()); shown("Зал · питання");
    assertTrue(sent.isEmpty());
  }

  @Test public void timelyButSlowPollDoesNotRestartTheFreshnessWindowAtDelivery() throws Exception {
    startHeldPoll("{\"same\":true}");
    advanceClock(3200); finishPoll();
    assertTrue(shown("Правильно").isEnabled()); shown("Зал · питання");
    advanceClock(300); expectStale();
  }

  @Test public void lateDenialStillDropsPrivateDataAndRequiresAFreshStateAfterSignIn() throws Exception {
    delayedStatus=401;
    startHeldPoll("{}");
    shown("Показати відповідь залу").performClick();
    AlertDialog reveal=confirm();
    advanceClock(4150);
    Object expired=getField(app.remote,"lamp");
    finishPoll();
    assertNotSame(expired,getField(app.remote,"lamp"));
    assertNull(getField(app.remote,"state")); assertFalse(reveal.isShowing());
    assertNull(find(screen,"Меркурій")); assertNull(find(screen,"Правильно"));
    assertNull(find(screen,"Зал · питання"));
    pairReply="{\"token\":\"00000000000000000000000000000001\"}";
    followUp="{\"same\":true}";
    callInstanceMethod(app.remote,"poll"); finishPoll();
    assertNull(getField(app.remote,"state"));
    assertNull(find(screen,"Правильно")); assertNull(find(screen,"Зал · питання"));
    followUp=new JSONObject(state.toString()).put("rev",2).toString();
    callInstanceMethod(app.remote,"poll"); finishPoll();
    assertTrue(shown("Правильно").isEnabled()); shown("Зал · питання");
    assertTrue(sent.isEmpty());
  }

  @Test public void aCutAwayNeverClaimsTheQuestionIsVisibleOrArmsAnAnswer() throws Exception {
    for (String view : new String[]{"blank","logo","scores","board","team","lineup","card","intro","dice","final","prize","future"}) {
      arena.put("view",view).put("answerShown",false); render();
      assertNull(find(screen,"Показати питання залу"));
      assertNull(find(screen,"Показати відповідь залу"));
      arena.put("answerShown",true); render();
      assertNull(find(screen,"відкрито для залу"));
      shown("разом із питанням");
      shown("Сховати відповідь");
    }
    assertTrue(sent.isEmpty());
  }

  @Test public void returnWithAnswerIsExplicitAndCannotSurviveAQuestionChange() throws Exception {
    arena.put("view","blank").put("answerShown",true); render();
    shown("Повернути з відповіддю").performClick();
    AlertDialog dialog = confirm();
    assertNotNull(find(dialog.getWindow().getDecorView(),"побачить відповідь"));
    assertTrue(sent.isEmpty());
    arena.put("q",1); state.put("rev",2);
    callInstanceMethod(app.remote,"checkConfirm");
    assertFalse(dialog.isShowing());
    assertTrue(sent.isEmpty());
  }

  @Test public void aTechnicalPauseKeepsTheClockAndTeamButNotTheVerdicts() throws Exception {
    arena.put("paused",true).put("technical",true).put("answerShown",true);
    arena.getJSONObject("timer").put("running",false).put("left",7800);
    render();
    shown("Технічна пауза"); shown("Відповідає: Сині"); shown("Меркурій");
    shown("Час узято з останнього збереження. Звірте його перед продовженням.");
    assertNull(find(screen,"Правильно"));
    assertNull(find(screen,"відкрито для залу"));
    TextView clock = getField(app.remote,"timer");
    assertTrue(clock.isShown());
    assertEquals("8",clock.getText().toString());
    shown("Продовжити гру").performClick();
    assertNotNull(find(confirm().getWindow().getDecorView(),"побачить відповідь"));
    assertTrue(sent.isEmpty());
  }

  @Test public void onlyAnActualTechnicalPauseWithFrozenTimeShowsTheCheckpointHint() throws Exception {
    arena.put("paused",true).put("technical",false);
    JSONObject timer=arena.getJSONObject("timer").put("running",false).put("left",7800);
    render();
    shown("Пауза");
    assertNull(find(screen,"останнього збереження"));
    TextView clock=getField(app.remote,"timer");
    assertEquals("Час зупинено. Залишилося секунд: 8",clock.getContentDescription());
    arena.put("technical",true);timer.put("left",0);render();
    shown("Технічна пауза");
    assertNull(find(screen,"останнього збереження"));
    assertFalse(clock.isShown());
    timer.put("left",7800);render();
    shown("Звірте його перед продовженням.");
    assertTrue(clock.getContentDescription().toString().contains("останнього збереження"));
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime()-4000);render();
    assertNull(find(screen,"останнього збереження"));
    assertFalse(clock.isShown());
    assertTrue(sent.isEmpty());
  }

  private void restoredClock() throws Exception {
    arena.put("paused",true).put("technical",true).put("phase","answer").put("answerShown",false);
    arena.getJSONObject("timer").put("running",false).put("left",7800).put("total",30000);
    arena.put("timerCorrection",new JSONObject().put("main",30000));
  }
  private static EditText inputIn(View view) {
    if (view instanceof EditText) return (EditText)view;
    if (view instanceof ViewGroup) {
      ViewGroup group=(ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++) {
        EditText field=inputIn(group.getChildAt(i));
        if(field!=null)return field;
      }
    }
    return null;
  }
  private TextView clockButton(AlertDialog dialog,String caption) {
    TextView action=find(dialog.getWindow().getDecorView(),caption);
    assertNotNull(caption,action);
    assertTrue(caption,action.isClickable());
    return action;
  }
  private EditText clockInput() {
    EditText field=inputIn(confirm().getWindow().getDecorView());
    assertNotNull(field);
    return field;
  }
  private void noClockCommand() throws Exception {
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertNull(sent.poll(80,TimeUnit.MILLISECONDS));
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void technicalClockCorrectionSendsZeroOnceWithoutResuming() throws Exception {
    restoredClock();render();
    shown("Скоригувати залишок").performClick();
    AlertDialog d=confirm();EditText time=clockInput();
    assertNotNull(find(d.getWindow().getDecorView(),"Час на відповідь"));
    assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        d.getWindow().getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
    assertTrue(clockButton(d,"Скасувати").isEnabled());
    JSONObject updated=new JSONObject(state.toString()).put("rev",2);
    updated.getJSONObject("arena").getJSONObject("timer").put("left",0);
    followUp=updated.toString();
    time.setText("0");clockButton(d,"Зберегти").performClick();
    assertEquals(7800,arena.getJSONObject("timer").getLong("left"));
    JSONObject request=posted();
    assertEquals("timer.correct",request.getString("op"));
    assertEquals(0,request.getInt("q"));assertEquals("main",request.getString("clock"));
    assertTrue(request.get("remainingMs") instanceof Integer);assertEquals(0,request.getInt("remainingMs"));
    RehearsalScreenTest.await(()->((JSONObject)getField(app.remote,"state")).optInt("rev")==2);
    JSONObject observed=((JSONObject)getField(app.remote,"state")).getJSONObject("arena");
    assertTrue(observed.getBoolean("paused"));assertTrue(observed.getBoolean("technical"));
    assertEquals(0,observed.getJSONObject("timer").getInt("left"));
    shown("Технічна пауза");shown("Скоригувати залишок");
    noClockCommand();
  }

  @Test public void falseStaleAndReadOnlyClockCapabilitiesStayHidden() throws Exception {
    restoredClock();arena.remove("timerCorrection");render(); // old lamp
    assertNull(find(screen,"Скоригувати залишок"));
    arena.put("timerCorrection",new JSONObject().put("main","30000"));render();
    assertNull(find(screen,"Скоригувати залишок"));
    restoredClock();arena.put("technical",false);render(); // ordinary pause
    assertNull(find(screen,"Скоригувати залишок"));
    restoredClock();setField(app.remote,"lastOk",SystemClock.elapsedRealtime()-4000);render();
    assertNull(find(screen,"Скоригувати залишок"));
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime());
    state.put("readOnly",true);render();
    assertNull(find(screen,"Скоригувати залишок"));
    state.remove("readOnly");
    setField(getField(app.remote,"lamp"),"token","");render();
    assertNull(find(screen,"Скоригувати залишок"));
    noClockCommand();
  }

  @Test public void technicalCorrectionRejectsStaleDialogAndCancelSendsNothing() throws Exception {
    restoredClock();render();
    shown("Скоригувати залишок").performClick();
    clockInput().setText("6");
    clockButton(confirm(),"Скасувати").performClick();
    noClockCommand();
    shown("Скоригувати залишок").performClick();
    AlertDialog old=confirm();clockInput().setText("4");
    state.put("rev",2);
    // Even if a stale touch lands before the next render closes the dialog.
    clockButton(old,"Зберегти").performClick();
    assertFalse(old.isShowing());
    noClockCommand();
    assertEquals(7800,arena.getJSONObject("timer").getLong("left"));
  }

  @Test public void consultationUsesItsOwnLimitAndRefusedRequestDoesNotChangeEitherClock() throws Exception {
    restoredClock();
    arena.put("timerCorrection",new JSONObject().put("consult",5000));
    arena.put("consult",new JSONObject().put("team",1).put("running",false).put("left",4200).put("total",5000));render();
    shown("Скоригувати залишок").performClick();
    AlertDialog d=confirm();EditText time=clockInput();
    assertNotNull(find(d.getWindow().getDecorView(),"Консультація"));
    assertNotNull(find(d.getWindow().getDecorView(),"від 0 до 5 с"));
    assertNull(find(d.getWindow().getDecorView(),"Час на відповідь"));
    time.setText("5,001");clockButton(d,"Зберегти").performClick();
    assertTrue(d.isShowing());noClockCommand();
    time.setText("-1");clockButton(d,"Зберегти").performClick();
    assertTrue(d.isShowing());noClockCommand();
    commandStatus=409;commandReply="{\"ok\":false,\"err\":\"storage\"}";
    followUp=state.toString();
    time.setText("4,125");clockButton(d,"Зберегти").performClick();
    JSONObject request=posted();
    assertEquals("timer.correct",request.getString("op"));assertEquals("consult",request.getString("clock"));
    assertEquals(4125,request.getInt("remainingMs"));
    RehearsalScreenTest.await(()->!((Boolean)getField(app.remote,"busy")));
    assertTrue(org.robolectric.shadows.ShadowToast.getTextOfLatestToast().contains("Лампа не підтвердила збереження"));
    assertTrue(arena.getBoolean("paused"));assertEquals(7800,arena.getJSONObject("timer").getInt("left"));
    assertEquals(4200,arena.getJSONObject("consult").getInt("left"));
    noClockCommand();
  }

  @Test public void zeroConsultationDoesNotShowTheUnderlyingPausedClock() throws Exception {
    restoredClock();arena.put("timerCorrection",new JSONObject().put("consult",5000));
    arena.put("consult",new JSONObject().put("team",1).put("running",false).put("left",0).put("total",5000));
    render();
    shown("Обговорює: Бурштинові");
    TextView clock=getField(app.remote,"timer");
    assertTrue(clock.isShown());assertEquals("0",clock.getText().toString());
    shown("Скоригувати залишок").performClick();
    AlertDialog d=confirm();
    assertNotNull(find(d.getWindow().getDecorView(),"На паузі: 0 с"));
    clockButton(d,"Скасувати").performClick();
    noClockCommand();
  }

  @Test public void anOpenCaptureAndAWrittenRoundNameTheRightClock() throws Exception {
    restoredClock();
    for (String[] row:new String[][]{{"open","Прийом відповідей"},{"writing","Час на запис"},{"bidding","Час на ставки"}}) {
      arena.put("phase",row[0]);render();
      shown("Скоригувати залишок").performClick();
      AlertDialog d=confirm();
      assertNotNull(find(d.getWindow().getDecorView(),row[1]));
      clockButton(d,"Скасувати").performClick();
      noClockCommand();
    }
  }

  @Test public void coldTechnicalPauseWithoutAnAcceptedCorrectionCanStillResume() throws Exception {
    restoredClock();
    state.getJSONObject("persist").put("ok",false).put("pending",true);
    for (boolean rehearsal:new boolean[]{false,true}) {
      arena.put("rehearsal",rehearsal);render();
      assertTrue(shown("Продовжити гру").isEnabled());
    }
    shown("Продовжити гру").performClick();
    assertEquals("session.resume",posted().getString("op"));
    noClockCommand();
  }

  @Test public void anotherHostsUnsavedClockBlocksThisConsoleButAllowsRetry() throws Exception {
    restoredClock();
    arena.put("timerCorrectionPending",true);
    JSONObject persist=state.getJSONObject("persist").put("ok",false).put("pending",true);
    render();assertFalse(shown("Продовжити гру").isEnabled());
    assertNull(find(screen,"Скоригувати залишок"));
    persist.put("pending",false);render();
    assertFalse(shown("Продовжити гру").isEnabled());
    shown("Скоригувати залишок");
    arena.put("timerCorrectionPending",false);persist.put("ok",true);render();
    assertTrue(shown("Продовжити гру").isEnabled());
    noClockCommand();
  }

  @Test public void timerAckRemainsPausedUntilTheLampReportsPersistedState() throws Exception {
    restoredClock();render();
    shown("Скоригувати залишок").performClick();
    AlertDialog d=confirm();clockInput().setText("4");
    JSONObject pending=new JSONObject(state.toString()).put("rev",2);
    commandReply="{\"ok\":true,\"rev\":2}";
    pending.getJSONObject("arena").getJSONObject("timer").put("left",4000);
    pending.getJSONObject("persist").put("ok",false).put("pending",true);
    followUp=pending.toString();
    clockButton(d,"Зберегти").performClick();
    assertEquals("timer.correct",posted().getString("op"));
    RehearsalScreenTest.await(()->((JSONObject)getField(app.remote,"state")).optInt("rev")==2);
    shown("Лампа зберігає стан");
    assertNull(find(screen,"останнього збереження"));
    assertNull(find(screen,"Скоригувати залишок"));
    assertFalse(shown("Продовжити гру").isEnabled());
    noClockCommand();
    pending.getJSONObject("persist").put("ok",false).put("pending",false);
    followUp=pending.toString();
    callInstanceMethod(app.remote,"poll");
    RehearsalScreenTest.await(()->{
      JSONObject observed=getField(app.remote,"state");
      return observed.optInt("rev")==2 && !observed.optJSONObject("persist").optBoolean("pending");
    });
    shown("Збереження часу не підтверджено");
    assertFalse(shown("Продовжити гру").isEnabled());
    callInstanceMethod(app.remote,"moreActions");
    AlertDialog more=confirm();
    for (int i=0;i<more.getListView().getCount();i++)
      assertNotEquals("Продовжити гру",more.getListView().getItemAtPosition(i));
    more.dismiss();
    noClockCommand();
    // A failed checkpoint permits a deliberate retry, never an implicit
    // Resume and never a second POST before the host confirms the input.
    shown("Скоригувати залишок").performClick();
    AlertDialog retry=confirm();clockInput().setText("3");
    pending.put("rev",3);
    commandReply="{\"ok\":true,\"rev\":3}";
    pending.getJSONObject("arena").getJSONObject("timer").put("left",3000);
    pending.getJSONObject("persist").put("ok",true).put("pending",false);
    followUp=pending.toString();
    clockButton(retry,"Зберегти").performClick();
    RehearsalScreenTest.await(()->RemotePresentation.saved(getField(app.remote,"state")));
    JSONObject retried=new JSONObject(sent.poll(3,TimeUnit.SECONDS));
    assertEquals("timer.correct",retried.getString("op"));
    assertEquals(2,retried.getInt("expectedRev"));assertEquals(3000,retried.getInt("remainingMs"));
    assertTrue(shown("Продовжити гру").isEnabled());shown("Скоригувати залишок");
    assertTrue(((JSONObject)getField(app.remote,"state")).getJSONObject("arena").getBoolean("paused"));
    noClockCommand();
  }

  @Test public void onlyThisQuestionsCorrectionIsOfferedInline() throws Exception {
    JSONObject entry = new JSONObject().put("seq",37).put("kind","award").put("q",0).put("team",0).put("delta",2);
    arena.put("phase","resolved").put("journal",new JSONArray().put(entry));
    render();
    shown("Скасувати зміну").performClick();
    assertNotNull(find(confirm().getWindow().getDecorView(),"запис №37"));
    arena.put("q",1);
    render();
    assertNull(find(screen,"Скасувати зміну"));
    assertTrue(sent.isEmpty());
  }

  @Test public void stagedFinishRevealsOneTeamAndNeverClosesInstead() throws Exception {
    arena.put("state","finished").put("view","final").put("q",-1)
        .put("stage",new JSONObject().put("final",new JSONObject().put("shown",0).put("total",2)));
    render(); shown("Оголосити наступну команду").performClick();
    assertEquals("final.next",posted().getString("op"));
    assertTrue(sent.isEmpty());
  }

  @Test public void interruptedFinalPublishesOnlyAfterConfirmation() throws Exception {
    arena.put("state","finished").put("view","blank").put("q",-1)
        .put("stage",new JSONObject().put("final",new JSONObject().put("shown",0).put("total",2).put("staged",true)));
    render();
    RemoteScope scope = callInstanceMethod(app.remote,"scopeNow");
    callInstanceMethod(app.remote,"sendView",ClassParameter.from(RemoteScope.class,scope),
        ClassParameter.from(String.class,"auto"),ClassParameter.from(int.class,-1));
    AlertDialog d = confirm();
    assertNotNull(find(d.getWindow().getDecorView(),"повний рахунок"));
    assertTrue(sent.isEmpty());
    d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(d.isShowing());
    assertTrue(sent.isEmpty());
    callInstanceMethod(app.remote,"sendView",ClassParameter.from(RemoteScope.class,scope),
        ClassParameter.from(String.class,"auto"),ClassParameter.from(int.class,-1));
    confirm().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject intent = posted();
    assertEquals("view",intent.getString("op"));
    assertEquals("auto",intent.getString("view"));
    assertEquals(Boolean.TRUE,intent.get("publishFinal"));
    assertTrue(sent.isEmpty());
  }

  @Test public void directPauseSendsOnlyOneRevisionBoundCommand() throws Exception {
    render();
    TextView pause = shown("Пауза");
    pause.performClick(); pause.performClick();
    assertEquals("session.pause",posted().getString("op"));
    assertTrue(sent.isEmpty());
  }

  @Test public void aPollStartedBeforeAVerdictCannotEnableThatVerdictAgain() throws Exception {
    render();
    delayed=state.toString(); // pending GET saw the previous revision
    followUp=new JSONObject(state.toString()).put("rev",2).toString();
    callInstanceMethod(app.remote,"poll");
    assertTrue(received.await(3,TimeUnit.SECONDS));
    shown("Правильно").performClick();
    assertEquals("judge",posted().getString("op"));
    ThreadPoolExecutor pool = getField(app.remote,"io");
    // A task behind the POST can run only on its worker (GET still held).
    pool.submit(() -> {}).get(3,TimeUnit.SECONDS);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(-1L, ((JSONObject)getField(app.remote,"state")).optLong("rev"));
    hold.countDown();
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
    while (pool.getCompletedTaskCount()<pool.getTaskCount() && System.nanoTime()<until) Thread.yield();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertNotEquals(1L, ((JSONObject)getField(app.remote,"state")).optLong("rev"));
  }

  private JSONArray form(String type,String phase,JSONObject auction) throws Exception {
    JSONArray entries = new JSONArray();
    for (int i=0;i<2;i++) {
      entries.put(new JSONObject().put("team",i).put("mark","none"));
      state.getJSONArray("teams").getJSONObject(i).put("score",300).put("active",true).put("blocked",false);
    }
    arena.put("phase",phase).put("type",type).put("entries",entries);
    arena.getJSONObject("timer").put("running",false);
    JSONObject q=getField(app.remote,"question");
    if (auction!=null) q.put("auction",auction);
    render();
    return entries;
  }

  @Test public void clueCardAfterSilenceMovesOnAndReturnsToTheBoard() throws Exception {
    form("cascade","open",null);
    arena.put("block",0).put("clue",0).put("clues",4).put("circle",1).put("status",new JSONArray().put(0));
    arena.put("header",new JSONObject().put("blocks",new JSONArray().put(new JSONObject().put("kind","board").put("title","Поле 1"))));
    render();
    assertTrue(shown("Ніхто не відповів").isEnabled());
    // The lamp waits with the same phase as before the buttons were open.
    arena.put("phase","ready"); render();
    shown("Правильної відповіді немає");
    assertTrue(shown("Кнопки ще раз").isEnabled());
    assertTrue(((TextView)getField(app.remote,"primary")).getText().toString().equals("Наступна підказка"));
    shown("Назад на поле").performClick();
    JSONObject cmd=posted();
    assertEquals("question.close",cmd.getString("op"));
    assertEquals(0,cmd.getInt("q")); assertEquals(0,cmd.getInt("board"));
  }

  private JSONObject auction(boolean each) throws Exception {
    return new JSONObject().put("stake","points").put("win","bid").put("step",each?1:50).put("judge",each?"each":"best");
  }

  private android.widget.EditText input(View v) {
    if (v instanceof android.widget.EditText) return (android.widget.EditText)v;
    if (v instanceof ViewGroup) for (int i=0;i<((ViewGroup)v).getChildCount();i++) {
      android.widget.EditText result=input(((ViewGroup)v).getChildAt(i));
      if (result!=null) return result;
    }
    return null;
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void mobileKeyboardRejectsInvalidBidsThenSubmitsExactlyOne() throws Exception {
    form("auction","bidding",auction(false));
    shown("Сині · додати ставку").performClick();
    AlertDialog d=confirm();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    View decor=d.getWindow().getDecorView();
    android.widget.EditText field=input(decor);
    assertNotNull(field); assertTrue(field.hasFocus());
    assertEquals(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        d.getWindow().getAttributes().softInputMode & android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
    android.widget.Button submit=d.getButton(AlertDialog.BUTTON_POSITIVE);
    for (String invalid : new String[]{"", "-50","50.0","10x0","25","350","99999"}) {
      field.setText(invalid); submit.performClick();
      assertTrue(invalid,d.isShowing()); assertTrue(sent.isEmpty());
    }
    field.setText("150");
    field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    JSONObject bid=posted();
    assertEquals("bid",bid.getString("op")); assertEquals(0,bid.getInt("team"));
    assertEquals(0,bid.getInt("q")); assertEquals(150,bid.getInt("value"));
    assertFalse(d.isShowing()); assertTrue(sent.isEmpty());
  }

  @Test public void defaultAuctionFromEditorAcceptsBidsOnThePhone() throws Exception {
    form("auction","bidding",null);
    JSONObject q=getField(app.remote,"question");
    q.put("type","auction"); // The editor writes no settings object for a default lot.
    assertFalse(q.has("auction"));
    render();
    assertFalse(shown("Закрити ставки").isEnabled());
    shown("Сині · додати ставку").performClick();
    AlertDialog d=confirm();
    android.widget.EditText field=input(d.getWindow().getDecorView());
    field.setText("301"); // Default stake is points: the team has 300.
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    assertTrue(d.isShowing()); assertTrue(sent.isEmpty());
    field.setText("75");
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject bid=posted();
    assertEquals("bid",bid.getString("op")); assertEquals(0,bid.getInt("team"));
    assertEquals(0,bid.getInt("q")); assertEquals(75,bid.getInt("value"));
  }

  @Test public void numericCommaDoesNotBecomeTwoDigitsAndZeroIsAnEntry() throws Exception {
    JSONArray data=form("numeric","entry",null);
    assertFalse(shown("Зафіксувати результати").isEnabled());
    data.getJSONObject(1).put("value",0); render();
    assertTrue(shown("Зафіксувати результати").isEnabled());
    shown("Сині · ввести число").performClick();
    AlertDialog d=confirm();
    android.widget.EditText field=input(d.getWindow().getDecorView());
    field.setText("-12,5");
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject value=posted();
    assertEquals("value",value.getString("op"));
    assertEquals(-12.5,value.getDouble("value"),0.0);
  }

  @Test public void savedSmallNumberCanBeReopenedAndConfirmedWithoutBecomingZero() throws Exception {
    JSONArray data=form("numeric","entry",null);
    data.getJSONObject(0).put("value",1e-7); render();
    shown("Сині · 1").performClick();
    AlertDialog d=confirm();
    android.widget.EditText field=input(d.getWindow().getDecorView());
    String original=field.getText().toString();
    assertEquals(1e-7,Double.parseDouble(original),0);
    for(String invalid:new String[]{"1e-999","1e999","1e-"}) {
      field.setText(invalid); d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      assertTrue(d.isShowing()); assertTrue(sent.isEmpty());
    }
    field.setText(original); d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    assertEquals(1e-7,posted().getDouble("value"),0);
  }

  @Test public void writtenMarkIsNotAPointAwardAndUsesOriginalTeamIds() throws Exception {
    form("written","entry",null);
    state.getJSONArray("teams").getJSONObject(0).put("blocked",true); render();
    assertNull(find(screen,"Сині · оцінити"));
    shown("Бурштинові · оцінити").performClick();
    confirm().getListView().performItemClick(null,0,0);
    JSONObject mark=posted();
    assertEquals("mark",mark.getString("op"));
    assertEquals("correct",mark.getString("mark"));
    assertEquals(1,mark.getInt("team")); assertFalse(mark.has("points"));
  }

  @Test public void eachAuctionRequiresEveryBidderVerdictBeforeCommit() throws Exception {
    JSONArray data=form("auction","entry",auction(true));
    data.getJSONObject(0).put("bid",150).put("mark","correct");
    data.getJSONObject(1).put("bid",0); render();
    assertFalse(shown("Зафіксувати результати").isEnabled());
    data.getJSONObject(1).put("mark","wrong"); render();
    shown("Зафіксувати результати").performClick();
    AlertDialog d=confirm();
    assertNotNull(find(d.getWindow().getDecorView(),"Бурштинові · 0 · неправильно"));
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject result=posted();
    assertEquals("entries.commit",result.getString("op"));
    assertEquals(0,result.getInt("q")); assertFalse(result.has("team"));
  }

  @Test public void auctionPassIsNullNotZeroAndAZeroBidIsNotAPass() throws Exception {
    JSONArray data=form("auction","bidding",auction(true));
    data.getJSONObject(0).put("bid",0); render();
    shown("Сині · ставка 0").performClick();
    confirm().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
    JSONObject result=posted();
    assertEquals("bid",result.getString("op"));
    assertTrue(result.has("value")); assertTrue(result.isNull("value"));
  }

  @Test public void tiedBestBidRequiresAChoiceFromTiedTeamsThenConfirmation() throws Exception {
    JSONArray data=form("auction","bidding",auction(false));
    assertFalse(shown("Закрити ставки").isEnabled());
    for (int i=0;i<2;i++) data.getJSONObject(i).put("bid",100);
    render();
    shown("Закрити ставки").performClick();
    assertEquals(2,confirm().getListView().getCount());
    confirm().getListView().performItemClick(null,1,1);
    AlertDialog d=confirm();
    assertNotNull(find(d.getWindow().getDecorView(),"Відповідає: Бурштинові"));
    assertTrue(sent.isEmpty());
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject result=posted();
    assertEquals("bids.close",result.getString("op"));
    assertEquals(1,result.getInt("team"));
  }

  private static final String SEALED_TEXT="Питання-маркер: який мінерал?";
  private static final String SEALED_ANSWER="Відповідь-маркер: кварц";
  private static final String SEALED_CLUE="Підказка-маркер: білий";

  private void noSpoilerInAccessibility(View view) {
    if (view.getVisibility()!=View.VISIBLE) return;
    android.view.accessibility.AccessibilityNodeInfo node=view.createAccessibilityNodeInfo();
    String presentation=String.valueOf(node.getText())+" "+node.getContentDescription();
    for (String marker:new String[]{SEALED_TEXT, SEALED_ANSWER, SEALED_CLUE})
      assertFalse("Sealed text in an Android accessibility node: "+marker,presentation.contains(marker));
    if (view instanceof ViewGroup) for (int i=0;i<((ViewGroup)view).getChildCount();i++)
      noSpoilerInAccessibility(((ViewGroup)view).getChildAt(i));
  }

  private void assertSealedQuestion() {
    shown("Питання приховане до закриття ставок.");
    assertNull(find(screen,SEALED_TEXT));assertNull(find(screen,SEALED_ANSWER));
    assertNull(find(screen,SEALED_CLUE));
    assertNull(find(screen,"Показати питання залу"));assertNull(find(screen,"Сховати питання від залу"));
    assertNull(find(screen,"Показати відповідь залу"));assertNull(find(screen,"Сховати відповідь від залу"));
    assertFalse(RemotePresentation.permitted(state,"reveal"));
    noSpoilerInAccessibility(screen);
  }

  private void sealedBidding(boolean originalEach, boolean auto) throws Exception {
    JSONArray bids=form("auction","ready",auction(originalEach));
    JSONObject data=getField(app.remote,"question");
    data.put("text",SEALED_TEXT).put("answer",SEALED_ANSWER)
        .put("clues",new JSONArray().put(new JSONObject().put("text",SEALED_CLUE)))
        .put("media",new JSONArray().put(new JSONObject().put("type","text").put("show","question").put("src","hint.txt")));
    arena.put("questionSealed",true).put("textShown",true);
    questionReply=new JSONObject().put("data",data).toString();
    // Private GET is intentionally unchanged by the authoritative public
    // gate. Load and cache the complete question through Android's real path.
    callInstanceMethod(app.remote,"fetchQuestion");
    RehearsalScreenTest.await(()->getField(app.remote,"question")!=null);
    assertEquals(1,questionReads.get());
    render();
    assertSealedQuestion();
    assertTrue(shown("Почати ставки").isEnabled());

    arena.put("phase","bidding");
    bids.getJSONObject(0).put("bid",100);
    bids.getJSONObject(1).put("bid",50);
    render();
    assertSealedQuestion();
    shown("Закрийте ставки, перш ніж показувати питання.");
    assertTrue(shown("Сині · ставка 100").isEnabled());
    assertTrue(shown("Закрити ставки").isEnabled());
    assertNull(find(screen,"Правильно"));assertNull(find(screen,"Неправильно"));
    arena.put("paused",true).put("technical",true);render();
    assertSealedQuestion();assertTrue(shown("Продовжити гру").isEnabled());
    arena.put("paused",false).put("technical",false);render();
    // Defend against old callbacks as well as a visibly hidden button.
    callInstanceMethod(app.remote,"changeQuestionVisibility");
    callInstanceMethod(app.remote,"changeAnswerVisibility");
    assertNull(getField(app.remote,"confirmDialog"));
    noClockCommand();

    JSONObject closed=new JSONObject(state.toString()).put("rev",2);
    closed.getJSONObject("arena").put("phase",originalEach?"entry":"answer")
        .put("textShown",auto).remove("questionSealed");
    followUp=closed.toString();
    shown("Закрити ставки").performClick();
    AlertDialog d=confirm();
    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    JSONObject cmd=posted();
    assertEquals("bids.close",cmd.getString("op"));assertEquals(0,cmd.getInt("q"));
    RehearsalScreenTest.await(()->((JSONObject)getField(app.remote,"state")).optInt("rev")==2);
    JSONObject after=((JSONObject)getField(app.remote,"state")).getJSONObject("arena");
    assertEquals(0,after.getInt("q"));
    shown(SEALED_TEXT);shown(SEALED_ANSWER);
    assertEquals("Same question must retain the already-authorized cache",1,questionReads.get());
    assertTrue(shown(auto?"Сховати питання від залу":"Показати питання залу").isEnabled());
    assertNull(find(screen,"Питання приховане"));
    noClockCommand();
  }

  @Test public void sealedOriginalAllowsBidCloseBeforeAutorevealingTheSameQuestion() throws Exception {
    sealedBidding(true,true);
  }

  @Test public void sealedTournamentStillRequiresManualRevealAfterBidClose() throws Exception {
    sealedBidding(false,false);
  }

  @Test public void anotherRemoteOrAnotherGameCancelsTheFocusedEditor() throws Exception {
    form("auction","bidding",auction(false));
    for (int path=0;path<3;path++) {
      shown("Сині · додати ставку").performClick();
      AlertDialog d=confirm();
      input(d.getWindow().getDecorView()).setText("100");
      if(path==0) state.put("rev",22); // laptop committed another team
      if(path==1) arena.put("session",2);
      if(path==2) state.put("boot",2).put("rev",1);
      callInstanceMethod(app.remote,"checkConfirm");
      assertFalse(d.isShowing());
      d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      assertTrue(sent.isEmpty());
      render();
    }
  }

  @Test public void freshPausedClockIsFrozenAndDisappearsOnLossOfContact() throws Exception {
    arena.put("paused",true).put("technical",true);
    arena.getJSONObject("timer").put("running",false).put("left",23000);
    arena.put("consult",new JSONObject().put("team",1).put("left",7001).put("running",false));
    setField(app.remote,"stateAt",SystemClock.elapsedRealtime()-2000);
    render();
    TextView timer=getField(app.remote,"timer");
    assertEquals("8",timer.getText().toString());
    shown("Обговорює: Бурштинові");
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime()-4000); render();
    assertFalse(timer.isShown()); assertFalse(shown("Продовжити гру").isEnabled());
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void recoveryMovesTheFrozenClockBeforeThePrivateQuestionAndBack() throws Exception {
    arena.put("paused",true).put("technical",true);
    arena.getJSONObject("timer").put("running",false).put("left",7750);
    render();
    View phase = getField(app.remote,"phasePanel"), question = getField(app.remote,"questionPanel");
    ViewGroup body = (ViewGroup)phase.getParent();
    assertTrue(body.indexOfChild(phase)<body.indexOfChild(question));
    arena.put("paused",false).put("technical",false);
    render();
    assertTrue(body.indexOfChild(phase)>body.indexOfChild(question));
  }

  @Test public void forcedShowScenesButNotScoresOverrideLampPauseAndFinish() throws Exception {
    arena.put("view","scores").put("paused",true);
    assertEquals("пауза",RemoteStage.scene(arena));
    arena.put("state","finished").put("view","board");
    assertEquals("підсумки",RemoteStage.scene(arena));
    arena.put("view","logo");
    assertEquals("заставка",RemoteStage.scene(arena));
  }

  @Test public void onlyCapableLampsCanRetryTheMissingGameWithoutClosingIt() throws Exception {
    arena.put("packageMissing",true).put("technical",true).put("paused",true);
    render(); assertNull(find(screen,"Спробувати відновити гру"));
    arena.put("canRecoverSource",true);
    state.getJSONObject("persist").put("recoveryFailed",true); render();
    assertNull(find(screen,"Спробувати відновити гру"));
    state.getJSONObject("persist").put("recoveryFailed",false); render();
    shown("Спробувати відновити гру").performClick();
    assertEquals("session.recover",posted().getString("op"));
    assertTrue(sent.isEmpty());
  }

  private JSONObject startingShow() throws Exception {
    JSONObject defaults=new JSONObject().put("buzzer",true).put("answerSeconds",5).put("captureSeconds",30)
        .put("chooser","lastCorrect").put("correct","price").put("wrong","none").put("falseStart","block");
    JSONObject opening=new JSONObject().put("intro",true).put("introVideo",true).put("teamVideos",1)
        .put("rules",defaults).put("auction","each");
    JSONObject stage=new JSONObject().put("opening",opening).put("cueSupported",true)
        .put("lineupSupported",true).put("view","auto");
    JSONArray blocks=new JSONArray().put(new JSONObject().put("kind","info").put("title","Вступ").put("text","Доброго вечора!"))
        .put(new JSONObject().put("kind","board").put("title","Перше поле"));
    arena.put("q",-1).put("phase","idle").put("player",-1).put("block",0).put("publicView","intro")
        .put("header",new JSONObject().put("blocks",blocks)).put("stage",stage)
        .put("questions",new JSONArray().put(new JSONArray().put("q1").put(1))).put("status",new JSONArray().put(0));
    arena.getJSONObject("timer").put("left",0).put("running",false);
    render();
    return opening;
  }

  @Test public void openingIsOptionalAndTheRulesNeverChangeTheHall() throws Exception {
    JSONObject data=startingShow();
    shown("Інтро");shown("Показати всі команди");shown("Доброго вечора!");
    shown("Правила").performClick();
    AlertDialog dialog=confirm();
    View note=dialog.getWindow().getDecorView();
    assertNotNull(find(note,"Базові налаштування сценарію"));
    assertNotNull(find(note,"Час на відповідь: 5 с"));
    assertNotNull(find(note,"оцініть кожну відповідь окремо"));
    assertNull(find(note,"переможця торгів"));
    assertTrue(sent.isEmpty());
    dialog.dismiss();
    data.put("auction","highest");render();
    shown("Правила").performClick();dialog=confirm();
    assertNotNull(find(dialog.getWindow().getDecorView(),"переможця торгів"));
    assertTrue(sent.isEmpty());dialog.dismiss();
    shown("Почати гру").performClick();
    assertEquals("next",posted().getString("op"));
    assertTrue(sent.isEmpty());
  }

  @Test public void onlyAnExplicitCueReplaysIntro() throws Exception {
    startingShow();arena.put("view","intro").getJSONObject("stage").put("view","intro");
    render();render();assertTrue(sent.isEmpty());
    shown("Повторити інтро").performClick();
    JSONObject cmd=posted();
    assertEquals("view",cmd.getString("op"));assertEquals("intro",cmd.getString("view"));
    assertTrue(sent.isEmpty());
  }

  @Test public void automaticTeamAdvanceNeverStartsMissingOrUnrequestedVideos() throws Exception {
    JSONObject o=startingShow();o.put("teamVideos",3);
    arena.put("view","card").put("publicView","logo").getJSONObject("stage")
        .put("view","card").put("team",new JSONObject().put("index",0).put("name","Сині"));
    render();shown("Зал · Сині");assertTrue(sent.isEmpty());
    shown("Далі: Бурштинові").performClick();
    JSONObject cmd=posted();assertEquals("view",cmd.getString("op"));assertEquals("card",cmd.getString("view"));
    assertEquals(1,cmd.getInt("team"));
  }

  @Test public void noClipAndLegacyLampsKeepTheOriginalUnblockedChoices() throws Exception {
    JSONObject o=startingShow();o.put("intro",false).put("teamVideos",0);render();
    assertNull(find(screen,"Інтро"));assertNull(find(screen,"З відео"));
    assertTrue(shown("Почати гру").isEnabled());
    arena.getJSONObject("stage").remove("opening");render();
    assertNull(find(screen,"Інтро"));assertNull(find(screen,"Правила"));
    assertTrue(shown("Показати всі команди").isEnabled());
    assertTrue(sent.isEmpty());
  }

  private void consoleAtScale(float scale) throws Exception {
    ((Dialog)getField(app.remote,"dialog")).dismiss();
    android.content.res.Configuration cfg=new android.content.res.Configuration(app.getResources().getConfiguration());
    cfg.fontScale=scale;
    app.getResources().updateConfiguration(cfg,app.getResources().getDisplayMetrics());
    app.onConfigurationChanged(cfg);
    screen=StageJourneyTest.console(app);
    state=StageJourneyTest.renderConsole(app,"ready",false,0);
    arena=state.getJSONObject("arena").put("view","auto");
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void compactHostKeepsTheLiveDisplayAndTimeInReachOverLongQuestions() throws Exception {
    consoleAtScale(1.8f);
    String line="Гравці розглядають зображення. З якої історії ця подія? ";
    setField(app.remote,"question",new JSONObject().put("text",line+line+line+line).put("answer","Меркурій"));
    arena.put("phase","open").put("textShown",true).put("publicView","question");
    JSONObject t=arena.getJSONObject("timer").put("running",true).put("left",10000);
    render();measureBoard(320,640);
    TextView hall=shown("Зал · питання");
    android.graphics.Rect first=box(shown("+10 с"));
    assertTrue("Hall cue must be readable beside controls even with a long question: "+box(hall),
        box(hall).top>=0 && box(hall).bottom<=640 && box(hall).right<=first.left);
    assertTrue("Time extension stays a full touch target",first.height()>=48&&first.width()>=48);
    TextView countdown=shown("Прийом · 10");
    assertTrue(box(countdown).right<=first.left&&box(countdown).bottom<=box(hall).top);
    android.widget.ScrollView scroll=getField(app.remote,"scroll");
    android.graphics.Rect initialHall=box(hall);
    scroll.scrollTo(0,10_000);assertEquals(initialHall,box(hall));
    setField(app.remote,"stateAt",SystemClock.elapsedRealtime()-1000);
    ((Runnable)getField(app.remote,"clock")).run();measureBoard(320,640);
    shown("Прийом · 9");assertEquals(first,box(shown("+10 с")));
    arena.put("phase","answer").put("player",0).put("answerShown",true);
    render();measureBoard(320,640);
    assertNull(find(screen,"Прийом ·"));shown("Правильно");
    assertTrue(box(shown("Зал · відповідь")).bottom<=box(shown("Правильно")).top);
    assertNull(find(screen,"Зал · питання"));
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime()-4000);render();measureBoard(320,640);
    shown("Зал · стан невідомий");assertNull(find(screen,"Зал · відповідь"));
    assertFalse(shown("+10 с").isEnabled());assertFalse(shown("Правильно").isEnabled());
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime());
    arena.put("paused",true).put("technical",true).put("publicView","pause");
    t.put("running",false);render();measureBoard(320,640);
    assertNull(find(screen,"+10 с"));assertNotNull(find(getField(app.remote,"phasePanel"),"Зал · пауза"));
    assertTrue(sent.isEmpty());
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void compactClockUsesTheSameGuardedCommandAndKeepsFocus() throws Exception {
    arena.put("phase","open").put("textShown",true).put("publicView","question");
    render();measureBoard(320,640);
    // As in HostAccessibilityTest, attach the actual dialog content to an
    // Activity root: Robolectric's floating dialog has no keyboard window.
    ((ViewGroup)screen.getParent()).removeView(screen);
    app.setContentView(screen);Shadows.shadowOf(Looper.getMainLooper()).idle();
    TextView add=shown("+10 с");
    Object window=callInstanceMethod(add,"getViewRootImpl");
    assertNotNull(window);
    callInstanceMethod(window,"ensureTouchMode",ClassParameter.from(boolean.class,false));
    assertFalse(add.isInTouchMode());assertTrue(add.requestFocus());
    state.getJSONArray("teams").getJSONObject(0).put("score",42);
    render();measureBoard(320,640);
    assertSame(add,shown("+10 с"));assertTrue(add.hasFocus());
    assertTrue(add.performClick());
    JSONObject op=posted();
    assertEquals("timer.add",op.getString("op"));assertEquals(10,op.getInt("seconds"));
    assertTrue(sent.isEmpty());
  }

  @Test @Config(qualifiers="w320dp-h600dp-mdpi")
  public void compactHeaderFitsReadyStatusAtMaximumTextSize() throws Exception {
    consoleAtScale(2f);render();measureBoard(320,600);
    TextView link=getField(app.remote,"link");
    assertEquals("На зв’язку",link.getText().toString());
    assertEquals("Label requires "+link.getPaint().measureText(link.getText().toString())+
        " px; available "+link.getWidth(),0,link.getLayout().getEllipsisCount(0));
  }

  @Test public void playedPlacesAreStableOnA360Phone() throws Exception { stableBoard(360,800); }
  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void playedPlacesAreStableOnA320Phone() throws Exception { stableBoard(320,640); }

  private void measureBoard(int width,int height) {
    screen.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
    screen.layout(0,0,width,height);
    screen.getViewTreeObserver().dispatchOnPreDraw();
  }

  private android.graphics.Rect box(TextView label) {
    assertNotNull(label);
    android.graphics.Rect r=new android.graphics.Rect();
    label.getDrawingRect(r);((ViewGroup)screen).offsetDescendantRectToMyCoords(label,r);
    return r;
  }

  private void stableBoard(int width,int height) throws Exception {
    StageJourneyTest.boardState(state);
    arena.put("publicView","board");
    RemotePresentation.block(arena).put("rows",new JSONArray("[100,200,300,400]"));
    // Deliberately shuffled storage; the public field uses col/row, not ID.
    JSONArray qs=new JSONArray("[['last',0,1,3,444],['hidden',0,0,0,875,'?',true],"+
        "['second',0,0,1,222],['third',0,1,1,333],['first',0,1,0,111]]");
    arena.put("questions",qs).put("status",new JSONArray("[0,0,0,0,0]"));
    render();measureBoard(width,height);
    View picker=getField(app.remote,"picker");
    TextView old=find(picker,"?");
    assertNull(find(picker,"875"));
    android.graphics.Rect hidden=box(old),first=box(find(picker,"111")),last=box(find(picker,"444"));
    android.graphics.Rect other=box(find(picker,"Музика"));
    assertEquals(first.top,last.top);assertEquals(first.left,hidden.left);assertTrue(first.right<last.left);
    assertTrue(first.width()>=48 && first.height()>=48 && last.right<=width-16);
    state.put("rev",2);arena.put("status",new JSONArray("[0,1,2,0,0]"));render();measureBoard(width,height);
    assertEquals(hidden,box(find(picker,"?")));assertEquals(first,box(find(picker,"111")));
    assertEquals(last,box(find(picker,"444")));assertEquals(other,box(find(picker,"Музика")));
    assertNotNull(find(picker,"Історія"));assertNull(find(picker,"875"));
    for (String name:new String[]{"?","222"}) {
      TextView done=find(picker,name);
      assertFalse(done.isEnabled());assertFalse(done.isClickable());assertFalse(done.performClick());
      assertFalse(done.getContentDescription().toString().contains("875"));
    }
    old.performClick();assertTrue(sent.isEmpty());
    find(picker,"444").performClick();
    JSONObject cmd=new JSONObject(sent.poll(3,TimeUnit.SECONDS));
    assertEquals("select",cmd.getString("op"));assertEquals(0,cmd.getInt("q"));assertEquals(2,cmd.getInt("expectedRev"));
    assertTrue(sent.isEmpty());
  }

  @Test public void changingOnlyTheScoreDoesNotReplayTheResponderCue() throws Exception {
    render();View banner=getField(app.remote,"phasePanel");
    android.graphics.drawable.Drawable cue=banner.getBackground();
    state.getJSONArray("teams").getJSONObject(0).put("score",300);
    state.put("rev",2);render();shown("Рахунок: 300 балів");
    assertSame(cue,banner.getBackground());
    arena.put("player",1);state.put("rev",3);render();
    assertNotSame(cue,banner.getBackground());shown("Рахунок: 3 бали");
  }

  @Test public void introductionOnlyOffersTheLineupOnCompatibleLamps() throws Exception {
    JSONObject stage=new JSONObject().put("view","auto");
    JSONObject intro=new JSONObject().put("kind","info").put("title","Вступ");
    arena.put("q",-1).put("phase","idle").put("stage",stage)
        .put("header",new JSONObject().put("blocks",new JSONArray().put(intro)));
    render();
    assertNull(find(screen,"Показати всі команди"));
    stage.put("lineupSupported",true); render();
    shown("Показати всі команди").performClick();
    JSONObject result=posted();
    assertEquals("view",result.getString("op"));
    assertEquals("lineup",result.getString("view"));
    assertFalse(result.has("team"));
  }

  @Test public void aNewBootWithLowerRevisionCanReplaceThePreviousSession() throws Exception {
    state.put("rev",907); render();
    JSONObject next=new JSONObject(state.toString()).put("boot",8).put("rev",1);
    next.getJSONObject("arena").put("q",-1).put("phase","idle").put("session",9);
    next.getJSONArray("teams").getJSONObject(0).put("score",15);
    followUp=next.toString();
    callInstanceMethod(app.remote,"poll");
    ThreadPoolExecutor pool=getField(app.remote,"io");
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
    while (pool.getCompletedTaskCount()<pool.getTaskCount() && System.nanoTime()<until) Thread.yield();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    JSONObject replaced=getField(app.remote,"state");
    assertEquals(8,replaced.getInt("boot")); assertEquals(1,replaced.getInt("rev"));
    assertEquals(9,replaced.getJSONObject("arena").getInt("session"));
    assertEquals(15,replaced.getJSONArray("teams").getJSONObject(0).getInt("score"));
    assertNull(find(screen,"Меркурій")); assertNull(find(screen,"Правильно"));
  }

  private final class LocalReply extends Socket {
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    @Override public void connect(SocketAddress destination, int timeout) {}
    @Override public void setSoTimeout(int timeout) {}
    @Override public OutputStream getOutputStream() { return output; }
    @Override public InputStream getInputStream() throws IOException {
      String request = output.toString("UTF-8");
      String body;int code=200;
      if (request.startsWith("POST ") && request.contains("/pair ") && pairReply!=null) {
        body=pairReply;
      } else if (request.startsWith("POST ")) {
        sent.add(request.substring(request.indexOf("\r\n\r\n")+4));
        body=commandReply;code=commandStatus;
      } else if (request.contains("/state") && delayed!=null) {
        body=delayed; code=delayedStatus; delayed=null; received.countDown();
        try {
          if (!hold.await(5,TimeUnit.SECONDS)) throw new IOException("test barrier timed out");
        } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException(e); }
      } else if(request.contains("/state") && followUp!=null) {body=followUp;code=followUpStatus;}
      else if(request.contains("/question?") && questionReply!=null) {body=questionReply;questionReads.incrementAndGet();}
      else throw new IOException("no fixture for this observation");
      String response = "HTTP/1.1 "+code+" Test\r\nContent-Length: "+body.getBytes(StandardCharsets.UTF_8).length+"\r\n\r\n"+body;
      return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));
    }
  }
}
