package com.quizbuzzer.kolyademo;
import android.app.*;import android.animation.*;import android.graphics.Bitmap;import android.graphics.Canvas;import android.os.*;import android.provider.Settings;import android.view.*;import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
import java.nio.file.*;import java.time.Duration;import java.util.*;import java.security.MessageDigest;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class FullMotion467Test {
 ActivityController<MainActivity> c;MainActivity a;Path out;ArrayList<Long> draws=new ArrayList<>(),full=new ArrayList<>();int frames=0;
 @Before public void setup()throws Exception{
  Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);
  java.lang.reflect.Method scale=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);scale.setAccessible(true);scale.invoke(null,1f);
  c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();out=Path.of(System.getProperty("preview.dir"));Files.createDirectories(out);
  idle(0);
 }
 @After public void close(){System.out.println("CAPTURE_STATS frames="+frames+" draw_ms="+draws.stream().mapToLong(Long::longValue).average().orElse(0)/1e6+" png_ms="+full.stream().mapToLong(Long::longValue).average().orElse(0)/1e6);a.otaNotice.stop();a.wirelessScreen.close();a.mini.ready=false;c.pause().stop().destroy();}
 void idle(int ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
 View screen(){return a.getWindow().getDecorView();}
 String frame(View v,String name,int ms,boolean dialog)throws Exception{
  Path dest=out.resolve(name);Files.createDirectories(dest);
  long start=System.nanoTime();long virtualClock=SystemClock.uptimeMillis();int mode=dialog?View.MeasureSpec.AT_MOST:View.MeasureSpec.EXACTLY;
  v.measure(View.MeasureSpec.makeMeasureSpec(360,mode),View.MeasureSpec.makeMeasureSpec(800,mode));v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());v.getViewTreeObserver().dispatchOnPreDraw();
  Bitmap b=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));draws.add(System.nanoTime()-start);
  Path file=dest.resolve(String.format(Locale.ROOT,"%04d.png",ms));
  try(var stream=Files.newOutputStream(file)){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream));}finally{b.recycle();}
  long elapsed=System.nanoTime()-start;full.add(elapsed);frames++;
  String timing=name.replace("\t"," ")+"\t"+ms+"\t"+virtualClock+"\t"+draws.get(draws.size()-1)+"\t"+elapsed+"\t"+v.getWidth()+"\t"+v.getHeight()+"\n";
  Files.writeString(out.resolve("timing.tsv"),timing,StandardOpenOption.CREATE,StandardOpenOption.APPEND);
  return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
 }
 void sequence(View view,String name,int duration,boolean dialog)throws Exception{
  Set<String> unique=new HashSet<>();for(int ms=0;ms<=duration;ms+=16){if(ms!=0)idle(16);unique.add(frame(view,name,ms,dialog));}
  System.out.println("SEQUENCE "+name+" duration_ms="+duration+" frames="+(duration/16+1)+" unique="+unique.size());
 }
 View click(String label){View v=ActivitySmokeTest.findText(label.equals("Пристрій")||label.equals("Як грати")||label.equals("Гра")?a.root:a.body,label);assertNotNull(label,v);while(!v.isClickable())v=(View)v.getParent();assertTrue(v.performClick());return v;}
 @Test public void navigationAllDirections()throws Exception{
  int[] targets={1,2,0,2,1,0};for(int dest:targets){int source=a.page;a.goPage(dest);NavCapsuleDrawable nav=a.navigationBackground;assertNotNull(nav.animator);float prev=nav.position;Set<String> unique=new HashSet<>();
   for(int ms=0;ms<=240;ms+=16){nav.animator.setCurrentPlayTime(ms);assertTrue(nav.position>=Math.min(source,dest)-.001&&nav.position<=Math.max(source,dest)+.001);assertTrue(dest>source?nav.position>=prev-.001:nav.position<=prev+.001);prev=nav.position;unique.add(frame(screen(),"nav-"+source+"-"+dest,ms,false));}
   assertEquals(dest,nav.position,.001);assertTrue(unique.size()>2);System.out.println("NAV "+source+"->"+dest+" unique="+unique.size());nav.finish();
  }
 }
 @Test public void dialogsAndGameChanges()throws Exception{
  a.mini.ready=true;a.mini.audioAvailable=true;a.mini.physicalConnected=true;a.remoteMode=true;a.goPage(2);click("Пристрій");frame(screen(),"settings",0,false);
  for(String label:new String[]{"Безпроводові кнопки","Wi-Fi","Ефекти гри","Індикатори команд","Звуки гри","MagicQ / Art-Net","Оновлення ПЗ"}){
   click(label);idle(0);AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(label,d);assertTrue(label,d.isShowing());System.out.println("DIALOG "+label+" windowAnimations="+d.getWindow().getAttributes().windowAnimations);
   String id=label.replace(" / "," - ");
   assertEquals(R.style.ProductDialogMotion,d.getWindow().getAttributes().windowAnimations);
   frame(d.getWindow().getDecorView(),id,0,true);
   d.dismiss();idle(0);frame(screen(),id+"-closed",0,false);
  }
  a.mini.ready=false;a.mini.physicalConnected=false;a.localMode=true;a.game.externalControl=false;a.game.newGame();a.goPage(0);a.build();frame(screen(),"game",0,false);a.primary.performClick();sequence(screen(),"game-open",320,false);
  a.game.press(0,a.now());a.render();sequence(screen(),"game-answer",320,false);a.yes.performClick();sequence(screen(),"game-correct",320,false);
 }
 @Test public void guideExpandAndScroll()throws Exception{
  a.goPage(2);click("Як грати");frame(screen(),"guide",0,false);click("Початок гри");sequence(screen(),"guide-expand",320,false);click("Початок гри");sequence(screen(),"guide-collapse",320,false);
  click("Гра");frame(screen(),"rules-scroll",0,false);a.mainScroll.fling(1600);for(int ms=16;ms<=640;ms+=16){idle(16);a.mainScroll.computeScroll();frame(screen(),"rules-scroll",ms,false);}System.out.println("SCROLL endY="+a.mainScroll.getScrollY());
 }
}
