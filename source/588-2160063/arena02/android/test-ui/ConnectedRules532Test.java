package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ConnectedRules532Test {
  ActivityController<MainActivity> controller;MainActivity a;Game before;
  @Before public void setup(){
    StartupUi.stillClock();
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);
    BluetoothGattService service=a.mini.gatt.getService(MiniBle.SERVICE);
    a.mini.rx=new BluetoothGattCharacteristic(MiniBle.RX,BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_WRITE);
    service.addCharacteristic(a.mini.rx);
    a.mini.foregroundAllowed=true;a.mini.busy=false;a.game.externalControl=true;
    a.game.phase=Game.READING;a.game.seconds=30;a.game.points=1;
    a.page=2;a.settingsSection=0;a.draftLoaded=false;a.build();before=a.game.detachedCopy();
    assertTrue(a.save(true));
  }
  @After public void cleanup(){if(a!=null){a.mini.ready=false;a.finish();controller.pause().stop().destroy();}}
  void edit(){a.ruleInputs[0].setText("47");a.ruleInputs[2].setText("2");assertTrue(a.draftDirty());}
  void finishAtt(){a.mini.writePending=false;a.mini.busy=false;}
  void ack(){
    assertTrue(a.mini.awaitingAck);int seq=a.mini.lastSent;
    a.mini.notifyAck(new byte[]{0x41,4,(byte)seq,(byte)(seq>>8)});finishAtt();
  }
  void readback(Game source){
    a.mini.hydrating=true;
    a.mini.listener.settings(MiniPacket.effects(source,a.led));
    a.mini.listener.settings(MiniPacket.rules(source,a.led));
    a.mini.hydrating=false;
  }
  void reject(int reason){
    assertTrue(a.mini.awaitingAck);int seq=a.mini.lastSent;
    a.mini.notifyAck(new byte[]{0x45,4,(byte)seq,(byte)(seq>>8),(byte)reason});
  }
  @Test public void storageNackKeepsAuthoritativeGameAndSeparateDraft()throws Exception{
    String mirror=a.getSharedPreferences("demo",0).getString("game","");edit();assertTrue(a.applyRules());
    assertEquals(30,a.game.seconds);assertEquals(1,a.game.points);assertTrue(a.draftDirty());
    assertEquals(mirror,a.getSharedPreferences("demo",0).getString("game",""));
    assertEquals(0x46,a.mini.inFlight[0]&255);reject(2);
    assertFalse(a.mini.pendingChanges());assertTrue(a.mini.refreshAfterWrite);
    assertEquals(30,a.game.seconds);assertEquals(47,a.dSeconds);assertTrue(ControllerRulesDraft.pending(a));
    assertFalse("do not retry before the old ATT callback",a.applyRules());
    finishAtt();a.mini.ready=true;readback(before);
    assertEquals(30,a.game.seconds);assertEquals(1,a.game.points);assertEquals(47,a.dSeconds);assertEquals(2,a.dPoints);
    assertTrue(a.draftDirty());assertTrue(ControllerRulesDraft.pending(a));
    assertEquals(30,GameCodec.decode(a.getSharedPreferences("demo",0).getString("game",""),a.now()).seconds);
  }
  @Test public void acknowledgementAloneDoesNotPublishUntilAuthoritativeReadback(){
    edit();assertTrue(a.applyRules());assertEquals(0x46,a.mini.inFlight[0]&255);ack();
    a.mini.lastWrite=0;assertTrue(a.mini.flush());assertEquals(0x47,a.mini.inFlight[0]&255);ack();
    assertFalse(a.mini.pendingChanges());assertEquals(30,a.game.seconds);assertEquals(1,a.game.points);
    assertTrue(ControllerRulesDraft.pending(a));
    Game applied=before.detachedCopy();applied.seconds=47;applied.points=2;readback(applied);
    assertEquals(47,a.game.seconds);assertEquals(2,a.game.points);assertFalse(a.draftDirty());assertFalse(ControllerRulesDraft.pending(a));
  }
  @Test public void explicitRetryCanResendTheSamePreviouslyRejectedRulePayload(){
    edit();assertTrue(a.applyRules());byte[] rejected=a.mini.inFlight.clone();reject(1);
    assertArrayEquals(rejected,a.mini.lastRejectedBody);finishAtt();a.mini.ready=true;a.mini.refreshAfterWrite=false;
    readback(before);a.mini.lastWrite=0;
    assertTrue(a.applyRules());assertNull(a.mini.lastRejectedBody);
    assertArrayEquals(rejected,a.mini.inFlight);assertTrue(a.mini.awaitingAck);
    assertEquals(30,a.game.seconds);assertEquals(47,a.dSeconds);
  }
  @Test public void hydrationRestoresOnlyTheDraftForThisController(){
    edit();assertTrue(a.applyRules());reject(2);finishAtt();a.mini.ready=true;
    a.draftLoaded=false;readback(before);
    assertEquals(30,a.game.seconds);assertEquals(47,a.dSeconds);assertTrue(ControllerRulesDraft.pending(a));
    a.mini.retryDevice=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(OtaCommandJournalTest.B);
    Game other=before.detachedCopy();other.seconds=11;other.points=3;readback(other);
    assertEquals(11,a.game.seconds);assertEquals(11,a.dSeconds);assertEquals(3,a.dPoints);
    assertFalse(ControllerRulesDraft.pending(a));assertFalse(a.getSharedPreferences("demo",0).contains(ControllerRulesDraft.ADDRESS));
  }
  @Test public void activityReplacementRestoresTheDraftWithoutAutomaticallyReplayingIt(){
    edit();assertTrue(a.applyRules());reject(2);finishAtt();a.mini.ready=false;
    a.finish();controller.pause().stop().destroy();
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);a.page=2;a.settingsSection=0;readback(before);a.build();
    assertEquals(30,a.game.seconds);assertEquals(1,a.game.points);
    assertEquals(47,a.dSeconds);assertEquals(2,a.dPoints);assertTrue(a.draftDirty());assertTrue(ControllerRulesDraft.pending(a));
    assertNull(a.mini.newEffects);assertNull(a.mini.newRules);assertFalse(a.mini.awaitingAck);
  }
  @Test public void failedDraftCommitRestoresAlreadyChangedAndroidPreferenceCache(){
    SharedPreferences original=a.getSharedPreferences("demo",0);Game first=before.detachedCopy();first.seconds=38;
    assertTrue(ControllerRulesDraft.save(original,OtaCommandJournalTest.A,first));String saved=original.getString(ControllerRulesDraft.VALUE,"");
    SharedPreferences failing=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(proxy,method,args)->{
      Object value=method.invoke(original,args);if(!method.getName().equals("edit"))return value;
      SharedPreferences.Editor edit=(SharedPreferences.Editor)value;
      return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(p,m,v)->{
        if(m.getName().equals("commit")){edit.apply();return false;}
        Object result=m.invoke(edit,v);return result==edit?p:result;
      });
    });
    Game replacement=before.detachedCopy();replacement.seconds=47;
    assertFalse(ControllerRulesDraft.save(failing,OtaCommandJournalTest.B,replacement));
    assertEquals(saved,original.getString(ControllerRulesDraft.VALUE,""));assertEquals(OtaCommandJournalTest.A,original.getString(ControllerRulesDraft.ADDRESS,""));
    assertTrue(original.getBoolean(ControllerRulesDraft.PENDING,false));assertEquals(30,a.game.seconds);
  }
  android.app.AlertDialog questionLimit(){
    a.page=0;a.gameHub.chooseButtons();assertNotNull(a.questionLimit);a.questionLimit.performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(dialog.isShowing());
    ActivitySmokeTest.findEdit(dialog.getWindow().getDecorView()).setText("12");return dialog;
  }
  @Test public void dashboardLimitUsesTheSameReadbackAndNackContract(){
    android.app.AlertDialog dialog=questionLimit();dialog.getButton(-1).performClick();
    assertFalse(dialog.isShowing());assertEquals(0,a.game.maxQuestions);assertEquals(12,a.dQuestions);
    assertEquals(12,(a.mini.newRules[7]&255)|((a.mini.newRules[8]&255)<<8));
    assertNull(a.mini.newLamp);assertNull(a.mini.newColors);assertNull(a.mini.newest);
    reject(2);finishAtt();a.mini.ready=true;readback(before);
    assertEquals(0,a.game.maxQuestions);assertEquals(12,a.dQuestions);assertTrue(a.draftDirty());assertTrue(ControllerRulesDraft.pending(a));
  }
  @Test public void dashboardConfirmationCannotWriteAnotherController(){
    android.app.AlertDialog dialog=questionLimit();BluetoothGatt prior=a.mini.gatt;
    a.mini.gatt=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(OtaCommandJournalTest.B).connectGatt(a,false,new BluetoothGattCallback(){});prior.close();
    dialog.getButton(-1).performClick();assertTrue(dialog.isShowing());assertEquals(0,a.game.maxQuestions);
    assertNull(a.mini.newRules);assertFalse(ControllerRulesDraft.pending(a));
  }
  @Test public void newMatchCannotOvertakeAPendingRulesTransaction(){
    a.game.phase=Game.GAME_OVER;a.remoteMode=true;edit();assertTrue(a.applyRules());int seq=a.mini.lastSent;
    a.resetGame(false);a.resetGame(true);
    assertEquals(Game.GAME_OVER,a.game.phase);assertEquals(seq,a.mini.lastSent);assertTrue(a.mini.commands.isEmpty());
    assertEquals(30,a.game.seconds);assertTrue(a.mini.pendingChanges());
  }
}
