package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;import android.os.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ReworkSessionTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void renderAndSerializationCannotAdvanceTheGame()throws Exception{
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.game.open(a.now());a.game.press(0,a.now());a.game.answerLeft=1;a.game.lastTick=a.now()-1000;a.build();a.render();GameCodec.encode(a.game,a.now());assertEquals(Game.WON,a.game.phase);assertEquals(1,a.game.answerLeft);a.tickSession();assertEquals(Game.EXPIRED,a.game.phase);
 }
 @Test public void incomingNamePreservesFocusedRulesAndScreen(){
  a.localMode=true;a.page=2;a.build();a.ruleInputs[0].setText("47");a.ruleInputs[0].requestFocus();View root=a.root;EditText input=a.ruleInputs[0];byte[] n=new byte[]{0x4e,0,65,66};a.mini.listener.settings(n);assertSame(root,a.root);assertSame(input,a.ruleInputs[0]);assertEquals("47",a.ruleInputs[0].getText().toString());assertEquals("AB",a.game.names[0]);
 }
 @Test public void incomingExtendedNameUpdatesTeamInPlace(){
  a.localMode=true;a.game.resize(32);a.page=1;a.build();View root=a.root;byte[] n=new byte[20];n[0]=0x71;n[1]=4;n[2]=31;n[4]=2;n[5]=65;n[6]=66;MiniPacket.checksum(n);a.mini.listener.settings(n);assertSame(root,a.root);assertEquals("AB",a.liveTeamNames[31].getText().toString());
 }
 @Test public void rehearsalDoesNotOverwriteTheControllerRecoveryCopy(){
  a.game.scores[0]=91;assertTrue(a.save(true));String live=a.getSharedPreferences("demo",0).getString("game","");a.localMode=true;a.game.scores[0]=2;assertTrue(a.save(true));assertEquals(live,a.getSharedPreferences("demo",0).getString("game",""));assertTrue(a.getSharedPreferences("rehearsal",0).getString("game","").contains("\"score\":2"));
 }
 @Test public void asyncWritesAreOrderedAndFlushBeforeLifecycleEnds()throws Exception{
  a.localMode=false;for(int i=0;i<12;i++){a.game.scores[0]=i;assertTrue(a.save(false));}a.game.scores[0]=77;assertTrue(a.save(true));Game restored=GameCodec.decode(a.getSharedPreferences("demo",0).getString("game",""),a.now());assertEquals(77,restored.scores[0]);
 }
 @Test public void hardwareEventsUseAllThirtyTwoTeamNames(){
  a.game.resize(32);a.game.names[31]="Last team";a.recordHardware(31,true,1,12);assertEquals(31,a.game.earlyTeam);assertEquals(1,a.game.falseStarts[31]);assertTrue(a.game.history.get(0).contains("Last team"));
 }
 @Test public void offlineRehearsalHasARealEntryAndAnExit(){
  a.localBackup=a.game;a.localMode=true;a.remoteMode=false;a.game=new Game();a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));assertTrue(a.localMode);assertFalse(a.game.externalControl);assertNotNull(a.primary);a.primary.performClick();assertEquals(Game.OPEN,a.game.phase);a.tap(0);assertEquals(Game.WON,a.game.phase);a.judge(true);assertEquals(1,a.game.scores[0]);ActivitySmokeTest.chooseGameAction(a,"Завершити тренування");assertFalse(a.localMode);
 }
 @Test public void devicePageDoesNotConstructHiddenRuleEditors(){a.page=2;a.settingsSection=1;a.build();for(EditText input:a.ruleInputs)assertNull(input);assertNotNull(ActivitySmokeTest.findText(a.root,"Оновлення"));}
}
