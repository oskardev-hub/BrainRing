package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;
import java.util.concurrent.TimeUnit;

/** A running game no longer leaves the host with a refusal: update, rules and teams. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi",shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class DuringGameTest {
  ActivityController<MainActivity> controller; MainActivity a; SoftwareUpdateScreen screen;
  static final int GAME=77;
  @Before public void setup(){
    StartupUi.stillClock();
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);a.mini.foregroundAllowed=true;a.game.externalControl=true;
    android.bluetooth.BluetoothGattService service=a.mini.gatt.getService(MiniBle.SERVICE);
    a.mini.rx=new android.bluetooth.BluetoothGattCharacteristic(MiniBle.RX,android.bluetooth.BluetoothGattCharacteristic.PROPERTY_WRITE,android.bluetooth.BluetoothGattCharacteristic.PERMISSION_WRITE);
    service.addCharacteristic(a.mini.rx);
    a.mini.newest=a.mini.newColors=a.mini.newEffects=a.mini.newRules=a.mini.newLamp=null;
    a.mini.busy=a.mini.awaitingAck=a.mini.writePending=false;a.mini.commands.clear();
    a.mini.suiteAvailable=a.mini.namesAvailable=true;
    firmware(2160078);classic(1);
  }
  @After public void close(){
    if(screen!=null)screen.close();
    a.mini.ready=false;a.mini.detachByUser();a.finish();controller.pause().stop().destroy();
  }
  void firmware(int release){a.mini.firmwareVersion="BrainRing_Arena_0.7.9_OTA2_LOCAL_"+release;}
  void board(int phase){int[] b=new int[17];b[0]=phase;a.mini.boardSnapshot=b;a.game.phase=phase;}
  void classic(int points){a.game.points=points;a.game.seconds=30;a.game.attemptLimit=1;board(Game.READING);}
  void scenario(){a.game.points=a.game.seconds=a.game.attemptLimit=0;a.game.useQueue=false;board(Game.READING);assertTrue(a.gameHub.scenario());}
  void idle(long ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS);}
  void answer(int action,int state,int result,int error,int session){
    FirmwareBleLink l=a.mini.ota;assertNotNull("expected action "+action,l);
    assertEquals(GameLane.OPERATION,l.sent[1]&255);assertEquals(action,l.sent[4]);
    assertEquals(action==GameLane.REPORT?0:GAME,FirmwareFile.word(l.sent,5));
    byte[] b=OtaCommandJournalTest.status(0,0,state);b[4]=(byte)error;b[8]=(byte)result;FirmwareFile.word(b,9,session);
    OtaCommandJournalTest.respondFrame(a,GameLane.OPERATION,b);
  }
  String why(){return " inflight="+java.util.Arrays.toString(a.mini.inFlight)+" cmds="+a.mini.commands.size()+" busy="+a.mini.busy+" pend="+a.mini.pendingChanges()+" recv="+a.mini.receivingSettings()+" ota="+a.mini.ota+" conn="+a.mini.connected()+" open="+GameLane.open(a)+" phase="+a.game.phase+" own="+a.gameHub.owner()+" closed="+screen.closed+" panel="+screen.canOpenPanel()+" key="+screen.connectionKey+"/"+screen.key()+" plan="+screen.plannedLamp()+" new="+screen.appNew();}
  AlertDialog lampCard(){
    screen=new SoftwareUpdateScreen(a);screen.open(false);
    screen.connectionKey=screen.key();screen.installed=PhoneOtaCatalog.installed(a.mini.firmwareVersion);
    screen.latest=2160099;screen.mode=SoftwareUpdateScreen.AVAILABLE;screen.appChecked=true;a.otaNotice.appCatalogueChecked=true;screen.render();
    screen.componentPanel(1);return screen.childDialog;
  }

  @Test public void oneButtonEndsTheScenarioAndThenStartsTheUpdate(){
    scenario();AlertDialog card=lampCard();
    assertEquals(GameLane.END_AND_UPDATE,card.getButton(-1).getText().toString());
    card.getButton(-1).performClick();idle(0);
    OtaCommandJournalTest.respond(a,16,0,0,0xe1);
    answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME);
    answer(GameLane.FINISH,GameLane.RUNNING,0,11,GAME);idle(400);          // lamp is saving: ask again
    answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME);
    answer(GameLane.FINISH,GameLane.RUNNING|GameLane.WORKING,0,0,GAME);idle(400);
    answer(GameLane.REPORT,GameLane.SAVING,0,0,GAME);idle(400);
    answer(GameLane.REPORT,GameLane.FINISHED,0,0,GAME);
    assertFalse("nothing is updated before the game is closed",a.otaNotice.manual.active());
    answer(GameLane.CLOSE,GameLane.FINISHED|GameLane.WORKING,0,0,GAME);idle(400);
    answer(GameLane.REPORT,GameLane.NONE,0,0,0);
    assertNull(a.mini.ota);assertFalse(a.otaNotice.manual.active());
    // The lamp is read again after the close: the screen sees it gone for a while.
    a.mini.ready=false;screen.latest=0;screen.mode=SoftwareUpdateScreen.DISCONNECTED;idle(600);
    assertFalse(a.otaNotice.manual.active());
    classic(1);a.mini.ready=true;idle(600);
    assertTrue("the approved update starts by itself: "+ShadowToast.getTextOfLatestToast()+why(),a.otaNotice.manual.active());
    assertEquals(2160099,a.otaNotice.manual.lampTarget);
  }
  @Test public void anotherGameIsNeverClosed(){
    scenario();lampCard().getButton(-1).performClick();idle(0);
    OtaCommandJournalTest.respond(a,16,0,0,0xe1);
    answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME);
    answer(GameLane.FINISH,GameLane.RUNNING,0,12,GAME+2);idle(400);
    answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME+2);
    assertNull(a.mini.ota);assertFalse(a.otaNotice.manual.active());
    assertTrue(ShadowToast.getTextOfLatestToast().contains("інша гра"));
  }
  @Test public void gameThatStartsBehindTheDialogIsNotEndedByAnOrdinaryUpdateButton(){
    AlertDialog card=lampCard();assertEquals("Оновити",card.getButton(-1).getText().toString());
    scenario();card.getButton(-1).performClick();idle(0);
    assertNull(a.mini.ota);assertFalse(a.otaNotice.manual.active());
    assertTrue(ShadowToast.getTextOfLatestToast().contains("почалася гра"));
  }
  @Test public void openClassicQuestionEndsThroughTheOrdinaryCommand(){
    board(Game.WON);a.game.winner=0;
    lampCard().getButton(-1).performClick();idle(0);
    byte[] sent=a.mini.inFlight;assertEquals(0x55,sent[0]&255);assertEquals(5,sent[2]);
    assertFalse(a.otaNotice.manual.active());
    int seq=a.mini.lastSent;a.mini.notifyAck(new byte[]{0x41,4,(byte)seq,(byte)(seq>>8)});a.mini.writePending=a.mini.busy=false;board(Game.GAME_OVER);idle(300);
    assertTrue(ShadowToast.getTextOfLatestToast()+why(),a.otaNotice.manual.active());
  }
  @Test public void olderLampWithoutWifiExplainsWhatToDoAndForgetsTheWish(){
    firmware(2160077);scenario();a.mini.lampNetwork.known=true;a.mini.lampNetwork.observedAt=a.now();
    lampCard().getButton(-1).performClick();idle(0);
    assertNull("old lamps have no such operation",a.mini.ota);
    AlertDialog help=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(Shadows.shadowOf(help).getMessage().toString().contains("Щоб завершити гру з телефону"));
    help.dismiss();idle(0);assertFalse(a.otaNotice.manual.active());assertFalse(a.remote.ending());
  }

  // ---- rules
  void rulesPage(){a.page=2;a.settingsSection=0;a.draftLoaded=false;a.build();}
  @Test public void rulesSavedDuringAGameGoToTheLampWhenItEnds(){
    a.game.wrongPenalty=2;ControllerRulesDraft.rememberClassic(a);
    scenario();a.game.wrongPenalty=0;rulesPage();
    assertTrue(a.ruleInputs[0].isEnabled());
    assertEquals("the fields show the classic rules, not the scenario's zeros","30",a.ruleInputs[0].getText().toString());
    a.ruleInputs[0].setText("47");assertTrue(a.rulesSave.isEnabled());a.rulesSave.performClick();idle(0);
    assertFalse("nothing reaches the lamp yet",a.mini.pendingChanges());assertTrue(ControllerRulesDraft.deferred(a));
    assertTrue(a.settingsScreen.savedForLater());a.render();assertFalse(a.mini.pendingChanges());
    // The laptop may have changed another classic rule meanwhile: only the edited one is ours.
    classic(3);a.game.wrongPenalty=5;a.render();
    assertTrue(a.mini.pendingChanges());assertFalse(ControllerRulesDraft.deferred(a));
    byte[] effects=a.mini.inFlight,rules=a.mini.newRules;
    assertEquals(0x46,effects[0]&255);assertEquals(47,effects[15]&255);
    assertEquals(3,rules[5]);assertEquals(5,rules[6]);
  }
  @Test public void rulesSavedDuringAQuestionWaitOnlyForThatQuestion(){
    board(Game.WON);a.game.winner=0;rulesPage();a.ruleInputs[2].setText("4");
    assertTrue(a.applyRules());assertFalse(a.mini.pendingChanges());
    a.selectPage(0);assertEquals("a saved wish needs no second question on the way out",0,a.page);
    a.game.winner=-1;board(Game.DONE);a.render();
    assertTrue(a.mini.pendingChanges());assertEquals(4,a.mini.newRules[5]);
  }

  // ---- teams
  @Test public void teamJoinsAndLeavesDuringAScenario(){
    scenario();a.selectPage(1);a.build();
    View add=ActivitySmokeTest.findText(a.root,"+ Додати команду");assertTrue(add.isEnabled());add.performClick();
    OtaCommandJournalTest.respond(a,16,0,0,0xe1);
    answer(GameLane.REPORT,GameLane.RUNNING,1,0,GAME);                     // an older failure is not this one's
    answer(GameLane.TEAM_ADD,GameLane.RUNNING|GameLane.WORKING,0,0,GAME);idle(400);
    answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME);
    assertNull(a.mini.ota);assertFalse(a.teamScreen.pending());
    String[] problem={""};
    GameLane.team(a,GameLane.TEAM_ACTIVE,2,true,p->problem[0]=p);
    OtaCommandJournalTest.respond(a,16,0,0,0xe1);answer(GameLane.REPORT,GameLane.RUNNING,0,0,GAME);
    assertEquals(2,a.mini.ota.sent[9]);assertEquals(1,a.mini.ota.sent[10]);
    answer(GameLane.TEAM_ACTIVE,GameLane.RUNNING|GameLane.WORKING,0,0,GAME);idle(400);
    answer(GameLane.REPORT,GameLane.RUNNING,GameLane.REFUSED,0,GAME);
    assertTrue(problem[0].contains("Кнопки зараз відкриті"));
  }
  @Test public void olderLampSaysWhereTheRosterCanBeChanged(){
    firmware(2160077);scenario();a.selectPage(1);a.build();
    assertFalse(ActivitySmokeTest.findText(a.root,"+ Додати команду").isEnabled());
    java.util.ArrayList<View> found=new java.util.ArrayList<>();a.root.findViewsWithText(found,"оновіть лампу",View.FIND_VIEWS_WITH_TEXT);
    assertFalse(found.isEmpty());
  }
}
