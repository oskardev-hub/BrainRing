package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Looper;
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
  MainActivity a;
  @Before public void setup() {
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()); a = controller.get();
    a.otaNotice.stop(); a.mini.ready = false;
  }
  @After public void cleanup() {
    a.mini.ready = false; controller.pause().stop().destroy();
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
  // Direct model injection for storage-failure tests, not a user entry.
  void isolatedModel() {
    a.localMode=true;
    a.game=new Game();
    a.game.newGame();
    a.build();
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
  @Test public void retiredDocumentResultNeverOpensAnOldTrainingFileOrForgetsTheKit() {
    SharedPreferences live=rememberLamp();
    final int oldRequest=886;
    Uri uri=Uri.parse("content://old-phone-mode/document");
    java.util.concurrent.atomic.AtomicInteger opened=new java.util.concurrent.atomic.AtomicInteger();
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerInputStreamSupplier(uri,()->{
      opened.incrementAndGet();
      return new java.io.ByteArrayInputStream("{}".getBytes(StandardCharsets.UTF_8));
    });
    final Game current=a.game;
    for(int result:new int[]{Activity.RESULT_CANCELED,Activity.RESULT_OK})
      a.onActivityResult(oldRequest,result,new Intent().setData(uri));
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(0,opened.get());
    assertSame(current,a.game);assertFalse(a.localMode);stillPaired(live);
    assertTrue(a.getSharedPreferences("rehearsal",0).getAll().isEmpty());
    assertNull(ShadowAlertDialog.getLatestAlertDialog());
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

  @Test public void coldReopenKeepsOldSaveBytesButOnlyRestoresTheLiveKitAndItsRules() throws Exception {
    SharedPreferences real=rememberLamp();
    Game live=a.game;
    live.round=17;live.scores[1]=32;live.question="Основна гра";
    assertTrue(a.save(true));
    Game draft=live.detachedCopy();draft.seconds=77;
    assertTrue(ControllerRulesDraft.save(real,LAMP,draft));
    String expected=real.getString(ControllerRulesDraft.VALUE,"");
    SharedPreferences older=a.getSharedPreferences("rehearsal",0);
    Game archived=new Game();archived.round=39;archived.scores[1]=87;archived.question="Раніше";
    // A damaged old primary must not trigger recovery writes on live startup.
    assertTrue(older.edit().putString("game","{invalid")
        .putString("game_backup",GameCodec.encode(archived,a.now())).commit());
    java.util.Map<String,?> before=older.getAll();
    coldReopenWithoutActivityState();
    assertFalse(a.localMode);assertEquals(17,a.game.round);assertEquals(32,a.game.scores[1]);
    assertEquals("Основна гра",a.game.question);
    assertNotNull(ActivitySmokeTest.findText(a.root,"Відновити зв’язок"));
    assertNull(ActivitySmokeTest.findText(a.root,"Продовжити тренування"));
    assertFalse(a.mini.active());assertTrue(a.mini.commands.isEmpty());
    assertEquals(before,older.getAll());stillPaired(real);
    assertEquals(expected,real.getString(ControllerRulesDraft.VALUE,""));
    assertTrue(real.getBoolean(ControllerRulesDraft.PENDING,false));
    assertEquals(LAMP,real.getString(ControllerRulesDraft.ADDRESS,""));
  }

  @Test public void savingRulesCannotEditTheOldPhoneSnapshot() throws Exception {
    Game archived=new Game();archived.scores[1]=42;
    assertTrue(a.persistence.saveRules(archived,true,a.now()));
    SharedPreferences older=a.getSharedPreferences("rehearsal",0);
    java.util.Map<String,?> before=older.getAll();
    Game actual=new Game();actual.scores[1]=7;
    assertTrue(a.persistence.saveRules(actual,false,a.now()));
    assertEquals(before,older.getAll());
    assertEquals(7,a.persistence.restore(false,a.now()).scores[1]);
    assertEquals(42,a.persistence.restore(true,a.now()).scores[1]);
  }

  @Test public void failedNewGameCommitDoesNotEraseScoresOrHistory() throws Exception {
    isolatedModel(); a.game.adjustScore(0,123,a.now()); a.game.log("Keep this event"); Game previous=a.game;
    GameRepository repo=repository(); SharedPreferences original=failCommits(repo);
    try { a.resetGame(false); assertSame(previous,a.game); assertEquals(123,a.game.scores[0]); assertEquals("Keep this event",a.game.history.get(0)); }
    finally { ReflectionHelpers.setField(repo,"preferences",original); }
  }
  @Test public void failedRuleCommitKeepsLiveModelUndoAndDraftForRetry() throws Exception {
    isolatedModel(); a.game.adjustScore(0,7,a.now()); a.loadDraft(); a.dSeconds=47;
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
    isolatedModel();a.game.adjustScore(0,17,a.now());assertTrue(a.save(true));a.loadDraft();a.dSeconds=47;
    GameRepository repo=repository();SharedPreferences original=failCommits(repo,true);
    String oldGame=original.getString("game",""),oldBackup=original.getString("game_backup","");
    try {
      assertFalse(a.applyRules());assertEquals(30,a.game.seconds);
      assertEquals(oldGame,original.getString("game",""));assertEquals(oldBackup,original.getString("game_backup",""));
      assertEquals(30,a.persistence.restore(true,a.now()).seconds);assertEquals(17,a.persistence.restore(true,a.now()).scores[0]);
    }finally{ReflectionHelpers.setField(repo,"preferences",original);}
  }
  @Test public void exportUsesChosenDocumentAndCancelledExportDoesNothing() throws Exception {
    File output=new File(a.getCacheDir(),"practice-export.json"); a.exportData="{\"sample\":163200}";
    Uri uri=Uri.parse("content://practice-provider/export");
    java.util.concurrent.atomic.AtomicInteger opened=new java.util.concurrent.atomic.AtomicInteger();
    // ACTION_CREATE_DOCUMENT returns a provider URI; exercise its real stream.
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStreamSupplier(uri,()->{
      opened.incrementAndGet();try{return new FileOutputStream(output);}catch(java.io.IOException e){throw new RuntimeException(e);}
    });
    a.onActivityResult(JournalScreen.EXPORT,Activity.RESULT_CANCELED,new Intent().setData(uri));
    assertFalse(output.exists());assertEquals(0,opened.get());
    a.onActivityResult(JournalScreen.EXPORT,Activity.RESULT_OK,new Intent().setData(uri));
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
    a.onActivityResult(JournalScreen.EXPORT,Activity.RESULT_OK,new Intent().setData(uri));
    await(() -> "Не вдалося зберегти журнал".equals(ShadowToast.getTextOfLatestToast()));
    assertEquals(a.exportData,bytes.toString("UTF-8"));assertTrue(a.mini.commands.isEmpty());
  }
}
