import android.os.Handler;
import android.bluetooth.*;
import android.bluetooth.le.*;
import com.quizbuzzer.kolyademo.*;

public class MiniBleBoundedRecoveryTest {
 public static void main(String[] args) {
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();
  e.rememberController("AA:BB:CC:DD:EE:FF");
  e.ble.reconnect("AA:BB:CC:DD:EE:FF");Handler.advance(350);
  MiniBleTransportTest.check(e.manager.adapter.scanner.starts==1,"remembered controller requires a fresh advertisement");
  BluetoothDevice d=MiniBleTransportTest.device();
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);
  MiniBleTransportTest.check(d.clients.size()==1,"fresh advertising device is used for the saved address");
  Handler.advance(90000);
  MiniBleTransportTest.check(!e.ble.active(),"missing device has a bounded recovery window");
  MiniBleTransportTest.check(e.ble.label().contains("продовжуємо шукати"),"remembered lamp reports automatic recovery even after transport retirement");
  int clients=d.clients.size(), scans=e.manager.adapter.scanner.starts;Handler.advance(300000);
  MiniBleTransportTest.check(d.clients.size()==clients&&e.manager.adapter.scanner.starts==scans,"exhausted recovery leaves no delayed reconnect or scan");
  e.ble.close();

  e=new MiniBleTransportTest.Env();
  e.rememberController("AA:BB:CC:DD:EE:FF");
  e.ble.reconnect("AA:BB:CC:DD:EE:FF");Handler.advance(350);
  e.ble.pauseDiscovery();e.ble.resumeDiscovery();Handler.advance(350);
  MiniBleTransportTest.check(e.manager.adapter.scanner.starts==2,"saved-controller scan resumes without a blind cached connection");
  Handler.advance(90001);
  MiniBleTransportTest.check(!e.ble.active(),"a resumed foreground recovery still has a bounded budget");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();
  BluetoothGatt old=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,old);
  old.cb.onConnectionStateChange(old,8,0);Handler.advance(90001);
  MiniBleTransportTest.check(!e.ble.active(),"established-session loss also stops after bounded recovery");
  Handler.advance(300000);MiniBleTransportTest.check(!e.ble.active(),"heartbeat cannot restart exhausted recovery");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();
  e.ble.connect(d);Handler.advance(350);old=d.clients.get(0);
  e.ble.restartConnection();Handler.advance(1499);MiniBleTransportTest.check(!old.closed&&e.manager.adapter.scanner.starts==0,"retry waits for retiring GATT");Handler.advance(1);
  MiniBleTransportTest.check(old.disconnected&&old.closed&&e.manager.adapter.scanner.starts==1,"retry now retires the stalled client and starts one fresh scan");
  old.cb.onConnectionStateChange(old,0,2);Handler.advance(0);
  MiniBleTransportTest.check(!e.ble.linkEstablished(),"late success from retired client is ignored");
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);
  MiniBleTransportTest.check(d.clients.size()==2,"retry now can connect again without toggling either phone radio");
  e.ble.disconnect();Handler.advance(180000);
  MiniBleTransportTest.check(!e.ble.active()&&d.clients.size()==2,"cancel also cancels total recovery watchdog");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();
  BluetoothGatt g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.pauseDiscovery();Handler.advance(180000);
  MiniBleTransportTest.check(e.ble.connected()&&!g.disconnected,"recovery deadline is removed on successful handshake");e.ble.close();
  System.out.println("PASS bounded recovery, remembered fresh scan, manual retry, stale callbacks, cancellation and healthy-session watchdog cleanup");
 }
}
