package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import java.io.*;import java.nio.charset.StandardCharsets;import java.time.Duration;
import android.os.Looper;
import android.view.*;import android.widget.*;import android.graphics.Rect;
import org.json.*;import java.nio.file.*;
import java.util.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ArenaObserverTest {
 java.lang.Process p;ButtonPeer b0,b1;BufferedReader in;PrintWriter out;ActivityController<MainActivity> c;MainActivity a;int seq;
 JSONArray events=new JSONArray(),screens=new JSONArray();int eventNumber;
 void event(String type,String sent,String received)throws Exception{
  events.put(new JSONObject().put("i",++eventNumber).put("type",type).put("sent",sent).put("received",received));
 }
 void walk(View v,JSONArray out,int depth)throws Exception{
  if(v.getVisibility()!=View.VISIBLE)return;
  Rect r=new Rect();int[] pos=new int[2];v.getLocationOnScreen(pos);
  boolean visible=v.getGlobalVisibleRect(r);
  String label=v instanceof TextView?((TextView)v).getText().toString():String.valueOf(v.getContentDescription()==null?"":v.getContentDescription());
  if(v instanceof TextView||v.isClickable()||v instanceof SeekBar||v instanceof Spinner){
   JSONObject item=new JSONObject().put("class",v.getClass().getSimpleName()).put("label",label).put("clickable",v.isClickable()).put("enabled",v.isEnabled()).put("visible",visible).put("x",pos[0]).put("y",pos[1]).put("w",v.getWidth()).put("h",v.getHeight()).put("depth",depth);
   if(v instanceof TextView){TextView t=(TextView)v;item.put("font",t.getTextSize()).put("color",String.format("#%06x",t.getCurrentTextColor()&0xffffff));if(t.getLayout()!=null){int cut=0;for(int i=0;i<t.getLayout().getLineCount();i++)cut+=t.getLayout().getEllipsisCount(i);item.put("ellipsized",cut);}}
   out.put(item);
  }
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)walk(g.getChildAt(i),out,depth+1);}
 }
 void capture(String label)throws Exception{
  Shadows.shadowOf(Looper.getMainLooper()).idle();
  View decor=a.getWindow().getDecorView();int width=a.getResources().getDisplayMetrics().widthPixels,height=a.getResources().getDisplayMetrics().heightPixels;
  decor.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));decor.layout(0,0,width,height);
  JSONArray out=new JSONArray();walk(decor,out,0);
  screens.put(new JSONObject().put("label",label).put("event",eventNumber).put("w",width).put("h",height).put("phase",a.game.phase).put("winner",a.game.winner).put("round",a.game.round).put("scores",new JSONArray(a.game.scores)).put("nodes",out));
  System.out.println("OBSERVE "+label+" nodes="+out.length()+" "+width+"x"+height);
 }
 void persist()throws Exception{
  Path path=Path.of(System.getProperty("preview.dir"),"observer-trace.json");
  Files.createDirectories(path.getParent());
  Files.writeString(path,new JSONObject().put("events",events).put("screens",screens).toString(2));
 }

 String request(String command)throws Exception{out.println(command);String r=in.readLine();assertNotNull(command,r);assertNotEquals("ERROR",r);event(command.split(" ")[0],command,r);return r;}
 byte[] frame(String command)throws Exception{return java.util.HexFormat.of().parseHex(request(command));}
 @Before public void setup()throws Exception{
  p=new ProcessBuilder(VirtualLabFixture.executable("lamp_bridge")).redirectError(java.lang.ProcessBuilder.Redirect.INHERIT).start();
  in=new BufferedReader(new InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8));out=new PrintWriter(p.getOutputStream(),true);
  c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();
  a.mini.ready=true;a.mini.physicalConnected=true;a.mini.busy=true;a.remoteMode=true;a.shownConnection=true;
  byte[] enable=MiniPacket.command(4,1);enable[17]=1;MiniPacket.checksum(enable);assertTrue(request("WRITE "+java.util.HexFormat.of().formatHex(enable)).startsWith("41"));seq=1;
  for(int f=4;f<=8;f++)a.mini.listener.settings(frame("READ "+f));sync();a.page=0;a.build();
  if(a.gameHub.showing()){
   android.widget.TextView start=ActivitySmokeTest.findText(a.root,"Почати");
   assertNotNull("Buttons-only mode must be reachable from the game chooser",start);
   assertTrue(start.performClick());
  }
  a.render();assertNotNull("Classic controls should appear after choosing buttons",a.primary);
  a.mini.commands.clear();
 }
 final class ButtonPeer implements AutoCloseable{
  final int slot;final java.lang.Process process;final BufferedReader read;final PrintWriter write;String lastDown;int packets;
  ButtonPeer(int slot)throws Exception{
   this.slot=slot;process=new ProcessBuilder(VirtualLabFixture.executable("sender"),String.valueOf(slot)).redirectError(java.lang.ProcessBuilder.Redirect.INHERIT).start();
   read=new BufferedReader(new InputStreamReader(process.getInputStream(),StandardCharsets.UTF_8));write=new PrintWriter(process.getOutputStream(),true);pump("READY");
  }
  void pump(String end)throws Exception{
   for(int k=0;k<128;k++){String line=read.readLine();assertNotNull(line);
    if(line.startsWith(end)){assertEquals("joined", "1",line.split(" ")[1]);event("BUTTON "+slot,line,"");return;}
    assertTrue(line,line.startsWith("PACKET "));String raw=line.substring(7);
    byte[] packet=java.util.HexFormat.of().parseHex(raw);if(packet[3]==2&&packet[17]==1)lastDown=raw;
    write.println(request("PACKET "+slot+" "+raw));packets++;
   }fail("sender pump bound");
  }
  void press()throws Exception{write.println("PRESS");pump("DONE");sync();}
  void repeatDown()throws Exception{assertNotNull(lastDown);request("PACKET "+slot+" "+lastDown);sync();}
  public void close()throws Exception{write.println("QUIT");if(!process.waitFor(3,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly();}
 }
 @After public void stop()throws Exception{try{persist();}finally{if(b0!=null)b0.close();if(b1!=null)b1.close();if(a!=null){a.mini.ready=false;a.finish();c.pause().stop().destroy();}VirtualLabFixture.stop(p,out);}}
 void sync()throws Exception{a.mini.notifyAck(frame("READ 3"));a.mini.listener.settings(frame("READ 7"));a.render();}
 void submit(int expected)throws Exception{
  byte[] b=null;while(!a.mini.commands.isEmpty()){byte[] x=a.mini.commands.removeFirst();if((x[0]&255)==0x55){b=x;break;}}
  assertNotNull("visible button produced no controller command",b);assertEquals(expected,b[2]);b[17]=(byte)++seq;MiniPacket.checksum(b);
  assertTrue("lamp must accept actual UI payload",request("WRITE "+java.util.HexFormat.of().formatHex(b)).startsWith("41"));
  sync();request("TIME 900");Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900));a.mini.commands.clear();
 }
 @Test public void actualViewsControlNativeLampAndReflectPhysicalButton()throws Exception{
  b0=new ButtonPeer(0);b1=new ButtonPeer(1);
  assertEquals(Game.READING,a.game.phase);capture("01 — До питання");assertTrue(a.primary.performClick());submit(0);assertEquals(Game.OPEN,a.game.phase);capture("02 — Питання відкрите");
  b0.press();assertEquals(Game.WON,a.game.phase);assertEquals(0,a.game.winner);capture("03 — Команда 1 відповідає");
  b0.repeatDown();assertEquals(0,a.game.winner);assertEquals(java.util.Collections.singletonList(0),a.game.order);assertEquals("3 1 1 0 0 0",request("STATE"));
  b1.press();assertTrue(a.game.order.contains(1));capture("04 — Черга команд");
  assertTrue(a.no.performClick());submit(1);assertEquals(1,a.game.winner);capture("05 — Неправильно, команда 2");
  assertTrue(a.yes.performClick());submit(0);assertEquals(Game.READING,a.game.phase);assertEquals(1,a.game.scores[1]);assertEquals(2,a.game.round);capture("06 — Бал зараховано");
  a.page=3;a.build();TextView team=ActivitySmokeTest.findText(a.root,a.game.names[1]);assertNotNull(team);
  assertNotNull(ActivitySmokeTest.findText((View)team.getParent(),"1"));capture("07 — Історія");
  a.page=1;a.build();capture("08 — Команди");
  a.page=2;for(int i=0;i<3;i++){a.settingsSection=i;a.build();capture("09."+i+" — Налаштування");}
  a.settingsSection=1;a.build();
  TextView advanced=ActivitySmokeTest.findText(a.root,"Технічні налаштування");
  if(advanced!=null)assertTrue(advanced.performClick());
  String[] labels={"Кнопки команд і ведучого","Підключити до Wi‑Fi","Світло гри","Індикатори команд","Звуки","MagicQ / Art‑Net","Оновлення"};
  for(String label:labels){
   a.page=2;a.settingsSection=1;a.build();View v=ActivitySmokeTest.findText(a.root,label);assertNotNull(label,v);
   while(v!=null&&!v.isClickable())v=(View)v.getParent();
   assertNotNull(label,v);assertTrue(label,v.performClick());Shadows.shadowOf(Looper.getMainLooper()).idle();
   android.app.Dialog d=org.robolectric.shadows.ShadowDialog.getLatestDialog();
   if(d!=null&&d.isShowing()){
    View win=d.getWindow().getDecorView();int width=a.getResources().getDisplayMetrics().widthPixels,height=a.getResources().getDisplayMetrics().heightPixels;
    win.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.AT_MOST),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.AT_MOST));win.layout(0,0,win.getMeasuredWidth(),win.getMeasuredHeight());JSONArray nodes=new JSONArray();walk(win,nodes,0);
    screens.put(new JSONObject().put("label","Menu — "+label).put("event",eventNumber).put("w",width).put("h",height).put("nodes",nodes));System.out.println("OBSERVE Menu "+label+" nodes="+nodes.length());d.dismiss();
   }else capture("Menu — "+label);
   a.mini.commands.clear();
  }

  System.out.println("PASS three-component lab: real Android views -> native lamp -> two actual button main.cpp processes -> packet ACKs -> queue/verdict -> authoritative score and journal; radio packets="+(b0.packets+b1.packets)+"");
 }
}
