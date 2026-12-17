package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import android.provider.Settings;
import android.app.AlertDialog;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class FrameRate496Test {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void init(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();}
 @After public void close(){c.pause().stop().destroy();}
 @Test public void adaptiveHighRateWithoutFixedLimit(){
  assertEquals(0,a.getWindow().getAttributes().preferredRefreshRate,0);
  assertEquals(0,a.getWindow().getAttributes().preferredDisplayModeId);
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH,a.mainScroll.getRequestedFrameRate(),0);
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE,a.backdrop.getRequestedFrameRate(),0);
  AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Test").setMessage("Adaptive FPS").show();
  assertEquals(0,d.getWindow().getAttributes().preferredRefreshRate,0);assertEquals(0,d.getWindow().getAttributes().preferredDisplayModeId);d.dismiss();
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH,new ProductScrollView(a).getRequestedFrameRate(),0);
 }
 @Test public void decorativePlaneDoesNotDriveRefreshOrAnimateOnResume(){
  StageBackdrop plane=a.backdrop;
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE,plane.getRequestedFrameRate(),0);
  c.pause().resume();
  assertNull(a.backdrop.getAnimation());
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE,a.backdrop.getRequestedFrameRate(),0);
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH,a.mainScroll.getRequestedFrameRate(),0);
 }
}
