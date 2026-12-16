package com.quizbuzzer.kolyademo;
import android.animation.ValueAnimator;
import android.provider.Settings;
import android.view.View;
import android.app.AlertDialog;
import android.os.Looper;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class FocusContinuityTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start()throws Exception{
 Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);
 java.lang.reflect.Method m=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);m.setAccessible(true);m.invoke(null,1f);
 c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();
 }
 @After public void end(){c.pause().stop().destroy();}
 float radius(View v){return a.sceneFocus.radii.getOrDefault(v,0f);}
 @Test public void noBlurOnOrdinaryPagesOrDialog(){
  AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Test").setMessage("No blur").show();
  Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertEquals(1,a.sceneFocus.modalCount());assertEquals(0,radius(a.root),0);assertEquals(0,radius(a.weather.backdrop),0);
  assertTrue(a.weather.backdrop.obscured);assertEquals(.24f,d.getWindow().getAttributes().dimAmount,.001f);
  d.dismiss();Shadows.shadowOf(Looper.getMainLooper()).idle();assertFalse(a.weather.backdrop.obscured);
 }
 @Test public void shadeReversesWithoutJumping(){
  View v=a.weather.backdrop;
  a.sceneFocus.shade(v,SceneFocus.PAGE_SHADE);
  ValueAnimator up=a.sceneFocus.shadeAnimation;assertNotNull(up);up.setCurrentPlayTime(160);
  float middle=a.sceneFocus.shadeLevel;assertTrue(middle>0&&middle<SceneFocus.PAGE_SHADE);
  a.sceneFocus.shade(v,SceneFocus.PAGE_SHADE);assertSame(up,a.sceneFocus.shadeAnimation);
  a.sceneFocus.shade(v,0);ValueAnimator down=a.sceneFocus.shadeAnimation;assertNotSame(up,down);down.setCurrentPlayTime(0);assertEquals(middle,a.sceneFocus.shadeLevel,.001f);
  down.setCurrentPlayTime(320);assertEquals(0,a.sceneFocus.shadeLevel,.001f);
 }
 @Test public void modalReplacementKeepsWeatherFrozen(){
  AlertDialog first=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("First").setMessage("First").show();
  Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(a.weather.backdrop.obscured);
  first.dismiss();AlertDialog next=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Next").setMessage("Next").show();
  Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertEquals(1,a.sceneFocus.modalCount());assertTrue(a.weather.backdrop.obscured);assertEquals(0,radius(a.root),0);
  next.dismiss();Shadows.shadowOf(Looper.getMainLooper()).idle();assertFalse(a.weather.backdrop.obscured);
 }
}
