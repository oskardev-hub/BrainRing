package com.quizbuzzer.kolyademo;
import android.app.*;import android.animation.*;import android.graphics.Bitmap;import android.graphics.Canvas;import android.os.*;import android.provider.Settings;import android.view.*;import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
import java.nio.file.*;import java.time.Duration;import java.util.*;import java.security.MessageDigest;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Other480Test {
 ActivityController<MainActivity> c;MainActivity a;Path out;ArrayList<Long> draws=new ArrayList<>(),full=new ArrayList<>();int frames=0;
 @Before public void setup()throws Exception{
  Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);
  java.lang.reflect.Method scale=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);scale.setAccessible(true);scale.invoke(null,1f);
  c=Robolectric.buildActivity(MainActivity.class).setup().visible();a=c.get();out=Path.of(System.getProperty("preview.dir"));Files.createDirectories(out);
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
 View click(String label){if(label.equals("Пристрій")){a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();a.goTo(2,1);return a.root;}if(label.startsWith("Дії гри")){View g=a.gameActions;assertNotNull(label,g);assertTrue(g.performClick());return g;}View v=ActivitySmokeTest.findText(a.body,label);assertNotNull(label,v);while(!v.isClickable())v=(View)v.getParent();assertTrue(v.performClick());return v;}
 void page(String name,int page,int section)throws Exception{
  a.page=page;a.settingsSection=section;a.build();idle(300);
  frame(screen(),name,0,false);
 }
 void dialog(String name)throws Exception{
  AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(name,d);assertTrue(name,d.isShowing());idle(32);
  frame(d.getWindow().getDecorView(),name,0,true);d.dismiss();idle(0);
 }
 @Test public void otherWindows()throws Exception{
  a.otaNotice.stop();new DeviceScreen(a).miniOptions();dialog("40-device-dialog");
  a.onRequestPermissionsResult(81,new String[]{"android.permission.BLUETOOTH_SCAN"},new int[]{-1});dialog("41-permission");
  a.mini.listener.devices(java.util.Arrays.asList(android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice("02:00:00:00:01:23"),android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice("02:00:00:00:01:24")));dialog("42-discovery");
  a.localMode=true;a.game.newGame();a.page=1;a.build();
  a.liveScores[0].performClick();dialog("43-score");
  View team=(View)a.liveTeamNames[0].getParent().getParent();assertTrue(team.performAccessibilityAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_DISMISS,null));dialog("44-remove-team");
  a.page=0;a.build();click("Дії гри  ···");dialog("45-game-actions");a.endMatch.performClick();dialog("46-finish");
  a.localMode=false;a.remoteMode=true;a.mini.ready=true;a.mini.physicalConnected=true;a.mini.audioAvailable=true;a.mini.firmwareVersion="OTA2_LOCAL_2160033";
  a.page=0;a.build();click("Дії гри  ···");AlertDialog m=ShadowAlertDialog.getLatestAlertDialog();int last=m.getListView().getCount()-1;m.getListView().performItemClick(null,last,last);dialog("47-disconnect");
  a.soundUi.show();a.soundUi.settings(SoundUi532Test.status(true,37));a.mini.commands.clear();idle(350);AlertDialog sound=ShadowAlertDialog.getLatestAlertDialog();ActivitySmokeTest.findText(sound.getWindow().getDecorView(),"Власний аудіофайл  ›").performClick();ActivitySmokeTest.findText(sound.getWindow().getDecorView(),"Видалити файл цієї події").performClick();dialog("48-delete-sound");sound.dismiss();
  a.page=2;a.settingsSection=0;a.build();a.dSeconds=a.game.seconds==30?31:30;a.selectPage(1);dialog("49-unsaved");
 }
}
