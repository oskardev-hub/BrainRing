package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.content.SharedPreferences;import java.lang.reflect.*;import java.util.concurrent.*;import java.util.concurrent.atomic.AtomicInteger;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class AuditBoundaryTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void wifiHydrationPreservesUserSsid(){a.mini.ready=true;a.wifiScreen.show();a.wifiScreen.ssid.setText("My draft");for(int part=0;part<3;part++){byte[]p=MiniPacket.packet(0x67,0);p[2]=2;p[3]=(byte)part;p[4]=3;p[5]=79;p[6]=76;p[7]=68;MiniPacket.checksum(p);a.wifiScreen.receive(p);}assertEquals("My draft",a.wifiScreen.ssid.getText().toString());}
 @Test public void oldCapabilitiesCannotLeakToNewController(){a.mini.suiteAvailable=a.mini.profilesAvailable=a.mini.deviceMetadata=true;a.mini.disconnect();assertFalse(a.mini.suiteAvailable);assertFalse(a.mini.profilesAvailable);assertFalse(a.mini.deviceMetadata);}
 @Test public void newRosterCanUndoBackToFour(){Game g=new Game();g.scores[0]=18;g.teamCount(32,10);assertEquals(32,g.teamCount);assertTrue(g.undo(20));assertEquals(4,g.teamCount);assertEquals(18,g.scores[0]);}
 @Test public void partialModernSaveFallsBackToBackup()throws Exception{Game g=new Game();g.scores[0]=16;org.json.JSONObject damaged=new org.json.JSONObject(GameCodec.encode(g,10));damaged.remove("teams");assertEquals(16,GameStateJournal.restore(damaged.toString(),GameCodec.encode(g,10),20).scores[0]);}
 @Test public void extensionDisconnectResetsQueueAndNameAssembler(){byte[] row=new byte[20];row[0]=0x70;row[1]=4;row[3]=4;row[6]=0;row[12]=1;MiniPacket.checksum(row);a.mini.listener.settings(row);byte[] name=new byte[20];name[0]=0x71;name[1]=4;name[4]=20;java.util.Arrays.fill(name,5,17,(byte)65);MiniPacket.checksum(name);a.mini.listener.settings(name);assertEquals(1,a.rosterState().token());assertEquals(0,a.rosterState().position(0));assertEquals(12,a.rosterState().received(0));a.mini.label="Connected";a.mini.disconnect();assertEquals(-1,a.rosterState().token());assertEquals(255,a.rosterState().position(0));assertEquals(0,a.rosterState().received(0));}
 @Test public void localRulesCannotModifyControllerDraft()throws Exception{a.localBackup=a.game;a.localMode=true;a.remoteMode=false;a.game=new Game();a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();SharedPreferences pref=a.getSharedPreferences("demo",0);pref.edit().putString("userRules","sentinel").putBoolean("userRulesPending",true).commit();a.loadDraft();a.dSeconds=47;assertTrue(a.applyRules());assertEquals("sentinel",pref.getString("userRules",""));assertTrue(pref.getBoolean("userRulesPending",false));}
 @Test public void asyncDiskFailureIsReported()throws Exception{
  AtomicInteger errors=new AtomicInteger();
  SharedPreferences.Editor editor=(SharedPreferences.Editor)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(p,m,v)->m.getName().equals("commit")?Boolean.FALSE:p);
  SharedPreferences pref=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,v)->m.getName().equals("edit")?editor:"");
  GameRepository repo=new GameRepository(pref,()->errors.incrementAndGet());assertTrue(repo.save(new Game(),1,false));repo.close();Field f=GameRepository.class.getDeclaredField("writer");f.setAccessible(true);assertTrue(((ExecutorService)f.get(repo)).awaitTermination(3,TimeUnit.SECONDS));assertEquals(1,errors.get());
 }
 @Test public void audioReadbackDoesNotEraseFailure(){a.mini.ready=a.mini.audioAvailable=true;a.mini.audioError="failed";assertTrue(a.mini.audioCommand(SoundSettings.packet(5)));assertEquals("failed",a.mini.audioError);}
}
