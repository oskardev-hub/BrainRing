package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

/**
 * Internal BleDiscovery module. Session/activity state is owned by MiniBle.
 */
final class BleDiscovery {

  private final MiniBle host;

  BleDiscovery(MiniBle host) {
    this.host = host;
  }

  String deviceName(BluetoothDevice d) {
    String name = host.names.get(d.getAddress());
    if (name != null && !name.isEmpty())
      return name;
    try {
      String cached = d.getName();
      return cached == null ? "Лампа" : cached;
    } catch (SecurityException e) {
      return "Лампа";
    }
  }

  void scan() {
    if (!host.foregroundAllowed) {
      host.status("Пошук доступний, коли застосунок відкритий");
      return;
    }
    if (host.scanning) {
      host.record("Search already running; keep current scan");
      return;
    }
    if (host.gatt != null && !host.ready) {
      host.record("Connection already running; keep current GATT");
      return;
    }
    host.disconnect();
    BluetoothAdapter a = host.adapter();
    if (a == null) {
      host.status("Телефон не підтримує Bluetooth");
      return;
    }
    if (!a.isEnabled()) {
      host.status("Увімкніть Bluetooth та повторіть пошук");
      return;
    }
    if (android.os.Build.VERSION.SDK_INT < 31) {
      android.location.LocationManager location = (android.location.LocationManager) host.context.getSystemService(Context.LOCATION_SERVICE);
      boolean enabled = location != null && (android.os.Build.VERSION.SDK_INT >= 28 ? location.isLocationEnabled() : location.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) || location.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER));
      if (!enabled) {
        host.status("Для пошуку на Android 6–11 увімкніть геолокацію");
        return;
      }
    }
    host.scanner = a.getBluetoothLeScanner();
    if (host.scanner == null) {
      host.status("Bluetooth недоступний");
      return;
    }
    host.found.clear();
    host.names.clear();
    host.sawNonConnectable = false;
    host.resultsScheduled = false;
    host.scanning = true;
    host.status("Шукаємо лампу…");
    try {
      host.launchScan(null, 15000);
    } catch (SecurityException e) {
      host.scanning = false;
      host.status("Надайте дозвіл «Пристрої поблизу» для Bluetooth");
    } catch (Exception e) {
      host.scanning = false;
      host.status("Не вдалося запустити пошук. Перевірте Bluetooth");
    }
  }

  void launchScan(final List<ScanFilter> filters, final long timeout) {
    final int epoch = ++host.scanEpoch;
    host.activeScan = host.makeScanCallback(epoch);
    host.h.post(new Runnable() {

      public void run() {
        if (!host.scanning || epoch != host.scanEpoch || !host.foregroundAllowed)
          return;
        long now = android.os.SystemClock.elapsedRealtime(), delay = host.scanBudget.delay(now);
        if (delay > 0) {
          host.status("Захист Bluetooth · пошук через " + ((delay + 999) / 1000) + " с");
          host.h.postDelayed(this, delay);
          return;
        }
        try {
          host.scanBudget.started(now);
          host.scanStartedNanos = android.os.SystemClock.elapsedRealtimeNanos();
          host.scanner.startScan(filters, new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0).build(), host.activeScan);
          host.status(host.reconnectScan ? "Відновлюємо зв’язок · шукаємо лампу…" : "Шукаємо лампу…");
          host.h.postDelayed(host.scanEnd, timeout);
        } catch (SecurityException e) {
          host.disconnect();
          host.status("Надайте дозвіл Bluetooth");
        } catch (Exception e) {
          host.stopScan();
          host.connectionFailure(257);
        }
      }
    });
  }

  ScanCallback makeScanCallback(final int epoch) {
    return new ScanCallback() {

      @Override
      public void onScanResult(int type, final ScanResult r) {
        host.h.post(new Runnable() {

          public void run() {
            if (!host.scanning || epoch != host.scanEpoch)
              return;
            try {
              ScanRecord record = r.getScanRecord();
              String name = record == null ? null : record.getDeviceName();
              if (name == null)
                name = r.getDevice().getName();
              boolean service = record != null && record.getServiceUuids() != null && record.getServiceUuids().contains(new ParcelUuid(host.SERVICE));
              if (host.reconnectScan) {
                if (r.getTimestampNanos() < host.scanStartedNanos) return;
                if (host.retryDevice != null && r.getDevice().getAddress().equals(host.retryDevice.getAddress())) {
                  host.record("ADV selected RSSI=" + r.getRssi() + " connectable=" + (android.os.Build.VERSION.SDK_INT < 26 || r.isConnectable()));
                  if (android.os.Build.VERSION.SDK_INT >= 26 && !r.isConnectable()) {
                    host.sawNonConnectable = true;
                    return;
                  }
                  BluetoothDevice fresh = r.getDevice();
                  host.stopScan();
                  host.reconnectScan = false;
                  host.seekFreshAdvertisement = false;
                  host.retryDevice = fresh;
                  final int generation = host.connectionGeneration;
                  host.h.postDelayed(new Runnable() {

                    public void run() {
                      if (host.connectionGeneration == generation && host.retryDevice == fresh)
                        host.beginConnect(fresh);
                    }
                  }, 150);
                }
                return;
              }
              if (!ScanMatch.accepts(name, service))
                return;
              String address = r.getDevice().getAddress();
              if (!host.found.containsKey(address))
                host.record("ADV " + address + " RSSI=" + r.getRssi() + " connectable=" + (android.os.Build.VERSION.SDK_INT < 26 || r.isConnectable()));
              if (android.os.Build.VERSION.SDK_INT >= 26 && !r.isConnectable()) {
                host.sawNonConnectable = true;
                host.status("Лампу знайдено, але вона поки не приймає підключення");
                return;
              }
              host.found.put(address, r.getDevice());
              if (name != null)
                host.names.put(address, name);
              host.status("Знайдено ламп: " + host.found.size() + " · готуємо список…");
              if (!host.resultsScheduled) {
                host.resultsScheduled = true;
                host.h.postDelayed(host.showResults, 1500);
              }
            } catch (SecurityException e) {
              host.disconnect();
              host.status("Дозвіл Bluetooth відкликано");
            }
          }
        });
      }

      @Override
      public void onBatchScanResults(List<ScanResult> rs) {
        for (ScanResult r : rs) onScanResult(0, r);
      }

      @Override
      public void onScanFailed(final int error) {
        host.h.post(new Runnable() {

          public void run() {
            if (!host.scanning || epoch != host.scanEpoch)
              return;
            if (error == 6)
              host.scanBudget.throttled(android.os.SystemClock.elapsedRealtime());
            if (host.reconnectScan) {
              host.stopScan();
              host.reconnectScan = false;
              host.connectionFailure(257);
              return;
            }
            host.stopScan();
            host.status(error == 6 ? "Пошук запускався надто часто. Зачекайте 30 секунд" : "Помилка пошуку Bluetooth: " + error + ". Вимкніть/увімкніть Bluetooth");
          }
        });
      }
    };
  }

  void stopScan() {
    host.scanEpoch++;
    host.h.removeCallbacks(host.scanEnd);
    host.h.removeCallbacks(host.showResults);
    if (host.scanning && host.scanner != null)
      try {
        host.scanner.stopScan(host.activeScan);
      } catch (SecurityException ignored) {
      }
    host.scanning = false;
  }
}
