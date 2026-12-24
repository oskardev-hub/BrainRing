package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.content.res.Configuration;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w320dp-h640dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class StrictDesignTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();Configuration q=new Configuration(a.getResources().getConfiguration());q.fontScale=1.8f;a.getResources().updateConfiguration(q,a.getResources().getDisplayMetrics());a.localMode=true;a.game.externalControl=false;}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 void layout(){View parent=(View)a.root.getParent();parent.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));parent.layout(0,0,320,640);}
 void visible(View v){android.graphics.Rect r=new android.graphics.Rect();assertTrue(v.getGlobalVisibleRect(r));assertEquals(v.getHeight(),r.height());assertTrue(v.getHeight()>=48);}
 @Test public void answerVerdictsStayVisibleWhileScoreboardScrolls(){a.game.open(a.now());a.game.press(0,a.now());a.build();layout();visible(a.yes);visible(a.no);a.mainScroll.scrollTo(0,100000);layout();visible(a.yes);visible(a.no);assertTrue(a.mainScroll.getHeight()>100);}
 @Test public void allowAnswersIsReachableBeforeAnyScrolling(){a.build();layout();visible(a.primary);assertSame(a.root,a.primary.getParent());}
 @Test public void settingsTabsStayInOneRowAtLargeFont(){
  a.page=2;a.build();layout();
  LinearLayout navigation=(LinearLayout)a.root.getChildAt(a.root.getChildCount()-1);
  assertEquals(LinearLayout.HORIZONTAL,navigation.getOrientation());
  String[] names={"Гра","Команди","Правила","Пристрої"};
  assertEquals(names.length,navigation.getChildCount());
  for(int i=0;i<names.length;i++){
   View target=navigation.getChildAt(i);
   TextView label=ActivitySmokeTest.findText(target,names[i]);
   assertNotNull(names[i],label);
   assertEquals(names[i],1,label.getLineCount());
   assertTrue(target.isClickable());
   visible(target);
  }
 }
 @Test public void repeatedSettingsTabDoesNotDiscardFocus(){
  a.page=2;a.settingsSection=0;a.build();layout();a.ruleInputs[0].requestFocus();
  View root=a.body;EditText input=a.ruleInputs[0];
  ViewGroup navigation=(ViewGroup)a.root.getChildAt(a.root.getChildCount()-1);
  assertTrue(navigation.getChildAt(2).performClick());
  assertSame(root,a.body);assertSame(input,a.ruleInputs[0]);assertTrue(input.isFocused());
 }
 @Test public void backgroundingPreservesDisabledControlAppearance(){a.page=1;a.game.open(a.now());a.build();TextView add=ActivitySmokeTest.findText(a.root,"+ Додати команду");assertFalse(add.isEnabled());float alpha=add.getAlpha();c.pause();assertEquals(alpha,add.getAlpha(),.001f);c.resume();}
}
