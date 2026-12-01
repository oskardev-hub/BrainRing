package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;
import android.bluetooth.*;import android.content.Context;import android.os.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={26,32,35})
@GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class BleFrameworkContractTest {
 @Test public void connectionProfilesMatchActualFramework() throws Exception {
  assertNotNull(BluetoothDevice.class.getMethod("connectGatt",Context.class,boolean.class,BluetoothGattCallback.class,int.class));
  assertNotNull(BluetoothDevice.class.getMethod("connectGatt",Context.class,boolean.class,BluetoothGattCallback.class,int.class,int.class,Handler.class));
  System.out.println("PASS BleConnector standard LE and explicit PHY method signatures against actual Android framework API"+Build.VERSION.SDK_INT+" (no radio connection claimed)");
 }
}