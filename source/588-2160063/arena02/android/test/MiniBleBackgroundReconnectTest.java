import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.os.Handler;

public final class MiniBleBackgroundReconnectTest {
  public static void main(String[] args) {
    MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
    BluetoothDevice device = MiniBleTransportTest.device();
    BluetoothGatt gatt = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, gatt);
    env.ble.pauseDiscovery();
    int connections = device.clients.size();
    env.ble.reconnect(device.getAddress());
    env.ble.connect(device);
    Handler.advance(180000);
    MiniBleTransportTest.check(env.ble.connected() && !gatt.closed && !gatt.disconnected
        && device.clients.size() == connections && env.manager.adapter.scanner.starts == 0,
        "background connection requests preserve the established GATT and start no radio work");
    env.ble.resumeDiscovery();
    Handler.advance(1000);
    MiniBleTransportTest.check(env.ble.connected() && !gatt.closed,
        "the same established GATT survives returning to the foreground");
    env.ble.close();
    System.out.println("PASS background reconnect leaves established GATT intact");
  }
}
