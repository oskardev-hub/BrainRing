package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;import android.os.*;
import android.bluetooth.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.robolectric.util.ReflectionHelpers;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi",shadows=ReadableGattShadow.class) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ReworkSessionTest {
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
  final BluetoothGattCharacteristic name, scoped, legacy;
  Peer(String address) {
   device=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(address);
   gatt=device.connectGatt(a.getApplicationContext(),false,new BluetoothGattCallback(){});
   service=new BluetoothGattService(MiniBle.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
   name=add(a.mini.readIds[6],BluetoothGattCharacteristic.PROPERTY_READ);
   scoped=add(MiniBle.SCOPED_TX,BluetoothGattCharacteristic.PROPERTY_NOTIFY);
   legacy=add(MiniBle.TX,BluetoothGattCharacteristic.PROPERTY_NOTIFY);
   Shadows.shadowOf(gatt).addDiscoverableService(service);
   gatt.discoverServices();
   // The API 23 shadow's discovery does not populate the Android service list.
   if (Build.VERSION.SDK_INT==23) {
    ReflectionHelpers.setField(service,"mDevice",device);
    ReflectionHelpers.setField(gatt,"mServices",new java.util.ArrayList<>(java.util.Collections.singletonList(service)));
   }
   assertSame(service,gatt.getService(MiniBle.SERVICE));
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
  Peer old=new Peer(OTHER),current=new Peer(KIT);current.current();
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

 @Test public void queuedOldGattCallbacksCannotReachOfflinePractice() throws Exception{
  Peer old=new Peer(KIT);old.current();
  Game live=a.game;String liveName=live.names[0];
  a.mini.readStage=6;a.mini.requestRead(old.gatt);assertTrue(a.mini.diagnostics(),a.mini.readGate.pending());
  old.reply("Не моє ім’я");
  old.notify(old.scoped,namePart(0,0,new byte[]{'N','O'}));
  // Both callbacks were posted to the real main handler before disconnect.
  a.mini.detachByUser();
  a.build();
  ActivitySmokeTest.findText(a.root,"Спробувати без лампи").performClick();
  RehearsalScreenTest.await(()->a.localMode);
  assertSame(live,a.localBackup);assertEquals(liveName,live.names[0]);
  assertEquals(liveName,a.game.names[0]);assertNotSame(live,a.game);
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
 @Test public void offlineRehearsalHasARealEntryAndAnExit(){
  a.localBackup=a.game;a.localMode=true;a.remoteMode=false;a.game=new Game();a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));assertTrue(a.localMode);assertFalse(a.game.externalControl);assertNotNull(a.primary);a.primary.performClick();assertEquals(Game.OPEN,a.game.phase);a.tap(0);assertEquals(Game.WON,a.game.phase);a.judge(true);assertEquals(1,a.game.scores[0]);ActivitySmokeTest.chooseGameAction(a,"Завершити тренування");assertFalse(a.localMode);
 }
 @Test public void devicePageDoesNotConstructHiddenRuleEditors(){a.page=2;a.settingsSection=1;a.build();for(EditText input:a.ruleInputs)assertNull(input);assertNotNull(ActivitySmokeTest.findText(a.root,"Оновлення"));}
}
