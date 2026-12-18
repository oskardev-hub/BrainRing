package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.os.*;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowBluetoothGatt;
import org.robolectric.util.ReflectionHelpers;
@RunWith(RobolectricTestRunner.class) @Config(sdk={35,37},qualifiers="w360dp-h800dp-mdpi",shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SessionActivityLifecycleTest {
 @Test public void destroyedActivityRebindsSameGattAndRehydrates(){
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=first.get();a.otaNotice.stop();
  MiniBle mini=a.mini;
  BluetoothDevice device=BluetoothAdapter.getDefaultAdapter().getRemoteDevice("AA:BB:CC:DD:EE:FF");
  BluetoothGatt gatt=device.connectGatt(a.getApplicationContext(),false,mini.callbacks);
  BluetoothGattService service=new BluetoothGattService(MiniBle.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
  for(java.util.UUID id:mini.readIds){
   BluetoothGattCharacteristic characteristic=new BluetoothGattCharacteristic(id,
       BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ);
   service.addCharacteristic(characteristic);
   // In this shadow, adding a discoverable service does not bind the
   // characteristic handles as discovery does on a physical Android device.
   ReflectionHelpers.setField(characteristic,"mService",service);
  }
  ShadowBluetoothGatt shadow=Shadows.shadowOf(gatt);shadow.addDiscoverableService(service);gatt.discoverServices();
  mini.gatt=gatt;mini.physicalConnected=true;mini.ready=true;mini.namesAvailable=false;
  int[] board={Game.READING,0,1,48,0,100,1,0,45,255,255,255,255,0,15,0,0};
  mini.listener.snapshot(board);
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  assertSame(gatt,mini.gatt);assertTrue(a.destroyed);
  mini.listener.hardware(0,true,1,12);
  byte[] extended=new byte[20];extended[0]=0x70;extended[1]=4;extended[2]=31;extended[3]=32;extended[4]=3;extended[6]=(byte)255;extended[7]=77;extended[12]=1;MiniPacket.checksum(extended);mini.listener.settings(extended);
  byte[] name=new byte[20];name[0]=0x71;name[1]=4;name[2]=31;name[4]=4;name[5]=84;name[6]=101;name[7]=97;name[8]=109;MiniPacket.checksum(name);mini.listener.settings(name);

  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start());
  MainActivity b=second.get();assertSame(mini,b.mini);assertSame(gatt,b.mini.gatt);
  Game deviceState=new Game();deviceState.points=5;
  byte[] snapshot=new byte[20];snapshot[0]=0x54;snapshot[1]=4;snapshot[2]=0;snapshot[4]=1;snapshot[5]=15;snapshot[6]=48;snapshot[9]=100;snapshot[10]=1;snapshot[12]=0;snapshot[13]=45;for(int i=14;i<18;i++)snapshot[i]=(byte)255;
  byte[] scores=MiniPacket.packet(0x53,0);scores[1]=4;scores[10]=1;MiniPacket.checksum(scores);
  byte[][] frames={snapshot,MiniPacket.colors(deviceState),MiniPacket.effects(deviceState,new LedSettings()),MiniPacket.rules(deviceState,new LedSettings()),scores,new LightSettings().packet()};
  for(int i=0;i<frames.length;i++)service.getCharacteristic(mini.readIds[i]).setValue(frames[i]);
  // Robolectric accepts the framework read but does not invent a peer response.
  // Supply each reply through its public GATT shadow only after this transport
  // has opened the corresponding read gate. This exercises the real callbacks.
  second.resume().visible();b.otaNotice.stop();
  assertSame(gatt,b.mini.gatt);
  Shadows.shadowOf(Looper.getMainLooper()).idle();
  for(int i=0;i<frames.length;i++){
   assertEquals(i,mini.readStage);assertTrue(mini.readGate.pending());assertTrue(mini.busy);
   assertTrue(shadow.readIncomingCharacteristic(service.getCharacteristic(mini.readIds[i])));
   Shadows.shadowOf(Looper.getMainLooper()).idle();
  }
  assertTrue(mini.diagnostics()+" stage="+mini.stage+" read="+mini.readStage+" busy="+mini.busy+" label="+mini.label()+" gatt="+(mini.gatt==gatt),mini.connected());
  assertEquals(frames.length-1,mini.readStage);
  assertSame(gatt,mini.gatt);assertEquals(5,b.game.points);assertEquals(32,b.game.teamCount);assertEquals(77,b.game.scores[31]);assertEquals("Team",b.game.names[31]);
  assertTrue(b.game.history.toString().contains("фальстарт"));assertFalse(a.game.history.toString().contains("фальстарт"));
  b.finish();second.pause().stop().destroy();
  // With no running foreground-service owner, the repository permits only its
  // bounded handoff window. Finishing the screen is not an explicit disconnect.
  assertSame(gatt,mini.gatt);
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(16));
  assertNull(mini.gatt);
 }
}
