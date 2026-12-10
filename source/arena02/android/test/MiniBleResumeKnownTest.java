import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.os.Handler;
import com.quizbuzzer.kolyademo.MiniBle;

public final class MiniBleResumeKnownTest {
  public static void main(String[] args) {
    MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
    BluetoothDevice device = MiniBleTransportTest.device();
    BluetoothGatt link = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, link);
    env.rememberController(device.getAddress());
    env.ble.pauseDiscovery();
    link.cb.onConnectionStateChange(link, 8, 0);
    Handler.advance(60000);
    MiniBleTransportTest.check(device.clients.size() == 1 &&
        env.manager.adapter.scanner.starts == 0, "lost link stays dormant while hidden");
    env.ble.resumeDiscovery();
    Handler.advance(400);
    MiniBleTransportTest.check(device.clients.size() == 1 &&
        env.manager.adapter.scanner.starts == 1, "known controller resumes with a fresh scan");
    env.manager.adapter.scanner.callback.onScanResult(0, MiniBleTransportTest.advertisement(device));
    Handler.advance(400);
    MiniBleTransportTest.check(device.clients.size() == 2, "one replacement link after advertising");
    env.ble.close();

    env = new MiniBleTransportTest.Env();
    device = MiniBleTransportTest.device();
    link = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, link);
    env.rememberController(device.getAddress());
    env.ble.pauseDiscovery();
    link.cb.onConnectionStateChange(link, 8, 0);
    Handler.advance(0);
    env.ble.detachByUser();
    env.ble.resumeDiscovery();
    Handler.advance(3000);
    MiniBleTransportTest.check(env.manager.adapter.scanner.starts == 0,
        "manual disconnect cancels parked recovery");
    env.ble.close();
    env = new MiniBleTransportTest.Env();
    device = MiniBleTransportTest.device();
    link = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, link);
    env.rememberController(device.getAddress());
    env.ble.pauseDiscovery();
    env.manager.adapter.enabled=false;
    env.receiver.onReceive(env,new android.content.Intent(android.bluetooth.BluetoothAdapter.STATE_OFF));
    Handler.advance(2000);
    env.manager.adapter.enabled=true;
    env.receiver.onReceive(env,new android.content.Intent(android.bluetooth.BluetoothAdapter.STATE_ON));
    Handler.advance(2000);
    MiniBleTransportTest.check(device.clients.size()==1&&env.manager.adapter.scanner.starts==0,"radio cycle while hidden does not initiate GATT");
    env.ble.resumeDiscovery();Handler.advance(350);
    MiniBleTransportTest.check(env.manager.adapter.scanner.starts==1,"radio cycle preserves known target until foreground");
    env.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(device));Handler.advance(350);
    MiniBleTransportTest.check(device.clients.size()==2,"radio restoration uses one fresh advertisement");
    env.ble.close();

    env = new MiniBleTransportTest.Env();
    device = MiniBleTransportTest.device();
    link = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, link);
    env.rememberController(device.getAddress());
    env.ble.pauseDiscovery();
    link.cb.onConnectionStateChange(link, 8, 0);
    Handler.advance(60000);
    env.ble.resumeDiscovery();
    Handler.advance(48000);
    MiniBleTransportTest.check(env.manager.adapter.scanner.starts > 3,
        "a previously connected controller receives bounded recovery rounds after foreground return");
    Handler.advance(100000);
    int attempts = env.manager.adapter.scanner.starts;
    Handler.advance(100000);
    MiniBleTransportTest.check(attempts == env.manager.adapter.scanner.starts,
        "foreground recovery still stops at its deadline");
    env.ble.close();
  }
}
