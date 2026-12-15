package com.quizbuzzer.kolyademo;

import android.Manifest;
import android.app.PendingIntent;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import java.util.Collections;

/**
 * Passive, connectionless background watch for the one lamp this phone connected to before.
 * It never opens a GATT link, so the lamp's single connection stays free for other phones.
 * Android keeps delivering results to {@link LampWatchReceiver} while the app is closed.
 */
final class LampWatch {
  static volatile boolean appVisible;
  static final String PREFS = "demo";

  private LampWatch() {}

  private static PendingIntent intent(Context c) {
    Intent i = new Intent(c, LampWatchReceiver.class).setAction(LampWatchReceiver.ACTION_RESULT);
    // The system adds the scan results to the intent: it must be mutable from Android 12.
    int flags = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
    return PendingIntent.getBroadcast(c, 4311, i, flags);
  }

  static boolean permitted(Context c) {
    if (Build.VERSION.SDK_INT >= 31) return c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    return c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
  }

  /** Starts (or refreshes) the low-power scan when a lamp is remembered; stops it otherwise. */
  static void ensure(Context context) {
    Context c = context.getApplicationContext();
    if (Build.VERSION.SDK_INT < 26) return;
    SharedPreferences prefs = c.getSharedPreferences(PREFS, 0);
    String address = prefs.getString("controllerAddress", "");
    if (!prefs.getBoolean("rememberController", false) || !BluetoothAdapter.checkBluetoothAddress(address)) {
      stop(c);
      return;
    }
    if (!permitted(c)) return;
    try {
      BluetoothManager manager = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
      BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
      if (adapter == null || !adapter.isEnabled()) return;
      BluetoothLeScanner scanner = adapter.getBluetoothLeScanner();
      if (scanner == null) return;
      ScanFilter filter = new ScanFilter.Builder().setDeviceAddress(address).build();
      ScanSettings settings = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER)
          .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES).build();
      scanner.startScan(Collections.singletonList(filter), settings, intent(c));
    } catch (RuntimeException ignored) {
      // Bluetooth off, permission revoked or scan budget exhausted: the next app start retries.
    }
  }

  static void stop(Context context) {
    Context c = context.getApplicationContext();
    if (Build.VERSION.SDK_INT < 26) return;
    try {
      BluetoothManager manager = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
      BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
      BluetoothLeScanner scanner = adapter == null || !adapter.isEnabled() ? null : adapter.getBluetoothLeScanner();
      if (scanner != null) scanner.stopScan(intent(c));
    } catch (RuntimeException ignored) {
    }
  }
}
