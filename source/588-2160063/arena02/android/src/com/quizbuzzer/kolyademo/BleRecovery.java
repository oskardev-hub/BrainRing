package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

/**
 * Internal BleRecovery module. Session/activity state is owned by MiniBle.
 */
final class BleRecovery {

  private final MiniBle host;
  private boolean fallbackFirst;

  BleRecovery(MiniBle host) {
    this.host = host;
  }

  void connect(BluetoothDevice d) {
    boolean fresh = d != null && host.freshSelection(d);
    if (fresh) host.record("ADV reuse recent picker result");
    connect(d, host.compatibilityMode && host.adaptiveConnection && !fresh);
  }

  void connect(BluetoothDevice d, final boolean scanFirst) {
    if (!host.foregroundAllowed)
      return;
    host.disconnect();
    host.retryDevice = d;
    host.seekFreshAdvertisement = scanFirst;
    host.connectRetries = 0;
    host.recoveryWindow(android.os.SystemClock.elapsedRealtime() + (host.compatibilityMode ? 120000 : 90000));
    host.step("пауза після пошуку");
    host.status("Готуємо підключення…");
    final int generation = host.connectionGeneration;
    host.h.postDelayed(new Runnable() {

      public void run() {
        if (host.connectionGeneration == generation && host.retryDevice == d) {
          if (scanFirst) host.rediscover();
          else host.beginConnect(d);
        }
      }
    }, Math.max(150, host.retireUntil - android.os.SystemClock.elapsedRealtime()));
  }

  void reconnectKnown(BluetoothDevice device) {
    connect(device, true);
    // A remembered controller has already completed a healthy session. Keep
    // the regular recovery rounds after a background loss or a radio restart.
    host.hadReadySession = host.retryDevice == device;
  }

  void rediscover() {
    if (host.userDetached || !host.foregroundAllowed || host.retryDevice == null || host.gatt != null || host.scanning)
      return;
    long retirement=host.retireUntil-android.os.SystemClock.elapsedRealtime();
    if(retirement>0){
      host.h.removeCallbacks(host.retryConnect);
      host.h.postDelayed(host.retryConnect,retirement);
      return;
    }
    try {
      BluetoothAdapter a = host.adapter();
      if (a == null || !a.isEnabled()) {
        host.disconnect();
        host.status("Увімкніть Bluetooth, щоб відновити зв’язок");
        return;
      }
      host.scanner = a.getBluetoothLeScanner();
      if (host.scanner == null) {
        host.connectionFailure(257);
        return;
      }
      host.seekFreshAdvertisement = true;
      host.reconnectScan = true;
      host.scanning = true;
      host.step("повторний пошук лампи");
      host.status("Відновлюємо зв’язок · шукаємо лампу…");
      host.launchScan(java.util.Collections.singletonList(new ScanFilter.Builder().setDeviceAddress(host.retryDevice.getAddress()).build()), 10000);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    } catch (Exception e) {
      host.stopScan();
      host.reconnectScan = false;
      host.connectionFailure(257);
    }
  }

  void beginConnect(BluetoothDevice d) {
    if (host.userDetached || !host.foregroundAllowed || d != host.retryDevice || host.gatt != null)
      return;
    long retireDelay = host.retireUntil - android.os.SystemClock.elapsedRealtime();
    if (retireDelay > 0) {
      final int generation = host.connectionGeneration;
      final BluetoothDevice target = d;
      host.h.postDelayed(new Runnable() {

        public void run() {
          if (host.connectionGeneration == generation && host.retryDevice == target)
            host.beginConnect(target);
        }
      }, retireDelay + 100);
      return;
    }
    final int bond;
    try {
      bond = d.getBondState();
      host.setupBond = bond;
      host.record("DEVICE " + d.getAddress() + " type=" + d.getType() + " bond=" + bond);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
      return;
    }
    host.step("з’єднання");
    host.status(host.connectRetries == 0 ? "Підключаємо лампу…" : "Повторне підключення · спроба " + (host.connectRetries + 1) + "/3");
    try {
      host.attemptAt = android.os.SystemClock.elapsedRealtime();
      host.nativeDisconnected = false;
      boolean adaptive = host.adaptiveConnection;
      if (host.connectRetries == 0)
        fallbackFirst = host.pixelHandshake() && host.pairingRecovery.matches(d.getAddress(), host.attemptAt);
      boolean resumeFallback = fallbackFirst && host.connectRetries == 0;
      if (resumeFallback) host.record("PROFILE resume LE1M after pairing timeout");
      int explicitAttempt = fallbackFirst ? 0 : 1;
      // Android 17 on Pixel answers a direct API37 connect to a bonded lamp with
      // status 147 after ~0.2 s, and the lamp never sees it (field log 22.12.2026:
      // all 7 completed direct attempts failed). The system-scheduled connect works, so use
      // it at once. Only the pairing-timeout fallback keeps its LE1M first attempt.
      boolean pixelBonded = host.pixelHandshake() && bond == BluetoothDevice.BOND_BONDED
          && (host.connectRetries > 0 || !fallbackFirst);
      boolean modern = host.compatibilityMode && (pixelBonded || !adaptive || host.connectRetries != explicitAttempt);
      boolean automatic = modern && (adaptive
          ? pixelBonded || host.connectRetries == 2 || bond == BluetoothDevice.BOND_NONE
          : host.connectRetries > 0);
      // The lamp has just been heard: a scheduled connect completes in about a
      // second. When the lamp vanished meanwhile, return to scanning early.
      long deadline = pixelBonded ? 12000
          : host.compatibilityMode ? 32000 : (host.connectRetries == 0 ? 20000 : 12000);
      host.gatt = BleConnector.connect(d, host.context, host.callbacks, host.h, host.compatibilityMode || host.connectRetries == 2, modern, automatic, new BleConnector.Trace() {

        public void add(String s) {
          host.record(s);
        }
      });
      if (host.gatt == null) {
        host.connectionFailure(257);
        return;
      }
      host.h.removeCallbacks(host.connectTimeout);
      host.h.postDelayed(host.connectTimeout, deadline);
      host.record("GATT registered id=" + System.identityHashCode(host.gatt) + " attempt=" + (host.connectRetries + 1) + " deadline=" + (deadline) + "ms");
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Немає дозволу Bluetooth");
    } catch (IllegalArgumentException e) {
      host.disconnect();
      host.status("Некоректний пристрій Bluetooth");
    } catch (IllegalStateException e) {
      host.record(e.toString());
      host.connectionFailure(257);
    }
  }

  void connectionFailure(int code, boolean nativeStatus) {
    host.record("FAIL stage=" + host.stage + " ready=" + host.ready + " physical=" + host.physicalConnected + (nativeStatus ? " origin=android status=" : " origin=app recoveryCode=") + code + " elapsed=" + (android.os.SystemClock.elapsedRealtime() - host.attemptAt) + "ms");
    final boolean rapidNativeTimeout = nativeStatus && code == 147 && !host.physicalConnected &&
        android.os.SystemClock.elapsedRealtime() - host.attemptAt < 2000;
    final boolean linkTimeout = code == 147 && host.physicalConnected;
    BluetoothDevice device = host.retryDevice;
    if (!host.foregroundAllowed) {
      final boolean resume = host.hadReadySession && host.mayRestore(device) && BlePolicy.retry(code, 0);
      host.disconnect();
      if (resume)
        host.radioRestoreDevice = device;
      host.status(resume ? "Відновимо зв’язок після повернення в застосунок"
                         : "Зв’язок перервано. Підключіться вручну.");
      return;
    }
    int tried = host.connectRetries, rounds = host.recoveryRounds;
    boolean waitForAdvertisement = host.seekFreshAdvertisement;
    long now = android.os.SystemClock.elapsedRealtime();
    long deadline = host.recoveryDeadline != 0 ? host.recoveryDeadline : now + (host.compatibilityMode ? 120000 : 90000);
    if (nativeStatus && code == 147 && host.pixelHandshake() && host.physicalConnected
        && host.waitingForBond && device != null && !host.ready) {
      host.pairingRecovery.timeout(device.getAddress(), now);
      host.record("SETUP pairing timeout count=" + host.pairingRecovery.failures);
    }
    boolean withinWindow = now < deadline;
    boolean recover = host.hadReadySession && rounds < 2 && withinWindow && BlePolicy.retry(code, 0);
    String failure = BlePolicy.failure(host.ready, code, host.stage);
    if (host.compatibilityMode) failure += " · " + host.stage + " · код " + code;
    boolean retry = device != null && withinWindow && BlePolicy.retry(code, tried);
    host.disconnect();
    if (!host.userDetached && device != null && (retry || recover)) {
      host.retryDevice = device;
      host.seekFreshAdvertisement = waitForAdvertisement || host.compatibilityMode || code==133;
      host.recoveryWindow(deadline);
      host.hadReadySession = recover;
      host.recoveryRounds = rounds;
      long delay;
      if (retry) {
        host.connectRetries = tried + 1;
        boolean settleRadio = code==133 || (host.compatibilityMode && host.adaptiveConnection && (rapidNativeTimeout || linkTimeout));
        delay = (settleRadio ? 3500L : 1200L) * host.connectRetries;
        if (settleRadio) host.retireUntil = Math.max(host.retireUntil, now + delay);
        host.record("RECOVERY cooldown="+delay+"ms rapidNativeTimeout="+rapidNativeTimeout);
      } else {
        host.connectRetries = 0;
        host.recoveryRounds = Math.min(3, rounds + 1);
        delay = 10000L * host.recoveryRounds;
      }
      host.status(host.foregroundAllowed ? (retry ? "Відновлюємо зв’язок…" : "Очікуємо лампу · повтор через " + (delay / 1000) + " с") : "Відновимо зв’язок після повернення в застосунок");
      if (host.foregroundAllowed)
        host.h.postDelayed(host.retryConnect, delay);
    } else {
      // Only a real Android status can justify a radio-specific hint. A
      // synthetic 257 is also used to retire our own timed-out ATT requests.
      String next = "Спробуйте підключити лампу ще раз.";
      if (host.pixelHandshake() && device != null && host.pairingRecovery.failures >= 2
          && host.pairingRecovery.matches(device.getAddress(), now))
        next = "Повторний збій створення пари. Забудьте лише лампу в налаштуваннях Bluetooth і підключіть її знову в BrainRing.";
      else if (nativeStatus && code == 147)
        next = "Перевірте живлення лампи, підійдіть ближче й спробуйте знову.";
      else if (nativeStatus && code == 257)
        next = "Перевірте, чи лампа не підключена до іншого телефона, і спробуйте знову.";
      host.status(failure + ". " + next);
    }
    host.record(failure);
  }

  void pauseDiscovery() {
    host.foregroundAllowed = false;
    // Stay on the fast link in the background too: a relaxed interval with slave latency made the
    // lamp lose the phone (supervision timeout 0x208) while its radio was busy with Wi-Fi and buttons.
    host.h.removeCallbacks(host.retryConnect);
    // The PIN dialog may appear before the delayed discovery callback.
    if (host.pixelHandshake() && host.physicalConnected && host.gatt != null &&
        host.servicesRequested && !host.discoveryStarted && !host.userDetached) {
      try {
        BluetoothDevice peer = host.gatt.getDevice();
        if (peer != null) {
          host.observeBond(peer.getBondState());
          if (host.setupBond == BluetoothDevice.BOND_BONDING) host.waitingForBond = true;
        }
      } catch (SecurityException denied) {
        host.disconnect();
        host.status("Надайте дозвіл Bluetooth");
        return;
      }
    }
    // The PIN dialog can pause MainActivity during the first access read.
    // Leave both original deadlines armed. Never start another ATT operation here.
    if (host.physicalConnected && host.gatt != null && !host.userDetached &&
        ((!host.hadReadySession && (host.accessPending || host.parkedAccess)) || host.waitingForBond)) {
      host.parkedAccess = true;
      host.h.removeCallbacks(host.discoveryLater);
      host.record("SETUP paused during pairing/access");
      return;
    }
    // Retire an in-flight connection/handshake before a delayed Android callback
    // can subscribe and switch the lamp into quiz mode while the app is hidden.
    if (!host.keepGatt() && (host.retryDevice != null || host.gatt != null)) {
      BluetoothDevice device = host.retryDevice;
      boolean resume = host.mayRestore(device);
      host.disconnect();
      if (resume)
        host.radioRestoreDevice = device;
      host.status(resume ? "Відновимо зв’язок після повернення в застосунок"
                         : "Пошук зупинено. Повторіть у застосунку");
      return;
    }
    if (host.scanning) {
      boolean recovery = host.reconnectScan;
      host.stopScan();
      host.reconnectScan = false;
      host.status(recovery ? "Відновимо зв’язок після повернення в застосунок" : "Пошук зупинено. Повторіть у застосунку");
    }
  }

  void resumeDiscovery() {
    try {
      host.foregroundAllowed = true;
      if(host.userDetached)return;
      try { if (host.gatt != null && host.ready) host.gatt.requestConnectionPriority(android.bluetooth.BluetoothGatt.CONNECTION_PRIORITY_HIGH); } catch (RuntimeException ignored) {}
      if (host.parkedAccess) {
        host.parkedAccess = false;
        host.record("SETUP foreground after pairing/access");
        if (host.waitingForBond) host.h.post(host.discoveryLater);
        else if (!host.accessPending && host.gatt != null) host.rediscoverServices(host.gatt);
        return;
      }
      if (host.keepGatt()) {
        long now = android.os.SystemClock.elapsedRealtime();
        host.ackTime = now;
        if (host.busy || host.servicesRequested)
          host.operationAt = now;
        if (host.awaitingAck){
          host.ackDeadline = now + 4000;
          if(host.busy&&!host.writePending)host.h.post(host.writeRetry);
        }
        if(!host.ready){
          host.h.removeCallbacks(host.connectTimeout);
          host.h.postDelayed(host.connectTimeout,30000);
          if (!host.busy && !host.servicesRequested && !host.readGate.pending()) {
            if (host.serviceRefresh) host.rediscoverServices(host.gatt);
            else host.requestRead(host.gatt);
          }
        }
      }
      if(!host.mayRestore(host.radioRestoreDevice))host.radioRestoreDevice=null;
      if (host.radioRestoreDevice != null) {
        BluetoothAdapter a = host.adapter();
        if (a != null && a.isEnabled()) {
          BluetoothDevice device = host.radioRestoreDevice;
          host.radioRestoreDevice = null;
          reconnectKnown(device);
          return;
        }
      }
      if (host.retryDevice != null && host.gatt == null && !host.scanning) {
        host.h.removeCallbacks(host.retryConnect);
        host.h.post(host.retryConnect);
      }
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    }
  }

  void disconnect() {
    FirmwareBleLink interrupted=host.ota;
    if(interrupted!=null)host.ota=null;
    ArenaTunnel arenaLane=host.arena;
    if(arenaLane!=null){host.arena=null;host.busy=false;}
    host.recoveryFinished();
    host.hadReadySession = false;
    host.recoveryRounds = 0;
    if (host.soundTransfer != null)
      host.audioError = "Передавання звуку перервано — підключіться й повторіть";
    host.soundTransfer = null;
    host.audioAvailable = false;
    host.radioRestoreDevice = null;
    host.connectionGeneration++;
    host.lampNetwork.reset();host.hotspot.reset();
    host.resetQuizReturn();
    host.listener.sessionReset();
    host.accessPending = host.parkedAccess = host.waitingForBond = false;
    host.readGate.cancel();
    host.reconnectScan = false;
    host.seekFreshAdvertisement = false;
    host.h.removeCallbacks(host.retryConnect);
    host.retryDevice = null;
    host.boardSnapshot = null;
    host.gameSnapshotRequested=false;
    host.resetScoreHistory();
    host.readIds[0] = MiniBle.TX;
    host.namesAvailable = false;
    host.clearFirmwareCapabilities();
    host.deviceMetadata = host.profilesAvailable = false;
    host.indicatorCharacteristic = false;
    host.lastIndicator = null;
    host.checkpointProbeRequested=false;
    host.stopScan();
    host.h.removeCallbacks(host.connectTimeout);
    host.h.removeCallbacks(host.flushLater);
    host.h.removeCallbacks(host.readRetry);
    host.h.removeCallbacks(host.writeRetry);
    host.h.removeCallbacks(host.discoveryLater);
    host.h.removeCallbacks(host.subscribeRetry);
    host.discoveryStarted = host.subscriptionWritePending = false;
    host.discoveryStartFailures = host.subscriptionStartFailures = 0;
    host.writeStartFailures = host.readStartFailures = host.snapshotReadRetries = 0;
    java.util.Arrays.fill(host.initialSettings, null);
    host.handshakeMtuPending = host.handshakeMtuAttempted = host.metadataUnavailable = false;
    host.negotiatedMtu = 23;host.resourceReadRetries=0;host.metadataRetryAt=0;
    host.serviceRefresh = host.physicalConnected = host.hydrating = host.servicesRequested = host.subscribing = host.writePending = false;
    host.ready = host.busy = host.awaitingAck = host.refreshAfterWrite = false;
    host.sentPayload = null;
    host.lastRejectedBody = null;
    host.lastRejectedKind = -1;
    host.ackDeadline = 0;
    host.retries = 0;
    host.lastHostCommand = -800;
    host.rx = host.notificationTx = null;
    host.lastWrite = 0;
    host.lastEvent = host.lastSent = -1;
    host.commands.clear();
    Arrays.fill(host.newProfiles,null);Arrays.fill(host.lastProfiles,null);
    host.newest = host.newColors = host.newEffects = host.newRules = host.newLamp = null;
    host.lastBody = host.lastColors = host.lastEffects = host.lastRules = host.lastLamp = null;
    BluetoothGatt old = host.gatt;
    host.gatt = null;
    if (old != null) host.record("GATT retire id=" + System.identityHashCode(old) + " nativeDisconnected=" + host.nativeDisconnected);
    if (old != null && host.nativeDisconnected) {
      try {
        old.close();
      } catch (SecurityException ignored) {
      }
    } else if (old != null) {
      host.retireUntil = android.os.SystemClock.elapsedRealtime() + 1500;
      try {
        old.disconnect();
      } catch (SecurityException ignored) {
      }
      host.retiring.add(old);
      host.h.postDelayed(new Runnable() {

        public void run() {
          if (host.retiring.remove(old))
            try {
              old.close();
            } catch (SecurityException ignored) {
            }
        }
      }, 1500);
    }
    host.status("Лампу не підключено");
    if(interrupted!=null)interrupted.disconnected();
    if(arenaLane!=null)arenaLane.disconnected();
    host.h.removeCallbacks(host.arenaPump);ArenaTunnel.dropQueued(host);
  }

  void close() {
    if (host.receiverRegistered) {
      host.receiverRegistered = false;
      try {
        host.context.unregisterReceiver(host.radioReceiver);
      } catch (IllegalArgumentException alreadyReleased) {
        // Context teardown can release its receiver first. It must not prevent
        // retirement of the GATT, queued commands and delayed callbacks below.
        host.record("Radio receiver already released");
      }
    }
    host.disconnect();
    // Destroying the Activity also cancels delayed GATT retirement callbacks.
    // Explicitly close every retired client before cancelling the handler.
    for(BluetoothGatt old:new java.util.ArrayList<BluetoothGatt>(host.retiring)){
      try{old.disconnect();}catch(Exception ignored){}
      try{old.close();}catch(Exception ignored){}
    }
    host.retiring.clear();
    host.h.removeCallbacksAndMessages(null);
  }
}
