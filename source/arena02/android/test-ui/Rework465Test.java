package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import android.view.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Rework465Test {
 ActivityController<MainActivity> c; MainActivity a;
 @Before public void setup(){c=Robolectric.buildActivity(MainActivity.class).setup();a=c.get();}
 @After public void finish(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void offlineConnectionVisibleOnEveryPage(){for(int i=0;i<4;i++){a.page=i;a.build();assertEquals(View.VISIBLE,a.headerBadge.getVisibility());assertTrue(a.headerBadge.getText().toString().contains("не підключено"));}}
 @Test public void draftSurvivesGamePhaseChange(){a.localMode=true;a.game.externalControl=false;a.game.newGame();a.page=2;a.settingsSection=0;a.build();a.ruleInputs[0].setText("45");assertTrue(a.draftDirty());assertTrue(a.rulesSave.isEnabled());a.game.open(a.now());a.render();assertEquals(45,a.dSeconds);assertFalse(a.rulesSave.isEnabled());assertFalse(a.ruleInputs[0].isEnabled());a.settingsSection=1;a.build();assertEquals(45,a.dSeconds);a.settingsSection=0;a.build();assertEquals(45,a.dSeconds);assertTrue(a.draftDirty());}
 @Test public void journalUpdatesScoreWithoutNewEvent(){a.page=3;a.build();String before=a.journalStamp;a.game.scores[0]+=10;a.render();assertNotEquals(before,a.journalStamp);android.widget.TextView team=ActivitySmokeTest.findText(a.root,a.game.names[0]);assertNotNull(team);assertNotNull(ActivitySmokeTest.findText((View)team.getParent(),String.valueOf(a.game.scores[0])));}
 @Test public void allDeviceActionsPresent(){a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();a.page=2;a.settingsSection=1;a.build();for(String s:new String[]{"Кнопки команд і ведучого","Wi‑Fi лампи","Світло гри","Індикатори команд","Звуки","MagicQ / Art‑Net","Історія гри","Оновлення"})assertNotNull(s,ActivitySmokeTest.findText(a.root,s));}
}
