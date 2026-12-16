package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import java.io.*;
/** Winter look: falling snow, snow drifts on panels, no dark band under the status bar. Writes previews. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WinterPreviewTest {
 @After public void reset(){WeatherState.monthOverride=0;}
 void capture(View view,String name)throws Exception{
  Winter.decorate(view);
  view.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));view.layout(0,0,360,800);
  Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));
  File d=new File(System.getProperty("preview.dir","build/previews"),"winter");d.mkdirs();try(FileOutputStream o=new FileOutputStream(new File(d,name+".png"))){b.compress(Bitmap.CompressFormat.PNG,100,o);}
 }
 @Test public void winter()throws Exception{
  WeatherState.monthOverride=12;
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.localMode=true;
  a.page=0;a.build();for(int i=0;i<90;i++)a.weather.backdrop.step(.033f);capture((View)a.root.getParent(),"game");
  a.page=2;a.settingsSection=1;a.build();for(int i=0;i<30;i++)a.weather.backdrop.step(.033f);capture((View)a.root.getParent(),"settings");a.page=1;a.build();capture((View)a.root.getParent(),"teams");
  c.pause().stop().destroy();
 }
}
