import android.bluetooth.*;
import android.os.*;
import java.util.Arrays;
public class BleResources428Test {
 static void fail(BluetoothGatt g){g.cb.onCharacteristicWrite(g,g.service.getCharacteristic(com.quizbuzzer.kolyademo.MiniBle.RX),17);Handler.advance(0);}
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothGatt g=MiniBleTransportTest.open(e,MiniBleTransportTest.device(),true);MiniBleTransportTest.finish(e,g);
  check(g.priorities.contains(BluetoothGatt.CONNECTION_PRIORITY_HIGH));check(g.priorities.contains(BluetoothGatt.CONNECTION_PRIORITY_BALANCED));
  check(e.ble.command(4,1));byte[] original=g.writes.get(0);fail(g);
  check(e.ble.connected()&&!g.disconnected&&g.writes.size()==1);
  Handler.advance(250);check(g.writes.size()==2&&Arrays.equals(original,g.writes.get(1)));
  fail(g);Handler.advance(500);check(g.writes.size()==3&&Arrays.equals(original,g.writes.get(2)));
  MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(original));fail(g);Handler.advance(1000);check(e.ble.connected()&&!g.disconnected&&g.writes.size()==3);e.ble.close();
  e=new MiniBleTransportTest.Env();g=MiniBleTransportTest.open(e,MiniBleTransportTest.device(),true);MiniBleTransportTest.finish(e,g);check(e.ble.command(4,1));original=g.writes.get(0);fail(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(original));Handler.advance(250);check(g.writes.size()==1&&e.ble.connected());e.ble.close();
  System.out.println("PASS resource retry exact bytes, ACK race, bounded retry and handshake priority");
 }
}
