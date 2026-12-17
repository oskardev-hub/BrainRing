package com.quizbuzzer.kolyademo;
import android.app.*;import android.animation.*;import android.graphics.Bitmap;import android.graphics.Canvas;import android.os.*;import android.provider.Settings;import android.view.*;import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
import java.nio.file.*;import java.time.Duration;import java.util.*;import java.security.MessageDigest;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Details480Test {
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
  long start=System.nanoTime();long virtualClock=SystemClock.uptimeMillis();int mode=View.MeasureSpec.EXACTLY;
  int width=dialog?ShadowAlertDialog.getLatestAlertDialog().getWindow().getAttributes().width:360;int h=dialog?ShadowAlertDialog.getLatestAlertDialog().getWindow().getAttributes().height:800; v.measure(View.MeasureSpec.makeMeasureSpec(width,mode),View.MeasureSpec.makeMeasureSpec(h>0?h:800,h>0?mode:View.MeasureSpec.AT_MOST));v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());v.getViewTreeObserver().dispatchOnPreDraw();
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
 View click(String label){View v=ActivitySmokeTest.findText(a.body,label);assertNotNull(label,v);while(!v.isClickable())v=(View)v.getParent();assertTrue(v.performClick());return v;}
 void page(String name,int page,int section)throws Exception{
  a.page=page;a.settingsSection=section;a.build();idle(300);
  frame(screen(),name,0,false);
 }
 void dialog(String name)throws Exception{
  AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(name,d);assertTrue(name,d.isShowing());idle(32);
  frame(d.getWindow().getDecorView(),name,0,true);d.dismiss();idle(0);
 }
 @Test public void details()throws Exception{
  a.otaNotice.stop();a.localMode=true;a.game.newGame();page("25-training",0,0);
  QuizGameScreen g=new QuizGameScreen(a);g.questionLimitOptions();dialog("26-question-count");g.editQuestion();dialog("27-question");
  g.confirmFinish();dialog("28-skip");a.game.adjustScore(0,1,a.now());g.confirmUndo();dialog("29-undo");
  TeamScreen teams=new TeamScreen(a);teams.chooseFinalists();dialog("30-finalists");teams.hexColor(new ColorWheel(a,0xff008cff,null),0xff008cff);dialog("31-hex");
  a.game.open(a.now());a.game.press(0,a.now());page("32-answer",0,0);
  a.localMode=false;a.remoteMode=true;a.mini.ready=true;a.mini.physicalConnected=true;a.mini.profilesAvailable=true;a.mini.firmwareVersion="OTA2_LOCAL_2160033";
  EffectEditor effects=new EffectEditor(a,false);effects.show();effects.choose();dialog("33-effects-list");effects.pickColor(effects.profile(),0);dialog("34-effect-color");effects.dialog.dismiss();
  a.wirelessScreen.show();a.wirelessScreen.inputsButton.performClick();dialog("35-inputs");
  a.wirelessScreen.rows[0]=new byte[20];a.wirelessScreen.buttonMenu(0);AlertDialog menu=ShadowAlertDialog.getLatestAlertDialog();menu.getListView().performItemClick(null,3,3);dialog("36-unpair");a.wirelessScreen.close();
  a.wifiScreen.show();a.wifiScreen.setManual(true);frame(a.wifiScreen.dialog.getWindow().getDecorView(),"37-manual-wifi",0,true);
  WifiScreenTest.savedNetwork(a.wifiScreen,"Home WiFi");a.wifiScreen.setManual(false);assertEquals(View.VISIBLE,a.wifiScreen.forgetButton.getVisibility());assertTrue(a.wifiScreen.forgetButton.performClick());dialog("38-forget");a.wifiScreen.close();
  ManagedUpdateScreen.show(a);dialog("39-recovery");
 }
}
