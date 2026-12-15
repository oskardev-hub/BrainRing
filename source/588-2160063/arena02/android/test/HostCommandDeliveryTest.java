import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.os.Handler;

public final class HostCommandDeliveryTest {
  public static void main(String[] args) {
    MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
    BluetoothDevice device = MiniBleTransportTest.device();
    BluetoothGatt gatt = MiniBleTransportTest.open(env, device, true);
    MiniBleTransportTest.finish(env, gatt);

    env.ble.pauseDiscovery();
    Handler.advance(60000);
    MiniBleTransportTest.check(env.ble.connected() && !gatt.disconnected,
        "a delayed background poll preserves the connection");

    env.ble.resumeDiscovery();
    gatt.cb.onCharacteristicRead(gatt, gatt.reading,
        MiniBleTransportTest.readValue(gatt.reading.getUuid()), 0);
    Handler.advance(0);
    MiniBleTransportTest.check(env.ble.command(0, 255), "first verdict can enqueue");
    Handler.advance(100);
    byte[] sent = gatt.writes.get(gatt.writes.size() - 1);
    MiniBleTransportTest.changed(gatt, new byte[]{0x45, 4, sent[17], sent[18], 1});
    MiniBleTransportTest.writeDone(gatt);
    MiniBleTransportTest.check(env.ble.connected() && !gatt.disconnected,
        "a stale host command preserves the connection");
    Handler.advance(800);
    MiniBleTransportTest.check(env.ble.command(0, 255), "host can retry the rejected action");
    env.ble.close();
  }
}
