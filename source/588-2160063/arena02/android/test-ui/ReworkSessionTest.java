package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;import android.os.*;
import android.bluetooth.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;
import org.robolectric.shadow.api.Shadow;
import java.util.UUID;
import org.robolectric.util.ReflectionHelpers;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi",shadows=ReworkSessionTest.SubscribeShadow.class) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ReworkSessionTest {
 @Implements(BluetoothGatt.class)
 public static class SubscribeShadow extends ReadableGattShadow {
  BluetoothGattCharacteristic registered;
  BluetoothGattDescriptor descriptor;
  // Robolectric implements service discovery only from API 26; the platform API is older.
  @Implementation protected boolean discoverServices(){return super.discoverServices();}
  @Implementation protected boolean setCharacteristicNotification(BluetoothGattCharacteristic c,boolean enabled){
   boolean accepted=super.setCharacteristicNotification(c,enabled);
   if(accepted&&enabled)registered=c;
   return accepted;
  }
  private boolean startDescriptor(BluetoothGattDescriptor d,byte[] value){
   if(registered==null||registered.getDescriptor(MiniBle.CCCD)!=d||
       !Arrays.equals(value,BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE))return false;
   descriptor=d;return true;
  }
  @Implementation(maxSdk=32) protected boolean writeDescriptor(BluetoothGattDescriptor d){return startDescriptor(d,d.getValue());}
  @Implementation(minSdk=33) protected int writeDescriptor(BluetoothGattDescriptor d,byte[] value){
   return startDescriptor(d,value)?BluetoothStatusCodes.SUCCESS:BluetoothStatusCodes.ERROR_UNKNOWN;
  }
 }
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();a.otaNotice.stop();}
 @After public void stop(){a.mini.detachByUser();c.pause().stop().destroy();}
 @Test public void renderAndSerializationCannotAdvanceTheGame()throws Exception{
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.game.open(a.now());a.game.press(0,a.now());a.game.answerLeft=1;a.game.lastTick=a.now()-1000;a.build();a.render();GameCodec.encode(a.game,a.now());assertEquals(Game.WON,a.game.phase);assertEquals(1,a.game.answerLeft);a.tickSession();assertEquals(Game.EXPIRED,a.game.phase);
 }
 // The fixture supplies replies from the already connected lamp. It does not
 // request Bluetooth permissions, simulate pairing, or call a model reducer.
 private final class Peer {
  final BluetoothDevice device;
  final BluetoothGatt gatt;
  final BluetoothGattService service;
  final BluetoothGattCharacteristic name, scoped, legacy, access;
  final SubscribeShadow shadow;
  Peer(String address) {this(address,false);}
  Peer(String address,boolean handshake) {
   device=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address);
   gatt=device.connectGatt(a.getApplicationContext(),false,handshake?a.mini.callbacks:new BluetoothGattCallback(){});
   service=new BluetoothGattService(MiniBle.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
   name=handshake?null:add(a.mini.readIds[6],BluetoothGattCharacteristic.PROPERTY_READ);
   scoped=add(MiniBle.SCOPED_TX,BluetoothGattCharacteristic.PROPERTY_READ|BluetoothGattCharacteristic.PROPERTY_NOTIFY);
   legacy=add(MiniBle.TX,BluetoothGattCharacteristic.PROPERTY_NOTIFY);
   access=handshake?add(UUID.fromString("91510024-19aa-4410-b503-74da6065c010"),BluetoothGattCharacteristic.PROPERTY_READ):null;
   if(handshake){
    scoped.addDescriptor(new BluetoothGattDescriptor(MiniBle.CCCD,BluetoothGattDescriptor.PERMISSION_WRITE));
    add(MiniBle.RX,BluetoothGattCharacteristic.PROPERTY_WRITE);
    for(int i=1;i<=5;i++)add(a.mini.readIds[i],BluetoothGattCharacteristic.PROPERTY_READ);
   }
   shadow=Shadow.extract(gatt);
   shadow.addDiscoverableService(service);
   if(!handshake)gatt.discoverServices();
   // The API 23 shadow's discovery does not populate the Android service list.
   if (Build.VERSION.SDK_INT==23) {
    ReflectionHelpers.setField(service,"mDevice",device);
    ReflectionHelpers.setField(gatt,"mServices",new java.util.ArrayList<>(java.util.Collections.singletonList(service)));
   }
   if(!handshake)assertSame(service,gatt.getService(MiniBle.SERVICE));
  }
  void subscribeThroughHandshake() {
   MiniBle ble=a.mini;
   // The API 23 framework shadow does not retain connectGatt's callback.
   if(shadow.getGattCallback()==null)shadow.setGattCallback(ble.callbacks);
   shadow.allowCharacteristicNotification(scoped);
   ble.gatt=gatt;ble.retryDevice=device;
   ble.callbacks.onConnectionStateChange(gatt,BluetoothGatt.GATT_SUCCESS,BluetoothProfile.STATE_CONNECTED);
   Shadows.shadowOf(Looper.getMainLooper()).idleFor(750,TimeUnit.MILLISECONDS);
   assertSame(service,gatt.getService(MiniBle.SERVICE));
   assertTrue(ble.diagnostics(),ble.accessPending&&ble.readGate.pending());
   reply(access,new byte[]{1});
   if(ble.handshakeMtuPending){ble.callbacks.onMtuChanged(gatt,247,BluetoothGatt.GATT_SUCCESS);idle();}
   assertSame(scoped,shadow.registered);
   assertSame(scoped.getDescriptor(MiniBle.CCCD),shadow.descriptor);
   assertTrue(ble.subscribing&&ble.subscriptionWritePending);
   ble.callbacks.onDescriptorWrite(gatt,shadow.descriptor,BluetoothGatt.GATT_SUCCESS);idle();
   byte[] snapshot={0x58,4,Game.READING,64,15,0,0,100,1,0,45,-1,-1,-1,1,0,1,0,0,0};
   byte[] score=MiniPacket.packet(0x53,0);score[10]=1;MiniPacket.checksum(score);
   Game rules=new Game();
   byte[][] initials={snapshot,MiniPacket.colors(rules),MiniPacket.effects(rules,new LedSettings()),
       MiniPacket.rules(rules,new LedSettings()),score,new LightSettings().packet()};
   for(int i=0;i<initials.length;i++){
    assertEquals(i,ble.readStage);
    assertTrue(ble.readGate.pending());
    reply(service.getCharacteristic(ble.readIds[i]),initials[i]);
   }
   assertTrue(ble.diagnostics(),ble.connected());
   a.game.externalControl=a.remoteMode=true;
  }
  void reply(BluetoothGattCharacteristic chr,byte[] bytes){
   if(Build.VERSION.SDK_INT>=33)a.mini.callbacks.onCharacteristicRead(gatt,chr,bytes,BluetoothGatt.GATT_SUCCESS);
   else {chr.setValue(bytes);a.mini.callbacks.onCharacteristicRead(gatt,chr,BluetoothGatt.GATT_SUCCESS);}
   idle();
  }
  BluetoothGattCharacteristic add(UUID id,int properties) {
   BluetoothGattCharacteristic c=new BluetoothGattCharacteristic(id,properties,BluetoothGattCharacteristic.PERMISSION_READ);
   service.addCharacteristic(c);
   ReflectionHelpers.setField(c,"mService",service);
   return c;
  }
  void current() {
   a.mini.gatt=gatt;a.mini.retryDevice=device;a.mini.ready=a.mini.physicalConnected=true;
   a.mini.readIds[0]=MiniBle.SCOPED_TX;
   a.game.externalControl=a.remoteMode=true;
  }
  void reply(String text) {
   byte[] bytes=text.getBytes(StandardCharsets.UTF_8);
   if(Build.VERSION.SDK_INT>=33) a.mini.callbacks.onCharacteristicRead(gatt,name,bytes,BluetoothGatt.GATT_SUCCESS);
   else { name.setValue(bytes);a.mini.callbacks.onCharacteristicRead(gatt,name,BluetoothGatt.GATT_SUCCESS); }
  }
  void notify(BluetoothGattCharacteristic characteristic,byte[] frame) {
   if(Build.VERSION.SDK_INT>=33) a.mini.callbacks.onCharacteristicChanged(gatt,characteristic,frame);
   else { characteristic.setValue(frame);a.mini.callbacks.onCharacteristicChanged(gatt,characteristic); }
  }
 }
 private static final String KIT="AA:BB:CC:DD:EE:01", OTHER="AA:BB:CC:DD:EE:02";
 private static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 private static byte[] namePart(int team,int offset,byte[] text) {
  byte[] frame=new byte[20];frame[0]=0x71;frame[1]=4;frame[2]=(byte)team;frame[3]=(byte)offset;frame[4]=(byte)text.length;
  System.arraycopy(text,offset,frame,5,Math.min(12,text.length-offset));MiniPacket.checksum(frame);return frame;
 }

 @Test public void incomingNamePreservesFocusedRulesAndScreen(){
  Peer old=new Peer(OTHER),current=new Peer(KIT);current.current();
  a.page=2;a.settingsSection=0;a.build();
  EditText input=a.ruleInputs[0];assertNotNull(input);
  input.setText("47");assertTrue(input.requestFocus());input.setSelection(1,2);
  assertTrue(input.isFocused());assertSame(input,a.mainScroll.findFocus());
  ScrollView visiblePage=a.mainScroll;
  String previous=a.game.names[0];
  a.mini.readStage=6;
  a.mini.requestRead(current.gatt);
  assertTrue("The real ATT name read reserved its slot: "+a.mini.diagnostics(),a.mini.readGate.pending());
  old.reply("Інша лампа");idle();
  assertEquals(previous,a.game.names[0]);
  assertTrue("An old handle cannot consume the current read",a.mini.readGate.pending());
  current.reply("Синя команда");idle();
  assertFalse(a.mini.readGate.pending());
  assertEquals("Синя команда",a.game.names[0]);
  assertSame(visiblePage,a.mainScroll);assertSame(input,a.ruleInputs[0]);
  assertTrue(input.isFocused());assertSame(input,visiblePage.findFocus());
  assertEquals("47",input.getText().toString());assertEquals(1,input.getSelectionStart());assertEquals(2,input.getSelectionEnd());
 }

 @Test public void incomingExtendedNameUpdatesTeamInPlace(){
  Peer old=new Peer(OTHER),current=new Peer(KIT,true);current.subscribeThroughHandshake();
  byte[] roster=new byte[20];roster[0]=0x70;roster[1]=4;roster[2]=31;roster[3]=32;roster[4]=3;roster[6]=(byte)255;MiniPacket.checksum(roster);
  current.notify(current.scoped,roster);idle();assertEquals(32,a.game.teamCount);
  a.page=1;a.build();
  TextView label=a.liveTeamNames[31];assertNotNull(label);
  ScrollView visiblePage=a.mainScroll;
  String previous=label.getText().toString();
  String next="Команда Світла";
  byte[] text=next.getBytes(StandardCharsets.UTF_8),foreign={'N','O'};
  old.notify(old.scoped,namePart(31,0,foreign));
  current.notify(current.legacy,namePart(31,0,foreign));
  idle();
  assertEquals(previous,a.game.names[31]);
  current.notify(current.scoped,namePart(31,0,text));idle();
  assertEquals(previous,label.getText().toString());
  for(int offset=12;offset<text.length;offset+=12)current.notify(current.scoped,namePart(31,offset,text));
  idle();
  assertEquals(next,a.game.names[31]);assertEquals(next,label.getText().toString());
  assertSame(visiblePage,a.mainScroll);assertSame(label,a.liveTeamNames[31]);
 }

 @Test public void queuedOldGattCallbacksCannotMutateDisconnectedGame() throws Exception{
  Peer old=new Peer(KIT);old.current();
  Game live=a.game;String liveName=live.names[0];
  a.mini.readStage=6;a.mini.requestRead(old.gatt);assertTrue(a.mini.diagnostics(),a.mini.readGate.pending());
  old.reply("Не моє ім’я");
  old.notify(old.scoped,namePart(0,0,new byte[]{'N','O'}));
  // Both callbacks were posted to the real main handler before disconnect.
  a.mini.detachByUser();
  a.build();
  idle();
  assertSame(live,a.game);assertEquals(liveName,live.names[0]);
  assertFalse(a.localMode);
  assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));
  assertNull(a.mini.gatt);assertFalse(a.mini.readGate.pending());
 }

 @Test public void rehearsalDoesNotOverwriteTheControllerRecoveryCopy(){
  a.game.scores[0]=91;assertTrue(a.save(true));String live=a.getSharedPreferences("demo",0).getString("game","");a.localMode=true;a.game.scores[0]=2;assertTrue(a.save(true));assertEquals(live,a.getSharedPreferences("demo",0).getString("game",""));assertTrue(a.getSharedPreferences("rehearsal",0).getString("game","").contains("\"score\":2"));
 }
 @Test public void asyncWritesAreOrderedAndFlushBeforeLifecycleEnds()throws Exception{
  a.localMode=false;for(int i=0;i<12;i++){a.game.scores[0]=i;assertTrue(a.save(false));}a.game.scores[0]=77;assertTrue(a.save(true));Game restored=GameCodec.decode(a.getSharedPreferences("demo",0).getString("game",""),a.now());assertEquals(77,restored.scores[0]);
 }
 @Test public void hardwareEventsUseAllThirtyTwoTeamNames(){
  a.game.resize(32);a.game.names[31]="Last team";a.recordHardware(31,true,1,12);assertEquals(31,a.game.earlyTeam);assertEquals(1,a.game.falseStarts[31]);assertTrue(a.game.history.get(0).contains("Last team"));
 }
 @Test public void isolatedModelFixtureStillWorksWithoutAUserEntry(){
  a.localMode=true;a.remoteMode=false;a.game=new Game();a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));assertTrue(a.localMode);assertFalse(a.game.externalControl);assertNotNull(a.primary);a.primary.performClick();assertEquals(Game.OPEN,a.game.phase);a.tap(0);assertEquals(Game.WON,a.game.phase);a.judge(true);assertEquals(1,a.game.scores[0]);assertTrue(a.mini.commands.isEmpty());
 }
 @Test public void devicePageDoesNotConstructHiddenRuleEditors(){a.page=2;a.settingsSection=1;a.build();for(EditText input:a.ruleInputs)assertNull(input);assertNotNull(ActivitySmokeTest.findText(a.root,"Оновлення"));}
}
