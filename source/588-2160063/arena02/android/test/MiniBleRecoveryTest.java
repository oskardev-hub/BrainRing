import android.os.Handler;
import android.bluetooth.*;
import com.quizbuzzer.kolyademo.*;

/** Exercises session failures against the real transport with deterministic callbacks. */
public final class MiniBleRecoveryTest {
 static void recover(MiniBleTransportTest.Env e, BluetoothGatt g, BluetoothGattService service) {
  g.service=service;
  g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);
  g.cb.onServicesDiscovered(g,0);Handler.advance(0);
  if(g.mtuRequests>0){g.cb.onMtuChanged(g,247,0);Handler.advance(0);}
  g.cb.onDescriptorWrite(g,service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
  MiniBleTransportTest.finish(e,g);
 }
 public static void main(String[] args){
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();e.ble.scan();Handler.advance(0);
  for(int i=0;i<20;i++){e.ble.scan();Handler.advance(50);}
  MiniBleTransportTest.check(e.manager.adapter.scanner.starts==1,"repeated search taps retain a single scan");
  MiniBleTransportTest.check(e.ble.active(),"idempotent search stays active");e.ble.close();

  e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();e.ble.connect(d);Handler.advance(350);
  BluetoothGatt pending=d.clients.get(0);e.ble.scan();Handler.advance(100);
  MiniBleTransportTest.check(!pending.disconnected&&d.clients.size()==1,"search tap cannot tear down connecting GATT");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();BluetoothGatt g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.pauseDiscovery();Handler.advance(60000);
  MiniBleTransportTest.check(e.ble.connected()&&!g.disconnected,"background idle does not cause an app-generated disconnect");
  e.ble.resumeDiscovery();Handler.advance(0);
  MiniBleTransportTest.check(e.ble.connected(),"foreground return grants liveness grace");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.state(new Game(),new LedSettings(),new LightSettings());byte[] suspended=g.writes.get(0);
  e.ble.pauseDiscovery();Handler.advance(60000);
  MiniBleTransportTest.check(!g.disconnected,"background scheduling delay cannot abort an outstanding ATT write");
  e.ble.resumeDiscovery();MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(suspended));
  MiniBleTransportTest.check(e.ble.connected(),"delayed write completion remains valid after foreground resume");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.command(4,1);byte[] rejected=g.writes.get(0);
  MiniBleTransportTest.changed(g,new byte[]{0x45,4,rejected[17],rejected[18],1});MiniBleTransportTest.writeDone(g);MiniBleTransportTest.finish(e,g);
  Handler.advance(80);MiniBleTransportTest.check(e.ble.command(3,255),"different host action can enqueue");
  Handler.advance(80);byte[] game=g.writes.get(g.writes.size()-1);MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(game));
  int before=g.writes.size();e.ble.command(4,1);Handler.advance(80);
  MiniBleTransportTest.check(g.writes.size()==before,"unrelated host ACK cannot revive a rejected enable loop");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  g.cb.onConnectionStateChange(g,8,0);Handler.advance(1200);
  BluetoothGatt retry=d.clients.get(1);retry.cb.onConnectionStateChange(retry,133,0);Handler.advance(7000);
  Handler.advance(10000);
  MiniBleTransportTest.check(e.ble.active(),"previously healthy controller retains recovery after short retries exhaust");
  int clients=d.clients.size();Handler.advance(10000);
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);
  MiniBleTransportTest.check(d.clients.size()>clients,"slow recovery reconnects after ESP power loss");
  e.ble.disconnect();int stopped=d.clients.size();Handler.advance(60000);
  MiniBleTransportTest.check(d.clients.size()==stopped&&!e.ble.active(),"explicit disconnect cancels long-term recovery");e.ble.close();
  // Repeated real recovery handshakes, rather than just counting connection attempts.
  for(int sdk:new int[]{23,30,35,37}) {
   android.os.Build.VERSION.SDK_INT=sdk;
   e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
   for(int cycle=0;cycle<5;cycle++) {
    BluetoothGatt old=g;BluetoothGattService service=g.service;
    int count=d.clients.size();g.cb.onConnectionStateChange(g,8,0);Handler.advance(1200);
    MiniBleTransportTest.check(d.clients.size()==count+1&&!d.lastAutomatic,"recovery actively connects on SDK "+sdk);
    g=d.clients.get(count);recover(e,g,service);
    old.cb.onConnectionStateChange(old,133,0);Handler.advance(0);
    MiniBleTransportTest.check(e.ble.connected()&&!g.disconnected&&old.closed,"old callback cannot kill recovered session");
   }
   e.ble.disconnect();int count=d.clients.size();Handler.advance(90000);
   MiniBleTransportTest.check(d.clients.size()==count&&!e.ble.active(),"manual disconnect cancels every recovery cycle");e.ble.close();
  }
  android.os.Build.VERSION.SDK_INT=35;
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  BluetoothGattService service=g.service;g.cb.onConnectionStateChange(g,8,0);Handler.advance(1200);
  BluetoothGatt stalled=d.clients.get(1);Handler.advance(11999);
  MiniBleTransportTest.check(!stalled.disconnected,"direct retry gets its full connection deadline");Handler.advance(1);
  MiniBleTransportTest.check(stalled.disconnected,"silent second attempt cancelled after 12 seconds instead of 30");
  e.rememberController(d.getAddress());
  Handler.advance(2400);int starts=e.manager.adapter.scanner.starts;
  e.ble.pauseDiscovery();e.ble.resumeDiscovery();e.ble.resumeDiscovery();Handler.advance(350);
  MiniBleTransportTest.check(e.manager.adapter.scanner.starts==starts+1,"resume starts one replacement recovery scan");
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);
  g=d.clients.get(d.clients.size()-1);recover(e,g,service);
  MiniBleTransportTest.check(!d.lastAutomatic&&e.ble.connected(),"fresh advertisement recovers after stalled second attempt");e.ble.close();

  e=new MiniBleTransportTest.Env();e.ble.reconnect("AA:BB:CC:DD:EE:FF");Handler.advance(120000);
  MiniBleTransportTest.check(!e.ble.active(),"remembered controller stops pending after the total recovery deadline");
  e.ble.disconnect();Handler.advance(120000);MiniBleTransportTest.check(!e.ble.active(),"explicit disconnect cancels remembered recovery");e.ble.close();
  System.out.println("PASS "+MiniBleTransportTest.checks+" session recovery, scan idempotence, background and rejected-command checks");
 }
}
