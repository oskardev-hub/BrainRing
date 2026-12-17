package com.quizbuzzer.kolyademo;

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
@Config(sdk={23,32,35,37}, qualifiers="w412dp-h840dp-mdpi", shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class ClassicCarryoverTest {
  ActivityController<MainActivity> controller;
  MainActivity a;
  static final int[] SCORES={600,300,400,400};

  @Before public void setup() {
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=controller.get(); a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);
    a.mini.busy=true; a.mini.readIds[0]=MiniBle.SCOPED_TX;
    a.mini.connectionGeneration++;
    a.mini.listener.sessionReset();
    a.gameHub.chooseButtons();
    a.build();
  }
  @After public void stop() {
    a.mini.detachByUser(); a.finish(); controller.pause().stop().destroy();
  }

  void rules(int points) {
    Game rules=new Game(); rules.points=points;
    a.mini.listener.settings(MiniPacket.rules(rules));
  }

  void scores(int... points) {
    byte[] scores=MiniPacket.packet(0x73,0); scores[18]=1;
    for(int i=0;i<4;i++) FirmwareFile.word(scores,2+i*4,points[i]);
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

  void team(int i,int phase,int flags) {
    byte[] p=MiniPacket.packet(0x70,0);
    p[2]=(byte)i; p[3]=4; p[4]=(byte)flags; p[6]=(byte)255; p[9]=(byte)128;
    p[12]=1; p[13]=(byte)phase; p[18]=1;
    FirmwareFile.word(p,14,SCORES[i]); MiniPacket.checksum(p); a.mini.notifyAck(p);
  }

  TextView action() { return ReflectionHelpers.getField(a.gameHub,"liveAction"); }
  TextView hint() { return ReflectionHelpers.getField(a.gameHub,"liveHint"); }
  void openingClassic() {
    rules(1);status(Game.READING,0,15,96);
  }

  @Test public void closingScenarioOffersScoreReviewWithoutStartingOrResetting() {
    rules(0);scores(SCORES);status(Game.DONE,5,0,41);team(0,Game.DONE,0xf1);
    a.gameHub.backToChooser();
    assertTrue(a.dashboardReady);
    openingClassic();team(0,Game.READING,0x83);
    assertFalse(a.dashboardReady);
    assertNotNull(ActivitySmokeTest.findText(a.root,"Лише кнопки"));
    assertEquals("До рахунку",action().getText().toString());
    assertEquals("На лампі залишилися бали. Перед новою грою перевірте рахунок.",hint().getText().toString());
    assertEquals(1,a.game.round);assertArrayEquals(SCORES,java.util.Arrays.copyOf(a.game.scores,4));
    assertTrue(a.mini.commands.isEmpty());
    action().performClick();
    assertTrue(a.dashboardReady);
    assertEquals("Відкрити кнопки",a.primary.getText().toString());
    assertEquals(GameHub.RETAINED_SCORE_HINT,a.hint.getText().toString());
    assertArrayEquals(SCORES,java.util.Arrays.copyOf(a.game.scores,4));
    assertEquals("The gate remains closed after navigation",Game.READING,a.game.phase);
    assertTrue("Navigation does not send a lamp command",a.mini.commands.isEmpty());
  }

  @Test public void coldEntryWaitsForTheLampAndUpdatesTheSameFocusedAction() {
    // Start with a previous phone cache, before any score report from this kit.
    a.game.scores[0]=103;
    a.gameHub.backToChooser();openingClassic();
    TextView current=action();View page=a.mainScroll;
    current.setFocusableInTouchMode(true);assertTrue(current.requestFocus());
    assertEquals("Почати",current.getText().toString());
    scores(0,0,-2,0);
    assertSame(current,action());assertSame(page,a.mainScroll);assertTrue(current.isFocused());
    assertEquals("До рахунку",current.getText().toString());
    scores(0,0,0,0);
    assertEquals("Почати",current.getText().toString());
    assertSame(current,action());assertTrue(current.isFocused());
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void legacyScoreFromTheCurrentLinkIsNotEvidenceForANewLink() {
    a.gameHub.backToChooser();openingClassic();
    byte[] legacy=MiniPacket.packet(0x53,0);legacy[2]=17;legacy[10]=1;MiniPacket.checksum(legacy);
    a.mini.listener.settings(legacy);
    assertEquals(17,a.game.scores[0]);
    assertEquals("До рахунку",action().getText().toString());
    a.mini.connectionGeneration++;a.mini.listener.sessionReset();
    openingClassic();
    assertEquals("The old phone model still keeps the points",17,a.game.scores[0]);
    assertEquals("Почати",action().getText().toString());
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void anOpenQuestionOrLaterRoundRetainsItsResumeAction() {
    a.gameHub.backToChooser();openingClassic();scores(SCORES);
    assertEquals("До рахунку",action().getText().toString());
    statusAt(Game.OPEN,0,15,97,1,1);
    assertEquals("Продовжити",action().getText().toString());
    statusAt(Game.READING,0,15,98,2,2);
    assertEquals("Продовжити",action().getText().toString());
    assertArrayEquals(SCORES,java.util.Arrays.copyOf(a.game.scores,4));
    assertTrue(a.mini.commands.isEmpty());
  }
}
