import android.os.*;import android.bluetooth.*;import com.quizbuzzer.kolyademo.*;
/** Simulates the user's real field10/status17 trace on the production transport. */
public class MiniBlePixel2Test {
 static int checks;
 static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static MiniBleTransportTest.Env env(){MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();e.ble.setCompatibilityMode(true);return e;}
 static void selected(MiniBleTransportTest.Env e,BluetoothDevice d){e.ble.connect(d);Handler.advance(350);e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);}
 static BluetoothGatt start(MiniBleTransportTest.Env e,BluetoothDevice d,boolean metadata,boolean profiles){
  selected(e,d);BluetoothGatt g=d.clients.get(0);db(g,metadata,profiles);g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);g.cb.onServicesDiscovered(g,0);Handler.advance(0);return g;
 }
 static void db(BluetoothGatt g,boolean metadata,boolean profiles){MiniBlePixelTest.database(g);if(metadata)g.service.add(new BluetoothGattCharacteristic(MiniBleTransportTest.field(13)));if(profiles)g.service.add(new BluetoothGattCharacteristic(MiniBleTransportTest.field(16)));}
 static void subscribe(BluetoothGatt g,int mtu,int status){g.cb.onMtuChanged(g,mtu,status);Handler.advance(0);g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);}
 static void read(BluetoothGatt g,byte[]v,int status){g.cb.onCharacteristicRead(g,g.reading,v,status);Handler.advance(0);}
 static void toMetadata(BluetoothGatt g){for(int i=0;i<10;i++)read(g,MiniBleTransportTest.readValue(g.reading.getUuid()),0);ok(g.reading.getUuid().equals(MiniBleTransportTest.field(13)),"field10 metadata follows required settings");}
 static byte[] profiles(){byte[] b=new byte[222];b[0]=0x4b;b[1]=1;for(int i=0;i<11;i++){b[2+i*20+2]=100;}return b;}
 public static void main(String[]args){
  Build.VERSION.SDK_INT=37;MiniBleTransportTest.Env e=env();BluetoothDevice d=MiniBleTransportTest.device();BluetoothGatt g=start(e,d,true,true);
  ok("modern".equals(d.lastApi)&&d.lastAutomatic,"API37 uses public settings and bounded automatic initial attempt");ok(!d.lastSettings.mtu&&!d.lastSettings.opportunistic&&d.lastSettings.transport==2,"exclusive LE, automatic MTU disabled for explicit serial operation");
  ok(g.mtuRequests==1&&g.requestedMtu==247&&g.subscriptions==0&&g.reads==0,"no CCCD/read while ATT MTU is outstanding");Handler.advance(800);ok(g.subscriptions==0,"not just a fixed-delay MTU race");subscribe(g,247,0);ok(g.subscriptions==1&&g.reads==1,"MTU completion releases exactly one CCCD then read");
  toMetadata(g);int reads=g.reads;read(g,null,17);Handler.advance(349);ok(g.reads==reads&&!g.disconnected,"resource retry waits and retains GATT");Handler.advance(1);ok(g.reads==reads+1&&g.reading.getUuid().equals(MiniBleTransportTest.field(13)),"retry same field10 after350ms");
  read(g,null,17);Handler.advance(699);ok(g.reads==reads+1,"second retry backoff700ms");Handler.advance(1);read(g,null,17);
  ok(!g.disconnected&&!e.ble.connected()&&g.reading.getUuid().equals(MiniBleTransportTest.field(16)),"after3 resource errors only metadata skipped; profiles still mandatory");read(g,profiles(),0);
  ok(e.ble.connected()&&!g.disconnected&&!e.ble.suiteSupported(),"game connected; firmware capability not invented without metadata");ok(e.status.contains("тимчасово недоступні"),"partial metadata availability visible");ok(g.writes.isEmpty(),"recovery never writes phone defaults");
  int meta=e.metadata;for(int i=0;i<58;i++){Handler.advance(1000);if(g.reads>0&&!g.reading.getUuid().equals(MiniBleTransportTest.field(16)))read(g,MiniBleTransportTest.readValue(g.reading.getUuid()),0);}ok(e.metadata==meta,"no repeated metadata pressure during60s cooldown");
  for(int i=0;i<6;i++){Handler.advance(1000);if(g.reading.getUuid().equals(MiniBleTransportTest.field(13)))break;read(g,MiniBleTransportTest.readValue(g.reading.getUuid()),0);}
  ok(g.reading.getUuid().equals(MiniBleTransportTest.field(13)),"metadata retried after cooldown");read(g,"{\"quizVersion\":\"0.2.15.16\",\"suiteUpdate\":true}".getBytes(java.nio.charset.StandardCharsets.UTF_8),0);
  ok(e.ble.connected()&&e.ble.suiteSupported()&&e.metadata==meta+1,"successful later metadata restores real capabilities on same GATT");ok(e.ble.diagnostics().contains("status=17")&&e.ble.diagnostics().contains("mtu=247"),"report contains field status and actual MTU");e.ble.close();
  e=env();d=MiniBleTransportTest.device();g=start(e,d,false,false);subscribe(g,517,0);for(int i=0;i<10;i++)read(g,MiniBleTransportTest.readValue(g.reading.getUuid()),0);ok(e.ble.connected()&&e.ble.diagnostics().contains("MTU=517"),"Android14+ MTU517 is accepted and logged as actual");e.ble.close();
  e=env();d=MiniBleTransportTest.device();g=start(e,d,true,true);subscribe(g,23,1);ok(g.subscriptions==1,"completed MTU failure may continue at default23 without overlap");read(g,null,17);Handler.advance(350);read(g,null,17);Handler.advance(700);read(g,null,17);ok(!e.ble.connected()&&g.disconnected,"required snapshot must not be skipped after resource failures");e.ble.close();
  e=env();d=MiniBleTransportTest.device();g=start(e,d,true,true);Handler.advance(11000);ok(g.disconnected&&g.subscriptions==0&&g.reads==0,"missing MTU callback closes session; never starts overlapping ATT");e.ble.close();
  e=env();d=MiniBleTransportTest.device();g=start(e,d,true,true);e.ble.disconnect();g.cb.onMtuChanged(g,247,0);Handler.advance(1000);ok(g.subscriptions==0&&!e.ble.active(),"late MTU after cancellation cannot subscribe");e.ble.close();
  e=env();d=MiniBleTransportTest.device();g=start(e,d,true,true);subscribe(g,247,0);toMetadata(g);read(g,null,17);e.ble.disconnect();int n=g.reads;Handler.advance(2000);ok(g.reads==n&&!e.ble.active(),"cancel removes resource-read retry");e.ble.close();
  e=env();d=MiniBleTransportTest.device();selected(e,d);g=d.clients.get(0);g.cb.onConnectionStateChange(g,147,0);Handler.advance(3500);ok(g.closed&&e.manager.adapter.scanner.starts==2,"rapid147 closes old and waits fresh advertisement");e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);ok(!d.lastAutomatic&&d.lastForcedPhy&&"legacy".equals(d.lastApi),"rapid147 retry uses bounded independent explicit1M path after cooldown/fresh scan");BluetoothGatt old=g;g=d.clients.get(1);db(g,false,false);g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);g.cb.onServicesDiscovered(g,0);Handler.advance(0);subscribe(g,247,0);MiniBleTransportTest.finish(e,g);old.cb.onConnectionStateChange(old,147,0);Handler.advance(0);ok(e.ble.connected()&&!g.disconnected,"retired147 cannot terminate replacement");e.ble.close();
  e=env();d=MiniBleTransportTest.device();selected(e,d);g=d.clients.get(0);db(g,true,true);g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);Handler.advance(8000);g.cb.onServicesDiscovered(g,0);Handler.advance(0);subscribe(g,247,0);
  for(int i=0;i<10;i++){Handler.advance(600);read(g,MiniBleTransportTest.readValue(g.reading.getUuid()),0);}
  for(int i=0;i<3;i++){Handler.advance(7000);read(g,null,17);if(i<2)Handler.advance(350L*(i+1));}
  ok(!g.disconnected&&!e.ble.connected(),"completed 7s metadata failures do not hit premature30s whole-handshake cap");read(g,profiles(),0);ok(e.ble.connected(),"user-scale37s handshake can recover optional resource failures");e.ble.close();
  Build.VERSION.SDK_INT=35;System.out.println("PASS "+checks+" Test2 production regression scenarios: user field10/resource17 trace, MTU serialization, API37 settings, automatic retry, cancellation and capability recovery");
 }
}
