import android.bluetooth.*;
import android.os.*;
import java.util.Arrays;
public class BleResources428Test {
 static void fail(BluetoothGatt g){g.cb.onCharacteristicWrite(g,g.service.getCharacteristic(com.quizbuzzer.kolyademo.MiniBle.RX),17);Handler.advance(0);}
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothGatt g=MiniBleTransportTest.open(e,MiniBleTransportTest.device(),true);MiniBleTransportTest.finish(e,g);
  check(g.priorities.contains(BluetoothGatt.CONNECTION_PRIORITY_HIGH));check(!g.priorities.contains(BluetoothGatt.CONNECTION_PRIORITY_BALANCED));
  check(e.ble.command(4,1));byte[] original=g.writes.get(0);fail(g);
  check(e.ble.connected()&&!g.disconnected&&g.writes.size()==1);
  Handler.advance(250);check(g.writes.size()==2&&Arrays.equals(original,g.writes.get(1)));
  fail(g);Handler.advance(500);check(g.writes.size()==3&&Arrays.equals(original,g.writes.get(2)));
  MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(original));fail(g);Handler.advance(1000);check(e.ble.connected()&&!g.disconnected&&g.writes.size()==3);e.ble.close();
  e=new MiniBleTransportTest.Env();g=MiniBleTransportTest.open(e,MiniBleTransportTest.device(),true);MiniBleTransportTest.finish(e,g);check(e.ble.command(4,1));original=g.writes.get(0);fail(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(original));Handler.advance(250);check(g.writes.size()==1&&e.ble.connected());e.ble.close();
  nackDuringBackoff();
  scopedTransport();
  System.out.println("PASS resource retry, ACK race, bounded retry, handshake priority and scoped status negotiation");
 }

 private static void nackDuringBackoff() {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothGatt gatt = MiniBleTransportTest.open(env, MiniBleTransportTest.device(), true);
  MiniBleTransportTest.finish(env, gatt);
  check(env.ble.command(4, 1));
  byte[] command = gatt.writes.get(0);
  int initialReads = gatt.reads;
  fail(gatt); // Android schedules a retry, then a protocol result arrives first.
  byte[] rejected = {0x45, 4, command[17], command[18], 1};
  byte[] stale = rejected.clone();
  stale[2]++;
  MiniBleTransportTest.changed(gatt, stale);
  check(gatt.reads == initialReads && env.ble.connected());
  MiniBleTransportTest.changed(gatt, rejected);
  MiniBleTransportTest.check(gatt.reads == initialReads + 1 && !env.ble.connected(),
      "NACK during retry backoff immediately re-reads the lamp");
  Handler.advance(400);
  check(gatt.writes.size() == 1 && !gatt.disconnected);
  MiniBleTransportTest.finish(env, gatt);
  check(env.ble.command(3, 255));
  Handler.advance(100);
  check(gatt.writes.size() == 2 && gatt.writes.get(1)[2] == 3);
  env.ble.close();
 }

 private static void scopedTransport() {
  MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  BluetoothDevice device = MiniBleTransportTest.device();
  env.ble.connect(device);
  Handler.advance(350);
  BluetoothGatt gatt = device.clients.get(0);
  gatt.service = new BluetoothGattService(com.quizbuzzer.kolyademo.MiniBle.SERVICE);
  for (int n = 2; n <= 8; ++n)
    gatt.service.add(new BluetoothGattCharacteristic(MiniBleTransportTest.field(n)));
  BluetoothGattCharacteristic legacy = gatt.service.getCharacteristic(MiniBleTransportTest.field(3));
  BluetoothGattCharacteristic scoped = new BluetoothGattCharacteristic(MiniBleTransportTest.field(19));
  gatt.service.add(scoped);
  java.util.UUID cccd = com.quizbuzzer.kolyademo.MiniBle.CCCD;
  legacy.descriptors.put(cccd, new BluetoothGattDescriptor(cccd));
  BluetoothGattDescriptor scopedDescriptor = new BluetoothGattDescriptor(cccd);
  scoped.descriptors.put(cccd, scopedDescriptor);

  gatt.cb.onConnectionStateChange(gatt, 0, 2);
  Handler.advance(400);
  gatt.cb.onServicesDiscovered(gatt, 0);
  Handler.advance(0);
  gatt.cb.onMtuChanged(gatt,247,0);Handler.advance(0);
  gatt.cb.onDescriptorWrite(gatt, scopedDescriptor, 0);
  Handler.advance(0);
  check(gatt.reading == scoped);

  byte[] status = {0x58, 65, 0x23, 2, 15, 47, 0, 90, 1, 0, 63,
                   -1, -1, -1, 65, 1, 33, 67, 101, (byte)167};
  for (int remaining = 12; !env.ble.connected() && remaining > 0; --remaining) {
   BluetoothGattCharacteristic reading = gatt.reading;
   byte[] value = reading == scoped ? status : MiniBleTransportTest.readValue(reading.getUuid());
   gatt.cb.onCharacteristicRead(gatt, reading, value, 0);
   Handler.advance(80);
  }
  check(env.ble.connected() && env.latest.length == 19 && env.latest[18] == 321);
  int snapshotCount = env.snapshots;
  MiniBleTransportTest.changed(gatt, MiniBleTransportTest.snapshot(7));
  check(env.snapshots == snapshotCount);

  status[16] = 34;
  gatt.cb.onCharacteristicChanged(gatt, scoped, status);
  Handler.advance(0);
  check(env.latest[17] == 0xa7654322);
  check(env.ble.command(0, 0));
  Handler.advance(90);
  byte[] sent = gatt.writes.get(0);
  check(sent[4] == 65 && sent[5] == 3 && sent[6] == 2 && sent[7] == 34);
  check(sent[11] == 65 && sent[12] == 1 && sent[13] == 1);
  gatt.cb.onCharacteristicChanged(gatt, scoped, MiniBleTransportTest.ack(sent));
  Handler.advance(0);
  MiniBleTransportTest.writeDone(gatt);
  check(env.ble.connected());
  env.ble.close();
 }
}
