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

  // One device can have several advertising sets. A newer non-connectable report
  // for one must not hide another still-connectable set belonging to the lamp.
  private static final class Observation {
    final long at;
    final boolean available;
    Observation(long at, boolean available) { this.at = at; this.available = available; }
  }
  private final Map<String, Map<Integer, Observation>> seen = new HashMap<>();

  boolean consumeSelection(BluetoothDevice device) {
    String address = device.getAddress();
    if (host.found.get(address) != device) return false;
    Map<Integer, Observation> sets = seen.remove(address);
    if (sets == null) return false;
    long now = android.os.SystemClock.elapsedRealtimeNanos();
    for (Observation set : sets.values()) {
      long age = now - set.at;
      if (set.available && age >= 0 && age <= 4000000000L) return true;
    }
    return false;
  }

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
    try {
      if (!prepareScanner()) return;
    } catch (SecurityException denied) {
      host.status(android.os.Build.VERSION.SDK_INT >= 31
          ? "Надайте дозвіл «Пристрої поблизу» для Bluetooth"
          : "Надайте дозвіл на геолокацію для пошуку");
      return;
    } catch (IllegalStateException radioUnavailable) {
      host.status("Перевірте Bluetooth та повторіть пошук");
      return;
    }
    seen.clear();
    host.found.clear();
    host.names.clear();
    host.sawNonConnectable = false;
    host.resultsScheduled = false;
    host.scanning = true;
    host.status("Шукаємо лампу…");
    // A filtered scan can still receive matching advertisements with the screen off.
    host.launchScan(java.util.Collections.singletonList(new ScanFilter.Builder()
        .setServiceUuid(new ParcelUuid(host.SERVICE)).build()), 15000);
  }

  private boolean prepareScanner() {
    BluetoothAdapter a = host.adapter();
    if (a == null) {
      host.status("Телефон не підтримує Bluetooth");
      return false;
    }
    if (!a.isEnabled()) {
      host.status("Увімкніть Bluetooth та повторіть пошук");
      return false;
    }
    if (android.os.Build.VERSION.SDK_INT < 31) {
      android.location.LocationManager location = (android.location.LocationManager) host.context.getSystemService(Context.LOCATION_SERVICE);
      boolean enabled = location != null && (android.os.Build.VERSION.SDK_INT >= 28 ? location.isLocationEnabled() : location.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) || location.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER));
      if (!enabled) {
        host.status("Для пошуку на Android 6–11 увімкніть геолокацію");
        return false;
      }
    }
    host.scanner = a.getBluetoothLeScanner();
    if (host.scanner == null) {
      host.status("Bluetooth недоступний");
      return false;
    }
    return true;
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
              if (r == null || r.getDevice() == null) return;
              final long observedAt = r.getTimestampNanos();
              if (observedAt < host.scanStartedNanos) return;
              ScanRecord record = r.getScanRecord();
              String name = record == null ? null : record.getDeviceName();
              if (name == null)
                name = r.getDevice().getName();
              boolean service = record != null && record.getServiceUuids() != null && record.getServiceUuids().contains(new ParcelUuid(host.SERVICE));
              if (host.reconnectScan) {
                if (host.retryDevice != null && r.getDevice().getAddress().equals(host.retryDevice.getAddress())) {
                  host.record("ADV selected RSSI=" + r.getRssi() + " connectable=" + (android.os.Build.VERSION.SDK_INT < 26 || r.isConnectable()));
                  if (android.os.Build.VERSION.SDK_INT >= 26 && !r.isConnectable()) {
                    host.sawNonConnectable = true;
                    return;
                  }
                  BluetoothDevice fresh = r.getDevice();
                  if (!finishScan()) return;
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
              String address = r.getDevice().getAddress();
              Map<Integer, Observation> sets = seen.get(address);
              if (sets == null) {
                if (!ScanMatch.accepts(name, service)) return;
                sets = new HashMap<>();
                seen.put(address, sets);
              }
              final boolean modern = android.os.Build.VERSION.SDK_INT >= 26;
              final int sid = modern ? r.getAdvertisingSid() : -1;
              final boolean available = !modern || r.isConnectable();
              Observation prior = sets.get(sid);
              if (prior != null && (observedAt < prior.at ||
                  observedAt == prior.at && !prior.available && available)) return;
              sets.put(sid, new Observation(observedAt, available));
              if (prior == null)
                host.record("ADV " + address + " RSSI=" + r.getRssi() + " connectable=" + available);
              if (!available) {
                host.sawNonConnectable = true;
                for (Observation set : sets.values()) if (set.available) return;
                host.found.remove(address);
                if (host.found.isEmpty()) {
                  host.h.removeCallbacks(host.showResults);
                  host.resultsScheduled = false;
                  host.status("Лампу знайдено, але вона поки не приймає підключення");
                } else {
                  host.status("Знайдено ламп: " + host.found.size() + " · готуємо список…");
                }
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
            if (!finishScan()) return;
            if (host.reconnectScan) {
              host.reconnectScan = false;
              host.connectionFailure(257);
              return;
            }
            host.status(error == 6 ? "Пошук запускався надто часто. Зачекайте 30 секунд" : "Помилка пошуку Bluetooth: " + error + ". Вимкніть/увімкніть Bluetooth");
          }
        });
      }
    };
  }

  private enum ScanStop { STOPPED, PERMISSION_LOST, RADIO_OFF }

  // Explicit cancellation has its own reason (back, shutdown, radio broadcast).
  // A discovery completing on its own must not offer stale results or start
  // GATT if Bluetooth went away before the matching broadcast arrived.
  void stopScan() {
    retireScan();
  }

  boolean finishScan() {
    ScanStop stopped = retireScan();
    if (stopped == ScanStop.STOPPED) return true;
    BluetoothDevice target = host.retryDevice;
    host.disconnect();
    if (stopped == ScanStop.PERMISSION_LOST) {
      host.status("Надайте дозвіл Bluetooth та повторіть пошук");
    } else {
      if (host.mayRestore(target)) host.radioRestoreDevice = target;
      host.status("Увімкніть Bluetooth та повторіть пошук");
    }
    return false;
  }

  private ScanStop retireScan() {
    host.scanEpoch++;
    host.h.removeCallbacks(host.scanEnd);
    host.h.removeCallbacks(host.showResults);
    // Retire callbacks first. The platform may already have stopped the
    // radio by the time its STATE_TURNING_OFF broadcast reaches this process.
    BluetoothLeScanner scanner = host.scanner;
    ScanCallback active = host.activeScan;
    boolean stop = host.scanning && scanner != null && active != null;
    host.scanning = false;
    host.resultsScheduled = false;
    host.activeScan = null;
    host.scanner = null;
    if (!stop) return ScanStop.STOPPED;
    try {
      scanner.stopScan(active);
      return ScanStop.STOPPED;
    } catch (SecurityException denied) {
      host.record("Scan retired after Bluetooth permission loss");
      return ScanStop.PERMISSION_LOST;
    } catch (IllegalStateException radioUnavailable) {
      host.record("Scan retired while Bluetooth was unavailable");
      return ScanStop.RADIO_OFF;
    }
  }
}
