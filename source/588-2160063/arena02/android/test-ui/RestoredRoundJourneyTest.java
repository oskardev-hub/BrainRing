package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import org.json.JSONObject;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import android.view.View;
import android.widget.TextView;
import static org.junit.Assert.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={35,37}, qualifiers="w412dp-h840dp-mdpi", shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class RestoredRoundJourneyTest {
  ActivityController<MainActivity> controller;
  MainActivity a;
  static final int[] SCORES={600,300,400,400};

  @Before public void setup() {
    StartupUi.stillClock();
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=controller.get(); a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);
    a.mini.busy=true; a.mini.readIds[0]=MiniBle.SCOPED_TX;
    a.mini.connectionGeneration++;
    a.mini.listener.sessionReset();
    a.gameHub.chooseButtons();
    configure(0);
    status(Game.DONE,5,0,41);
    a.build();
  }
  @After public void stop() {
    a.mini.detachByUser(); a.finish(); controller.pause().stop().destroy();
  }

  void configure(int points) {
    Game rules=new Game(); rules.points=points;
    a.mini.listener.settings(MiniPacket.rules(rules));
    byte[] scores=MiniPacket.packet(0x73,0); scores[18]=1;
    for(int i=0;i<4;i++) FirmwareFile.word(scores,2+i*4,SCORES[i]);
    MiniPacket.checksum(scores); a.mini.notifyAck(scores);
  }

  // ScopedBle::snapshot after Scenario::project parks the classic controller.
  void status(int phase,int scene,int mask,int generation) {
    statusAt(phase,scene,mask,generation,1,1);
  }
  void statusAt(int phase,int scene,int mask,int generation,int token,int question) {
    byte[] p=new byte[20];
    p[0]=0x58; p[1]=(byte)token; p[2]=(byte)(phase|(scene<<4)); p[3]=64; p[4]=(byte)mask;
    p[7]=100; p[8]=1; p[10]=45; p[11]=p[12]=p[13]=(byte)255;
    p[14]=(byte)question; p[15]=(byte)(question>>>8);
    FirmwareFile.word(p,16,generation);
    a.mini.notifyAck(p);
  }

  @Test public void wireTokenIsNotAQuestionNumberAndQueueSurvivesTheDifference() {
    configure(1);
    statusAt(Game.OPEN,1,15,413,4,38);
    assertEquals("scoped question, not input-round token",38,a.game.round);
    statusAt(Game.OPEN,1,15,414,5,38);
    assertEquals(38,a.game.round);
    byte[] row=MiniPacket.packet(0x70,0);
    row[2]=2; row[3]=4; row[4]=(byte)0x87; row[6]=0;
    row[12]=5; row[13]=Game.OPEN; row[18]=1;
    FirmwareFile.word(row,14,421); MiniPacket.checksum(row); a.mini.notifyAck(row);
    assertTrue("match the queue to input token 5, not number 38",a.game.order.contains(2));
    a.game.order.clear();
    a.teamExtension.receive(a.rosterState().receive(row),true);
    assertTrue(a.game.order.contains(2));
    statusAt(Game.READING,0,15,415,1,257);
    assertEquals(257,a.game.round);
    status(Game.READING,0,15,416);
    assertEquals("classic restarts at one even after 257",1,a.game.round);
    assertFalse(a.game.order.contains(2));
  }

  @Test public void legacyClosureOnAnotherConsoleRereadsTheRulesBeforeUnlockingClassic() {
    Game projected=new Game(); projected.points=0; projected.attemptLimit=0;
    projected.seconds=0; projected.waitSeconds=0; projected.useQueue=false;
    a.mini.listener.settings(MiniPacket.rules(projected));
    a.mini.listener.settings(MiniPacket.effects(projected,new LedSettings()));
    statusAt(Game.GAME_OVER,7,0,418,4,38);
    assertEquals("Гру завершено",a.title.getText().toString());
    android.bluetooth.BluetoothGattCharacteristic scoped=new android.bluetooth.BluetoothGattCharacteristic(
        MiniBle.SCOPED_TX,android.bluetooth.BluetoothGattCharacteristic.PROPERTY_READ,
        android.bluetooth.BluetoothGattCharacteristic.PERMISSION_READ);
    a.mini.gatt.getService(MiniBle.SERVICE).addCharacteristic(scoped);
    a.mini.busy=false;
    // 602 does not send the owner flags. No acknowledgement reached this client.
    status(Game.READING,0,15,419);
    assertTrue("do not grant classic authority on an inferred close",a.gameHub.scenario());
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue("ask for the real rules after another panel closes the game",a.mini.readGate.pending());
    assertTrue(a.mini.commands.isEmpty());
    a.mini.readGate.cancel(); a.mini.h.removeCallbacks(a.mini.connectTimeout);
    a.mini.ready=true; a.mini.busy=true; configure(2); status(Game.READING,0,15,419);
    assertFalse(a.gameHub.scenario());
    assertEquals("Відкрити кнопки",a.primary.getText().toString());
    assertEquals(2,a.game.points); assertEquals(1,a.game.round);
    for(int i=0;i<4;i++) assertEquals(SCORES[i],a.game.scores[i]);
  }

  // TeamRuntime sends personal eligibility independently of the live capture gate.
  void team(int i,int phase,int flags) {
    byte[] p=MiniPacket.packet(0x70,0);
    p[2]=(byte)i; p[3]=4; p[4]=(byte)flags; p[6]=(byte)255; p[9]=(byte)128;
    p[12]=1; p[13]=(byte)phase; p[18]=1;
    FirmwareFile.word(p,14,SCORES[i]); MiniPacket.checksum(p); a.mini.notifyAck(p);
  }


  byte[] blockedScores(int generation){
    byte[] p=MiniPacket.packet(0x53,0);
    p[10]=1;p[12]=(byte)0xc0;p[13]=1;p[14]=Game.GAME_OVER;
    FirmwareFile.word(p,15,generation);MiniPacket.checksum(p);return p;
  }
  @Test public void recoveryHintAppliesBeforeFirstTeamOnlyOnTheExactScopedBoard() {
    configure(1);a.mini.listener.sessionReset();
    a.mini.listener.settings(blockedScores(401));
    status(Game.GAME_OVER,7,15,401);
    assertTrue(a.gameHub.blocked());
    assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
    assertNull(ActivitySmokeTest.findText(a.root,"Підсумки"));
    status(Game.GAME_OVER,7,15,402);assertFalse(a.gameHub.blocked());
    status(Game.GAME_OVER,7,15,401);assertFalse(a.gameHub.blocked());
    a.mini.listener.settings(blockedScores(401));assertTrue(a.gameHub.blocked());
    team(0,Game.GAME_OVER,0x81);assertFalse(a.gameHub.blocked());
    a.mini.listener.settings(blockedScores(401));assertFalse(a.gameHub.blocked());
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void oldMissingDamagedOrMismatchedScoresNeverSuppressARealFinal() {
    configure(1);
    byte[] legacy=MiniPacket.packet(0x53,0);legacy[10]=1;MiniPacket.checksum(legacy);
    byte[] broken=blockedScores(401);broken[19]^=1;
    byte[] otherToken=blockedScores(401);otherToken[13]=2;MiniPacket.checksum(otherToken);
    byte[] nextQuestion=blockedScores(401);nextQuestion[10]=2;MiniPacket.checksum(nextQuestion);
    for(byte[] scores:new byte[][]{null,legacy,broken,otherToken,nextQuestion,blockedScores(402)}){
      a.mini.listener.sessionReset();
      if(scores!=null)a.mini.listener.settings(scores);
      status(Game.GAME_OVER,7,15,401);
      assertFalse(a.gameHub.blocked());assertEquals("Підсумки",a.brandTitle.getText().toString());
    }
    a.mini.listener.settings(blockedScores(401));assertTrue(a.gameHub.blocked());
    a.mini.listener.sessionReset();a.mini.connectionGeneration++;
    status(Game.GAME_OVER,7,15,401);assertFalse(a.gameHub.blocked());
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void earlyStatusIsBufferedUntilScoreHydration() {
    configure(1);a.mini.listener.sessionReset();a.mini.boardSnapshot=null;
    a.mini.ready=false;status(Game.GAME_OVER,7,15,401);
    assertNotNull(a.mini.boardSnapshot);assertNotEquals(Game.GAME_OVER,a.game.phase);
    // BleGattCallbacks publishes the buffered settings before status.
    a.mini.ready=true;a.mini.listener.settings(blockedScores(401));
    a.mini.listener.snapshot(a.mini.boardSnapshot.clone());
    assertTrue(a.gameHub.blocked());assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void unreadableCheckpointIsNotAFinalScoreAndRequiresASeparateConfirmation() {
    configure(1); status(Game.GAME_OVER,7,0,401); team(0,Game.GAME_OVER,0xc1);
    assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
    assertNull(ActivitySmokeTest.findText(a.root,"600"));
    assertFalse(a.teamEditable()); assertFalse(a.editable());
    assertEquals(SessionRepository.CommandResult.NOT_GAME,a.dispatchGameCommand(3,255));
    assertTrue(a.mini.commands.isEmpty());
    for(int page:new int[]{1,3,0}) {
      a.goPage(page);
      assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
      assertNull(ActivitySmokeTest.findText(a.root,"600"));
    }
    a.primary.performClick();
    AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(confirm.isShowing());
    assertTrue(a.mini.commands.isEmpty());
    status(Game.GAME_OVER,7,0,402); team(0,Game.GAME_OVER,0xc1);
    confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue("stale confirmation cannot replace the next checkpoint",a.mini.commands.isEmpty());
    a.primary.performClick();
    AlertDialog current=ShadowAlertDialog.getLatestAlertDialog();
    current.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals(1,a.mini.commands.size());
    byte[] command=a.mini.commands.peekFirst();
    assertEquals(0x55,command[0]); assertEquals(3,command[2]);
    assertEquals(402,FirmwareFile.word(command,7));
    assertEquals(SCORES[0],a.game.scores[0]); // no optimistic local reset
    status(Game.READING,0,15,403); team(0,Game.READING,0x83);
    assertNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
    assertEquals("Відкрити кнопки",a.primary.getText().toString());
  }

  @Test public void oldFinalConfirmationCannotClearASubsequentRecoveryBlock() {
    configure(1); status(Game.GAME_OVER,7,0,404); team(0,Game.GAME_OVER,0x81);
    a.primary.performClick();
    AlertDialog old=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(old.isShowing());
    status(Game.GAME_OVER,7,0,405); team(0,Game.GAME_OVER,0xc1);
    old.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue(a.mini.commands.isEmpty());
    assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
  }

  @Test public void oldFinalCannotResetADifferentBoardAtTheSameQuestionNumber() {
    configure(1); status(Game.GAME_OVER,7,0,407); team(0,Game.GAME_OVER,0x81);
    a.loadDraft(); a.primary.performClick();
    AlertDialog previous=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(previous.isShowing());
    status(Game.GAME_OVER,7,0,408); team(0,Game.GAME_OVER,0x81);
    a.mini.busy=false;
    long old=a.mini.lastHostCommand;
    previous.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals("a reset confirmed for 407 cannot target 408",old,a.mini.lastHostCommand);
    assertEquals(SCORES[0],a.game.scores[0]);
    a.primary.performClick();
    AlertDialog current=ShadowAlertDialog.getLatestAlertDialog();
    current.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertNotEquals("the new confirmation can restart 408",old,a.mini.lastHostCommand);
  }

  @Test public void oldSkipCannotAdvanceTheNewBoardAtTheSameQuestionNumber() {
    configure(1); status(Game.OPEN,1,15,409); team(0,Game.OPEN,0x83);
    a.confirmFinish();
    AlertDialog previous=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(previous.isShowing());
    status(Game.OPEN,1,15,410);
    previous.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue("a skip confirmed for 409 cannot target 410",a.mini.commands.isEmpty());
    a.confirmFinish();
    AlertDialog current=ShadowAlertDialog.getLatestAlertDialog();
    current.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals(1,a.mini.commands.size()); assertEquals(6,a.mini.commands.peekFirst()[2]);
    assertEquals(410,FirmwareFile.word(a.mini.commands.peekFirst(),7));
  }

  @Test public void oldFinishCannotEndANewerGameWithTheSamePhase() {
    configure(1); status(Game.OPEN,1,15,411); team(0,Game.OPEN,0x83);
    a.endMatch.performClick();
    AlertDialog previous=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(previous.isShowing());
    status(Game.OPEN,1,15,412);
    previous.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue("a finish confirmed for 411 cannot target 412",a.mini.commands.isEmpty());
    a.endMatch.performClick();
    AlertDialog current=ShadowAlertDialog.getLatestAlertDialog();
    current.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertEquals(1,a.mini.commands.size()); assertEquals(5,a.mini.commands.peekFirst()[2]);
    assertEquals(412,FirmwareFile.word(a.mini.commands.peekFirst(),7));
  }

  @Test public void repeatedRosterAndPauseSnapshotsMustNotBlinkOrLoseScores() {
    assertTrue(a.dashboardReady);
    float before=a.tiles[0].getAlpha();
    int changes=0;
    for(int cycle=0;cycle<16;cycle++) {
      team(cycle%4,Game.DONE,3);
      if(a.tiles[0].getAlpha()!=before) changes++;
      before=a.tiles[0].getAlpha();
      status(Game.DONE,5,0,41);
      if(a.tiles[0].getAlpha()!=before) changes++;
      before=a.tiles[0].getAlpha();
    }
    assertEquals("unmodified team visibly alternated opacity",0,changes);
    for(int i=0;i<4;i++) assertEquals(SCORES[i],a.game.scores[i]);
  }
  @Test public void pausedScenarioMustNotDisplayOrSendClassicNext() {
    assertFalse("Classic NEXT must not be shown for a paused scenario",
      "Наступне питання".contentEquals(a.primary.getText()));
    a.primary.performClick();
    assertTrue("firmware rejects a classic command while a scenario owns the lamp",a.mini.commands.isEmpty());
  }

  @Test public void preciseOwnerAndSessionResetDoNotLeakIntoClassicOrTournament() {
    team(0,Game.DONE,0xf1);
    assertEquals("Технічна пауза",a.title.getText().toString());
    assertEquals("Відкрити пульт",a.primary.getText().toString());
    assertFalse(a.teamEditable()); assertFalse(a.editable());
    assertEquals(SessionRepository.CommandResult.NOT_GAME,a.dispatchGameCommand(0,255));
    team(0,Game.DONE,0xb1);
    assertEquals("Гра на паузі",a.title.getText().toString());
    status(Game.OPEN,1,15,42); team(0,Game.OPEN,0x93);
    assertEquals("Гра триває",a.title.getText().toString());
    assertFalse(a.tiles[0].isEnabled());
    assertEquals(SessionRepository.CommandResult.NOT_GAME,a.dispatchGameCommand(2,0));
    status(Game.GAME_OVER,7,0,43); team(0,Game.GAME_OVER,0x91);
    assertEquals("Гру завершено",a.title.getText().toString());
    assertEquals(View.VISIBLE,a.teamGrid.getVisibility());
    assertTrue(a.mini.commands.isEmpty());

    a.mini.listener.sessionReset(); a.mini.connectionGeneration++;
    configure(2); status(Game.DONE,5,0,44);
    assertEquals("Наступне питання",a.primary.getText().toString());
    configure(0); team(0,Game.DONE,0xa3);
    assertEquals("zero classic points is not a scenario flag","Наступне питання",a.primary.getText().toString());
    team(0,Game.OPEN,0xf1);
    assertEquals("an old phase cannot replace the current owner","Наступне питання",a.primary.getText().toString());
  }

  @Test public void ownerTransitionReleasesButtonsAndDoesNotRebuildForEachRow() {
    team(0,Game.DONE,0xf1);
    MainActivity.TeamTile original=a.tiles[0];
    status(Game.GAME_OVER,7,0,56); team(0,Game.GAME_OVER,0x91);
    status(Game.READING,0,15,57); team(0,Game.READING,0x83);
    configure(1); status(Game.OPEN,1,15,58);
    for(int cycle=0;cycle<16;cycle++) {
      team(cycle%4,Game.OPEN,0x83);
      status(Game.OPEN,1,15,58);
    }
    assertSame(original,a.tiles[0]);
    assertTrue(a.tiles[0].isEnabled());
    a.tiles[0].performClick();
    assertEquals(1,a.mini.commands.size());
    byte[] command=a.mini.commands.peekFirst();
    assertEquals(2,command[2]); assertEquals(0,command[3]);
    assertEquals(58,FirmwareFile.word(command,7));
    for(int i=0;i<4;i++) assertEquals(SCORES[i],a.game.scores[i]);
  }

  @Test public void staleTeamTouchCannotBuzzInANewerGeneration() {
    configure(1); status(Game.OPEN,1,15,58); team(0,Game.OPEN,0x83);
    MainActivity.TeamTile tile=a.tiles[0]; long now=a.now();
    android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,android.view.MotionEvent.ACTION_DOWN,3,3,0);
    try { tile.dispatchTouchEvent(down); } finally { down.recycle(); }
    status(Game.OPEN,1,15,59);
    tile.performClick();
    assertTrue("a gesture started on 58 cannot submit against 59",a.mini.commands.isEmpty());
    tile.performClick();
    assertEquals(1,a.mini.commands.size()); assertEquals(59,FirmwareFile.word(a.mini.commands.peekFirst(),7));
  }

  // Render native RemoteConsole without starting the Wi-Fi polling worker.
  void console(JSONObject state) {
    RemoteConsole remote=a.remote;
    if (!remote.visible()) {
      ReflectionHelpers.callInstanceMethod(remote,"connectTo",
          ReflectionHelpers.ClassParameter.from(String.class,"192.168.4.1"),
          ReflectionHelpers.ClassParameter.from(int.class,-1));
      ReflectionHelpers.setField(ReflectionHelpers.getField(remote,"lamp"),"token","00000000000000000000000000000000");
      Dialog dialog=new Dialog(a);
      ReflectionHelpers.setField(remote,"dialog",dialog);
      View root=ReflectionHelpers.callInstanceMethod(remote,"buildScreen");
      dialog.setContentView(root); dialog.show();
    }
    ReflectionHelpers.setField(remote,"state",state);
    ReflectionHelpers.setField(remote,"lastOk",a.now());
    ReflectionHelpers.callInstanceMethod(remote,"checkConfirm");
    ReflectionHelpers.callInstanceMethod(remote,"render");
  }

  @Test public void finishAndCloseAreExplicitScopedAndWaitForTheStoredResult() throws Exception {
    JSONObject arena=new JSONObject().put("state","running").put("paused",true).put("technical",true)
      .put("session",91).put("q",-1).put("phase","idle").put("title","Кубок");
    JSONObject persist=new JSONObject().put("ok",true).put("pending",false);
    JSONObject state=new JSONObject().put("boot",3).put("rev",12).put("arena",arena)
      .put("mode","arena").put("persist",persist);
    console(state);
    TextView primary=ReflectionHelpers.getField(a.remote,"primary");
    assertEquals("Продовжити гру",primary.getText().toString());
    android.widget.LinearLayout secondary=ReflectionHelpers.getField(a.remote,"secondaryRow");
    TextView finish=ActivitySmokeTest.findText(secondary,"Завершити гру");
    assertNotNull(finish);
    finish.performClick();
    AlertDialog ask=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(ask.isShowing());
    // Another host finished or replaced the game while this confirmation was open.
    state.put("rev",13); arena.put("paused",false).put("state","finished");
    persist.put("ok",false).put("pending",true);
    console(state);
    assertFalse(ask.isShowing());
    assertFalse("not yet durable",primary.isEnabled());
    persist.put("pending",false); console(state);
    assertFalse("write failed",primary.isEnabled());
    persist.put("ok",true); console(state);
    assertEquals("Закрити гру",primary.getText().toString());
    assertTrue(primary.isEnabled()); primary.performClick();
    AlertDialog close=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(close.isShowing());
    state.put("boot",4);
    console(state);
    assertFalse("do not close after lamp restart",close.isShowing());
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void currentAndLegacyStatePollsSeePersistenceWithoutARevisionBump() throws Exception {
    JSONObject persist=new JSONObject().put("ok",false);
    JSONObject state=new JSONObject().put("boot",7).put("rev",4294967295L).put("persist",persist);
    assertEquals("old lamp has no save-status comparison","state",RemotePresentation.statePath(state));
    persist.put("pending",true);
    assertEquals("state?rev=4294967295&boot=7&persist=2",RemotePresentation.statePath(state));
    persist.put("pending",false);
    assertEquals("state?rev=4294967295&boot=7&persist=0",RemotePresentation.statePath(state));
    persist.put("ok",true);
    assertEquals("state?rev=4294967295&boot=7&persist=1",RemotePresentation.statePath(state));
    JSONObject arena=new JSONObject().put("state","finished");
    state.put("mode","arena").put("arena",arena);
    assertTrue(RemotePresentation.permitted(state,"session.close"));
    assertFalse(RemotePresentation.permitted(state,"judge"));
    persist.put("recoveryFailed",true);
    assertFalse(RemotePresentation.permitted(state,"session.close"));
    arena.put("state","running");
    assertFalse(RemotePresentation.permitted(state,"session.resume"));
  }

  @Test public void clockSavePollingIsIndependentOfThePendingHallRevision() throws Exception {
    JSONObject state=new JSONObject().put("rev",17).put("boot",7)
        .put("persist",new JSONObject().put("ok",false).put("pending",true));
    JSONObject a=new JSONObject();
    state.put("arena",a);
    assertEquals("state?rev=17&boot=7&persist=2",RemotePresentation.statePath(state));
    a.put("timerCorrectionPending",true);
    assertEquals("state?rev=17&boot=7&persist=2&timerGate=1",RemotePresentation.statePath(state));
    a.put("timerCorrectionPending",false);
    assertEquals("state?rev=17&boot=7&persist=2&timerGate=0",RemotePresentation.statePath(state));
    assertTrue(RemoteConsole.explain("timer_unsaved").contains("залишається на паузі"));
  }

  @Test public void chooserDoesNotHideTheRestoredGameAndReturnsAfterClose() {
    team(0,Game.DONE,0xf1);
    a.gameHub.backToChooser();
    assertTrue(a.dashboardReady);
    assertEquals("Технічна пауза",a.title.getText().toString());
    configure(1); status(Game.READING,0,15,96);
    team(0,Game.READING,0x83);
    assertFalse(a.dashboardReady);
    assertNotNull(ActivitySmokeTest.findText(a.root,"Лише кнопки"));
    a.gameHub.chooseButtons();
    assertTrue(a.dashboardReady);
    assertEquals("Відкрити кнопки",a.primary.getText().toString());
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void technicalPauseWithoutNewFirmwareFlagsStaysOnTheCorrectConsole() {
    Game projected=new Game(); projected.points=0; projected.attemptLimit=0;
    projected.seconds=0; projected.waitSeconds=0; projected.useQueue=false;
    a.mini.listener.settings(MiniPacket.rules(projected));
    a.mini.listener.settings(MiniPacket.effects(projected,new LedSettings()));
    status(Game.DONE,5,0,111);
    assertEquals("Гра на паузі",a.title.getText().toString());
    status(Game.OPEN,1,15,112);
    assertEquals("Гра триває",a.title.getText().toString());
    assertFalse(a.tiles[2].isEnabled());
    status(Game.GAME_OVER,7,0,113);
    assertEquals("Гру завершено",a.title.getText().toString());
    configure(1); status(Game.READING,0,15,114);
    assertEquals("Відкрити кнопки",a.primary.getText().toString());
  }

  @Test public void separateZeroScoreChoiceRequiresExplicitSupportAndDurability() throws Exception {
    JSONObject arena=new JSONObject().put("state","finished").put("session",91).put("q",-1)
      .put("phase","resolved").put("title","Кубок").put("rehearsal",false);
    JSONObject persist=new JSONObject().put("ok",true).put("pending",false);
    JSONObject state=new JSONObject().put("boot",3).put("rev",12).put("arena",arena)
      .put("mode","arena").put("persist",persist);
    console(state);
    android.widget.LinearLayout secondary=ReflectionHelpers.getField(a.remote,"secondaryRow");
    assertNull("old lamp",ActivitySmokeTest.findText(secondary,"Нова гра з нуля"));
    arena.put("canStartClassic",true);
    persist.put("pending",true);console(state);
    assertFalse(RemotePresentation.permitted(state,"session.classic"));
    persist.put("pending",false);arena.put("rehearsal",true);console(state);
    assertFalse(RemotePresentation.permitted(state,"session.classic"));
    arena.put("rehearsal",false).put("state","running");
    assertFalse(RemotePresentation.permitted(state,"session.classic"));
    arena.put("state","finished"); console(state);
    TextView reset=ActivitySmokeTest.findText(secondary,"Нова гра з нуля");
    assertNotNull(reset); assertTrue(reset.isEnabled()); reset.performClick();
    AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(dialog.isShowing());
    assertTrue(((TextView)dialog.findViewById(android.R.id.message)).getText().toString().contains("обнулиться"));
    state.put("rev",13); console(state);
    assertFalse("late confirmation must never clear a newer game's scores",dialog.isShowing());
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void duplicateTeamTapIsNotRequeuedAndOtherTeamsAreIndependent() {
    configure(1);status(Game.OPEN,1,15,582);team(0,Game.OPEN,0x83);team(1,Game.OPEN,0x83);
    a.led.pin=48;a.render();
    a.tiles[0].performClick();a.tiles[0].performClick();a.tiles[1].performClick();
    assertEquals(2,a.mini.commands.size());
    assertEquals(0,a.mini.commands.peekFirst()[3]);assertEquals(1,a.mini.commands.peekLast()[3]);
  }
  @Test public void waitingLabelTracksQueueWithoutChangingGame() {
    configure(1);status(Game.READING,0,15,583);team(0,Game.READING,0x83);a.render();
    a.primary.performClick();
    assertEquals(1,a.mini.commands.size());assertFalse(a.primary.isEnabled());
    assertEquals(Game.READING,a.game.phase);
    assertTrue(a.primary.getText().toString().contains("Очікуємо"));
    a.primary.performClick();assertEquals(1,a.mini.commands.size());
    a.mini.commands.clear();a.render();
    assertTrue(a.primary.isEnabled());assertEquals("Відкрити кнопки",a.primary.getText().toString());
  }
}
