package com.quizbuzzer.kolyademo;
import android.animation.ValueAnimator;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Motion415Test{
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void setup()throws Exception{Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);java.lang.reflect.Method scale=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);scale.setAccessible(true);scale.invoke(null,1f);c=Robolectric.buildActivity(MainActivity.class).setup().visible();a=c.get();}
 @After public void finish(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void pageContentKeepsItsPositionDuringNavigation(){
  a.goPage(2);assertStatic(a.body);a.goPage(1);assertStatic(a.body);
 }
 @Test public void pressingButtonsNeverChangesScale(){View v=new LinearLayout(a);Motion.press(v);assertNull(v.getStateListAnimator());assertEquals(1,v.getScaleX(),.001f);assertEquals(1,v.getScaleY(),.001f);}
 @Test public void navigationFrameTraceIsMonotonicAndNoOvershoot(){a.goPage(2);NavCapsuleDrawable nav=a.navigationBackground;assertNotNull(nav.animator);float prior=nav.position;for(int t=0;t<=Motion.NAV_MS;t+=20){nav.animator.setCurrentPlayTime(t);assertTrue(nav.position>=prior-.001f&&nav.position<=2.001f);System.out.println("NAV FRAME "+t+"ms: "+nav.position);prior=nav.position;}assertEquals(2,nav.position,.001f);nav.finish();}
 @Test public void settingsTabsShowStaticCardsAndDialogs(){
  a.mini.ready=true;
  a.mini.audioAvailable=true;
  a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();
  a.goTo(2,1);
  assertEquals(1,a.settingsSection);
  assertStatic(a.body);
  for(String label:new String[]{"Кнопки команд і ведучого","Wi‑Fi лампи","Світло гри","Індикатори команд","Звуки","MagicQ / Art‑Net","Оновлення"}){
   View item=ActivitySmokeTest.findText(a.body,label);
   assertNotNull(label,item);
   while(!item.isClickable())item=(View)item.getParent();
   item.performClick();
   if(a.softwareUpdates!=null){a.softwareUpdates.close();continue;}
   android.app.AlertDialog dialog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
   assertNotNull(label,dialog);
   assertTrue(label,dialog.isShowing());
   assertEquals(label,R.style.ProductDialogMotion,dialog.getWindow().getAttributes().windowAnimations);
   assertStatic(dialog.getWindow().getDecorView());
   dialog.dismiss();
  }
  View history=ActivitySmokeTest.findText(a.body,"Історія гри");
  while(!history.isClickable())history=(View)history.getParent();
  history.performClick();assertEquals(3,a.page);
  a.onBackPressed();assertEquals(2,a.page);assertEquals(1,a.settingsSection);
 }
 static void assertStatic(View view){
  assertEquals(0,view.getTranslationX(),.001f);assertEquals(0,view.getTranslationY(),.001f);assertEquals(1,view.getAlpha(),.001f);
 }
 @Test public void reducedMotionIsStatic(){Settings.Global.putFloat(a.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,0);a.goPage(2);assertEquals(2,a.navigationBackground.position,.001f);for(int i=0;i<a.body.getChildCount();i++){assertEquals(0,a.body.getChildAt(i).getTranslationX(),.001f);assertEquals(1,a.body.getChildAt(i).getAlpha(),.001f);}ExpressiveProgress p=new ExpressiveProgress(a,"Перевірка");a.body.addView(p);p.busy(true);assertFalse(p.scheduled);assertFalse(p.animateNow());}
 @Test public void rapidNavigationKeepsRealPageAndSelection(){a.goPage(2);a.goPage(1);a.goPage(0);assertEquals(0,a.page);assertEquals(0,a.navigationBackground.selected);Motion.stopTree(a.root);a.navigationBackground.finish();assertEquals(0,a.navigationBackground.position,.001f);assertEquals(1,a.body.getAlpha(),.001f);}
 @Test public void progressStopsWhenHiddenAndDetached(){ExpressiveProgress p=new ExpressiveProgress(a,"Оновлення");a.body.addView(p);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();Object attach=org.robolectric.util.ReflectionHelpers.getField(p,"mAttachInfo");assertNotNull(attach);org.robolectric.util.ReflectionHelpers.setField(attach,"mWindowVisibility",View.VISIBLE);p.busy(true);assertTrue("attached="+p.isAttachedToWindow()+" shown="+p.isShown()+" window="+p.getWindowVisibility()+" enabled="+Motion.enabled(a),p.scheduled);p.busy(false);assertFalse(p.scheduled);assertNull(p.animator);p.busy(true);a.body.removeView(p);assertFalse(p.scheduled);assertNull(p.animator);}
 @Test public void noAnimationResetsControlOpacity(){View v=new LinearLayout(a);v.setAlpha(.6f);Motion.stop(v);assertEquals(.6f,v.getAlpha(),.001f);}
}
