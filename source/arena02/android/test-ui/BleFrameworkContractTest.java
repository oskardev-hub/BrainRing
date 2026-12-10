package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;
import android.bluetooth.*;import android.content.Context;import android.os.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={26,32,35,37})
@GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class BleFrameworkContractTest {
 @Test public void connectionProfilesMatchActualFramework() throws Exception {
  assertNotNull(BluetoothDevice.class.getMethod("connectGatt",Context.class,boolean.class,BluetoothGattCallback.class,int.class));
  assertNotNull(BluetoothDevice.class.getMethod("connectGatt",Context.class,boolean.class,BluetoothGattCallback.class,int.class,int.class,Handler.class));
  System.out.println("PASS BleConnector standard LE and explicit PHY method signatures against actual Android framework API"+Build.VERSION.SDK_INT+" (no radio connection claimed)");
 }
 @Test @Config(sdk=37) public void api37SettingsExistInTheActualAndroidRuntime() throws Exception {
  Class<?> settings=Class.forName("android.bluetooth.BluetoothGattConnectionSettings");
  Class<?> builder=Class.forName("android.bluetooth.BluetoothGattConnectionSettings$Builder");
  Object b=builder.getConstructor().newInstance();
  builder.getMethod("setTransport",int.class).invoke(b,BluetoothDevice.TRANSPORT_LE);
  builder.getMethod("setAutoConnectEnabled",boolean.class).invoke(b,true);
  builder.getMethod("setAutomaticMtuEnabled",boolean.class).invoke(b,false);
  builder.getMethod("setOpportunisticEnabled",boolean.class).invoke(b,false);
  Object value=builder.getMethod("build").invoke(b);
  assertEquals(BluetoothDevice.TRANSPORT_LE,settings.getMethod("getTransport").invoke(value));
  assertEquals(true,settings.getMethod("isAutoConnectEnabled").invoke(value));
  assertEquals(false,settings.getMethod("isAutomaticMtuEnabled").invoke(value));
  assertEquals(false,settings.getMethod("isOpportunisticEnabled").invoke(value));
  assertNotNull(BluetoothDevice.class.getMethod("connectGatt",settings,java.util.concurrent.Executor.class,BluetoothGattCallback.class));
 }
}
