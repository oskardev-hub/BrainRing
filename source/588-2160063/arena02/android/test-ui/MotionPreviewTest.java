package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import java.io.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class MotionPreviewTest {
 @Test public void nativeScrollAndSelectionFrames()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  DesignPreviewTest p=new DesignPreviewTest();p.capture((View)a.root.getParent(),"09-connect-motion",360,800);a.page=1;a.build();p.capture((View)a.root.getParent(),"10-teams-motion",360,800);a.page=2;a.build();p.capture((View)a.root.getParent(),"07-rules-top",360,800);a.mainScroll.scrollTo(0,210);p.capture((View)a.root.getParent(),"08-rules-scrolled",360,800);
  a.page=0;a.build();a.goPage(2);View root=(View)a.root.getParent();root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));root.layout(0,0,360,800);
  View nav=a.root.getChildAt(a.root.getChildCount()-1);File folder=new File(System.getProperty("preview.dir"),"motion");folder.mkdirs();
  for(int time=0;time<=360;time+=30){a.navigationBackground.animator.setCurrentPlayTime(time);Bitmap b=Bitmap.createBitmap(nav.getWidth(),nav.getHeight(),Bitmap.Config.ARGB_8888);nav.draw(new Canvas(b));try(FileOutputStream out=new FileOutputStream(new File(folder,String.format("%03d.png",time)))){b.compress(Bitmap.CompressFormat.PNG,100,out);}b.recycle();}
  a.mini.ready=false;c.pause().stop().destroy();
 }
}
