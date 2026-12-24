package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.os.Bundle;
import android.os.Looper;
import java.time.Duration;
import java.util.Arrays;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadow.api.Shadow;

/** User-visible regression, with ordered, entirely synthetic GATT responses and no device writes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={35,37},qualifiers="w360dp-h800dp-mdpi",shadows=BleGameRoundEvidenceTest.SubscribeShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class BleGameRoundEvidenceTest {
 @Implements(BluetoothGatt.class)
 public static class SubscribeShadow extends ReadableGattShadow {
  BluetoothGattCharacteristic registered; BluetoothGattDescriptor descriptor;
  @Implementation protected boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean enabled) {
   boolean accepted=super.setCharacteristicNotification(c,enabled);if(accepted&&enabled)registered=c;return accepted;
  }
  // Android binder is absent: accept only the actual CCCD on a registered characteristic.
  // The test, like a peer, delivers the success callback separately.
  @Implementation(minSdk=33) protected int writeDescriptor(BluetoothGattDescriptor d,byte[] value) {
   if(registered==null||registered.getDescriptor(MiniBle.CCCD)!=d||
      !Arrays.equals(value,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE))return BluetoothStatusCodes.ERROR_UNKNOWN;
   descriptor=d;return BluetoothStatusCodes.SUCCESS;
  }
 }

 static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 static byte[] scoped(int question,int token,int revision){
  byte[] p=new byte[20];p[0]=0x58;p[1]=(byte)token;p[2]=Game.READING;p[3]=64;p[4]=15;
  p[7]=100;p[8]=1;p[10]=45;p[11]=p[12]=p[13]=(byte)255;p[14]=(byte)question;p[15]=(byte)(question>>8);
  FirmwareFile.word(p,16,revision);return p;
 }
 static byte[] scores(int question,int score){
  byte[] p=MiniPacket.packet(0x53,0);p[2]=(byte)score;p[3]=(byte)(score>>8);
  p[10]=(byte)question;p[11]=(byte)(question>>8);MiniPacket.checksum(p);return p;
 }
 // Resync can also ask for the three parts of the lamp's hotspot metadata.
 // These are read operations, encoded in writes to the command characteristic.
 // Any queued or transmitted gameplay command must still fail this test.
 static void onlyHotspotReads(MiniBle m) {
  byte[][] permitted=LampHotspot.readAll();
  for(byte[] cmd:m.commands) {
   int part=cmd.length>3?cmd[3]&255:-1;
   assertTrue("unexpected command length/index",cmd.length==20&&part<3&&part>=0);
   assertArrayEquals("resync must not queue a game change",permitted[part],cmd);
  }
  if(m.sentPayload!=null) {
   byte[] p=m.sentPayload;int part=p.length>3?p[3]&255:-1;
   assertTrue("unexpected transmitted command or index",p.length==20&&part>=0&&part<3);
   assertArrayEquals("resync must not send a game change",Arrays.copyOf(permitted[part],17),Arrays.copyOf(p,17));
  }
 }
 static final class Peer {
  final MiniBle m; final BluetoothGatt g; final BluetoothGattService service; final boolean scopedPeer;
  final BluetoothGattCharacteristic tx,access; final SubscribeShadow shadow;
  Peer(MainActivity a){this(a,true);}
  Peer(MainActivity a,boolean scopedPeer){
   this.scopedPeer=scopedPeer;m=a.mini;BluetoothDevice d=BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF");
   g=d.connectGatt(a.getApplicationContext(),false,m.callbacks);
   service=new BluetoothGattService(MiniBle.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
   tx=add(scopedPeer?MiniBle.SCOPED_TX:MiniBle.TX,BluetoothGattCharacteristic.PROPERTY_READ|BluetoothGattCharacteristic.PROPERTY_NOTIFY);
   tx.addDescriptor(new BluetoothGattDescriptor(MiniBle.CCCD,BluetoothGattDescriptor.PERMISSION_WRITE));
   add(MiniBle.RX,BluetoothGattCharacteristic.PROPERTY_WRITE);
   access=add(UUID.fromString("91510024-19aa-4410-b503-74da6065c010"),BluetoothGattCharacteristic.PROPERTY_READ);
   for(int i=1;i<=5;i++)add(m.readIds[i],BluetoothGattCharacteristic.PROPERTY_READ);
   shadow=Shadow.extract(g);shadow.addDiscoverableService(service);shadow.allowCharacteristicNotification(tx);
   m.gatt=g;m.retryDevice=d;
   m.callbacks.onConnectionStateChange(g,BluetoothGatt.GATT_SUCCESS,BluetoothProfile.STATE_CONNECTED);
   Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(750));
   assertTrue("production setup is waiting for its access read",m.accessPending&&m.readGate.pending());
   reply(access,new byte[]{1});
   assertSame("production registered the actual scoped characteristic",tx,shadow.registered);
   assertSame("production submitted the correct CCCD",tx.getDescriptor(MiniBle.CCCD),shadow.descriptor);
   assertTrue(m.subscribing&&m.subscriptionWritePending);
   m.callbacks.onDescriptorWrite(g,shadow.descriptor,BluetoothGatt.GATT_SUCCESS);idle();
   hydrate(38,4,100,11);assertTrue(m.connected());
  }
  BluetoothGattCharacteristic add(UUID id,int props) {
   BluetoothGattCharacteristic c=new BluetoothGattCharacteristic(id,props,BluetoothGattCharacteristic.PERMISSION_READ|BluetoothGattCharacteristic.PERMISSION_WRITE);
   service.addCharacteristic(c);ReflectionHelpers.setField(c,"mService",service);return c;
  }
  void reply(BluetoothGattCharacteristic c,byte[] data) {
   c.setValue(data);assertTrue(shadow.readIncomingCharacteristic(c));idle();
  }
  void send(byte[] bytes){m.callbacks.onCharacteristicChanged(g,tx,bytes);idle();}
  void hydrate(int q,int token,int gen,int score){
   Game rules=new Game();rules.points=5;
   byte[] legacy={0x54,4,Game.READING,0,(byte)token,15,48,0,0,100,1,0,0,45,-1,-1,-1,-1,0,0};
   byte[][] fields={scopedPeer?scoped(q,token,gen):legacy,MiniPacket.colors(rules),MiniPacket.effects(rules,new LedSettings()),
       MiniPacket.rules(rules,new LedSettings()),scores(q,score),new LightSettings().packet()};
   for(int i=0;i<fields.length;i++){
    assertEquals(i,m.readStage);assertTrue("remote response requires an open ATT read",m.readGate.pending()&&m.busy);
    reply(service.getCharacteristic(m.readIds[i]),fields[i]);
   }
  }
  void startScores(){m.readStage=4;m.requestRead(g);assertTrue(m.readGate.pending()&&m.busy);}
  void scoreReply(int q,int value){reply(service.getCharacteristic(m.readIds[4]),scores(q,value));}
 }
 static ActivityController<MainActivity> open(){
  StartupUi.stillClock();
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  c.get().otaNotice.stop();return c;
 }
 @Test public void historicalPressUsesQuestionNotShiftedTokenAfterRotation(){
  ActivityController<MainActivity> first=open();MainActivity a=first.get();Peer p=new Peer(a);MiniBle m=p.m;
  assertEquals(38,a.game.round);
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  assertSame(p.g,m.gatt);assertTrue(a.destroyed);
  byte[] buzz={0x50,4,11,0,0,1,4,12};p.send(buzz);p.send(buzz); // Duplicate delivery of one press.
  p.send(scoped(39,5,101)); // Other console moves on before the phone Activity is back.
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start());
  MainActivity b=second.get();
  try {
   assertSame(m,b.mini);assertSame(p.g,m.gatt);
   second.resume().visible();b.otaNotice.stop();idle();p.hydrate(39,5,101,11);
   assertEquals(39,b.game.round);assertEquals("no replayed score",11,b.game.scores[0]);
   assertEquals("one press, one journal entry",1,b.game.history.stream().filter(e->e.contains("фальстарт")).count());
   String entry=b.game.history.stream().filter(e->e.contains("фальстарт")).findFirst().get();
   b.goPage(3);assertNotNull(ActivitySmokeTest.findText(b.root,entry));
   assertTrue("journal actual="+entry+"; expected question 38",entry.contains("Питання 38 ·"));
   assertFalse(a.game.history.toString().contains("фальстарт"));
  } finally { b.finish();second.pause().stop().destroy(); }
 }
 @Test public void earlierScoreReadShouldNotRollBackNewScopedQuestion(){
  ActivityController<MainActivity> ctl=open();MainActivity a=ctl.get();
  try{
   Peer p=new Peer(a);a.gameHub.chooseButtons();assertEquals(38,a.game.round);assertEquals(11,a.game.scores[0]);
   p.startScores();p.send(scoped(39,5,101));assertEquals(39,a.game.round);p.scoreReply(38,7);
   assertEquals("latest remote board is unaffected",39,p.m.boardSnapshot[18]);
   a.render();assertEquals("visible phone header","Питання 39",a.brandTitle.getText().toString());
   assertEquals("last confirmed value remains until fresh scores",11,a.game.scores[0]);
   p.startScores();p.scoreReply(39,19);assertEquals(19,a.game.scores[0]);assertEquals(39,a.game.round);
   assertTrue(p.m.commands.isEmpty());assertNull("no phone command to the lamp",p.m.sentPayload);
  } finally {a.finish();ctl.pause().stop().destroy();}
 }
 @Test public void scoreReadBufferedDuringHydrationCannotMixPreviousQuestionIntoNowVisibleRound(){
  ActivityController<MainActivity> ctl=open();MainActivity a=ctl.get();
  try{
   Peer p=new Peer(a);a.gameHub.chooseButtons();MiniBle m=p.m;
   m.refreshSettings();assertFalse(m.ready);
   p.reply(p.tx,scoped(38,4,100));
   Game rules=new Game();rules.points=5;
   byte[][] early={MiniPacket.colors(rules),MiniPacket.effects(rules,new LedSettings()),
       MiniPacket.rules(rules,new LedSettings()),scores(38,7)};
   for(int i=1;i<=4;i++){assertEquals(i,m.readStage);p.reply(p.service.getCharacteristic(m.readIds[i]),early[i-1]);}
   p.send(scoped(39,5,101));assertFalse(m.ready);
   p.reply(p.service.getCharacteristic(m.readIds[5]),new LightSettings().packet());assertTrue(m.ready);
   a.render();assertEquals("Питання 39",a.brandTitle.getText().toString());
   assertEquals("old score buffered before newer snapshot is discarded",11,a.game.scores[0]);
   onlyHotspotReads(m);String before=Arrays.deepToString(m.commands.toArray());
   p.startScores();p.scoreReply(39,19);assertEquals(19,a.game.scores[0]);onlyHotspotReads(m);
   assertEquals("gameplay reads must not append any transport command",before,Arrays.deepToString(m.commands.toArray()));
  } finally {a.finish();ctl.pause().stop().destroy();}
 }
 @Test public void legacyPeerWithoutScopedQuestionStillAcceptsAuthoritativeFullScoreReply(){
  ActivityController<MainActivity> ctl=open();MainActivity a=ctl.get();
  try{
   Peer p=new Peer(a,false);assertEquals(MiniBle.TX,p.m.readIds[0]);assertEquals(17,p.m.boardSnapshot.length);
   p.startScores();p.scoreReply(39,19);
   assertEquals("legacy full question still comes from scores",39,a.game.round);assertEquals(19,a.game.scores[0]);
   assertTrue(p.m.commands.isEmpty());
  } finally {a.finish();ctl.pause().stop().destroy();}
 }
}
