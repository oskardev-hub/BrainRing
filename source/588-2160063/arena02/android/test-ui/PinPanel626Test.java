package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class PinPanel626Test {
 @Test public void pinSettingsInline()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=c.get();
  try{
   android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
   a.goTo(2,1);HelpPreviewTest.shadowIdle();
   View row=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
   while(!row.isClickable())row=(View)row.getParent();
   assertTrue(row.performClick());HelpPreviewTest.shadowIdle();
   UsbPinPanel p=a.pinPanel;assertNotNull(p);
   HelpPreviewTest shot=new HelpPreviewTest(); View w=(View)a.root.getParent();
   shot.capture(w,"pin-start",412,915);
   a.mainScroll.scrollTo(0,10000);shot.capture(w,"pin-start",412,915);
   p.display("READY");assertTrue(ActivitySmokeTest.findText(p.panel,"Змінити PIN").performClick());
   HelpPreviewTest.shadowIdle();shot.capture(w,"pin-form",412,915);a.mainScroll.scrollTo(0,10000);shot.capture(w,"pin-form",412,915);
   assertTrue(row.performClick());assertNull(a.pinPanel);
  }finally{c.pause().stop().destroy();}
 }
}
