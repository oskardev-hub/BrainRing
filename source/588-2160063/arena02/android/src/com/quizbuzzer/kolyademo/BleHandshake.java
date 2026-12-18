package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

/**
 * Internal BleHandshake module. Session/activity state is owned by MiniBle.
 */
final class BleHandshake {

  private final MiniBle host;

  BleHandshake(MiniBle host) {
    this.host = host;
  }

  void requestRead(BluetoothGatt source) {
    if(host.ota!=null)return;
    if (source != host.gatt)
      return;
    if (!host.foregroundAllowed && !host.keepGatt()) {
      host.pauseDiscovery();
      return;
    }
    host.step("читання поля " + host.readStage);
    if(!host.ready){
      int total=BlePolicy.lastRead(host.namesAvailable)+1+(host.deviceMetadata?1:0)+(host.profilesAvailable?1:0);
      int ordinal=host.readStage<=9?host.readStage+1:BlePolicy.lastRead(host.namesAvailable)+1+(host.readStage==10?1:(host.deviceMetadata?2:1));
      host.status("Синхронізація налаштувань · "+ordinal+"/"+total);
    }
    BluetoothGattService service = source.getService(host.SERVICE);
    BluetoothGattCharacteristic c = service == null ? null : service.getCharacteristic(host.readIds[host.readStage]);
    try {
      if(c==null&&(host.readStage==13||host.readStage==14)){if(host.readStage==13)host.diagnosticAvailable=false;else host.buttonDiagnosticAvailable=false;host.endDiagnostic("Controller diagnostic characteristic unavailable");host.busy=false;return;}
      if (c == null) {
        host.disconnect();
        host.status("Не вдалося прочитати налаштування: " + host.readStage + " · спробуйте підключитися знову");
        return;
      }
      host.readGate.begin(host.readIds[host.readStage]);
      if(host.readStage==0)host.snapshotReadNotificationRevision=host.snapshotNotificationRevision;
      host.busy = true;
      host.operationAt = android.os.SystemClock.elapsedRealtime();
      if (source.readCharacteristic(c)) {
        host.readStartFailures = 0;
        return;
      }
      host.readGate.cancel();
      host.record("ANDROID rejected read start · field=" + host.readStage);
      if((host.readStage==13||host.readStage==14)){host.busy=false;host.readStartFailures=0;host.endDiagnostic("Diagnostic read not queued");return;}
      if (++host.readStartFailures > 2) {
        host.connectionFailure(257);
        return;
      }
      host.h.removeCallbacks(host.readRetry);
      host.h.postDelayed(host.readRetry, 150L * host.readStartFailures);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    } catch (IllegalStateException e) {
      host.record("Read unavailable: " + e.getClass().getSimpleName());
      host.connectionFailure(257);
    }
  }

  void startDiscovery(BluetoothGatt source) {
    if (source != host.gatt || !host.servicesRequested || host.discoveryStarted)
      return;
    if (!host.foregroundAllowed) {
      host.servicesRequested = false;
      host.rediscoverServices(source);
      return;
    }
    try {
      // Never queue ATT discovery while the system is still exchanging keys.
      // connectTimeout bounds the wait even if a phone never finishes bonding.
      BluetoothDevice peer = source.getDevice();
      int bond = peer == null ? BluetoothDevice.BOND_NONE : peer.getBondState();
      host.observeBond(bond);
      if (bond == BluetoothDevice.BOND_BONDING) {
        if (!host.waitingForBond || !"створення пари".equals(host.stage)) {
          host.record("SETUP waiting for bond");
          host.step("створення пари");
        }
        host.waitingForBond = true;
        host.operationAt = android.os.SystemClock.elapsedRealtime();
        host.h.removeCallbacks(host.discoveryLater);
        host.h.postDelayed(host.discoveryLater, 300);
        return;
      }
      host.waitingForBond = false;
      host.step("пошук сервісів");
      host.operationAt = android.os.SystemClock.elapsedRealtime();
      // Only invalidations received after this point need another discovery.
      host.serviceRefresh = false;
      host.discoveryStarted = true;
      if (source.discoverServices()) {
        host.discoveryStartFailures = 0;
        return;
      }
      host.discoveryStarted = false;
      host.record("ANDROID rejected service discovery start");
      if (++host.discoveryStartFailures > 2) {
        host.connectionFailure(257);
        return;
      }
      host.h.removeCallbacks(host.discoveryLater);
      host.h.postDelayed(host.discoveryLater, 150L * host.discoveryStartFailures);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    } catch (IllegalStateException e) {
      host.record("Discovery unavailable: " + e);
      host.connectionFailure(257);
    }
  }

  void prepareSubscription(BluetoothGatt source) {
    if (source != host.gatt) return;
    if (!host.handshakeMtuAttempted) {
      host.handshakeMtuAttempted=true;host.handshakeMtuPending=true;host.busy=true;
      host.operationAt=android.os.SystemClock.elapsedRealtime();host.step("узгодження розміру пакета");
      try {
        host.record("ATT MTU request=247; Android14+ may request517; wait callback before CCCD");
        if(source.requestMtu(247)) return;
        host.record("ANDROID refused MTU start; no ATT queued, continue at current MTU="+host.negotiatedMtu);
      } catch(SecurityException e){host.disconnect();host.status("Надайте дозвіл Bluetooth");return;}
      catch(IllegalStateException e){host.record("MTU unavailable: "+e.getClass().getSimpleName());host.connectionFailure(257);return;}
      host.handshakeMtuPending=false;host.busy=false;
    }
    host.startSubscription(source);
  }

  void startSubscription(BluetoothGatt source) {
    if (source != host.gatt || host.subscriptionWritePending)
      return;
    if (!host.foregroundAllowed) {
      // Android refused the previous start; no descriptor callback will
      // release this timer's reservation when the app returns.
      host.subscribing = false;
      host.busy = false;
      host.rediscoverServices(source);
      return;
    }
    BluetoothGattService service = source.getService(host.SERVICE);
    BluetoothGattCharacteristic tx = service == null ? null : service.getCharacteristic(host.readIds[0]);
    BluetoothGattDescriptor descriptor = tx == null ? null : tx.getDescriptor(host.CCCD);
    if (descriptor == null) {
      host.connectionFailure(257);
      return;
    }
    host.subscribing = true;
    host.busy = true;
    host.subscriptionWritePending = true;
    host.operationAt = android.os.SystemClock.elapsedRealtime();
    try {
      boolean initiated;
      if (android.os.Build.VERSION.SDK_INT >= 33) {
        int result = source.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE.clone());
        initiated = result == BluetoothStatusCodes.SUCCESS;
        if (!initiated)
          host.record("ANDROID CCCD start status=" + result);
      } else {
        descriptor.setValue(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE);
        initiated = source.writeDescriptor(descriptor);
      }
      if (initiated) {
        host.notificationTx = tx;
        host.subscriptionStartFailures = 0;
        return;
      }
      host.subscriptionWritePending = false;
      if (++host.subscriptionStartFailures > 2) {
        host.connectionFailure(257);
        return;
      }
      host.h.removeCallbacks(host.subscribeRetry);
      host.h.postDelayed(host.subscribeRetry, 150L * host.subscriptionStartFailures);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    } catch (IllegalStateException e) {
      host.record("Subscription unavailable: " + e);
      host.connectionFailure(257);
    }
  }

  void rediscoverServices(BluetoothGatt source) {
    if (source == host.gatt && !host.foregroundAllowed) {
      // Resume through discovery and CCCD instead of reading without a subscription.
      host.serviceRefresh = true;
      host.ready = false;
      host.pauseDiscovery();
      return;
    }
    if (source != host.gatt || host.busy)
      return;
    host.serviceRefresh = false;
    if (host.soundTransfer != null)
      host.audioError = "Зв’язок оновився — повторіть завантаження";
    host.soundTransfer = null;
    host.audioAvailable = false;
    host.indicatorCharacteristic=false;host.lastIndicator=null;
    host.clearFirmwareCapabilities();
    host.metadataUnavailable=false;host.metadataRetryAt=0;
    host.deviceMetadata = host.profilesAvailable = false;
    host.h.removeCallbacks(host.readRetry);host.h.removeCallbacks(host.writeRetry);host.h.removeCallbacks(host.subscribeRetry);
    host.subscribing=false;host.subscriptionWritePending=false;
    host.readGate.cancel();
    host.resourceReadRetries=host.readStartFailures=0;
    host.ready = false;
    host.rx = host.notificationTx = null;
    java.util.Arrays.fill(host.initialSettings, null);
    host.resetQuizReturn();
    host.boardSnapshot = null;
    host.resetScoreHistory();
    host.readIds[0] = MiniBle.TX;
    host.namesAvailable = false;
    host.commands.clear();
    Arrays.fill(host.newProfiles,null);Arrays.fill(host.lastProfiles,null);
    host.newest = host.newColors = host.newEffects = host.newRules = host.newLamp = null;
    host.lastBody = host.lastColors = host.lastEffects = host.lastRules = host.lastLamp = null;
    host.awaitingAck = false;
    host.lastSent = -1;
    host.servicesRequested = true;
    host.operationAt = android.os.SystemClock.elapsedRealtime();
    host.step("оновлення сервісів");
    host.status("Оновлюємо зв’язок · читаємо налаштування…");
    host.h.removeCallbacks(host.connectTimeout);
    host.h.postDelayed(host.connectTimeout, host.compatibilityMode ? 60000 : 30000);
    host.discoveryStarted = false;
    host.startDiscovery(source);
  }
}
