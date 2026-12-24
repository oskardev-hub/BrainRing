package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ScreenRefinementTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 TextView described(View v,String description){if(v instanceof TextView&&description.equals(v.getContentDescription()))return (TextView)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){TextView t=described(g.getChildAt(i),description);if(t!=null)return t;}}return null;}
 @Test public void shortcutsAndSteppersOnlyEditDraftUntilSaved(){
  a.localMode=true;a.page=2;a.build();int before=a.game.seconds;
  ActivitySmokeTest.findText(a.root,"45 с").performClick();assertEquals(45,a.dSeconds);assertEquals(before,a.game.seconds);
  TextView plus=described(a.root,"Збільшити: Час на відповідь, с");assertNotNull(plus);plus.performClick();assertEquals(46,a.dSeconds);
  a.ruleInputs[0].setText("300");plus.performClick();assertEquals(300,a.dSeconds);
  a.ruleInputs[0].setText("5");described(a.root,"Зменшити: Час на відповідь, с").performClick();assertEquals(5,a.dSeconds);
  assertTrue(a.applyRules());assertEquals(5,a.game.seconds);
 }
 @Test public void offlineRulesHaveAnActionAndCannotChangeDraft(){
  a.localMode=false;a.mini.ready=false;a.page=2;a.build();assertNull("offline rules are read-only text",a.ruleInputs[0]);
  assertNull(ActivitySmokeTest.findText(a.root,"45 с"));assertNull(described(a.root,"Збільшити: Час на відповідь, с"));
  assertNotNull(ActivitySmokeTest.findText(a.root,a.game.seconds+" с"));
  ActivitySmokeTest.findText(a.root,"Підключити лампу").performClick();assertEquals(0,a.page);
 }
 @Test public void teamSummaryUsesActualActiveCountAndDoesNotResetScores(){
  a.game.resize(6);a.game.active[5]=false;a.game.scores[0]=7;a.page=1;a.build();
  assertNotNull(ActivitySmokeTest.findText(a.root,"5 / 6 у грі"));assertEquals("7",a.liveScores[0].getText().toString());
  a.game.names[0]="Назва команди з довгим текстом";a.build();assertEquals(a.game.names[0],a.liveTeamNames[0].getText().toString());
 }
 @Test public void searchCanBeCancelledWithoutStartingALocalMatch(){
  a.mini.scanning=true;a.build();TextView cancel=ActivitySmokeTest.findText(a.root,"Скасувати пошук");assertNotNull(cancel);cancel.performClick();assertFalse(a.mini.active());assertFalse(a.localMode);
 }
}
