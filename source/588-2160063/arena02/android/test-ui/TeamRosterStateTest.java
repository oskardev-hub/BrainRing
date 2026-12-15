package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.content.Context;
import java.util.List;
import java.util.ArrayList;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class TeamRosterStateTest {
 static byte[] row(int i,int count,int token,int slot,int score){
  byte[] p=new byte[20];p[0]=0x70;p[1]=4;p[2]=(byte)i;p[3]=(byte)count;p[4]=3;p[6]=(byte)slot;p[7]=(byte)score;p[8]=(byte)(score>>8);p[12]=(byte)token;MiniPacket.checksum(p);return p;
 }
 static byte[] name(int i,int at,int length,String value){
  byte[] p=new byte[20];p[0]=0x71;p[1]=4;p[2]=(byte)i;p[3]=(byte)at;p[4]=(byte)length;
  byte[] raw=value.getBytes(java.nio.charset.StandardCharsets.UTF_8);System.arraycopy(raw,0,p,5,Math.min(raw.length,12));MiniPacket.checksum(p);return p;
 }
 static class Observer implements MiniBle.Listener {
  final List<TeamRosterState.Update> updates=new ArrayList<>();
  public void status(String v){}public void snapshot(int[] v){}public void settings(byte[] v){}
  public void devices(List<BluetoothDevice> d){}public void hardware(int t,boolean d,int k,int a){}
  public void roster(TeamRosterState.Update u,boolean historical){updates.add(u);}
 }
 @Test public void validatesRosterAndFragmentBoundaries(){
  TeamRosterState s=new TeamRosterState();
  assertNull(s.receive(row(0,33,1,0,0)));assertNull(s.receive(row(0,4,1,32,0)));
  assertEquals(300,s.receive(row(31,32,1,0,300)).score);
  assertNull(s.receive(name(31,12,20,"ijklmnop")));
  assertNull(s.receive(name(31,0,20,"abcdefghijkl")));
  assertNull(s.receive(name(31,12,21,"mnopqrstx")));
  assertEquals("abcdefghijklmnopqrst",s.receive(name(31,12,20,"mnopqrst")).name);
  assertNull(s.receive(name(31,12,20,"mnopqrst")));
  assertNull(s.receive(name(31,0,20,"abcdefghijkl")));
  s.receive(row(0,4,2,255,0));assertEquals(0,s.received(31));assertNull(s.receive(name(31,12,20,"mnopqrst")));
 }
 @Test public void queueIsScopedToRoundAndController(){
  TeamRosterState s=new TeamRosterState();Game game=new Game();game.resize(32);game.round=255;
  s.receive(row(31,32,255,0,7));s.receive(row(5,32,255,1,8));s.rebuildQueue(game);
  assertEquals(java.util.Arrays.asList(31,5),game.order);
  game.round=256;s.receive(row(4,32,0,0,2));s.rebuildQueue(game);
  assertEquals(java.util.Arrays.asList(4),game.order);s.reset();assertEquals(255,s.position(4));
 }
 @Test public void gapReplaysOnlyLatestRosterAfterHydrationAndResetDropsOldState(){
  Observer a=new Observer(),b=new Observer();TransportEvents e=new TransportEvents(a);
  e.settings(row(31,32,1,1,12));assertEquals(1,a.updates.size());
  e.settings(name(31,0,20,"abcdefghijkl"));e.beginGap();
  e.settings(name(31,12,20,"mnopqrst"));
  e.settings(row(31,32,1,1,15));e.settings(row(31,32,1,0,17));
  e.attach(b);assertTrue(b.updates.isEmpty());e.hydrationComplete();
  assertEquals(2,b.updates.size());assertEquals(17,b.updates.get(0).score);assertEquals("abcdefghijklmnopqrst",b.updates.get(1).name);
  e.beginGap();e.settings(row(31,32,1,1,99));e.sessionReset();e.attach(b);e.hydrationComplete();assertEquals(2,b.updates.size());
 }
 @Test public void removalTransactionChecksOwnerGenerationAndConfirmation(){
  Context app=RuntimeEnvironment.getApplication();SessionRepository.Lease a=SessionRepository.acquire(app,new Observer());
  try{
   a.transport.ready=true;a.transport.suiteAvailable=true;Game g=new Game();g.resize(6);g.names[2]="Removed";g.names[3]="Keep";g.scores[3]=99;
   assertTrue(a.repository.removeTeam(a,2,6,true,100));assertEquals(6,g.teamCount);
   assertFalse(a.repository.removeTeam(a,1,6,true,101));assertFalse(a.repository.applyRemoval(a,g,4,102));
   assertTrue(a.repository.applyRemoval(a,g,5,103));assertEquals(5,g.teamCount);assertEquals("Keep",g.names[2]);assertEquals(99,g.scores[2]);
   a.transport.commands.clear();assertTrue(a.repository.removeTeam(a,1,5,true,104));a.transport.connectionGeneration++;
   assertFalse(a.repository.applyRemoval(a,g,4,105));assertEquals(5,g.teamCount);
   a.transport.commands.clear();assertTrue(a.repository.removeTeam(a,1,5,true,106));
   SessionRepository.Lease b=SessionRepository.acquire(app,new Observer());
   try{assertFalse(a.repository.applyRemoval(a,g,4,107));assertFalse(b.repository.applyRemoval(b,g,4,107));}finally{b.repository.release(b,false);}
  }finally{a.repository.release(a,false);}
 }
}
