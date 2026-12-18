package com.quizbuzzer.kolyademo;
import static org.junit.Assert.*;
import org.junit.Test;import org.junit.runner.RunWith;import org.robolectric.RobolectricTestRunner;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={35,37},qualifiers="w360dp-h800dp-mdpi",shadows=BleGameRoundEvidenceTest.SubscribeShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class BleGameReadinessTest {
 @Test public void genuinePressInNewBoardBeforeUiHydratedMustUseNewQuestion(){
  ActivityController<MainActivity> c=BleGameRoundEvidenceTest.open();MainActivity a=c.get();
  try {
    BleGameRoundEvidenceTest.Peer p=new BleGameRoundEvidenceTest.Peer(a);MiniBle m=p.m;
    a.gameHub.chooseButtons();assertEquals(38,a.game.round);
    m.refreshSettings();p.reply(p.tx,BleGameRoundEvidenceTest.scoped(39,5,101));
    assertFalse(m.ready);assertEquals(39,m.boardSnapshot[18]);assertEquals(38,a.game.round);
    byte[] buzz={0x50,4,42,0,0,1,5,12};p.send(buzz);p.send(buzz);
    assertEquals("old question must not receive the new question’s false start",0,a.game.falseStarts[0]);
    Game rules=new Game();rules.points=5;byte[][] rest={MiniPacket.colors(rules),MiniPacket.effects(rules,new LedSettings()),MiniPacket.rules(rules,new LedSettings()),BleGameRoundEvidenceTest.scores(39,11),new LightSettings().packet()};
    for(int i=1;i<=5;i++)p.reply(p.service.getCharacteristic(m.readIds[i]),rest[i-1]);
    assertTrue(m.ready);assertEquals(39,a.game.round);assertEquals(11,a.game.scores[0]);
    assertEquals("live penalty belongs to the hydrated question and arrives once",1,a.game.falseStarts[0]);
    assertEquals(1,a.game.history.stream().filter(x->x.contains("фальстарт")).count());
    String e=a.game.history.stream().filter(x->x.contains("фальстарт")).findFirst().orElse("missing");
    a.goPage(3);assertNotNull(ActivitySmokeTest.findText(a.root,e));
    assertTrue("Actual journal: "+e,e.contains("Питання 39 ·"));
   } finally {a.finish();c.pause().stop().destroy();}
 }

 @Test public void aPressOvertakenByAnotherQuestionRemainsInTheOldJournalWithoutPenalizingTheNewRound(){
  ActivityController<MainActivity> c=BleGameRoundEvidenceTest.open();MainActivity a=c.get();
  try {
   BleGameRoundEvidenceTest.Peer p=new BleGameRoundEvidenceTest.Peer(a);MiniBle m=p.m;
   a.gameHub.chooseButtons();m.refreshSettings();p.reply(p.tx,BleGameRoundEvidenceTest.scoped(38,4,100));
   byte[] buzz={0x50,4,47,0,0,1,4,12};p.send(buzz);p.send(buzz);
   assertFalse(m.ready);assertEquals("resync is not a live UI phase",0,a.game.falseStarts[0]);
   p.send(BleGameRoundEvidenceTest.scoped(39,5,101));
   Game rules=new Game();rules.points=5;byte[][] rest={MiniPacket.colors(rules),MiniPacket.effects(rules,new LedSettings()),
      MiniPacket.rules(rules,new LedSettings()),BleGameRoundEvidenceTest.scores(39,11),new LightSettings().packet()};
   for(int j=1;j<=5;j++)p.reply(p.service.getCharacteristic(m.readIds[j]),rest[j-1]);
   assertTrue(m.ready);assertEquals(39,a.game.round);assertEquals(11,a.game.scores[0]);
   assertEquals("old press not replayed into the live round",0,a.game.falseStarts[0]);
   assertEquals(1,a.game.history.stream().filter(x->x.contains("фальстарт")).count());
   String entry=a.game.history.stream().filter(x->x.contains("фальстарт")).findFirst().get();
   a.goPage(3);assertNotNull(ActivitySmokeTest.findText(a.root,entry));assertTrue(entry,entry.contains("Питання 38 ·"));
  }finally {a.finish();c.pause().stop().destroy();}
 }
}
