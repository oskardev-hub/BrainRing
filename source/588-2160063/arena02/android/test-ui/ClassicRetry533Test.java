package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.bluetooth.*;
import android.os.Looper;
import android.view.View;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class ClassicRetry533Test {
  ActivityController<MainActivity> controller;MainActivity a;QuizGameScreen screen;
  @Before public void setup(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.otaNotice.stop();screen=new QuizGameScreen(a);}
  @After public void close(){a.mini.detachByUser();a.finish();controller.pause().stop().destroy();}
  int[] board(){return new int[]{Game.READING,0,9,48,0,100,1,0,45,255,255,255,255,0,0,0,0,41,9};}
  void connected(){OtaCommandJournalTest.connect(a);a.remoteMode=true;a.localMode=false;a.controllerLampMode=false;a.mini.busy=true;
    a.game.round=9;a.game.points=1;a.game.externalControl=true;a.mini.boardSnapshot=board();a.mini.readIds[0]=MiniBle.SCOPED_TX;}
  @Test public void retryRequiresTheAdvertisedSafeSemantics(){
    connected();assertFalse(screen.canRetry());a.mini.classicRetryCapability=true;assertTrue(screen.canRetry());
    a.game.points=0;assertFalse("Arena uses its own question controls",screen.canRetry());
    a.game.points=1;a.mini.disconnect();assertFalse(a.mini.classicRetryCapability);assertFalse(screen.canRetry());
  }
  @Test public void controllerRetryUsesTheDisplayedScopedQuestionWithoutLocalReset(){
    connected();a.mini.classicRetryCapability=true;a.game.scores[0]=12;a.game.rejected[0]=true;screen.confirmRetry();
    ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(1,a.mini.commands.size());byte[] command=a.mini.commands.peekFirst();
    assertEquals(0x55,command[0]&255);assertEquals(1,command[2]&255);assertEquals(1,command[13]&255);
    assertEquals(41,FirmwareFile.word(command,7));assertEquals(9,command[11]&255);
    assertEquals(12,a.game.scores[0]);assertTrue(a.game.rejected[0]);
  }
  @Test public void sameQuestionNewRevisionInvalidatesAnOpenRetryConfirmation(){
    connected();a.mini.classicRetryCapability=true;screen.confirmRetry();a.mini.boardSnapshot[17]++;
    ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void blockedRehearsalOffersExplicitRetryAndPreservesPenalties(){
    a.localMode=true;a.game.externalControl=false;a.game.falseStartBlock=a.game.falseStartPoint=true;
    a.game.question="Довге українське питання";for(int i=0;i<4;i++){a.game.press(i,10+i);a.game.release(i,20+i);}a.build();
    assertEquals(Game.READING,a.game.phase);assertEquals(View.VISIBLE,a.hint.getVisibility());assertTrue(a.hint.getText().toString().contains("Немає доступних команд"));
    a.primary.performClick();assertEquals(1,a.game.round);assertEquals(Game.READING,a.game.phase);
    screen.confirmRetry();ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(1,a.game.round);assertEquals(-1,a.game.scores[0]);assertEquals("Довге українське питання",a.game.question);assertTrue(a.game.anyEligible());
  }
  byte[] legacy(int phase,int winner){byte[] value=new byte[20];value[0]=0x54;value[1]=4;value[2]=(byte)phase;value[3]=(byte)winner;
    value[4]=9;value[5]=15;value[6]=48;value[9]=100;value[10]=1;value[13]=45;for(int i=14;i<18;i++)value[i]=(byte)255;return value;}
  @Test public void delayedHydrationReadCannotReplaceTheNewerLivePhase(){
    OtaCommandJournalTest.connect(a);MiniBle mini=a.mini;mini.readIds[0]=MiniBle.TX;mini.readStage=0;
    BluetoothGattService service=mini.gatt.getService(MiniBle.SERVICE);
    BluetoothGattCharacteristic tx=new BluetoothGattCharacteristic(MiniBle.TX,BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ);
    service.addCharacteristic(tx);ReflectionHelpers.setField(tx,"mService",service);
    mini.requestRead(mini.gatt);assertTrue(mini.readGate.pending());
    mini.notifyAck(legacy(Game.WON,2));assertEquals(Game.WON,a.game.phase);
    mini.callbacks.onCharacteristicRead(mini.gatt,tx,legacy(Game.READING,0),0);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(Game.WON,mini.boardSnapshot[0]);assertEquals(Game.WON,a.game.phase);assertEquals(1,a.game.winner);
  }
  @Test public void extendedEligibilityMustBeCompleteAndBelongToThisRevision(){
    TeamRosterState roster=new TeamRosterState();int[] board=board();roster.observeSnapshot(board);
    for(int i=0;i<5;i++){byte[] row=MiniPacket.packet(0x70,0);row[2]=(byte)i;row[3]=6;row[4]=1;row[6]=(byte)255;row[12]=9;MiniPacket.checksum(row);roster.receive(row);}
    assertFalse(roster.confirmedNoEligible(board,6));
    byte[] last=MiniPacket.packet(0x70,0);last[2]=5;last[3]=6;last[4]=3;last[6]=(byte)255;last[12]=9;MiniPacket.checksum(last);roster.receive(last);
    assertFalse("team beyond the first four remains eligible",roster.confirmedNoEligible(board,6));
    last[4]=1;MiniPacket.checksum(last);roster.receive(last);assertTrue(roster.confirmedNoEligible(board,6));
    board[17]++;roster.observeSnapshot(board);assertFalse("retry invalidates old per-team admission",roster.confirmedNoEligible(board,6));
  }
  @Test public void longTeamNamesUseTheAdvertisedLimitAndWholeUnicodeCharacters(){
    a.mini.ready=true;a.mini.namesAvailable=true;
    String longName=String.join("",java.util.Collections.nCopies(40,"Ї"));
    assertFalse(a.mini.canSaveName(0,longName));a.mini.teamNameCodepoints=40;assertTrue(a.mini.canSaveName(0,longName));
    TeamNameFilter filter=new TeamNameFilter(40);android.text.Spanned empty=new android.text.SpannedString("");
    assertNull(filter.filter(longName,0,longName.length(),empty,0,0));
    String emoji=String.join("",java.util.Collections.nCopies(25,"🌟"));CharSequence accepted=filter.filter(emoji,0,emoji.length(),empty,0,0);
    assertEquals(24,accepted.toString().codePointCount(0,accepted.length()));assertEquals(96,accepted.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
    a.mini.disconnect();assertEquals(24,a.mini.teamNameCodepoints);
  }
}
