import android.os.Handler;
import android.bluetooth.*;
import com.quizbuzzer.kolyademo.*;

public class MiniBleForegroundTest {
 static void check(boolean condition,String why){MiniBleTransportTest.check(condition,why);}
 private static void accessFailure(int code, boolean retry) {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothDevice device = MiniBleTransportTest.device();
  BluetoothGatt g = MiniBleTransportTest.open(env, device, true);
  MiniBleTransportTest.finish(env, g);
  BluetoothGattCharacteristic access = new BluetoothGattCharacteristic(MiniBleTransportTest.field(24));
  g.service.add(access);
  int subscriptions = g.subscriptions;
  g.cb.onServiceChanged(g);
  g.cb.onServicesDiscovered(g, 0);
  Handler.advance(0);
  check(g.reading == access, "access gate installed");
  g.cb.onCharacteristicRead(g, access, new byte[] {0}, code);
  Handler.advance(0);
  check(g.disconnected && !env.ble.connected() && env.ble.active() == retry,
      "transport errors recover but PIN rejection requires action: " + code);
  if (!retry) check(env.ble.label().contains("PIN"), "rejected access explains the PIN");
  g.cb.onCharacteristicRead(g, access, new byte[] {1}, 0);
  Handler.advance(5000);
  check(g.subscriptions == subscriptions && device.clients.size() == (retry ? 2 : 1),
      "late access callback cannot subscribe or duplicate recovery: " + code);
  env.ble.close();
 }

 private static void accessDuringRediscovery() {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothGatt g = MiniBleTransportTest.open(env, MiniBleTransportTest.device(), true);
  MiniBleTransportTest.finish(env, g);
  BluetoothGattCharacteristic access = new BluetoothGattCharacteristic(MiniBleTransportTest.field(24));
  g.service.add(access);
  g.cb.onServiceChanged(g);
  g.cb.onServicesDiscovered(g, 0);
  Handler.advance(0);
  check(g.reading == access, "the lamp requests an access check");
  int reads = g.reads, discoveries = g.discoveries, subscriptions = g.subscriptions;
  env.ble.pauseDiscovery();
  env.ble.resumeDiscovery();
  Handler.advance(0);
  check(g.reads == reads && g.reading == access, "resuming cannot overlap the PIN check with a status read");
  g.cb.onServiceChanged(g);
  Handler.advance(0);
  check(g.discoveries == discoveries, "service change waits for the access read");
  g.cb.onCharacteristicRead(g, access, new byte[] {1}, 0);
  Handler.advance(0);
  check(g.discoveries == discoveries + 1 && g.subscriptions == subscriptions,
      "access result for old services cannot subscribe to stale handles");
  g.cb.onServicesDiscovered(g, 0);
  Handler.advance(0);
  check(g.reads == reads + 1 && g.reading == access, "new services verify access again");
  g.cb.onCharacteristicRead(g, access, new byte[] {1}, 0);
  Handler.advance(0);
  check(g.subscriptions == subscriptions + 1, "only the current services subscribe");
  g.cb.onDescriptorWrite(g, g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD), 0);
  Handler.advance(0);
  MiniBleTransportTest.finish(env, g);
  check(!g.disconnected, "access recovery retains the same GATT");
  env.ble.close();
 }

 private static void invalidatedDiscovery() {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothGatt g = MiniBleTransportTest.open(env, MiniBleTransportTest.device(), true);
  MiniBleTransportTest.finish(env,g);
  int subscriptions=g.subscriptions, discoveries=g.discoveries;
  g.cb.onServiceChanged(g);Handler.advance(0);
  g.cb.onServiceChanged(g);g.cb.onServiceChanged(g);Handler.advance(0);
  check(g.discoveries==discoveries+1,"repeat invalidation must not overlap discovery");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  check(g.discoveries==discoveries+2 && g.subscriptions==subscriptions,
      "coalesce changes during discovery and never subscribe to stale services");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  check(g.subscriptions==subscriptions+1,"only current services subscribe");
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);
  Handler.advance(0);MiniBleTransportTest.finish(env,g);env.ble.close();
 }

 private static void rejectedSubscriptionWhilePaused() {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothGatt g = MiniBleTransportTest.open(env, MiniBleTransportTest.device(), true);
  MiniBleTransportTest.finish(env,g);
  g.refuseDescriptors=1;
  g.cb.onServiceChanged(g);g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  int subscriptions=g.subscriptions, discoveries=g.discoveries, reads=g.reads;
  env.ble.pauseDiscovery();Handler.advance(300);
  check(!g.closed && g.discoveries==discoveries && g.subscriptions==subscriptions,
      "rejected CCCD retry cannot use ATT in background");
  env.ble.resumeDiscovery();Handler.advance(0);
  check(g.discoveries==discoveries+1 && g.reads==reads,
      "parked CCCD retry releases the ATT reservation on resume");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  check(g.subscriptions==subscriptions+1,"fresh discovery retries CCCD");
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);
  Handler.advance(0);MiniBleTransportTest.finish(env,g);env.ble.close();
 }

 private static void completedSubscriptionWhilePaused(){
  MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
  BluetoothGatt g=MiniBleTransportTest.open(env,MiniBleTransportTest.device(),true);
  MiniBleTransportTest.finish(env,g);
  g.cb.onServiceChanged(g);g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  int reads=g.reads,discoveries=g.discoveries;
  env.ble.pauseDiscovery();
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);
  Handler.advance(0);
  check(g.reads==reads && g.discoveries==discoveries,"background CCCD completion does not start hydration");
  env.ble.resumeDiscovery();Handler.advance(0);
  check(g.discoveries==discoveries+1 && !g.disconnected,"resume subscription on original GATT");
  env.ble.close();
 }

 private static void staleNotificationsDuringDiscovery(){
  MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
  BluetoothGatt g=MiniBleTransportTest.open(env,MiniBleTransportTest.device(),true);
  MiniBleTransportTest.finish(env,g);
  BluetoothGattCharacteristic old=g.service.getCharacteristic(MiniBle.TX);
  byte[] event=MiniPacket.packet(0x67,0);MiniPacket.checksum(event);
  int before=env.configs;
  g.cb.onServiceChanged(g);Handler.advance(0);
  g.cb.onCharacteristicChanged(g,old,event);Handler.advance(0);
  old.setValue(event);g.cb.onCharacteristicChanged(g,old);Handler.advance(0);
  check(env.configs==before,"discard notifications from invalidated services during discovery");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  g.cb.onDescriptorWrite(g,old.getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
  MiniBleTransportTest.finish(env,g);
  before=env.configs;
  MiniBleTransportTest.changed(g,event);
  check(env.configs==before+1,"accept fresh notifications after recovery");
  env.ble.close();
 }

 private static void failedRediscovery(int code){
  MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
  BluetoothDevice d=MiniBleTransportTest.device();
  BluetoothGatt g=MiniBleTransportTest.open(env,d,true);
  MiniBleTransportTest.finish(env,g);
  int subscriptions=g.subscriptions;
  g.cb.onServiceChanged(g);g.cb.onServiceChanged(g);g.cb.onServicesDiscovered(g,code);
  Handler.advance(0);
  check(g.disconnected && !env.ble.connected(),"a real GATT failure still retires the invalidated session");
  g.cb.onServicesDiscovered(g,0);Handler.advance(5000);
  check(d.clients.size()==2 && g.subscriptions==subscriptions,"one recovery, no late subscription: "+code);
  check(env.ble.diagnostics().contains("origin=android status="+code),"retain native status: "+code);
  env.ble.close();
 }

 private static void failedHandshakeMtu(){
  for(int code:new int[]{147,257}){
   MiniBleTransportTest.Env env=MiniBlePixel2Test.env();
   BluetoothGatt g=MiniBlePixel2Test.start(env,MiniBleTransportTest.device(),true,true);
   check(g.mtuRequests==1 && g.subscriptions==0,"MTU pending");
   g.cb.onMtuChanged(g,23,code);g.cb.onMtuChanged(g,247,0);Handler.advance(0);
   check(g.disconnected && g.subscriptions==0 && env.ble.diagnostics().contains("origin=android status="+code),
       "terminal MTU error is not a fallback to 23 bytes: "+code);
   env.ble.close();
  }
 }

 private static void invalidatedReadFailure(){
  for(int code:new int[]{147,257}){
   MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
   BluetoothGatt g=MiniBleTransportTest.open(env,MiniBleTransportTest.device(),true);
   g.cb.onServiceChanged(g);g.cb.onCharacteristicRead(g,g.reading,null,code);Handler.advance(0);
   check(g.disconnected && g.discoveries==1 && env.ble.diagnostics().contains("origin=android status="+code),
       "failed pending read retires GATT instead of starting stale rediscovery: "+code);
   env.ble.close();
  }
 }

 private static void exhaustedNativeFailure(int code){
  MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
  BluetoothDevice d=MiniBleTransportTest.device();
  env.ble.connect(d);Handler.advance(350);
  for(int n=0;n<3;n++){
   check(d.clients.size()==n+1,"one client per connection attempt: "+code);
   BluetoothGatt g=d.clients.get(n);
   g.cb.onConnectionStateChange(g,code,BluetoothProfile.STATE_DISCONNECTED);
   Handler.advance(5000);
   if(n==1){
    check(env.manager.adapter.scanner.starts==1,"the last retry requires a fresh advertisement");
    env.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);
   }
  }
  check(!env.ble.active()&&d.clients.size()==3,"stop after two retries: "+code);
  check(env.ble.label().contains(code==147?"живлення":"іншого телефона"),
      "give a next step specific to the native failure: "+code+" "+env.ble.label());
  check(env.ble.diagnostics().contains("origin=android status="+code),"keep diagnostic detail: "+code);
  env.ble.close();
 }

 public static void main(String[] args) {
  exhaustedNativeFailure(147);exhaustedNativeFailure(257);
  failedHandshakeMtu();invalidatedReadFailure();
  invalidatedDiscovery();
  rejectedSubscriptionWhilePaused();
  completedSubscriptionWhilePaused();
  staleNotificationsDuringDiscovery();
  failedRediscovery(147);failedRediscovery(257);
  accessDuringRediscovery();
  accessFailure(147, true);
  accessFailure(257, true);
  accessFailure(5, false);
  accessFailure(0, false);
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();
  e.ble.connect(d);e.ble.pauseDiscovery();Handler.advance(180000);
  check(d.clients.isEmpty()&&e.manager.adapter.scanner.starts==0,"pause before delayed connect launches neither connection nor scan");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();e.rememberController(d.getAddress());e.ble.connect(d);Handler.advance(350);BluetoothGatt g=d.clients.get(0);
  e.ble.pauseDiscovery();g.cb.onConnectionStateChange(g,0,2);Handler.advance(180000);
  check(g.disconnected&&g.closed&&g.discoveries==0&&d.clients.size()==1,"in-flight GATT is retired; late connected callback cannot discover services in background");
  e.ble.resumeDiscovery();Handler.advance(350);check(e.manager.adapter.scanner.starts==1,"foreground return resumes through fresh advertising");
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);check(d.clients.size()==2,"new GATT is created only after foreground return");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);
  BluetoothGattCharacteristic reading=g.reading;int reads=g.reads;
  e.ble.pauseDiscovery();g.cb.onCharacteristicRead(g,reading,MiniBleTransportTest.readValue(reading.getUuid()),0);Handler.advance(180000);
  check(!e.ble.connected()&&g.closed&&g.reads==reads,"background initial-read callback cannot finish handshake or launch further reads");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.pauseDiscovery();int count=d.clients.size();Handler.advance(180000);
  check(e.ble.connected()&&!g.disconnected&&d.clients.size()==count,"already established session remains usable while backgrounded");
  g.cb.onConnectionStateChange(g,8,0);Handler.advance(180000);
  check(!e.ble.active()&&d.clients.size()==count&&e.manager.adapter.scanner.starts==0,"lost background session cannot start automatic reconnection");
  e.ble.disconnect();e.ble.resumeDiscovery();Handler.advance(180000);
  check(d.clients.size()==count&&e.manager.adapter.scanner.starts==0,"explicit cancel also forgets a parked background target");e.ble.close();

  e=new MiniBleTransportTest.Env();e.ble.pauseDiscovery();e.ble.scan();e.ble.reconnect("AA:BB:CC:DD:EE:FF");Handler.advance(180000);
  check(!e.ble.active()&&e.manager.adapter.scanner.starts==0,"background public scan/reconnect entry points remain dormant");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);int discovered=g.discoveries;
  e.ble.pauseDiscovery();g.cb.onServiceChanged(g);Handler.advance(180000);
  check(!g.closed&&g.discoveries==discovered&&d.clients.size()==1,
      "background service change preserves the established GATT without rediscovery");
  BluetoothGattService changedService=g.service;
  g.service=null; // Android may no longer expose the old characteristic handles.
  e.ble.resumeDiscovery();Handler.advance(400);
  check(!g.closed&&!g.disconnected&&g.discoveries==discovered+1&&d.clients.size()==1,
      "foreground service change rediscovers the same GATT before attempting any reads");
  g.service=changedService;
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
  MiniBleTransportTest.finish(e,g);e.ble.close();
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);
  MiniBleTransportTest.finish(e,g);
  int priorReads=g.reads,subscriptions=g.subscriptions;
  g.cb.onServiceChanged(g);Handler.advance(0);discovered=g.discoveries;
  e.ble.pauseDiscovery();e.ble.resumeDiscovery();Handler.advance(0);
  check(g.discoveries==discovered&&g.reads==priorReads&&g.subscriptions==subscriptions,
      "foreground bounce never overlaps an outstanding service discovery");
  e.ble.pauseDiscovery();
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  check(!g.closed&&g.reads==priorReads&&g.subscriptions==subscriptions,
      "a discovery completed in the background does not read or subscribe");
  e.ble.resumeDiscovery();Handler.advance(0);
  check(g.reads==priorReads&&g.discoveries==discovered+1,
      "foreground resumes service discovery before reading an authoritative snapshot");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  check(g.subscriptions==subscriptions+1&&g.reads==priorReads,
      "new CCCD write precedes a snapshot read");
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
  MiniBleTransportTest.finish(e,g);
  check(!g.disconnected&&d.clients.size()==1,"rediscovery overlap keeps the existing physical GATT");
  e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);
  MiniBleTransportTest.finish(e,g);
  g.refuseDiscoveries=1;
  g.cb.onServiceChanged(g);Handler.advance(0);discovered=g.discoveries;
  e.ble.pauseDiscovery();Handler.advance(200);
  check(!g.closed&&g.discoveries==discovered,"discovery retry stays parked in background");
  e.ble.resumeDiscovery();Handler.advance(0);
  check(g.discoveries==discovered+1,"parked discovery retry restarts on the same GATT");
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
  MiniBleTransportTest.finish(e,g);e.ble.close();

  System.out.println("PASS foreground-only connection initiation: delayed connect, in-flight GATT, initial reads, lost sessions, cancel, entry points and Service Changed");
 }
}
