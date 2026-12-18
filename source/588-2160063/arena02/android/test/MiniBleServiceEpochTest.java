import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.os.Build;
import android.os.Handler;
import com.quizbuzzer.kolyademo.MiniBle;
import com.quizbuzzer.kolyademo.MiniPacket;

/** Ordinary delayed notifications after a service-table refresh on the same GATT. */
public final class MiniBleServiceEpochTest {
  static final java.util.List<String> findings = new java.util.ArrayList<>();
  static void expect(boolean value,String description) {
    if (!value) findings.add(description);
  }
  static void require(boolean value,String description) {
    if (!value) throw new AssertionError(description);
  }
  static void notice(BluetoothGatt g, BluetoothGattCharacteristic tx, byte[] bytes, boolean modern) {
    if (modern) g.cb.onCharacteristicChanged(g,tx,bytes);
    else {tx.setValue(bytes.clone()); g.cb.onCharacteristicChanged(g,tx);}
    Handler.advance(0);
  }
  static void run(int sdk) {
    Build.VERSION.SDK_INT = sdk;
    MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
    BluetoothDevice lamp = MiniBleTransportTest.device();
    BluetoothGatt g = MiniBleTransportTest.open(env,lamp,true);
    MiniBleTransportTest.finish(env,g);
    BluetoothGattCharacteristic old = g.service.getCharacteristic(MiniBle.TX);
    byte[] options = MiniPacket.packet(0x67,0);
    MiniPacket.checksum(options);
    int before = env.configs;
    g.cb.onServiceChanged(g); Handler.advance(0);
    BluetoothGattDescriptor cccd = MiniBlePixelTest.database(g);
    BluetoothGattCharacteristic live = g.service.getCharacteristic(MiniBle.TX);
    require(old!=live && old.getUuid().equals(live.getUuid()),"replacement handles, same protocol UUID");
    BluetoothGattCharacteristic access = new BluetoothGattCharacteristic(MiniBleTransportTest.field(24));
    g.service.add(access);
    g.cb.onServicesDiscovered(g,0); Handler.advance(0);
    require(g.reading==access && !env.ble.connected(),"waiting for fresh access read");
    notice(g,old,options,sdk>=33);
    expect(env.configs==before,"stale settings reached game while fresh access was pending (SDK "+sdk+")");
    before=env.configs;
    notice(g,live,options,sdk>=33);
    expect(env.configs==before,"unsubscribed fresh handle reached game (SDK "+sdk+")");
    g.cb.onCharacteristicRead(g,access,new byte[]{1},0); Handler.advance(0);
    before=env.configs;
    notice(g,live,options,sdk>=33);
    require(env.configs==before+1,"live notice accepted once the new CCCD write has started");
    g.cb.onDescriptorWrite(g,cccd,0); Handler.advance(0);
    MiniBleTransportTest.finish(env,g);
    before=env.configs;
    notice(g,old,options,sdk>=33);
    expect(env.configs==before,"old UUID collision after new session became ready (SDK "+sdk+")");
    before=env.configs;
    notice(g,live,options,sdk>=33);
    require(env.configs==before+1 && !g.disconnected && lamp.clients.size()==1,
        "current subscription delivered exactly once on same connection");
    env.ble.close();
  }
  public static void main(String[] args) {
    for (int sdk:new int[]{23,32,33,35,37}) run(sdk);
    if (!findings.isEmpty()) throw new AssertionError(String.join("; ", findings));
    System.out.println("PASS same-GATT old/new notifications before access and after recovery, both callback forms: API23/32/33/35/37");
  }
}
