package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.content.res.Configuration;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w320dp-h640dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class StrictDesignTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=Robolectric.buildActivity(MainActivity.class).setup();a=c.get();Configuration q=new Configuration(a.getResources().getConfiguration());q.fontScale=1.8f;a.getResources().updateConfiguration(q,a.getResources().getDisplayMetrics());a.localMode=true;a.game.externalControl=false;}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 void layout(){View parent=(View)a.root.getParent();parent.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));parent.layout(0,0,320,640);}
 void visible(View v){android.graphics.Rect r=new android.graphics.Rect();assertTrue(v.getGlobalVisibleRect(r));assertEquals(v.getHeight(),r.height());assertTrue(v.getHeight()>=48);}
 @Test public void answerVerdictsStayVisibleWhileScoreboardScrolls(){a.game.open(a.now());a.game.press(0,a.now());a.build();layout();visible(a.yes);visible(a.no);a.mainScroll.scrollTo(0,100000);layout();visible(a.yes);visible(a.no);assertTrue(a.mainScroll.getHeight()>100);}
 @Test public void allowAnswersIsReachableBeforeAnyScrolling(){a.build();layout();visible(a.primary);assertSame(a.root,a.primary.getParent());}
 @Test public void settingsTabsStayInOneRowAtLargeFont(){a.page=2;a.build();layout();View top=(View)a.root.getParent();java.util.List<TextView> tabs=new java.util.ArrayList<>();for(String n:MainActivity.NAV_LABELS){TextView t=ActivitySmokeTest.findText(top,n);assertNotNull(n,t);tabs.add(t);}ViewGroup row=(ViewGroup)((View)tabs.get(0).getParent()).getParent();for(TextView t:tabs)assertSame(row,((View)t.getParent()).getParent());assertTrue(row instanceof LinearLayout);assertEquals(LinearLayout.HORIZONTAL,((LinearLayout)row).getOrientation());}
 @Test public void repeatedSettingsTabDoesNotDiscardFocus(){a.page=2;a.build();a.ruleInputs[0].requestFocus();View root=a.body;EditText input=a.ruleInputs[0];ActivitySmokeTest.findText(a.root,"Гра").performClick();assertSame(root,a.body);assertSame(input,a.ruleInputs[0]);}
 @Test public void backgroundingPreservesDisabledControlAppearance(){a.page=1;a.localMode=false;a.build();TextView add=ActivitySmokeTest.findText(a.root,"+ Додати команду");assertFalse(add.isEnabled());float alpha=add.getAlpha();c.pause();assertEquals(alpha,add.getAlpha(),.001f);c.resume();}
}
