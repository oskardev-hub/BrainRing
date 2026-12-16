package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import java.io.*;import java.nio.charset.StandardCharsets;import java.time.Duration;
import android.os.Looper;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class VirtualArenaUiTest {
 java.lang.Process p;ButtonPeer b0,b1;BufferedReader in;PrintWriter out;ActivityController<MainActivity> c;MainActivity a;int seq;
 String request(String command)throws Exception{out.println(command);String r=in.readLine();assertNotNull(command,r);assertNotEquals("ERROR",r);return r;}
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
    if(line.startsWith(end)){assertEquals("joined", "1",line.split(" ")[1]);return;}
    assertTrue(line,line.startsWith("PACKET "));String raw=line.substring(7);
    byte[] packet=java.util.HexFormat.of().parseHex(raw);if(packet[3]==2&&packet[17]==1)lastDown=raw;
    write.println(request("PACKET "+slot+" "+raw));packets++;
   }fail("sender pump bound");
  }
  void press()throws Exception{write.println("PRESS");pump("DONE");sync();}
  void repeatDown()throws Exception{assertNotNull(lastDown);request("PACKET "+slot+" "+lastDown);sync();}
  public void close()throws Exception{write.println("QUIT");if(!process.waitFor(3,java.util.concurrent.TimeUnit.SECONDS))process.destroyForcibly();}
 }
 @After public void stop()throws Exception{if(b0!=null)b0.close();if(b1!=null)b1.close();if(a!=null){a.mini.ready=false;a.finish();c.pause().stop().destroy();}VirtualLabFixture.stop(p,out);}
 void sync()throws Exception{a.mini.notifyAck(frame("READ 3"));a.mini.listener.settings(frame("READ 7"));a.render();}
 void submit(int expected)throws Exception{
  byte[] b=null;while(!a.mini.commands.isEmpty()){byte[] x=a.mini.commands.removeFirst();if((x[0]&255)==0x55){b=x;break;}}
  assertNotNull("visible button produced no controller command",b);assertEquals(expected,b[2]);b[17]=(byte)++seq;MiniPacket.checksum(b);
  assertTrue("lamp must accept actual UI payload",request("WRITE "+java.util.HexFormat.of().formatHex(b)).startsWith("41"));
  sync();request("TIME 900");Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(900));a.mini.commands.clear();
 }
 @Test public void actualViewsControlNativeLampAndReflectPhysicalButton()throws Exception{
  b0=new ButtonPeer(0);b1=new ButtonPeer(1);
  assertEquals(Game.READING,a.game.phase);assertTrue(a.primary.performClick());submit(0);assertEquals(Game.OPEN,a.game.phase);
  b0.press();assertEquals(Game.WON,a.game.phase);assertEquals(0,a.game.winner);
  b0.repeatDown();assertEquals(0,a.game.winner);assertEquals(java.util.Collections.singletonList(0),a.game.order);assertEquals("3 1 1 0 0 0",request("STATE"));
  b1.press();assertTrue(a.game.order.contains(1));
  assertTrue(a.no.performClick());submit(1);assertEquals(1,a.game.winner);
  assertTrue(a.yes.performClick());submit(0);assertEquals(Game.READING,a.game.phase);assertEquals(1,a.game.scores[1]);assertEquals(2,a.game.round);
  a.page=3;a.build();android.widget.TextView team=ActivitySmokeTest.findText(a.root,a.game.names[1]);assertNotNull(team);
  assertNotNull(ActivitySmokeTest.findText((android.view.View)team.getParent(),"1"));
  System.out.println("PASS three-component lab: real Android views -> native lamp -> two actual button main.cpp processes -> packet ACKs -> queue/verdict -> authoritative score and journal; radio packets="+(b0.packets+b1.packets)+"");
 }
}
