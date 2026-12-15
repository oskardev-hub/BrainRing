package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.content.Context;
import android.os.Handler;
import java.util.concurrent.Executor;
/** Only public APIs, with API37 code isolated from older Android runtimes. */
public final class BleConnector {
 public interface Trace { void add(String line); }
 public static BluetoothGatt connect(BluetoothDevice d,Context c,BluetoothGattCallback cb,Handler h,boolean phy,Trace t){
  return connect(d,c,cb,h,phy,false,false,t);
 }
 public static BluetoothGatt connect(BluetoothDevice d,Context c,BluetoothGattCallback cb,Handler h,boolean phy,boolean modern,boolean automatic,Trace t){
  if(modern && android.os.Build.VERSION.SDK_INT>=37){
   t.add("PROFILE API37 public settings; auto="+automatic+"; automaticMTU=false; explicit ATT MTU before CCCD");
   return Api37.connect(d,cb,h,automatic);
  }
  if(phy && android.os.Build.VERSION.SDK_INT>=26){
   t.add("PROFILE explicit-LE-1M auto=false; callbacks=handler");
   return d.connectGatt(c,false,cb,BluetoothDevice.TRANSPORT_LE,BluetoothDevice.PHY_LE_1M_MASK,h);
  }
  t.add("PROFILE standard-LE auto=false; PHY/MTU=Android default");
  return d.connectGatt(c,false,cb,BluetoothDevice.TRANSPORT_LE);
 }
 private static final class Api37 {
  static BluetoothGatt connect(BluetoothDevice d,BluetoothGattCallback cb,final Handler h,boolean automatic){
   BluetoothGattConnectionSettings settings=new BluetoothGattConnectionSettings.Builder()
    .setTransport(BluetoothDevice.TRANSPORT_LE).setAutoConnectEnabled(automatic)
    .setOpportunisticEnabled(false).setAutomaticMtuEnabled(false).build();
   Executor executor=new Executor(){public void execute(Runnable r){h.post(r);}};
   return d.connectGatt(settings,executor,cb);
  }
 }
 private BleConnector(){}
}
