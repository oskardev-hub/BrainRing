package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.Bundle;import android.widget.TextView;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class FullAuditRegressionTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void activeGameCannotChangeRosterBeforeGuard(){Game g=new Game();g.open(100);g.teamCount(8,101);assertEquals(4,g.teamCount);}
 @Test public void shrinkRemovesInvalidWinnerAndQueue(){Game g=new Game();g.resize(32);g.autoAdvance=false;g.open(10);g.press(31,20);g.resize(4);assertEquals(-1,g.winner);assertFalse(g.order.contains(31));assertEquals(Game.READING,g.phase);}
 @Test public void extendedWinnerIsIncludedBeforeFirstExtendedSettings(){int[] s={Game.WON,32,1,10,30000,100,40,0,55,255,255,255,255,2,15,0,0};a.mini.listener.snapshot(s);assertEquals(32,a.game.teamCount);assertEquals(31,a.game.winner);assertTrue(a.game.active[31]);}
 @Test public void emojiTeamNameRoundTripsWithoutTruncation()throws Exception{Game g=new Game();String name=new String(new int[]{0x1f680},0,1);StringBuilder b=new StringBuilder();for(int i=0;i<24;i++)b.append(name);g.names[0]=b.toString();assertEquals(g.names[0],GameCodec.decode(GameCodec.encode(g,10),20).names[0]);}
 @Test public void emptyObjectCannotReplaceValidBackup()throws Exception{Game g=new Game();g.scores[0]=81;assertEquals(81,GameStateJournal.restore("{}",GameCodec.encode(g,10),20).scores[0]);}
 @Test public void futureVersionCannotBeSilentlyDowngraded()throws Exception{Game g=new Game();String valid=GameCodec.encode(g,10);try{GameCodec.decode(valid.replace("\"formatVersion\":5","\"formatVersion\":999"),20);fail("future format accepted");}catch(org.json.JSONException expected){}}
 @Test public void corruptConfigCannotPoisonEffects(){int old=a.led.effects[0];byte[]p=MiniPacket.packet(0x46,0);p[2]=(byte)255;a.mini.listener.settings(p);assertEquals(old,a.led.effects[0]);}
 @Test public void upgradeDoesNotTreatAStoredPhoneOnlyGameAsTheLiveGame()throws Exception{
  a.game.scores[0]=19;a.game.round=27;assertTrue(a.save(true));
  Game previous=new Game();previous.scores[0]=99;previous.round=23;previous.seconds=43;
  assertTrue(a.persistence.saveRules(previous,true,a.now()));
  java.util.Map<String,?> before=a.getSharedPreferences("rehearsal",0).getAll();
  Bundle b=new Bundle();
  c.saveInstanceState(b).pause().stop().destroy();
  b.putBoolean("localMode",true);b.putBoolean("draftLoaded",true);
  b.putInt("dSeconds",43);b.putInt("dTarget",271);b.putString("exportData","previous");
  b.putInt("page",2);b.putBoolean("pendingMiniScan",true);
  c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(b).start().resume()).visible();
  a=c.get();
  assertFalse(a.localMode);assertFalse(a.draftLoaded);assertEquals(0,a.page);assertFalse(a.pendingMiniScan);
  assertEquals("",a.exportData);assertEquals(19,a.game.scores[0]);assertEquals(27,a.game.round);
  assertEquals(before,a.getSharedPreferences("rehearsal",0).getAll());
  assertFalse(a.mini.active());assertTrue(a.mini.commands.isEmpty());
 }
 @Test public void storageFailureEndsAudioInsteadOfRestartingIt(){a.mini.ready=true;a.mini.audioAvailable=true;assertTrue(a.mini.uploadAudio(0,new byte[12]));a.mini.awaitingAck=true;a.mini.lastSent=7;a.mini.inFlightKind=4;a.mini.inFlight=SoundSettings.packet(1);a.mini.notifyAck(new byte[]{0x45,4,7,0,2});assertFalse(a.mini.audioBusy());assertFalse(a.mini.audioError().isEmpty());}
 @Test public void extendedStatePersistsEvenWhileReading()throws Exception{byte[]p=new byte[20];p[0]=0x70;p[1]=4;p[2]=31;p[3]=32;p[4]=3;p[6]=(byte)255;p[7]=77;p[12]=1;MiniPacket.checksum(p);a.mini.listener.settings(p);assertTrue(a.persistence.flush(false));String raw=a.getSharedPreferences("demo",0).getString("game","");assertFalse(raw.isEmpty());assertEquals(77,GameCodec.decode(raw,20).scores[31]);}
 @Test public void repeatedWifiPartsDoNotDuplicateNetworkButtons(){a.mini.ready=true;a.wifiScreen.show();
  a.wifiScreen.receive(WifiScreenTest.status(3));a.wifiScreen.startScan();
  byte[] ready=WifiScreenTest.status(3);ready[11]=1;ready[12]=1;MiniPacket.checksum(ready);
  a.wifiScreen.receive(ready);byte[]p=MiniPacket.packet(0x67,0);p[2]=1;p[5]=1;p[8]=65;for(int round=0;round<2;round++)for(int part=0;part<3;part++){p[4]=(byte)part;MiniPacket.checksum(p);a.wifiScreen.receive(p);}assertEquals(1,a.wifiScreen.list.getChildCount());}
}
