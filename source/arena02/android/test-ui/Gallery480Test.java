package com.quizbuzzer.kolyademo;
import android.app.*;import android.animation.*;import android.graphics.Bitmap;import android.graphics.Canvas;import android.os.*;import android.provider.Settings;import android.view.*;import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
import java.nio.file.*;import java.time.Duration;import java.util.*;import java.security.MessageDigest;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Gallery480Test {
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
 @Test public void gameStates()throws Exception{
  a.otaNotice.stop();a.localMode=true;a.game.externalControl=false;a.game.newGame();
  a.game.falseStartPoint=true;a.game.falseStartBlock=true;a.game.falseStartPenalty=3;a.game.press(1,a.now());
  page("50-false-start",0,0);assertTrue(a.earlyText.getText().toString().contains("−3"));
  for(int phase=0;phase<=7;phase++){a.game.newGame();a.game.phase=phase;a.game.winner=phase==Game.WON||phase==Game.EXPIRED?0:-1;a.game.pausedPhase=Game.OPEN;a.game.answerLeft=15000;a.game.waitSeconds=10;page("51-phase-"+phase,0,0);assertNotNull(a.title);assertEquals(phase==Game.GAME_OVER?View.GONE:View.VISIBLE,a.teamGrid.getVisibility());assertTrue(a.utilityRow.getVisibility()!=View.VISIBLE||a.pause.getVisibility()==View.VISIBLE||a.undo.getVisibility()==View.VISIBLE||a.addTime.getVisibility()==View.VISIBLE);}
  a.game.newGame();a.game.press(0,a.now());a.game.release(0,a.now());page("52-game-action-menu",0,0);assertNull(ActivitySmokeTest.findText(a.root,"Пропустити питання"));click("Дії гри  ···");dialog("53-game-action-menu");
  a.localMode=false;a.mini.scanning=true;page("54-scanning",0,0);a.mini.scanning=false;
  a.mini.ready=true;a.mini.physicalConnected=true;a.remoteMode=true;a.mini.firmwareVersion="OTA2_LOCAL_2160034";page("55-connected",0,0);a.wifiScreen.show();assertEquals(View.GONE,a.wifiScreen.forgetButton.getVisibility());WifiScreenTest.savedNetwork(a.wifiScreen,"Home");assertEquals(View.VISIBLE,a.wifiScreen.forgetButton.getVisibility());dialog("56-known-wifi");a.wifiScreen.close();
 }
 @Test public void updateStates()throws Exception{
  a.otaNotice.stop();a.mini.ready=true;a.mini.physicalConnected=true;a.remoteMode=true;a.mini.firmwareVersion="OTA2_LOCAL_2160034";
  page("57-device-connected",2,1);
  SoftwareUpdateScreen sw=new SoftwareUpdateScreen(a);sw.open(false);sw.installed=2160034;sw.latest=2160035;
  int height=sw.dialog.getWindow().getAttributes().height;
  for(int state=0;state<=7;state++){sw.mode=state;sw.appChecked=state==SoftwareUpdateScreen.CURRENT;sw.buttonPending=0;sw.buttonCachePresent=true;sw.render();frame(sw.dialog.getWindow().getDecorView(),"58-ota-"+state,0,true);assertTrue(sw.dialog.getWindow().getAttributes().height>0);int stable=sw.dialog.getWindow().getAttributes().height;sw.render();assertEquals(stable,sw.dialog.getWindow().getAttributes().height);}
  sw.mode=SoftwareUpdateScreen.CURRENT;sw.appChecked=true;sw.buttonPending=2;sw.buttonState=5;sw.render();frame(sw.dialog.getWindow().getDecorView(),"59-ota-button-error",0,true);assertTrue(sw.status.getText().toString().contains("не завершено"));
  sw.buttonState=6;sw.render();frame(sw.dialog.getWindow().getDecorView(),"60-ota-button-progress",0,true);assertFalse(sw.primary.isEnabled());
  sw.buttonState=0;sw.advanced.performClick();frame(sw.dialog.getWindow().getDecorView(),"61-ota-advanced",0,true);sw.close();
 }
 @Test public void gallery()throws Exception{
  a.otaNotice.stop();page("01-connect",0,0);
  a.localMode=true;a.game.externalControl=false;a.game.newGame();
  page("02-game",0,0);page("03-teams",1,0);page("04-rules",2,0);page("05-guide",2,2);page("06-history",3,0);
  TeamScreen teams=new TeamScreen(a);teams.teamOptions(0);dialog("07-team");teams.colorPicker(0);dialog("08-color");
  QuizGameScreen game=new QuizGameScreen(a);game.showOrder();dialog("09-queue");game.confirmNewGame();dialog("10-new-game");
  a.localMode=false;a.remoteMode=true;a.mini.ready=true;a.mini.physicalConnected=true;a.mini.audioAvailable=true;a.mini.profilesAvailable=true;a.mini.firmwareVersion="OTA2_LOCAL_2160033";
  a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();page("11-device",2,1);
  String[] labels={"Кнопки команд і ведучого","Wi‑Fi лампи","Світло гри","Індикатори команд","Звуки","MagicQ / Art‑Net","Оновлення"};
  String[] names={"12-wireless","13-wifi","14-effects","15-indicators","16-sound","17-artnet","18-update"};
  for(int i=0;i<labels.length;i++){click(labels[i]);dialog(names[i]);}
  a.wirelessScreen.show();a.wirelessScreen.chooseRole(255);dialog("19-role");
  a.wirelessScreen.rows[0]=new byte[20];a.wirelessScreen.options[0]=new byte[]{1,0,2,4,35,50,10,1,10,60,0,0,0};
  a.wirelessScreen.editOptions(0);dialog("20-button-options");a.wirelessScreen.buttonMenu(0);dialog("21-button-actions");a.wirelessScreen.close();
  SoftwareUpdateScreen sw=new SoftwareUpdateScreen(a);sw.open(false);sw.componentPanel(1);dialog("22-controller-update");sw.componentPanel(2);dialog("23-app-update");sw.buttonPanel();dialog("24-button-update");sw.close();
 }
}
