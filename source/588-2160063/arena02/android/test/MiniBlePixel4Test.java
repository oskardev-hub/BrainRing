import android.os.*;import android.bluetooth.*;import android.bluetooth.le.*;import com.quizbuzzer.kolyademo.*;
/** Real production state machine; fake callbacks only, not a real Pixel controller. */
public class MiniBlePixel4Test {
 static int checks;static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static void adv(MiniBleTransportTest.Env e,BluetoothDevice d){e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);}
 public static void main(String[]args)throws Exception{
  Build.VERSION.SDK_INT=37;MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();e.ble.setCompatibilityMode(true);BluetoothDevice d=MiniBleTransportTest.device();
  e.ble.connect(d);Handler.advance(350);ok(d.clients.isEmpty()&&e.manager.adapter.scanner.starts==1,"selected device must still advertise before first GATT");
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(new BluetoothDevice("11:22:33:44:55:66","other")));Handler.advance(400);ok(d.clients.isEmpty(),"other lamp cannot initiate selected connection");
  ScanResult no=MiniBleTransportTest.advertisement(d);no.connectable=false;e.manager.adapter.scanner.callback.onScanResult(0,no);Handler.advance(400);ok(d.clients.isEmpty(),"nonconnectable selected advertisement ignored");
  adv(e,d);BluetoothGatt a=d.clients.get(0);ok("modern".equals(d.lastApi)&&d.lastAutomatic,"first API37 connection is controller-scheduled automatic mode");
  Handler.advance(200);a.cb.onConnectionStateChange(a,147,0);Handler.advance(3499);ok(a.closed&&d.clients.size()==1&&e.manager.adapter.scanner.starts==1,"rapid147 gets3.5s cooldown with oldGATT closed");Handler.advance(1);ok(e.manager.adapter.scanner.starts==2,"only after cooldown a fresh selected scan starts");adv(e,d);BluetoothGatt b=d.clients.get(1);ok(d.lastForcedPhy&&!d.lastAutomatic&&"legacy".equals(d.lastApi),"second profile uses independent public explicitLE1M handler path");
  a.cb.onConnectionStateChange(a,0,2);Handler.advance(0);ok(!e.ble.linkEstablished()&&!b.disconnected,"late old success cannot own new session");
  Handler.advance(200);b.cb.onConnectionStateChange(b,147,0);Handler.advance(6999);ok(e.manager.adapter.scanner.starts==2,"second rapid147 gets7s release/cooldown");Handler.advance(1);adv(e,d);BluetoothGatt c=d.clients.get(2);ok(d.lastAutomatic&&"modern".equals(d.lastApi),"third fallback returns to bounded API37 auto");
  java.lang.reflect.Method record=MiniBle.class.getDeclaredMethod("record",String.class);record.setAccessible(true);for(int i=0;i<600;i++)record.invoke(e.ble,"ATT READ routine sample "+i);
  String trace=e.ble.diagnostics();ok(trace.contains("PROFILE API37 public settings")&&trace.contains("PROFILE explicit-LE-1M")&&trace.contains("rapidNativeTimeout=true"),"startup/rapid147/mode history survives600routine lines");ok(trace.indexOf("CONNECTION HISTORY")<trace.indexOf("RECENT OPERATIONS"),"important connection history is first in export");
  c.cb.onConnectionStateChange(c,147,0);Handler.advance(180000);ok(!e.ble.active()&&d.clients.size()==3,"three rapidfailures exhaust without unbounded reconnect");e.ble.close();
  e=new MiniBleTransportTest.Env();e.ble.setCompatibilityMode(true);d=MiniBleTransportTest.device();e.ble.connect(d);Handler.advance(350);e.ble.disconnect();adv(e,d);Handler.advance(120000);ok(d.clients.isEmpty()&&!e.ble.active(),"cancel during fresh initial scan prevents any connection");e.ble.close();
  e=new MiniBleTransportTest.Env();e.ble.setCompatibilityMode(true);d=MiniBleTransportTest.device();e.ble.connect(d);Handler.advance(350);adv(e,d);a=d.clients.get(0);e.ble.disconnect();Handler.advance(1499);ok(!a.closed,"retirement waits for native callback or deadline");Handler.advance(1);ok(a.closed&&!e.ble.active(),"cancel closes a pending automatic GATT client");e.ble.close();
  e=new MiniBleTransportTest.Env();e.ble.setAdaptiveConnection(false);e.ble.setCompatibilityMode(true);d=MiniBleTransportTest.device();e.ble.connect(d);Handler.advance(350);a=d.clients.get(0);ok("modern".equals(d.lastApi)&&!d.lastAutomatic&&e.manager.adapter.scanner.starts==0,"control profile restores original Test2 direct initial API37 path");a.cb.onConnectionStateChange(a,147,0);Handler.advance(1200);adv(e,d);ok(d.lastAutomatic&&"modern".equals(d.lastApi),"control profile retains Test2 automatic retry and1.2s delay");ok(e.ble.diagnostics().contains("profile=legacy-compatible"),"reference is explicitly identified in exported report");e.ble.close();
  // Pixel 8, Android 17: a saved bond enters pairing while discovery is delayed.
  e=new MiniBleTransportTest.Env();
  e.ble.setCompatibilityMode(true);
  final int[] bond={BluetoothDevice.BOND_BONDED};
  d=new BluetoothDevice("AA:BB:CC:DD:EE:FF","QuizGPIO10-S3"){
    @Override public int getBondState(){return bond[0];}
  };
  e.ble.scan();Handler.advance(0);adv(e,d);Handler.advance(1500);
  e.ble.connect(d);Handler.advance(350);
  ok(d.clients.size()==1&&e.manager.adapter.scanner.starts==1,"picker uses recent connectable advertisement once");
  a=d.clients.get(0);
  a.cb.onConnectionStateChange(a,0,2);Handler.advance(100);
  bond[0]=BluetoothDevice.BOND_BONDING;
  e.ble.pauseDiscovery();Handler.advance(700);
  ok(!a.disconnected&&!a.closed&&a.discoveries==0,"early PIN dialog parks the link");
  e.ble.resumeDiscovery();Handler.advance(4200);
  ok(a.discoveries==0&&e.ble.diagnostics().contains("bond=12->11"),"no ATT during re-pair");
  a.cb.onConnectionStateChange(a,147,0);Handler.advance(2000);
  e.ble.disconnect();Handler.advance(1700);
  bond[0]=BluetoothDevice.BOND_BONDED;
  e.ble.scan();Handler.advance(0);adv(e,d);Handler.advance(1500);
  e.ble.connect(d);Handler.advance(350);
  ok(d.clients.size()==2&&d.lastForcedPhy&&!d.lastAutomatic,"manual retry keeps LE1M fallback");
  b=d.clients.get(1);
  b.cb.onConnectionStateChange(b,0,2);Handler.advance(100);
  bond[0]=BluetoothDevice.BOND_BONDING;
  Handler.advance(850);
  ok(b.discoveries==0,"no discovery while Android exchanges keys");
  bond[0]=BluetoothDevice.BOND_BONDED;
  Handler.advance(900);
  ok(b.discoveries==1,"exactly one discovery after pairing");
  e.ble.close();
  Build.VERSION.SDK_INT=35;System.out.println("PASS "+checks+" PixelTest4 fresh-first-ADV, boundedauto/1M profiles, rapid147cooldown, latecallbacks, cancellation and durable connection history checks");
 }
}
