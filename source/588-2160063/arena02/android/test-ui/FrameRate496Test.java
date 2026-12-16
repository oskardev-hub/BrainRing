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
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE,a.weather.backdrop.getRequestedFrameRate(),0);
  AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Test").setMessage("Adaptive FPS").show();
  assertEquals(0,d.getWindow().getAttributes().preferredRefreshRate,0);assertEquals(0,d.getWindow().getAttributes().preferredDisplayModeId);d.dismiss();
  assertEquals(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH,new ProductScrollView(a).getRequestedFrameRate(),0);
 }
 @Test public void weatherClockAt60HzAndPause(){
  WeatherBackdrop b=a.weather.backdrop; b.layout(0,0,360,800);
  b.setWeather(new WeatherState(WeatherState.RAIN,true,false,.8f,10,15,270,.9f));
  b.running(true);b.motionAllowed=true;b.lastMotionCheck=SystemClock.uptimeMillis();
  Bitmap image=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(image);
  float t=b.time;b.draw(canvas);assertEquals(1f/60,b.time-t,.001f);
  for(int i=0;i<60;i++){b.last=SystemClock.uptimeMillis()-((i%3==0)?16:17);b.draw(canvas);}
  assertEquals(1f+1f/60,b.time-t,.025f);
  b.running(false);float frozen=b.time;b.draw(canvas);assertEquals(frozen,b.time,0);
  b.running(true);b.motionAllowed=false;b.lastMotionCheck=SystemClock.uptimeMillis();b.draw(canvas);assertEquals(frozen,b.time,0);
  image.recycle();
 }
}
