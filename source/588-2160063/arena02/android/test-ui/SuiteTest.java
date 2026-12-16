package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=32) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class SuiteTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();a.mini.ready=true;}
 @After public void end(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void countScoreTopTeamAndQueueSurviveSnapshot()throws Exception{byte[]p=new byte[20];p[0]=0x70;p[1]=4;p[2]=31;p[3]=32;p[4]=7;p[5]=2;p[6]=0;p[7]=44;p[8]=1;p[9]=18;p[10]=52;p[11]=86;p[12]=(byte)a.game.round;MiniPacket.checksum(p);assertTrue(TeamExtension.response(p));a.teamExtension.receive(p);assertEquals(32,a.game.teamCount);assertEquals(300,a.game.scores[31]);assertEquals(0xff123456,a.game.colors[31]);assertTrue(a.game.order.contains(31));a.game.adoptController(Game.OPEN,0,a.game.round&255,0,100);a.teamExtension.rebuildQueue();assertTrue(a.game.order.contains(31));a.game.names[31]="Команда32";Game restored=GameCodec.decode(GameCodec.encode(a.game,100),100);assertEquals(32,restored.teamCount);assertEquals(300,restored.scores[31]);assertEquals("Команда32",restored.names[31]);p[3]=33;MiniPacket.checksum(p);a.teamExtension.receive(p);assertEquals(32,a.game.teamCount);}
 @Test public void roleHostUses32AndSlot127Accepted(){assertEquals("Ведучий",a.wirelessScreen.roleName(32));byte[]p=new byte[20];p[0]=0x6b;p[1]=4;p[2]=127;p[6]=32;MiniPacket.checksum(p);assertTrue(WirelessScreen.response(p));a.wirelessScreen.receive(p);assertTrue(a.wirelessScreen.description(127).contains("Ведучий"));}
 @Test public void openingUpdaterDoesNotStartMaintenance(){a.mini.suiteAvailable=true;a.mini.firmwareVersion="OTA2_LOCAL_2160032";a.mini.commands.clear();SuiteUpdater.show(a);assertTrue(a.mini.commands.isEmpty());assertTrue(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing());}
}
