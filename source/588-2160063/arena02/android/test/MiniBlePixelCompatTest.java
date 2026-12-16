import android.os.*;
import android.bluetooth.*;
import com.quizbuzzer.kolyademo.*;

/** Production transport, callback/clock/scan fault injection. No physical Pixel/RF claim. */
public class MiniBlePixelCompatTest {
 static int checks;
 static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static void mode(MiniBle b){try{b.getClass().getMethod("setCompatibilityMode",boolean.class).invoke(b,true);}catch(NoSuchMethodException oldBuild){}catch(Exception e){throw new RuntimeException(e);}}
 static BluetoothGatt first(MiniBleTransportTest.Env e,BluetoothDevice d){mode(e.ble);e.ble.connect(d);Handler.advance(350);e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);return d.clients.get(0);}
 static BluetoothGatt retry(MiniBleTransportTest.Env e,BluetoothDevice d,int delay){Handler.advance(delay);e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);return d.clients.get(d.clients.size()-1);}
 public static void main(String[]args){
  for(int sdk:new int[]{23,26,31,33,35,36,37}){
   Build.VERSION.SDK_INT=sdk;MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();BluetoothGatt g=first(e,d);
   ok(d.lastAutomatic==(sdk>=37),"fresh bounded automatic first profile on API37, direct on older API"+sdk);ok(d.lastForcedPhy==(sdk>=26&&sdk<37),"documented profile from first attempt API"+sdk);
   // 20/12-second deadlines in the reference profile must not cancel this valid late link.
   Handler.advance(25000);ok(!g.disconnected,"first attempt accepts connection after 25s API"+sdk);
   g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);MiniBlePixelTest.database(g);g.cb.onServicesDiscovered(g,0);Handler.advance(0);
   g.cb.onMtuChanged(g,247,0);Handler.advance(0);
   g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);
   MiniBleTransportTest.finish(e,g);ok(e.ble.connected(),"late full handshake succeeds API"+sdk);
   ok(g.writes.isEmpty(),"initial connection never uploads phone settings API"+sdk);
   ok(!e.ble.setCompatibilityMode(false),"active session rejects profile mutation API"+sdk);
   int count=d.clients.size();g.cb.onConnectionStateChange(g,133,0);Handler.advance(3499);ok(e.manager.adapter.scanner.starts==1,"133 radio cooldown");Handler.advance(1);
   ok(e.ble.diagnostics().contains("origin=android status=133"),"native status is labelled");
   ok(g.closed&&d.clients.size()==count,"close old GATT before fresh retry API"+sdk);ok(e.manager.adapter.scanner.starts==2,"first retry requires fresh advertisement API"+sdk);
   BluetoothGatt replacement=retry(e,d,0);ok(d.clients.size()==count+1,"advertisement launches exactly one replacement API"+sdk);
   Handler.advance(13000);ok(!replacement.disconnected,"second attempt not killed at legacy 12s API"+sdk);
   MiniBleRecoveryTest.recover(e,replacement,g.service);ok(e.ble.connected(),"replacement handshake completes API"+sdk);
   g.cb.onConnectionStateChange(g,8,0);Handler.advance(0);ok(e.ble.connected()&&!replacement.disconnected,"stale retired callback ignored API"+sdk);
   ok(e.ble.diagnostics().contains("profile=compatible"),"export includes experimental profile API"+sdk);
   e.ble.close();
  }
  Build.VERSION.SDK_INT=37;
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();BluetoothGatt g=first(e,d);
  g.cb.onConnectionStateChange(g,147,0);Handler.advance(1200);int scans=e.manager.adapter.scanner.starts;e.ble.disconnect();Handler.advance(150000);
  ok(!e.ble.active()&&d.clients.size()==1&&e.manager.adapter.scanner.starts==scans,"cancel stops selected scan, retries and total deadline");e.ble.close();
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=first(e,d);Handler.advance(32000);
  ok(e.ble.diagnostics().contains("origin=app recoveryCode=147"),"deadline is not a native callback");
  ok(g.disconnected,"silent direct attempt has 32s bound");Handler.advance(130000);ok(!e.ble.active(),"all recovery bounded by 120s");int clients=d.clients.size();Handler.advance(300000);ok(d.clients.size()==clients,"exhaustion leaves no ghost reconnect");ok(e.ble.diagnostics().contains("APP deadline"),"report distinguishes application timeout");e.ble.close();
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=first(e,d);g.cb.onConnectionStateChange(g,5,0);Handler.advance(0);
  ok(!e.ble.active()&&e.status.contains("код 5")&&e.status.contains("з’єднання"),"terminal auth failure exposes stage/code without pointless retries");e.ble.close();
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=first(e,d);e.ble.pauseDiscovery();g.cb.onConnectionStateChange(g,0,2);Handler.advance(1000);ok(g.disconnected&&g.discoveries==0,"hidden app cannot finish handshake");e.ble.close();
  Build.VERSION.SDK_INT=35;System.out.println("PASS "+checks+" Pixel compatibility production scenarios, API23/26/31/33/35/36/37");
 }
}
