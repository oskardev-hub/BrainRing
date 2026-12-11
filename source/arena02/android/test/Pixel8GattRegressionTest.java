import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.le.ScanResult;
import android.os.Build;
import android.os.Handler;
import com.quizbuzzer.kolyademo.MiniBle;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

public final class Pixel8GattRegressionTest {
  static class QuestionEnv extends MiniBleTransportTest.Env {
    int question;
    @Override public void settings(byte[] frame) {
      super.settings(frame);
      if (frame[0] == 0x53) question = (frame[10] & 255) | ((frame[11] & 255) << 8);
    }
  }

  static class Link {
    final QuestionEnv env = new QuestionEnv();
    final BluetoothDevice lamp = MiniBleTransportTest.device();
    final BluetoothGatt gatt;
    final BluetoothGattCharacteristic shared;

    Link(boolean writable) {
      env.ble.setCompatibilityMode(true);
      MiniBlePixel2Test.selected(env, lamp);
      gatt = lamp.clients.get(0);
      MiniBlePixelTest.database(gatt);
      shared = new BluetoothGattCharacteristic(MiniBleTransportTest.field(21));
      shared.properties = BluetoothGattCharacteristic.PROPERTY_READ;
      if (writable) shared.properties |= BluetoothGattCharacteristic.PROPERTY_WRITE;
      gatt.service.add(shared);
      gatt.cb.onConnectionStateChange(gatt, 0, 2);
      Handler.advance(400);
      gatt.cb.onServicesDiscovered(gatt, 0);
      Handler.advance(0);
      MiniBlePixel2Test.subscribe(gatt, 255, 0);
      for (int field = 0; field < 10; ++field) {
        byte[] value = MiniBleTransportTest.readValue(gatt.reading.getUuid());
        if (value[0] == 0x53) {
          value[10] = 38;
          com.quizbuzzer.kolyademo.MiniPacket.checksum(value);
        }
        MiniBlePixel2Test.read(gatt, value, 0);
      }
      check(env.ble.connected() && env.question == 38, "handshake published question 38");
    }

    boolean capture() throws Exception {
      java.lang.reflect.Method method = MiniBle.class.getDeclaredMethod("collectDiagnostic");
      method.setAccessible(true);
      return (Boolean) method.invoke(env.ble);
    }
  }

  static void check(boolean ok, String why) {
    if (!ok) throw new AssertionError(why);
  }

  static void diagnostic() throws Exception {
    Link link = new Link(false);
    check(link.capture(), "classic diagnostic characteristic available");
    Handler.advance(1000);
    check(link.gatt.reading == link.shared, "heartbeat issues BRD1 read");
    ByteBuffer page = ByteBuffer.allocate(58).order(ByteOrder.LITTLE_ENDIAN);
    page.putInt(0x31505242).putInt(71).putInt(0).putInt(1).putInt(2);
    page.put((byte)1).put((byte)1).putShort((short)0).putInt(0);
    page.put((byte)'L').putInt(71).putInt(100).putInt(2).putInt(19);
    page.put((byte)3).putInt(85).putInt(0).putInt(38);
    MiniBlePixel2Test.read(link.gatt, page.array(), 0);
    Handler.advance(1000);
    check(link.gatt.reading != link.shared, "regular poll between pages");
    MiniBlePixel2Test.read(link.gatt, MiniBleTransportTest.readValue(link.gatt.reading.getUuid()), 0);
    Handler.advance(1000);
    check(link.gatt.reading == link.shared, "second diagnostic page requested");
    page.putInt(8, 1).putInt(12, 2).put(20, (byte)2).putInt(41, 20);
    link.shared.setValue(page.array());
    link.gatt.cb.onCharacteristicRead(link.gatt, link.shared, 0);
    Handler.advance(0);
    check(link.env.ble.diagnostics().contains("COMPLETE snapshot; pages=2"), "both callback overloads complete capture");
    check(link.env.ble.diagnostics().contains("BRD1 L 71 100 2 19 3 85 0 38"), "BRD1 response reached capture");
    check(link.env.ble.command(4, 1) && link.gatt.writes.size() == 1, "read released ATT for a command");
    MiniBleTransportTest.writeDone(link.gatt);
    MiniBleTransportTest.changed(link.gatt, MiniBleTransportTest.ack(link.gatt.writes.get(0)));
    for (int i = 0; i < 12; ++i) {
      Handler.advance(1000);
      MiniBlePixel2Test.read(link.gatt, MiniBleTransportTest.readValue(link.gatt.reading.getUuid()), 0);
    }
    check(link.env.ble.connected() && !link.gatt.disconnected, "same link beyond former deadline");
    link.env.ble.close();
    link = new Link(true);
    check(!link.capture(), "Arena endpoint must not start a BRD1 read");
    link.env.ble.close();
  }

  static void score(boolean persistent) {
    Link link = new Link(false);
    Handler.advance(1000);
    check(link.gatt.reading.getUuid().equals(MiniBleTransportTest.field(7)), "field 4 active");
    int reads = link.gatt.reads;
    MiniBlePixel2Test.read(link.gatt, null, 133);
    Handler.advance(349);
    check(!link.gatt.disconnected && link.gatt.reads == reads, "transient 133 keeps session");
    Handler.advance(1);
    check(link.gatt.reads == reads+1 && link.gatt.reading.getUuid().equals(MiniBleTransportTest.field(7)), "same score read retried");
    if (persistent) {
      MiniBlePixel2Test.read(link.gatt, null, 133);
      check(link.gatt.disconnected, "persistent 133 retires GATT");
      Handler.advance(1500);
      MiniBlePixel4Test.adv(link.env, link.lamp);
      MiniBleRecoveryTest.recover(link.env, link.lamp.clients.get(1), link.gatt.service);
    } else {
      MiniBlePixel2Test.read(link.gatt, MiniBleTransportTest.readValue(link.gatt.reading.getUuid()), 0);
    }
    check(link.env.ble.connected(), "usable link after score read failure");
    link.env.ble.close();
  }

  static void nativeLossDuringScoreRetry() {
    Link link = new Link(false);
    Handler.advance(1000);
    int reads = link.gatt.reads;
    MiniBlePixel2Test.read(link.gatt, null, 133);
    link.gatt.cb.onConnectionStateChange(link.gatt, 133, 0);
    Handler.advance(1200);
    check(link.gatt.closed && link.gatt.reads == reads, "native disconnection cancels local retry");
    MiniBlePixel4Test.adv(link.env, link.lamp);
    MiniBleRecoveryTest.recover(link.env, link.lamp.clients.get(1), link.gatt.service);
    check(link.env.question == 1, "new handshake replaces old question from lamp");
    link.env.ble.close();
  }

  static void lostCommand() {
    Link link = new Link(false);
    check(link.env.ble.command(4, 1) && link.gatt.writes.size() == 1, "command on air");
    ScanResult cached = MiniBleTransportTest.advertisement(link.lamp);
    link.gatt.cb.onConnectionStateChange(link.gatt, 147, 0);
    Handler.advance(0);
    link.env.ble.resumeDiscovery();
    Handler.advance(3499);
    check(link.gatt.closed && link.env.manager.adapter.scanner.starts == 1, "resume honors cooldown");
    Handler.advance(1);
    check(link.env.manager.adapter.scanner.starts == 2, "targeted recovery scan");
    link.env.manager.adapter.scanner.callback.onScanResult(0, cached);
    Handler.advance(350);
    check(link.lamp.clients.size() == 1, "pre-disconnect advertisement ignored");
    MiniBlePixel4Test.adv(link.env, link.lamp);
    BluetoothGatt second = link.lamp.clients.get(1);
    Handler.advance(227);
    second.cb.onConnectionStateChange(second, 147, 0);
    Handler.advance(7000);
    MiniBlePixel4Test.adv(link.env, link.lamp);
    BluetoothGatt recovered = link.lamp.clients.get(2);
    MiniBleRecoveryTest.recover(link.env, recovered, link.gatt.service);
    MiniBleTransportTest.writeDone(link.gatt);
    MiniBleTransportTest.changed(link.gatt, MiniBleTransportTest.ack(link.gatt.writes.get(0)));
    check(link.env.ble.connected() && recovered.writes.isEmpty(), "fresh handshake, old command not replayed");
    check(link.env.ble.command(4, 1) && recovered.writes.size() == 1, "new command after recovery");
    MiniBleTransportTest.writeDone(recovered);
    MiniBleTransportTest.changed(recovered, MiniBleTransportTest.ack(recovered.writes.get(0)));
    check(!link.env.ble.pendingChanges(), "new command acknowledged");
    link.env.ble.close();
  }

  public static void main(String[] args) throws Exception {
    Build.VERSION.SDK_INT = 37;
    for (String group : args.length == 0 ? new String[]{"diagnostic", "score", "command"} : args) {
      switch (group) {
        case "diagnostic": diagnostic(); break;
        case "score": score(false); score(true); nativeLossDuringScoreRetry(); break;
        case "command": lostCommand(); break;
        default: throw new IllegalArgumentException(group);
      }
      System.out.println("PASS SDK37 " + group);
    }
  }
}
