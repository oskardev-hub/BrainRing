import android.os.Handler;
import android.bluetooth.*;
import com.quizbuzzer.kolyademo.*;

public class MiniBleForegroundTest {
 static void check(boolean condition,String why){MiniBleTransportTest.check(condition,why);}
 public static void main(String[] args) {
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();
  e.ble.connect(d);e.ble.pauseDiscovery();Handler.advance(180000);
  check(d.clients.isEmpty()&&e.manager.adapter.scanner.starts==0,"pause before delayed connect launches neither connection nor scan");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();e.ble.connect(d);Handler.advance(350);BluetoothGatt g=d.clients.get(0);
  e.ble.pauseDiscovery();g.cb.onConnectionStateChange(g,0,2);Handler.advance(180000);
  check(g.disconnected&&g.closed&&g.discoveries==0&&d.clients.size()==1,"in-flight GATT is retired; late connected callback cannot discover services in background");
  e.ble.resumeDiscovery();Handler.advance(350);check(e.manager.adapter.scanner.starts==1,"foreground return resumes through fresh advertising");
  e.manager.adapter.scanner.callback.onScanResult(0,MiniBleTransportTest.advertisement(d));Handler.advance(350);check(d.clients.size()==2,"new GATT is created only after foreground return");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);
  BluetoothGattCharacteristic reading=g.reading;int reads=g.reads;
  e.ble.pauseDiscovery();g.cb.onCharacteristicRead(g,reading,MiniBleTransportTest.readValue(reading.getUuid()),0);Handler.advance(180000);
  check(!e.ble.connected()&&g.closed&&g.reads==reads,"background initial-read callback cannot finish handshake or launch further reads");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);
  e.ble.pauseDiscovery();int count=d.clients.size();Handler.advance(180000);
  check(e.ble.connected()&&!g.disconnected&&d.clients.size()==count,"already established session remains usable while backgrounded");
  g.cb.onConnectionStateChange(g,8,0);Handler.advance(180000);
  check(!e.ble.active()&&d.clients.size()==count&&e.manager.adapter.scanner.starts==0,"lost background session cannot start automatic reconnection");
  e.ble.disconnect();e.ble.resumeDiscovery();Handler.advance(180000);
  check(d.clients.size()==count&&e.manager.adapter.scanner.starts==0,"explicit cancel also forgets a parked background target");e.ble.close();

  e=new MiniBleTransportTest.Env();e.ble.pauseDiscovery();e.ble.scan();e.ble.reconnect("AA:BB:CC:DD:EE:FF");Handler.advance(180000);
  check(!e.ble.active()&&e.manager.adapter.scanner.starts==0,"background public scan/reconnect entry points remain dormant");e.ble.close();

  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);int discovered=g.discoveries;
  e.ble.pauseDiscovery();g.cb.onServiceChanged(g);Handler.advance(180000);
  check(g.closed&&g.discoveries==discovered&&d.clients.size()==1,"background service-change callback cannot reinitialize or subscribe");e.ble.close();
  System.out.println("PASS foreground-only connection initiation: delayed connect, in-flight GATT, initial reads, lost sessions, cancel, entry points and Service Changed");
 }
}
