package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import java.io.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class SizesTest {
 void capture(View view,String tag,String name,int width,int height)throws Exception{view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);view.getViewTreeObserver().dispatchOnPreDraw();Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));File folder=new File(System.getProperty("preview.dir","/workspace/android-previews"),"sizes");folder.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(folder,tag+"-"+name+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();}
 void dialog(MainActivity a,Runnable open,String tag,String name,int w,int h)throws Exception{
  try{open.run();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();android.app.Dialog d=org.robolectric.shadows.ShadowDialog.getLatestDialog();
   if(d!=null&&d.isShowing()){int dw=d.getWindow().getAttributes().width;int dh=d.getWindow().getAttributes().height;if(dw<=0)dw=w-24;if(dh<=0)dh=h-60;capture(d.getWindow().getDecorView(),tag,name,dw,Math.min(dh,h-24));d.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}}
  catch(RuntimeException e){System.out.println("size shot "+name+" failed: "+e);}
 }
 void run(String tag,String q,int w,int h,float font)throws Exception{
  RuntimeEnvironment.setQualifiers(q);
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();
  if(font!=1f){android.content.res.Configuration cfg=new android.content.res.Configuration(a.getResources().getConfiguration());cfg.fontScale=font;a.getResources().updateConfiguration(cfg,a.getResources().getDisplayMetrics());a.onConfigurationChanged(cfg);}
  capture((View)a.root.getParent(),tag,"1-connect",w,h);
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();capture((View)a.root.getParent(),tag,"2-game",w,h);
  a.game.open(a.now());a.tap(0);a.build();capture((View)a.root.getParent(),tag,"3-answer",w,h);
  a.localMode=false;a.game.externalControl=false;a.page=1;a.build();capture((View)a.root.getParent(),tag,"4-teams",w,h);
  dialog(a,()->a.colorPicker(1),tag,"5-color",w,h);
  a.page=2;a.settingsSection=1;a.build();capture((View)a.root.getParent(),tag,"6-devices",w,h);
  dialog(a,()->SoftwareUpdateScreen.show(a),tag,"7-updates",w,h);
  dialog(a,()->a.deviceScreen.offlineSheet("Звуки","Тут налаштовуються сигнали подій гри й власні звуки лампи."),tag,"8-offline",w,h);
  dialog(a,()->HelpScreen.show(a),tag,"9-help",w,h);
  c.pause().stop().destroy();
 }
 @Test public void phoneSizes()throws Exception{
  run("a320","w320dp-h640dp-mdpi",320,640,1.0f);
  run("b360","w360dp-h780dp-mdpi",360,780,1.0f);
  run("c412","w412dp-h915dp-mdpi",412,915,1.0f);
  run("d360big","w360dp-h780dp-mdpi",360,780,1.3f);
 }
 @Test public void ringStills()throws Exception{
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();
  float[][] frames={{0f,0f,.1f},{1f,40f,.2f},{1f,200f,.55f},{.5f,120f,.8f}};
  for(int k=0;k<frames.length;k++){
   ConnectionArtwork ring=new ConnectionArtwork(a);
   java.lang.reflect.Field ft=ConnectionArtwork.class.getDeclaredField("t");ft.setAccessible(true);ft.setFloat(ring,frames[k][0]);
   java.lang.reflect.Field fa=ConnectionArtwork.class.getDeclaredField("angle");fa.setAccessible(true);fa.setFloat(ring,frames[k][1]);
   java.lang.reflect.Field fp=ConnectionArtwork.class.getDeclaredField("phase");fp.setAccessible(true);fp.setFloat(ring,frames[k][2]);
   capture(ring,"ring","f"+k,220,220);
  }
 }
 @Test public void helpArticles()throws Exception{
  RuntimeEnvironment.setQualifiers("w360dp-h780dp-mdpi");
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();
  String[] names={"Перше підключення","Що показує кружок підключення","Лампа не допускає відповіді"};
  for(int k=0;k<names.length;k++){final String n=names[k];dialog(a,()->HelpScreen.show(a,n),"help","art"+k,360,780);}
  dialog(a,()->HelpScreen.show(a),"help","home",360,780);
 }
 float rf(Object o,String n)throws Exception{java.lang.reflect.Field f=ConnectionArtwork.class.getDeclaredField(n);f.setAccessible(true);return f.getFloat(o);}
 long lum(Bitmap b){long sum=0;for(int y=0;y<220;y+=2)for(int x=0;x<220;x+=2){int p=b.getPixel(x,y);sum+=((p>>16)&255)+((p>>8)&255);}return sum/1000;}
 @Test public void ringTimeline()throws Exception{
  RuntimeEnvironment.setQualifiers("w360dp-h780dp-mdpi");
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();
  ConnectionArtwork r2=new ConnectionArtwork(a);r2.measure(View.MeasureSpec.makeMeasureSpec(220,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(220,View.MeasureSpec.EXACTLY));r2.layout(0,0,220,220);
  long now=100000;ConnectionArtwork.testNow=now;r2.scanning(true);
  for(int i=0;i<60;i++){now+=50;ConnectionArtwork.testNow=now;Bitmap b=Bitmap.createBitmap(220,220,Bitmap.Config.ARGB_8888);b.eraseColor(0xff121010);r2.draw(new Canvas(b));b.recycle();}
  r2.scanning(false);StringBuilder sb=new StringBuilder();
  for(int i=0;i<26;i++){
   now+=50;ConnectionArtwork.testNow=now;
   Bitmap b=Bitmap.createBitmap(220,220,Bitmap.Config.ARGB_8888);b.eraseColor(0xff121010);r2.draw(new Canvas(b));
   sb.append(String.format("\n%dms t=%.3f ang=%.0f ph=%.2f lum=%d",(i+1)*50,rf(r2,"t"),rf(r2,"angle"),rf(r2,"phase"),lum(b)));b.recycle();
  }
  ConnectionArtwork.testNow=-1;
  System.out.println("RINGTIMELINE "+sb);
 }
}
