package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import java.io.*;
/** Keep the former preview entry point; capture the current static stage with its real chrome. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WinterPreviewTest {

 void capture(View view,String name)throws Exception{

  view.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));view.layout(0,0,360,800);
  Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);view.draw(new Canvas(b));
  org.junit.Assert.assertEquals("No transparent status-bar edge",255,Color.alpha(b.getPixel(0,0)));
  File d=new File(System.getProperty("preview.dir","build/previews"),"stage-pages");d.mkdirs();try(FileOutputStream o=new FileOutputStream(new File(d,name+".png"))){org.junit.Assert.assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,o));}finally{b.recycle();}
 }
 @Test public void staticStagePreviews()throws Exception{

  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.localMode=true;
  a.page=0;a.build();capture((View)a.root.getParent(),"game");
  a.page=2;a.settingsSection=1;a.build();capture((View)a.root.getParent(),"settings");a.page=1;a.build();capture((View)a.root.getParent(),"teams");
  c.pause().stop().destroy();
 }
}
