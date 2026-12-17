package com.quizbuzzer.kolyademo;

import static org.junit.Assert.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={35,37}, qualifiers="w412dp-h840dp-mdpi", shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class BleOwnerPacketReplayTest {
  ActivityController<MainActivity> controller;
  MainActivity a;
  static final int[] SCORES={600,300,400,400};

  @Before public void setup() {
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=controller.get(); a.otaNotice.stop();
    OtaCommandJournalTest.connect(a);
    a.mini.busy=true; a.mini.readIds[0]=MiniBle.SCOPED_TX;
    a.mini.connectionGeneration++;
    a.mini.listener.sessionReset();
    a.gameHub.chooseButtons();
  }
  @After public void stop() {
    a.mini.detachByUser();a.finish();controller.pause().stop().destroy();
  }
  void read(String name, boolean paused) throws Exception {
    byte[] bytes=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getenv("BR_WIRE_DIR"),name+".att"));
    assertEquals(143*20,bytes.length);
    int status=0,rows=0,changes=0;float[] opacity=new float[4];
    MainActivity.TeamTile[] original=new MainActivity.TeamTile[4];int finals=0;int firstBlocked=-1;
    for(int at=0;at<bytes.length;at+=20){
      byte[] p=java.util.Arrays.copyOfRange(bytes,at,at+20);
      if(at<60){a.mini.listener.settings(p);continue;}
      a.mini.notifyAck(p);
      if(p[0]==0x58){if(status++==0)a.build();}
      if(p[0]==0x70)rows++;
      if(a.gameHub.blocked() && firstBlocked==-1)firstBlocked=at/20;
      if(a.brandTitle!=null&&"Підсумки".equals(a.brandTitle.getText().toString()))finals++;
      assertTrue("No command during replay",a.mini.commands.isEmpty());
      if(!paused)assertTrue("Recovery gate lost at byte "+at,a.gameHub.blocked());
      if(paused){
        for(int j=0;j<4;j++){
          if(original[j]==null){original[j]=a.tiles[j];assertNotNull(original[j]);opacity[j]=original[j].getAlpha();}
          if(opacity[j]!=a.tiles[j].getAlpha())changes++;
          opacity[j]=a.tiles[j].getAlpha();
          assertSame("the team's held view must stay put",original[j],a.tiles[j]);
        }
        for(int j=0;j<4;++j)assertEquals("score changed at "+at+" bytes, team "+j,SCORES[j],a.game.scores[j]);
      }
    }
    System.out.println("WIRE "+name+" frames labeled final="+finals+" blocked frame="+firstBlocked+" all alpha changes="+changes);
    assertEquals("Recovery must not be shown as a final",0,finals);
    assertEquals(20,status);assertEquals(paused?92:100,rows);assertEquals(0,changes);
    if(paused){
      assertEquals(-1,firstBlocked);
      assertEquals(name.startsWith("legacy")?"Гра на паузі":"Технічна пауза",a.title.getText().toString());
      assertEquals("Відкрити пульт",a.primary.getText().toString());
    }else{
      assertEquals("Blocked from the first scoped status",3,firstBlocked);
      assertTrue(a.gameHub.blocked());
      assertNotNull(ActivitySmokeTest.findText(a.root,"Гру не відновлено"));
    }
    assertFalse(a.teamEditable());assertTrue(a.mini.commands.isEmpty());
    System.out.println("WIRE "+name+": "+(bytes.length/20)+" frames, "+rows+" roster, "+changes+" alpha changes, no automatic commands");
  }
  @Test public void restored602() throws Exception { read("legacy-pause",true); }
  @Test public void restoredNew() throws Exception { read("current-pause",true); }
  @Test public void storageFailure() throws Exception { read("current-failure",false); }
}
