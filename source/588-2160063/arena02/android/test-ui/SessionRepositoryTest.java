package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.content.Context;
import android.os.Looper;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SessionRepositoryTest {
 Context context;SessionRepository.Lease last;
 static class Observer implements MiniBle.Listener {int status,live,missing;final java.util.ArrayList<ControllerHardwareEvent> history=new java.util.ArrayList<>();public void status(String s){status++;}public void snapshot(int[]v){}public void settings(byte[]v){}public void devices(List<BluetoothDevice>v){}public void hardware(int t,boolean d,int k,int a){live++;}public void historicalHardware(ControllerHardwareEvent e){history.add(e);}public void historyGap(int dropped){missing+=dropped;}}
 @Before public void setup(){context=RuntimeEnvironment.getApplication();}
 @After public void cleanup(){if(last!=null)last.repository.release(last,false);}
 SessionRepository.Lease open(Observer o){return last=SessionRepository.acquire(context,o);}
 void link(SessionRepository.Lease l){BluetoothDevice d=BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF");l.transport.gatt=d.connectGatt(context,false,new BluetoothGattCallback(){});assertNotNull(l.transport.gatt);l.transport.physicalConnected=true;l.transport.ready=true;}
 @Test public void overlapRetiresOldOwnerAndRejectsStaleRelease(){Observer a=new Observer(),b=new Observer();SessionRepository.Lease one=open(a);SessionRepository.Lease two=open(b);assertNotSame(one.transport,two.transport);assertFalse(one.repository.owns(one));assertFalse(one.repository.release(one,true));assertTrue(two.repository.owns(two));one.transport.listener.status("retired callback");one.transport.listener.hardware(0,true,1,0);assertEquals(0,b.status);assertEquals(0,b.live);two.transport.status("new state");assertEquals(0,a.status);assertEquals(1,b.status);}
 @Test public void contextReceiverTeardownCannotLeakGattOrQueuedWrites(){
  SessionRepository.Lease lease=open(new Observer());link(lease);MiniBle mini=lease.transport;
  mini.indicatorCharacteristic=mini.indicatorCapability=true;mini.lastIndicator=new byte[20];
  mini.commands.add(MiniPacket.packet(0x74,0));
  context.unregisterReceiver(mini.radioReceiver); // The owner flag has not observed Context cleanup yet.
  assertFalse(lease.repository.release(lease,false));
  assertNull(mini.gatt);assertTrue(mini.commands.isEmpty());assertTrue(mini.retiring.isEmpty());
  assertFalse(mini.receiverRegistered);assertFalse(mini.indicatorSettingsSupported());assertNull(mini.lastIndicator);
  mini.close(); // A second cleanup remains harmless.
 }
 @Test public void rulesTransactionUsesOnlyGameplayLanesAndCurrentLease(){
  SessionRepository.Lease old=open(new Observer()),lease=open(new Observer());link(lease);
  MiniBle mini=lease.transport;Game rules=new Game();rules.points=7;LedSettings led=new LedSettings();
  assertFalse(old.repository.sendRules(old,rules,led));
  mini.busy=true;assertFalse(lease.repository.sendRules(lease,rules,led));mini.busy=false;
  mini.writePending=true;assertFalse(lease.repository.sendRules(lease,rules,led));mini.writePending=false;
  mini.lastEffects=MiniPacket.effects(rules,led);mini.lastRules=MiniPacket.rules(rules,led);
  assertTrue(lease.repository.sendRules(lease,rules,led));
  assertArrayEquals(MiniPacket.effects(rules,led),mini.newEffects);assertArrayEquals(MiniPacket.rules(rules,led),mini.newRules);
  assertNull(mini.lastEffects);assertNull(mini.lastRules);assertNull(mini.newLamp);assertNull(mini.newColors);assertNull(mini.newest);
  for(byte[] profile:mini.newProfiles)assertNull(profile);
  assertFalse(lease.repository.sendRules(lease,rules,led));
 }
 @Test public void retainedGattChangesSubscriberWithoutReconnect(){Observer a=new Observer(),b=new Observer();SessionRepository.Lease one=open(a);link(one);BluetoothGatt old=one.transport.gatt;assertTrue(one.repository.release(one,true));one.transport.status("no subscriber");assertEquals(0,a.status);SessionRepository.Lease two=open(b);assertTrue(two.reused);assertSame(one.transport,two.transport);assertSame(old,two.transport.gatt);two.transport.status("new subscriber");assertEquals(0,a.status);assertEquals(1,b.status);}
 @Test public void unsafeHandoffAndTimeoutRetireTransport(){SessionRepository.Lease one=open(new Observer());link(one);one.transport.busy=true;assertFalse(one.repository.release(one,true));assertNull(one.transport.gatt);SessionRepository.Lease two=open(new Observer());link(two);assertTrue(two.repository.release(two,true));Shadows.shadowOf(Looper.getMainLooper()).idleFor(16,TimeUnit.SECONDS);assertNull(two.transport.gatt);SessionRepository.Lease three=open(new Observer());assertFalse(three.reused);assertNotSame(two.transport,three.transport);}

 @Test public void gapHistoryReplayedOnceOnlyAfterHydration(){
  Observer a=new Observer(),b=new Observer();SessionRepository.Lease one=open(a);link(one);
  int[] snap=new int[17];snap[0]=Game.READING;one.transport.listener.snapshot(snap);
  assertTrue(one.repository.release(one,true));
  one.transport.listener.hardware(0,true,1,12);
  snap[0]=Game.OPEN;one.transport.listener.snapshot(snap);
  one.transport.listener.hardware(1,true,1,0);one.transport.listener.hardware(1,false,1,0);
  SessionRepository.Lease two=open(b);two.transport.listener.snapshot(snap);
  assertTrue(b.history.isEmpty());two.transport.listener.hydrationComplete();
  assertEquals(2,b.history.size());assertEquals(Game.READING,b.history.get(0).phase);assertEquals(Game.OPEN,b.history.get(1).phase);
  assertEquals(0,b.live);two.transport.listener.hydrationComplete();assertEquals(2,b.history.size());
  Game game=new Game();game.round=1;int score=game.scores[0];for(ControllerHardwareEvent e:b.history)e.append(game);assertEquals(score,game.scores[0]);assertEquals(2,game.history.size());
  two.transport.listener.hardware(0,true,1,0);assertEquals(1,b.live);
 }
 @Test public void journalBoundedAndResetDoesNotReplayOldSession(){
  SessionRepository.Lease one=open(new Observer());link(one);assertTrue(one.repository.release(one,true));
  for(int i=0;i<200;i++)one.transport.listener.hardware(0,true,1,0);
  Observer b=new Observer();SessionRepository.Lease two=open(b);two.transport.listener.hydrationComplete();assertEquals(150,b.history.size());assertEquals(50,b.missing);
  assertTrue(two.repository.release(two,true));two.transport.listener.hardware(0,true,1,0);two.transport.listener.sessionReset();
  Observer c=new Observer();SessionRepository.Lease three=open(c);three.transport.listener.hydrationComplete();assertEquals(0,c.history.size());assertEquals(1,c.missing);
 }
 @Test public void serviceRetainsOrphanOnlyForCurrentTransport(){
  SessionRepository.Lease one=open(new Observer());link(one);
  ConnectionService svc=Robolectric.buildService(ConnectionService.class).create().get();
  assertFalse(SessionRepository.serviceStarted(svc,one.transportId+1));assertTrue(SessionRepository.serviceStarted(svc,one.transportId));
  assertTrue(one.repository.release(one,true));Shadows.shadowOf(Looper.getMainLooper()).idleFor(16,TimeUnit.SECONDS);assertNotNull(one.transport.gatt);
  SessionRepository.serviceStopped(svc);Shadows.shadowOf(Looper.getMainLooper()).idleFor(16,TimeUnit.SECONDS);assertNull(one.transport.gatt);
 }

 @Test public void retiredUiCannotControlOrForgetNewSession(){
  SessionRepository.Lease first=open(new Observer()),next=open(new Observer());
  link(next);Context c=context;
  android.content.SharedPreferences prefs=c.getSharedPreferences("demo",0);
  prefs.edit().putBoolean("rememberController",true).putString("controllerAddress","AA:BB:CC:DD:EE:FF").commit();
  assertFalse(first.repository.owns(null));
  assertFalse(first.repository.scan(first));
  assertFalse(first.repository.connect(first,BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF")));
  assertFalse(first.repository.reconnectSaved(first,"AA:BB:CC:DD:EE:FF"));
  assertFalse(first.repository.disconnectByUser(first));
  first.repository.pause(first,false);
  assertTrue(next.transport.connected());assertTrue(prefs.getBoolean("rememberController",false));
  assertTrue(next.repository.disconnectByUser(next));
  assertTrue(next.transport.userDetached);assertFalse(prefs.getBoolean("rememberController",true));
 }
 @Test public void normalConnectionCommandsCannotInterruptPinnedUpdate(){
  SessionRepository.Lease l=open(new Observer());link(l);
  UpdateCoordinator.Ticket ticket=UpdateCoordinator.claim(context,UpdateCoordinator.Kind.LAMP_STAGE,new Object(),null,"AA:BB:CC:DD:EE:FF",2160037);
  try{assertNotNull(ticket);assertTrue(l.repository.pinStage(l,ticket));
   assertFalse(l.repository.scan(l));assertFalse(l.repository.connect(l,BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:01")));
   assertFalse(l.repository.reconnectSaved(l,"AA:BB:CC:DD:EE:01"));
   l.repository.pause(l,false);assertTrue(l.transport.connected());
  }finally{l.repository.unpinStage(ticket);UpdateCoordinator.release(ticket);}
 }

 @Test public void otaRecoveryRequiresExactPeerTicketAndTransport(){
  SessionRepository.Lease first=open(new Observer()),next=open(new Observer());
  String address="AA:BB:CC:DD:EE:FF",other="AA:BB:CC:DD:EE:01";
  UpdateCoordinator.Ticket ticket=UpdateCoordinator.claim(context,UpdateCoordinator.Kind.LAMP_STAGE,new Object(),null,address,2160037);
  try{
   assertNotNull(ticket);
   assertFalse(next.repository.updateRecoveryAllowed(first,ticket,next.transport,address));
   assertFalse(next.repository.updateRecoveryAllowed(next,ticket,first.transport,address));
   assertFalse(next.repository.updateRecoveryAllowed(next,ticket,next.transport,other));
   assertTrue(next.repository.updateRecoveryAllowed(next,ticket,next.transport,address));
   assertTrue(next.repository.pinStage(next,ticket));
   assertTrue(next.repository.updateRecoveryAllowed(null,ticket,next.transport,address));
   next.transport.userDetached=true;assertFalse(next.repository.updateRecoveryAllowed(null,ticket,next.transport,address));
   next.transport.userDetached=false;
  }finally{next.repository.unpinStage(ticket);UpdateCoordinator.release(ticket);}
  assertFalse(next.repository.updateRecoveryAllowed(next,ticket,next.transport,address));
 }
 @Test public void backgroundRetainsGattWhileHydratingAndDisablesDiscovery(){
  SessionRepository.Lease lease=open(new Observer());link(lease);
  MiniBle mini=lease.transport;BluetoothGatt old=mini.gatt;
  mini.hadReadySession=true;mini.ready=false;mini.busy=true;
  lease.repository.pause(lease,false);
  assertSame(old,mini.gatt);
  assertFalse(mini.foregroundAllowed);
  assertFalse(lease.repository.scan(lease));
  assertFalse(lease.repository.connect(lease,BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:01")));
  mini.connectTimeout.run();
  assertSame(old,mini.gatt);
  mini.ready=true;mini.busy=false;
  lease.repository.resume(lease);
  assertSame(old,mini.gatt);
  assertTrue(mini.foregroundAllowed);
 }
 @Test public void backgroundLossDefersOnlyAStillRememberedPeer(){
  SessionRepository.Lease lease=open(new Observer());link(lease);
  MiniBle mini=lease.transport;mini.hadReadySession=true;
  BluetoothDevice peer=BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF");
  mini.retryDevice=peer;
  android.content.SharedPreferences prefs=context.getSharedPreferences("demo",0);
  prefs.edit().putBoolean("rememberController",true).putString("controllerAddress",peer.getAddress()).commit();
  lease.repository.pause(lease,false);
  mini.connectionFailure(257);
  assertNull(mini.gatt);
  assertSame(peer,mini.radioRestoreDevice);
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(31,TimeUnit.SECONDS);
  assertFalse(mini.active());
  prefs.edit().putBoolean("rememberController",false).apply();
  lease.repository.resume(lease);
  assertNull(mini.radioRestoreDevice);
  assertFalse(mini.active());
  assertFalse(lease.repository.reconnectSaved(lease,peer.getAddress()));
 }
 @Test public void expiredCleanupCannotRetireSuccessorTransport(){
  SessionRepository.Lease first=open(new Observer()),next=open(new Observer());
  link(next);BluetoothGatt g=next.transport.gatt;int gen=next.transport.connectionGeneration;
  next.repository.retireUncertainExchange(first.transport,g,gen);
  next.repository.retireUncertainExchange(next.transport,g,gen+1);
  assertSame(g,next.transport.gatt);
  UpdateCoordinator.Ticket ticket=UpdateCoordinator.claim(context,UpdateCoordinator.Kind.LAMP_STAGE,new Object(),null,"AA:BB:CC:DD:EE:FF",2160037);
  try{next.repository.retireUncertainExchange(next.transport,g,gen);assertSame(g,next.transport.gatt);}
  finally{UpdateCoordinator.release(ticket);}
 }
}
