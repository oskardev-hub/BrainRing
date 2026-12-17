package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.function.BooleanSupplier;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class RehearsalScreenTest {
  ActivityController<MainActivity> controller;
  MainActivity a; RehearsalScreen screen;
  @Before public void setup() {
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()); a = controller.get();
    a.otaNotice.stop(); a.mini.ready = false;
    QuizGameScreen quiz = ReflectionHelpers.getField(a, "quizGameScreen"); screen = quiz.rehearsal;
  }
  @After public void cleanup() {
    screen.destroy(); a.mini.ready = false; controller.pause().stop().destroy();
  }
  static void await(BooleanSupplier done) throws Exception {
    long until = System.nanoTime() + 4_000_000_000L;
    do {
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      if (done.getAsBoolean()) return;
      Thread.sleep(5);
    } while (System.nanoTime() < until);
    assertTrue("asynchronous document operation completed; latest message: " + ShadowToast.getTextOfLatestToast(), done.getAsBoolean());
  }
  void choose(String title) {
    AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(menu); assertTrue(menu.isShowing());
    for (int i = 0; i < menu.getListView().getCount(); ++i)
      if (title.equals(menu.getListView().getItemAtPosition(i))) {
        menu.getListView().performItemClick(null, i, i); return;
      }
    fail("missing real action: " + title);
  }
  void startPractice() throws Exception {
    a.trainingOptions(); choose("Нове тренування");
    ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    await(() -> a.localMode && !screen.busy);
  }
  Uri document(String text) throws Exception {
    File path = new File(a.getCacheDir(), "practice-test.json");
    try (FileOutputStream out = new FileOutputStream(path)) { out.write(text.getBytes(StandardCharsets.UTF_8)); }
    return Uri.fromFile(path);
  }
  GameRepository repository() {
    GamePersistence owner = ReflectionHelpers.getField(a.persistence, "repository");
    return ReflectionHelpers.getField(owner, "rehearsal");
  }
  SharedPreferences failCommits(GameRepository repository) {
    return failCommits(repository,false);
  }
  SharedPreferences failCommits(GameRepository repository, boolean updateMemory) {
    SharedPreferences original = ReflectionHelpers.getField(repository, "preferences");
    SharedPreferences failing = (SharedPreferences) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{SharedPreferences.class}, (p,m,args) -> {
      Object value = m.invoke(original, args);
      if (!m.getName().equals("edit")) return value;
      SharedPreferences.Editor edit = (SharedPreferences.Editor) value;
      return Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{SharedPreferences.Editor.class}, (ep,em,ea) -> {
        if (em.getName().equals("commit")) { if(updateMemory)edit.apply(); return false; }
        Object result = em.invoke(edit, ea); return result == edit ? ep : result;
      });
    });
    ReflectionHelpers.setField(repository, "preferences", failing); return original;
  }

  private static final String LAMP = "AA:BB:CC:DD:EE:FA";
  private SharedPreferences rememberLamp() {
    SharedPreferences live = a.getSharedPreferences("demo",0);
    assertTrue(live.edit().putString("controllerAddress",LAMP).putBoolean("rememberController",true).commit());
    return live;
  }
  private static void stillPaired(SharedPreferences live) {
    assertTrue("Temporary offline mode cannot forget paired equipment",live.getBoolean("rememberController",false));
    assertEquals(LAMP,live.getString("controllerAddress",""));
  }
  @Test public void cancellingFilePickerCannotForgetTheRealKit() {
    SharedPreferences live=rememberLamp();
    a.trainingOptions(); choose("Імпортувати тренування");
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_CANCELED,null);
    assertFalse(a.localMode); stillPaired(live);
  }
  @Test public void practiceAndRestoreDoNotRequirePairingAgain() throws Exception {
    SharedPreferences live=rememberLamp();
    startPractice(); stillPaired(live);
    a.game.adjustScore(1,5,a.now()); assertTrue(screen.exit());
    stillPaired(live);
    a.trainingOptions(); choose("Продовжити тренування"); await(() -> a.localMode);
    assertEquals(5,a.game.scores[1]); stillPaired(live);
    assertTrue(screen.exit());
    assertTrue(a.mini.mayRestore(LAMP));
    a.disconnectController();
    assertFalse(live.contains("controllerAddress")); assertFalse(live.getBoolean("rememberController",false));
    assertFalse(a.mini.mayRestore(LAMP));
  }
  @Test public void stoppingSearchDoesNotDeletePairingOrRestartItAtOnce() {
    SharedPreferences live=rememberLamp();
    a.mini.scanning=true; a.build();
    ActivitySmokeTest.findText(a.root,"Скасувати пошук").performClick();
    assertFalse(a.mini.active()); stillPaired(live);
    a.recoverKnownController();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(a.mini.active()); assertTrue(a.mini.userDetached);
  }
  @Test public void realEntryStartsSeparatePlayableGameAndExitRestoresLiveCopy() throws Exception {
    View entry = ActivitySmokeTest.findText(a.root, "Спробувати без лампи"); assertNotNull(entry);
    a.game.scores[0] = 91; a.game.seconds = 47; assertTrue(a.save(true));
    final Game live = a.game; final String saved = a.getSharedPreferences("demo",0).getString("game","");
    entry.performClick(); await(() -> a.localMode);
    assertEquals("Скільки секунд в одній хвилині?", a.game.question);
    assertNotSame(live,a.game); assertSame(live,a.localBackup); assertEquals(47,a.game.seconds);
    assertEquals(0,a.game.scores[0]); assertFalse(a.game.externalControl);
    a.primary.performClick(); assertEquals(Game.OPEN,a.game.phase);
    a.tap(0); a.judge(true); assertEquals(1,a.game.scores[0]);
    assertEquals(saved,a.getSharedPreferences("demo",0).getString("game",""));
    ActivitySmokeTest.chooseGameAction(a,"Завершити тренування");
    assertFalse(a.localMode); assertSame(live,a.game); assertEquals(91,a.game.scores[0]);
    assertEquals(1,GameCodec.decode(a.getSharedPreferences("rehearsal",0).getString("game",""),a.now()).scores[0]);
    assertTrue(a.mini.commands.isEmpty());
  }
  private void coldReopenWithoutActivityState() {
    MiniBle old=a.mini;
    a.mini.ready=false;
    controller.pause().stop().destroy();
    // Discard the process owner and both snapshot repositories, not merely
    // the Activity. Only the two persisted preference domains survive.
    GamePersistence store=ReflectionHelpers.getStaticField(GamePersistence.class,"instance");
    ReflectionHelpers.callInstanceMethod(store,"shutdown");
    ReflectionHelpers.setStaticField(GamePersistence.class,"instance",null);
    setup();
    assertNotSame(old,a.mini);
  }

  @Test public void visibleExitAndColdReopenKeepBothGamesAndTheOwnersRules() throws Exception {
    SharedPreferences real=rememberLamp();
    Game live=a.game;
    live.round=17;live.scores[1]=32;live.question="Основна гра";
    assertTrue(a.save(true));
    Game draft=live.detachedCopy();draft.seconds=77;
    assertTrue(ControllerRulesDraft.save(real,LAMP,draft));
    String expected=real.getString(ControllerRulesDraft.VALUE,"");
    ActivitySmokeTest.findText(a.root,"Спробувати без лампи").performClick();
    await(() -> a.localMode);
    assertTrue(a.headerBadge.isShown());
    assertTrue(a.headerBadge.getText().toString().contains("вийти"));
    assertTrue(a.headerBadge.getMinHeight()>=a.dp(48));
    assertTrue(a.headerBadge.getContentDescription().toString().contains("зберегти"));
    a.game.adjustScore(0,5,a.now());
    a.primary.performClick();
    assertEquals(Game.OPEN,a.game.phase);
    a.tap(1);
    assertEquals(Game.WON,a.game.phase);
    String question=a.game.question;
    assertTrue(a.headerBadge.performClick());
    assertFalse(a.localMode);
    assertSame(live,a.game);
    assertEquals(17,live.round);
    assertEquals(32,live.scores[1]);
    assertEquals("Основна гра",live.question);
    assertTrue(a.mini.commands.isEmpty());
    stillPaired(real);
    assertTrue(a.persistence.flush(false));
    assertTrue(a.persistence.flush(true));
    coldReopenWithoutActivityState();
    assertFalse(a.localMode);
    assertEquals(17,a.game.round);
    assertEquals(32,a.game.scores[1]);
    assertEquals("Основна гра",a.game.question);
    assertNotNull(ActivitySmokeTest.findText(a.root,"Відновити зв’язок"));
    assertFalse(a.mini.active());
    ActivitySmokeTest.findText(a.root,"Продовжити тренування").performClick();
    await(() -> a.localMode);
    assertEquals(question,a.game.question);
    assertEquals(1,a.game.round);
    assertEquals(5,a.game.scores[0]);
    assertEquals(Game.PAUSED,a.game.phase);
    assertEquals(Game.WON,a.game.pausedPhase);
    assertEquals(1,a.game.winner);
    assertTrue(a.headerBadge.performClick());
    assertFalse(a.localMode);
    stillPaired(real);
    assertTrue(a.mini.mayRestore(LAMP));
    assertEquals(expected,real.getString(ControllerRulesDraft.VALUE,""));
    assertTrue(real.getBoolean(ControllerRulesDraft.PENDING,false));
    assertEquals(LAMP,real.getString(ControllerRulesDraft.ADDRESS,""));
  }

  @Test public void staleTrainingButtonCannotOverwriteAnExistingBackup() throws Exception {
    View first=ActivitySmokeTest.findText(a.root,"Спробувати без лампи");
    Game prior=new Game();prior.round=6;prior.scores[1]=8;prior.question="Раніше";
    assertTrue(a.getSharedPreferences("rehearsal",0).edit()
        .putString("game_backup",GameCodec.encode(prior,a.now())).commit());
    first.performClick();
    await(() -> a.localMode);
    assertEquals(6,a.game.round);assertEquals("Раніше",a.game.question);assertEquals(8,a.game.scores[1]);
  }

  @Test public void delayedLampEventsCannotTurnTrainingIntoTheLiveGame() throws Exception {
    Game live=a.game;
    live.scores[1]=14;
    ActivitySmokeTest.findText(a.root,"Спробувати без лампи").performClick();
    await(() -> a.localMode);
    final Game practice=a.game;
    final String practiceName=practice.names[0], liveName=live.names[0];
    // Even a previously scoped event already handed to the subscriber may
    // not update either copy once the separate practice surface has opened.
    a.mini.listener.settings(new byte[]{0x4e,0,'N','O'});
    byte[] name=new byte[20];name[0]=0x71;name[1]=4;name[4]=3;
    name[5]='O';name[6]='L';name[7]='D';MiniPacket.checksum(name);
    a.mini.listener.settings(name);
    assertEquals(practiceName,practice.names[0]);
    assertEquals(liveName,live.names[0]);
    a.mini.listener.hardware(0,true,1,12);
    assertEquals("A delayed physical false start is not a practice press",0,practice.falseStarts[0]);
    int[] old={Game.OPEN,0,9,10,0,0,12,1,100,255,255,255,255,1,15,0,0,824,38};
    a.mini.listener.snapshot(old);
    assertTrue(a.localMode);
    assertSame(live,a.localBackup);
    assertSame(practice,a.game);
    assertFalse(practice.externalControl);
    assertEquals(1,practice.round);
    assertTrue(screen.exit());
    assertEquals(14,a.game.scores[1]);
  }

  @Test public void aNewHostOnlySeesAvailableActionsAndBackupOnlyPracticeCanResume() throws Exception {
    a.trainingOptions();
    AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
    assertEquals("Нове тренування",menu.getListView().getItemAtPosition(0));
    assertEquals(2,menu.getListView().getCount());
    menu.dismiss();
    Game practice = new Game(); practice.scores[1] = 7;
    a.getSharedPreferences("rehearsal",0).edit()
        .putString("game_backup",GameCodec.encode(practice,a.now())).commit();
    a.trainingOptions();
    assertEquals("Продовжити тренування",ShadowAlertDialog.getLatestAlertDialog().getListView().getItemAtPosition(0));
    choose("Продовжити тренування");
    await(() -> !screen.busy);
    assertTrue(a.localMode);
    assertEquals(7,a.game.scores[1]);
  }
  @Test public void emptyResumeAndPickerCancellationLeaveBothGamesUntouched() throws Exception {
    Game original = a.game;
    // The menu is a hint only. A copy may disappear before the ordered restore.
    SharedPreferences store = a.getSharedPreferences("rehearsal",0);
    store.edit().putString("game",GameCodec.encode(new Game(),a.now())).commit();
    a.trainingOptions();
    store.edit().remove("game").commit();
    choose("Продовжити тренування"); await(() -> !screen.busy);
    assertFalse(a.localMode); assertSame(original,a.game);
    assertTrue(ShadowToast.getTextOfLatestToast().contains("Збереженого тренування немає"));
    a.trainingOptions(); choose("Імпортувати тренування");
    org.robolectric.shadows.ShadowActivity.IntentForResult intent = Shadows.shadowOf(a).getNextStartedActivityForResult();
    assertEquals(RehearsalScreen.IMPORT,intent.requestCode); assertEquals(Intent.ACTION_OPEN_DOCUMENT,intent.intent.getAction());
    assertEquals("application/json",intent.intent.getType());
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_CANCELED,null);
    assertSame(original,a.game); assertFalse(screen.busy); assertFalse(a.localMode);
    assertFalse(a.getSharedPreferences("rehearsal",0).contains("game"));
  }
  @Test public void importedRunningGameIsConfirmedPausedAndNeverSentToLamp() throws Exception {
    a.game.scores[0]=91; assertTrue(a.save(true)); String live=a.getSharedPreferences("demo",0).getString("game","");
    Game imported = new Game(); imported.resize(32); imported.scores[31]=163200; imported.open(100); imported.press(31,110);
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_OK,new Intent().setData(document(GameCodec.encode(imported,120))));
    await(() -> !screen.busy); assertFalse(a.localMode); assertEquals(91,a.game.scores[0]);
    AlertDialog preview=ShadowAlertDialog.getLatestAlertDialog(); assertTrue(preview.isShowing());
    preview.getButton(-1).performClick(); await(() -> a.localMode && !screen.busy);
    assertEquals(Game.PAUSED,a.game.phase); assertEquals(31,a.game.winner); assertEquals(163200,a.game.scores[31]);
    assertEquals(live,a.getSharedPreferences("demo",0).getString("game","")); assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void invalidFileAndCancelledConfirmationDoNotOverwriteStoredPractice() throws Exception {
    startPractice(); a.game.adjustScore(0,12,a.now()); assertTrue(a.save(true)); Game current=a.game;
    String stored=a.getSharedPreferences("rehearsal",0).getString("game","");
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_OK,new Intent().setData(document("{bad")));
    await(() -> !screen.busy); assertSame(current,a.game); assertEquals(stored,a.getSharedPreferences("rehearsal",0).getString("game",""));
    assertTrue(ShadowToast.getTextOfLatestToast().contains("Не вдалося імпортувати"));
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_OK,new Intent().setData(document(GameCodec.encode(new Game(),0))));
    await(() -> !screen.busy); ShadowAlertDialog.getLatestAlertDialog().getButton(-2).performClick();
    assertSame(current,a.game); assertEquals(stored,a.getSharedPreferences("rehearsal",0).getString("game",""));
  }
  @Test public void connectionOrAnotherUpdateCannotBeReplacedByPractice() {
    Game current=a.game; a.mini.ready=true; a.trainingOptions();
    assertFalse(a.localMode); assertSame(current,a.game); assertTrue(ShadowToast.getTextOfLatestToast().contains("Від’єднайте"));
    a.mini.ready=false; SignedFirmwareUploader upload=new SignedFirmwareUploader(a); assertTrue(upload.register());
    try { a.trainingOptions(); assertFalse(a.localMode); assertTrue(ShadowToast.getTextOfLatestToast().contains("Від’єднайте")); }
    finally { upload.finish(null); }
  }
  @Test public void failedDurableSaveLeavesPracticeEntryAndExitUnchanged() throws Exception {
    Game prior=a.game; GameRepository repo=repository(); SharedPreferences original=failCommits(repo);
    try { screen.commit(new Game()); await(() -> !screen.busy); assertSame(prior,a.game); assertFalse(a.localMode); }
    finally { ReflectionHelpers.setField(repo,"preferences",original); }
    startPractice(); Game practice=a.game; original=failCommits(repo);
    try { assertFalse(screen.exit()); assertTrue(a.localMode); assertSame(practice,a.game); }
    finally { ReflectionHelpers.setField(repo,"preferences",original); }
  }
  @Test public void failedNewGameCommitDoesNotEraseScoresOrHistory() throws Exception {
    startPractice(); a.game.adjustScore(0,123,a.now()); a.game.log("Keep this event"); Game previous=a.game;
    GameRepository repo=repository(); SharedPreferences original=failCommits(repo);
    try { a.resetGame(false); assertSame(previous,a.game); assertEquals(123,a.game.scores[0]); assertEquals("Keep this event",a.game.history.get(0)); }
    finally { ReflectionHelpers.setField(repo,"preferences",original); }
  }
  @Test public void trainingFromTournamentMirrorUsesValidClassicTimeAndPoints() throws Exception {
    a.game.seconds=3; a.game.points=0; a.game.resize(8); a.game.names[7]="Arena team";
    startPractice(); assertEquals(30,a.game.seconds); assertEquals(1,a.game.points);
    assertEquals(8,a.game.teamCount); assertEquals("Arena team",a.game.names[7]);
    assertEquals(8,RehearsalFile.decode(GameCodec.encode(a.game,a.now()),a.now()).teamCount);
  }
  @Test public void failedRuleCommitKeepsLiveModelUndoAndDraftForRetry() throws Exception {
    startPractice(); a.game.adjustScore(0,7,a.now()); a.loadDraft(); a.dSeconds=47;
    Game current=a.game; Game previous=current.undoState();
    GameRepository repo=repository(); SharedPreferences original=failCommits(repo);
    try {
      assertFalse(a.applyRules()); assertSame(current,a.game); assertSame(previous,a.game.undoState());
      assertEquals(30,a.game.seconds); assertEquals(47,a.dSeconds); assertTrue(a.draftDirty()); assertTrue(a.mini.commands.isEmpty());
    } finally { ReflectionHelpers.setField(repo,"preferences",original); }
    original.edit().putBoolean("userRulesPending",true).putString("userRules","old draft").commit();
    assertTrue(a.applyRules()); assertEquals(47,a.game.seconds); assertFalse(a.draftDirty()); assertFalse(original.contains("userRulesPending"));
    assertEquals(47,GameCodec.decode(original.getString("game",""),a.now()).seconds);
    assertTrue(a.game.undo(a.now())); assertEquals(30,a.game.seconds); assertEquals(7,a.game.scores[0]);
  }
  @Test public void failedCommitRestoresAndroidsAlreadyMutatedPreferenceCache() throws Exception {
    startPractice();a.game.adjustScore(0,17,a.now());assertTrue(a.save(true));a.loadDraft();a.dSeconds=47;
    GameRepository repo=repository();SharedPreferences original=failCommits(repo,true);
    String oldGame=original.getString("game",""),oldBackup=original.getString("game_backup","");
    try {
      assertFalse(a.applyRules());assertEquals(30,a.game.seconds);
      assertEquals(oldGame,original.getString("game",""));assertEquals(oldBackup,original.getString("game_backup",""));
      assertEquals(30,a.persistence.restore(true,a.now()).seconds);assertEquals(17,a.persistence.restore(true,a.now()).scores[0]);
    }finally{ReflectionHelpers.setField(repo,"preferences",original);}
  }
  @Test public void retiredScreenCannotPublishAnAsynchronousCandidate() throws Exception {
    Game current=a.game; screen.commit(new Game()); screen.destroy();
    assertTrue(a.persistence.flush(true)); Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertSame(current,a.game); assertFalse(a.localMode);
  }
  @Test public void cancellingAReadKeepsCurrentGameAndIgnoresTheLateProviderResult() throws Exception {
    final java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),release=new java.util.concurrent.CountDownLatch(1);
    Uri uri=Uri.parse("content://slow-practice/document");
    java.io.InputStream input=new java.io.InputStream(){
      public int read()throws java.io.IOException{
        entered.countDown();try{release.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}return -1;
      }
      public void close(){release.countDown();}
    };
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerInputStream(uri,input);
    Game current=a.game;
    a.onActivityResult(RehearsalScreen.IMPORT,Activity.RESULT_OK,new Intent().setData(uri));
    assertTrue(entered.await(2,java.util.concurrent.TimeUnit.SECONDS));
    AlertDialog progress=ShadowAlertDialog.getLatestAlertDialog();assertTrue(progress.isShowing());
    progress.getButton(-2).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(screen.busy);assertSame(current,a.game);assertFalse(a.localMode);
    release.countDown();Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertSame(current,a.game);assertFalse(a.getSharedPreferences("rehearsal",0).contains("game"));
  }
  @Test public void exportUsesChosenDocumentAndCancelledExportDoesNothing() throws Exception {
    File output=new File(a.getCacheDir(),"practice-export.json"); a.exportData="{\"sample\":163200}";
    Uri uri=Uri.parse("content://practice-provider/export");
    java.util.concurrent.atomic.AtomicInteger opened=new java.util.concurrent.atomic.AtomicInteger();
    // ACTION_CREATE_DOCUMENT returns a provider URI; exercise its real stream.
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStreamSupplier(uri,()->{
      opened.incrementAndGet();try{return new FileOutputStream(output);}catch(java.io.IOException e){throw new RuntimeException(e);}
    });
    a.onActivityResult(RehearsalScreen.EXPORT,Activity.RESULT_CANCELED,new Intent().setData(uri));
    assertFalse(output.exists());assertEquals(0,opened.get());
    a.onActivityResult(RehearsalScreen.EXPORT,Activity.RESULT_OK,new Intent().setData(uri));
    await(() -> "Журнал збережено".equals(ShadowToast.getTextOfLatestToast()));
    assertEquals(1,opened.get());
    assertEquals(a.exportData,new String(Files.readAllBytes(output.toPath()),StandardCharsets.UTF_8));
    assertFalse(a.localMode); assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void failedProviderCloseIsNotReportedAsSaved() throws Exception {
    a.exportData="{\"sample\":163200}";
    Uri uri=Uri.parse("content://practice-provider/close-failure");
    java.io.ByteArrayOutputStream bytes=new java.io.ByteArrayOutputStream(){
      @Override public void close()throws java.io.IOException{throw new java.io.IOException("provider could not commit");}
    };
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStream(uri,bytes);
    a.onActivityResult(RehearsalScreen.EXPORT,Activity.RESULT_OK,new Intent().setData(uri));
    await(() -> "Не вдалося зберегти журнал".equals(ShadowToast.getTextOfLatestToast()));
    assertEquals(a.exportData,bytes.toString("UTF-8"));assertTrue(a.mini.commands.isEmpty());
  }
}
