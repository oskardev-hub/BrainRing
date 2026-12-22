package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

final class BleGattCallbacks extends BluetoothGattCallback {

  private final MiniBle host;
  // ATT error codes on the protected characteristic, not HCI link status codes.
  private static final int ATT_INSUFFICIENT_AUTHENTICATION = 0x05, ATT_INSUFFICIENT_AUTHORIZATION = 0x08;
  private static final UUID ACCESS = UUID.fromString("91510024-19aa-4410-b503-74da6065c010");

  BleGattCallbacks(MiniBle host) {
    this.host = host;
  }

  @Override
  public void onMtuChanged(final BluetoothGatt source, final int mtu, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if (source == host.gatt && (host.handshakeMtuPending || host.ota != null && host.ota.mtuReady != null)
            && host.retireFailedAtt(code)) return;
        if(source==host.gatt&&host.ota!=null)host.ota.mtuDone(mtu,code);
        if (source == host.gatt) {
          host.record("ANDROID MTU=" + mtu + " status=" + code);
          if(code==0)host.negotiatedMtu=Math.max(23,mtu);
          if(host.handshakeMtuPending){
            host.handshakeMtuPending=false;host.busy=false;
            if(!host.foregroundAllowed||host.serviceRefresh){host.rediscoverServices(source);return;}
            host.record("MTU completed; continue CCCD at MTU="+host.negotiatedMtu);
            host.startSubscription(source);
          }
        }
      }
    });
  }

  @Override
  public void onPhyUpdate(final BluetoothGatt source, final int tx, final int rx, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if (source == host.gatt)
          host.record("ANDROID PHY tx=" + tx + " rx=" + rx + " status=" + code);
      }
    });
  }

  @Override
  public void onServiceChanged(final BluetoothGatt source) {
    host.h.post(new Runnable() {

      public void run() {
        if (source != host.gatt)
          return;
        host.record("ANDROID Service Changed · pending write=" + host.awaitingAck);
        if(host.ota!=null){host.ota.fail("Bluetooth: сервіси лампи змінилися під час OTA");return;}
        host.notificationTx = null;
        host.serviceRefresh = true;
        host.ready = false;
        host.awaitingAck = false;
        host.status("Оновлюємо сервіси пристрою…");
        // Do not replay queued operations against a different service database.
        host.h.removeCallbacks(host.arenaPump);
        ArenaTunnel.dropQueued(host);
        if (source != host.gatt) return;
        if (host.arena != null) {
          host.arena.servicesChanged();
          return;
        }
        if(host.busy&&!host.writePending&&!host.readGate.pending()&&!host.subscriptionWritePending&&!host.handshakeMtuPending&&!host.servicesRequested){
          host.h.removeCallbacks(host.writeRetry);host.h.removeCallbacks(host.readRetry);host.h.removeCallbacks(host.subscribeRetry);host.busy=false;
        }
        if (!host.busy && !host.servicesRequested && !host.readGate.pending())
          host.rediscoverServices(source);
      }
    });
  }

  @Override
  public void onConnectionStateChange(final BluetoothGatt source, final int code, final int state) {
    host.h.post(new Runnable() {

      public void run() {
        if (source != host.gatt) {
          if (state == BluetoothProfile.STATE_DISCONNECTED && host.retiring.remove(source)) {
            try {
              source.close();
            } catch (SecurityException ignored) {
            }
            host.record("ANDROID retired GATT disconnected/closed");
          }
          return;
        }
        host.diag(DiagnosticJournal.LINK,0,code,state,(int)(android.os.SystemClock.elapsedRealtime()-host.attemptAt));
        host.record("ANDROID GATT=" + System.identityHashCode(source) + " callback status=" + code + " state=" + state + " elapsed=" + (android.os.SystemClock.elapsedRealtime() - host.attemptAt) + "ms");
        if (state == BluetoothProfile.STATE_DISCONNECTED)
          host.nativeDisconnected = true;
        if (code != BluetoothGatt.GATT_SUCCESS || state == BluetoothProfile.STATE_DISCONNECTED) {
          host.gattFailure(code);
          return;
        }
        if (state == BluetoothProfile.STATE_CONNECTED && !host.physicalConnected)
          try {
            host.syncStartedAt=0;host.physicalConnected = true;
            // Do not race Pixel's encryption/service setup with an interval update.
            if (!host.pixelHandshake()) requestFastLink(source);
            host.h.removeCallbacks(host.connectTimeout);
            host.h.postDelayed(host.connectTimeout, host.compatibilityMode ? 60000 : 30000);
            host.servicesRequested = true;
            host.operationAt = android.os.SystemClock.elapsedRealtime();
            host.step("пошук сервісів");
            host.status("Лампу знайдено · готуємо зв’язок…");
            host.discoveryStarted = false;
            host.h.removeCallbacks(host.discoveryLater);
            BluetoothDevice peer = source.getDevice();
            int bond = peer == null ? BluetoothDevice.BOND_NONE : peer.getBondState();
            host.observeBond(bond);
            host.waitingForBond = bond == BluetoothDevice.BOND_BONDING;
            int settle = host.pixelHandshake() && bond != BluetoothDevice.BOND_NONE
                ? (host.connectRetries == 0 ? 600 : 950) : 120;
            host.record("SETUP discovery delay=" + settle + "ms bond=" + bond);
            host.h.postDelayed(host.discoveryLater, settle);
          } catch (SecurityException e) {
            host.disconnect();
          }
      }
    });
  }

  @Override
  public void onServicesDiscovered(final BluetoothGatt source, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if (source != host.gatt || !host.servicesRequested || !host.discoveryStarted)
          return;
        host.discoveryStarted = false;
        host.record("SETUP services status=" + code + " elapsed=" +
            (android.os.SystemClock.elapsedRealtime() - host.operationAt) + "ms");
        if (code != 0) {
          host.servicesRequested = false;
          host.gattFailure(code);
          return;
        }
        if (host.foregroundAllowed && host.serviceRefresh) {
          // Changes after discovery began invalidate its entire result. Start
          // exactly one replacement under the same handshake deadline.
          host.startDiscovery(source);
          return;
        }
        host.servicesRequested = false;
        if (!host.foregroundAllowed) {
          host.rediscoverServices(source);
          return;
        }
        BluetoothGattService service = source.getService(host.SERVICE);
        BluetoothGattCharacteristic scoped = service == null ? null : service.getCharacteristic(MiniBle.SCOPED_TX);
        boolean supportsScope = scoped != null && scoped.getDescriptor(MiniBle.CCCD) != null;
        host.readIds[0] = supportsScope ? MiniBle.SCOPED_TX : MiniBle.TX;
        BluetoothGattCharacteristic tx = supportsScope ? scoped : service == null ? null : service.getCharacteristic(MiniBle.TX);
        host.rx = service == null ? null : service.getCharacteristic(MiniBle.RX);
        BluetoothGattDescriptor descriptor = tx == null ? null : tx.getDescriptor(MiniBle.CCCD);
        if (host.rx == null || descriptor == null) {
          host.disconnect();
          host.status("На цьому пристрої вікторина недоступна. Оберіть іншу лампу");
          return;
        }
        host.audioAvailable = service.getCharacteristic(UUID.fromString("91510014-19aa-4410-b503-74da6065c010")) != null;
        host.deviceMetadata = service.getCharacteristic(host.readIds[10]) != null;
        host.profilesAvailable=service.getCharacteristic(host.readIds[11])!=null;
        host.scoreHistoryAvailable=supportsScope&&service.getCharacteristic(host.readIds[12])!=null;
        BluetoothGattCharacteristic diagnostic = service.getCharacteristic(host.readIds[13]);
        host.diagnosticAvailable = diagnostic != null && !ArenaTunnel.writable(diagnostic)
            && (diagnostic.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0;
        host.buttonDiagnosticAvailable = service.getCharacteristic(host.readIds[14]) != null;
        host.indicatorCharacteristic=service.getCharacteristic(host.readIds[15])!=null;
        host.indicatorCapability=false;host.lastIndicator=null;
        host.classicRetryCapability=false;
        host.teamNameCodepoints=24;
        host.namesAvailable = true;
        for (int i = 6; i < 10; i++) if (service.getCharacteristic(host.readIds[i]) == null)
          host.namesAvailable = false;
        host.record("Поля назв: " + host.namesAvailable);
        if (!host.namesAvailable)
          for (int i = 0; i < 4; i++) {
            byte[] name = ("Команда " + (i + 1)).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            byte[] frame = new byte[name.length + 2];
            frame[0] = 0x4e;
            frame[1] = (byte) i;
            System.arraycopy(name, 0, frame, 2, name.length);
            host.initialSettings[6 + i] = frame;
          }
        BluetoothGattCharacteristic gate=service.getCharacteristic(ACCESS);
        if(gate==null) {
          subscribe(source,tx);
          return;
        }
        try {
          // The access read may wait for a PIN. Reserve the ATT read slot but
          // retain the longer handshake deadline while the system dialog is up.
          host.readGate.begin(ACCESS);
          host.step("перевірка доступу");
          host.status(source.getDevice()!=null && source.getDevice().getBondState()==BluetoothDevice.BOND_BONDED
              ? "Перевіряємо доступ до лампи…"
              : "Введіть 6 цифр PIN лампи у вікні Bluetooth");
          host.accessPending = true;
          if(!source.readCharacteristic(gate)) {
            host.accessPending = false;
            host.readGate.cancel();
            host.connectionFailure(257);
          }
        } catch (SecurityException e) {
          host.disconnect();
        }
      }
    });
  }

  private void requestFastLink(BluetoothGatt source) {
    try {
      host.record("SETUP priority high=" + source.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH));
    } catch (RuntimeException unavailable) {
      host.record("SETUP priority unavailable; continue");
    }
  }

  private void subscribe(BluetoothGatt source,BluetoothGattCharacteristic tx) {
        host.step("підписка на стан");
        try {
          if (!source.setCharacteristicNotification(tx, true)) {
            host.record("ANDROID rejected notification registration");
            host.connectionFailure(257);
            return;
          }
          host.prepareSubscription(source);
        } catch(SecurityException denied) { host.disconnect(); }
  }

  @Override
  public void onDescriptorWrite(final BluetoothGatt source, BluetoothGattDescriptor descriptor, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if (source != host.gatt || !host.subscribing || !host.subscriptionWritePending || !host.CCCD.equals(descriptor.getUuid()))
          return;
        host.subscriptionWritePending = false;
        host.subscribing = false;
        host.busy = false;
        if (code != 0) {
          host.gattFailure(code);
          return;
        }
        if (!host.foregroundAllowed || host.serviceRefresh) {
          host.rediscoverServices(source);
          return;
        }
        host.readStage = 0;
        host.requestRead(source);
      }
    });
  }

  private void readDone(final BluetoothGatt source, final UUID id, final byte[] value, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if(ACCESS.equals(id)) {
          if (source != host.gatt || !host.readGate.complete(ACCESS)) return;
          host.accessPending = false;
          host.record("SETUP access status=" + code);
          if (host.retireFailedAtt(code)) return;
          if (host.parkedAccess && !host.foregroundAllowed) {
            // Do not cache the access decision. Recheck services and PIN on resume.
            host.serviceRefresh = true;
            return;
          }
          if (host.serviceRefresh || !host.foregroundAllowed) {
            host.rediscoverServices(source);
            return;
          }
          if (code == 133) {
            host.gattFailure(code);
            return;
          }
          if(code!=BluetoothGatt.GATT_SUCCESS || value==null || value.length!=1 || value[0]!=1) {
            if((code==ATT_INSUFFICIENT_AUTHENTICATION || code==ATT_INSUFFICIENT_AUTHORIZATION) && host.accessRefusal!=null)
              host.accessRefusal.refused(host,host.reconnectAddress());
            host.disconnect();
            host.status("Доступ не підтверджено. Перевірте PIN. Після зміни коду забудьте лампу в Bluetooth.");
            return;
          }
          BluetoothGattService service = source.getService(MiniBle.SERVICE);
          BluetoothGattCharacteristic tx = service == null ? null : service.getCharacteristic(host.readIds[0]);
          if (tx == null) {
            host.rediscoverServices(source);
            return;
          }
          subscribe(source,tx);
          return;
        }
        if(source==host.gatt&&FirmwareBleLink.ID.equals(id)){if(host.ota!=null)host.ota.readDone(value,code);return;}
        // The classic lamp exposes the Arena UUID as a read-only BRD1 page.
        if (source == host.gatt && host.arena != null && ArenaTunnel.ID.equals(id)) {
          host.arena.readDone(value, code);
          return;
        }
        if (source != host.gatt || !host.readGate.complete(id))
          return;
        host.busy = false;
        if (host.retireFailedAtt(code)) return;
        if (host.serviceRefresh) {
          host.rediscoverServices(source);
          return;
        }
        if(host.finishQuizStatusRead(value,code))return;
        host.record("ATT READ field="+host.readStage+" id="+id+" status="+code+" bytes="+(value==null?-1:value.length)+" mtu="+host.negotiatedMtu+" elapsed="+(android.os.SystemClock.elapsedRealtime()-host.operationAt)+"ms");
        if(host.readStage==13||host.readStage==14){host.resourceReadRetries=0;host.ackTime=android.os.SystemClock.elapsedRealtime();host.receiveDiagnostic(value,code);host.flush();return;}
        if(host.readStage==15){
          host.resourceReadRetries=0;host.ackTime=android.os.SystemClock.elapsedRealtime();
          if(code==0&&MiniPacket.configValid(value,0x74)){host.lastIndicator=value.clone();host.configReadRevision[15]++;host.listener.settings(value.clone());}
          else host.status("Не вдалося прочитати індикатори лампи");
          host.flush();return;
        }
        if(host.readStage==12){
          host.scoreHistory=code==0?ControllerScoreHistory.decode(value):null;
          host.resourceReadRetries=0;
          host.listener.scoreHistoryChanged();
          host.flush();
          return;
        }
        if (code != 0) {
          if (BlePolicy.retryRead(code,host.readStage,host.resourceReadRetries,
              host.physicalConnected&&!host.nativeDisconnected,host.serviceRefresh,host.ota!=null||host.arena!=null)) {
            host.resourceReadRetries++;
            host.busy = true;
            host.operationAt = android.os.SystemClock.elapsedRealtime();
            host.record("ATT read field="+host.readStage+" status=133; retry once");
            host.h.removeCallbacks(host.readRetry);
            host.h.postDelayed(host.readRetry, 350);
            return;
          }
          if(code==17){
            if(host.resourceReadRetries++<2){
              host.busy=true;host.operationAt=android.os.SystemClock.elapsedRealtime();
              host.record("ATT insufficient resources; retry same field="+host.readStage+" retry="+host.resourceReadRetries);
              host.h.removeCallbacks(host.readRetry);host.h.postDelayed(host.readRetry,350L*host.resourceReadRetries);return;
            }
            if(host.readStage==10){
              host.record("OPTIONAL metadata unavailable; retain connected game and profiles; retry metadata in60s");
              host.resourceReadRetries=0;host.metadataUnavailable=true;host.metadataRetryAt=android.os.SystemClock.elapsedRealtime()+60000;
              advanceRead(source);return;
            }
          }
          host.gattFailure(code);
          return;
        }
        host.resourceReadRetries=0;
        host.busy = false;
        if (host.readStage == 0) {
          // A read begun before a live notification may complete after it.
          // Preserve the newer controller phase, including during hydration.
          if(host.boardSnapshot!=null&&host.snapshotReadNotificationRevision!=host.snapshotNotificationRevision){
            host.record("Ignore snapshot read superseded by live notification");
            host.pollSnapshot=false;
            host.snapshotReadRetries=0;advanceRead(source);return;
          }
          int[] snapshot = MiniPacket.snapshot(value, MiniBle.SCOPED_TX.equals(id));
          if (snapshot == null) {
            host.record("Invalid snapshot read · bytes=" + (value == null ? 0 : value.length));
            if (!host.ready && host.snapshotReadRetries++ < 1) {
              host.requestRead(source);
              return;
            }
            host.disconnect();
            host.status("Не вдалося прочитати стан гри. Підключіться знову");
            return;
          }
          host.snapshotReadRetries = 0;
          boolean polled = host.pollSnapshot;
          boolean unchanged = polled && host.boardSnapshot != null && Arrays.equals(host.boardSnapshot, snapshot);
          host.pollSnapshot = false;
          host.boardSnapshot = snapshot.clone();
          host.acceptModeSnapshot(snapshot);
          if (host.ready && !unchanged) {
            if (polled) host.record("Status re-read corrected the phone state");
            host.listener.snapshot(snapshot);
          }
        } else if(host.readStage==11){
          if(value==null||value.length!=222||value[0]!=0x4b||value[1]!=1){host.connectionFailure(257);return;}
          try{for(int i=0;i<11;i++){int fx=value[2+i*20]&255;if(fx>=WledCatalog.NAMES.length)throw new IllegalArgumentException();EffectProfile p=EffectProfile.fromBlob(value,2+i*20);host.lastProfiles[i*2]=p.packet(i,fx);host.lastProfiles[i*2+1]=p.extraPacket(i,fx);}}catch(Exception ex){host.connectionFailure(257);return;}
          host.configReadRevision[11]++;
          if(!host.ready)host.initialSettings[11]=value.clone();else host.listener.settings(value.clone());
        } else if (host.readStage == 10) {
          if (value == null || value.length > 512) {
            host.disconnect();
            host.status("Не вдалося отримати дані лампи");
            return;
          }
          String metadataText = new String(value, java.nio.charset.StandardCharsets.UTF_8);
          // Capabilities must come from the same complete JSON object, never a
          // matching prefix of an interrupted long read or a nested object.
          org.json.JSONObject metadata;
          try {
            metadata = new org.json.JSONObject(metadataText);
          } catch (org.json.JSONException invalid) {
            host.record("OPTIONAL metadata invalid; retry metadata in60s");
            host.clearFirmwareCapabilities();
            host.metadataUnavailable = true;
            host.metadataRetryAt = android.os.SystemClock.elapsedRealtime() + 60000;
            advanceRead(source);
            return;
          }
          if(host.metadataUnavailable && host.ready) host.status("Лампу підключено");
          host.metadataUnavailable=false;host.metadataRetryAt=0;
          host.record("ESP metadata · " + metadataText);
          host.observeLampBoot(metadata.optLong("diagBoot",-1),LampBoot.read(metadata.optJSONArray("rst")));
          host.bindDiagnosticPeer(metadata.optLong("diagBoot",-1),metadata.optLong("diagEpoch",-1));
          host.observeLampWifi(metadata);
          host.indicatorCapability=metadata.optInt("wiredIndicatorSettings",0)==1;
          host.classicRetryCapability=metadata.optInt("classicRetry",0)==1;
          host.teamNameCodepoints=metadata.optInt("teamNameCodepoints",24)==40?40:24;
          host.suiteAvailable = Boolean.TRUE.equals(metadata.opt("suiteUpdate"));
          Object version = metadata.opt("quizVersion");
          host.firmwareVersion = version instanceof String ? (String) version : "";
          host.fastWrites = FirmwareVersion.build(host.firmwareVersion) >= 2160005;
          if (!host.firmwareVersion.isEmpty())
            host.record("COMPONENT versions: lamp=" + host.firmwareVersion + "; app=" + BuildInfo.VERSION);
          byte[] frame = new byte[value.length + 1];
          frame[0] = 0x57;
          System.arraycopy(value, 0, frame, 1, value.length);
          if (!host.ready)
            host.initialSettings[10] = frame;
          else
            host.listener.settings(frame);
        } else if (host.readStage >= 6) {
          String name = TeamNames.decode(value);
          if (name == null) {
            host.disconnect();
            host.status("Не вдалося прочитати назву команди");
            return;
          }
          byte[] frame = new byte[value.length + 2];
          frame[0] = 0x4e;
          frame[1] = (byte) (host.readStage - 6);
          System.arraycopy(value, 0, frame, 2, value.length);
          if (!host.ready)
            host.initialSettings[host.readStage] = frame;
          else
            host.listener.settings(frame);
        } else {
          int kind = new int[] { 0, 0x43, 0x46, 0x47, 0x53, 0x48 }[host.readStage];
          if (!MiniPacket.configValid(value, kind)) {
            host.disconnect();
            host.status("Не вдалося прочитати налаштування лампи");
            return;
          }
          host.configReadRevision[host.readStage]++;
          boolean keepPending = host.ready && host.readStage == 5 && (host.quizReturning() || host.newLamp != null && !Arrays.equals(host.newLamp, host.lastLamp));
          if (!keepPending) {
            if (host.readStage == 5) {
              host.lastLamp = value.clone();
              host.newLamp = value.clone();
            }
            if (!host.ready)
              host.initialSettings[host.readStage] = value.clone();
            else
              deliverReadConfig(value);
          }
          if (host.readStage == 1)
            host.lastColors = value.clone();
          else if (host.readStage == 2)
            host.lastEffects = value.clone();
          else if (host.readStage == 3)
            host.lastRules = value.clone();
        }
        advanceRead(source);
      }
    });
  }

  // A periodic scores read may complete after a later scoped game notification.
  // Do not apply scores/round or unlock a controller mode from the older question.
  // Check again when publishing buffered hydration data, not only on ATT completion.
  private void deliverReadConfig(byte[] frame) {
    if (frame != null && frame.length == 20 && frame[0] == 0x53) {
      int[] board = host.boardSnapshot;
      int question = (frame[10]&255) | ((frame[11]&255)<<8);
      if (board != null && board.length >= 19 && board[18] > 0 && question != board[18]) {
        host.gameSnapshotRequested = true; // The read may also have been ahead; poll, do not guess.
        host.record("Ignored scores for a different scoped question");
        return;
      }
    }
    host.listener.settings(frame);
  }

  private void advanceRead(BluetoothGatt source) {
        host.ackTime = android.os.SystemClock.elapsedRealtime();
        if (!host.ready && host.readStage < BlePolicy.lastRead(host.namesAvailable)) {
          host.readStage++;
          host.requestRead(source);
          return;
        }
        if (!host.ready && host.deviceMetadata && host.readStage < 10) {
          host.readStage = 10;
          host.requestRead(source);
          return;
        }
        if(!host.ready&&host.profilesAvailable&&host.readStage<11){host.readStage=11;host.requestRead(source);return;}
        boolean first = !host.ready;
        host.pairingRecovery.clear();
        host.ready = true;
        host.recoveryFinished();
        host.hadReadySession = true;
        host.recoveryRounds = 0;
        host.connectRetries = 0;
        if (first) {
          host.lastMetadataPoll = android.os.SystemClock.elapsedRealtime();
          host.lastSnapshotPoll = host.lastMetadataPoll;
          host.lastLiveBoard=host.lastAuxRead=0;
          host.hydrating = true;
          for (byte[] config : host.initialSettings) if (config != null)
            deliverReadConfig(config.clone());
          if (host.boardSnapshot != null)
            host.listener.snapshot(host.boardSnapshot.clone());
          host.hydrating = false;
          host.listener.hydrationComplete();
          host.step("готово");
          long end=android.os.SystemClock.elapsedRealtime();boolean resync=host.syncStartedAt!=0;long elapsed=end-(resync?host.syncStartedAt:host.attemptAt);host.syncStartedAt=0;host.diag(DiagnosticJournal.SYNC,0,resync?3:2,(int)elapsed,0);host.record((resync?"RESYNC":"HANDSHAKE")+" total="+elapsed+"ms");
          // Stay on the fast interval while the app is on screen: BALANCED made Android pick
          // interval 39 / latency 5 (field log), so every command waited 300-400 ms.
          if (host.pixelHandshake() && !resync && source == host.gatt) requestFastLink(source);
          host.h.removeCallbacks(host.connectTimeout);
          host.status(host.metadataUnavailable ? "Підключено · дані пристрою тимчасово недоступні" : host.connectedText());
        }
        host.flush();
  }

  @Override
  public void onCharacteristicRead(final BluetoothGatt source, BluetoothGattCharacteristic characteristic, final int code) {
    final byte[] snapshot=characteristic.getValue();
    readDone(source,characteristic.getUuid(),snapshot==null?null:snapshot.clone(),code);
  }

  @Override
  public void onCharacteristicRead(final BluetoothGatt source, BluetoothGattCharacteristic characteristic, byte[] value, int code) {
    readDone(source, characteristic.getUuid(), value == null ? null : value.clone(), code);
  }

  @Override
  public void onCharacteristicWrite(final BluetoothGatt source, BluetoothGattCharacteristic characteristic, final int code) {
    host.h.post(new Runnable() {

      public void run() {
        if(source==host.gatt&&FirmwareBleLink.ID.equals(characteristic.getUuid())){if(host.ota!=null)host.ota.wrote(code);return;}
        if(ArenaTunnel.ID.equals(characteristic.getUuid())){if(source==host.gatt&&host.arena!=null)host.arena.wrote(code);return;}
        if (source != host.gatt || !host.writePending || !host.RX.equals(characteristic.getUuid()))
          return;
        host.writePending = false;
        host.busy = false;
        if (host.retireFailedAtt(code)) return;
        if (host.serviceRefresh) {
          host.rediscoverServices(source);
          return;
        }
        if (code != 0) {
          // If the protocol ACK arrived before Android's write callback, do not
          // resend an already acknowledged action. Otherwise retry the exact
          // in-flight bytes in this same session, retaining their sequence.
          if(code==17){
            if(!host.awaitingAck){if(host.refreshAfterWrite)host.refreshSettings();else host.flush();return;}
            if(host.retries<2&&host.sentPayload!=null&&host.foregroundAllowed){
              host.retries++;host.busy=true;
              host.operationAt=android.os.SystemClock.elapsedRealtime();
              host.ackDeadline=host.operationAt+4000;
              host.record("ATT write resources · retry seq="+host.lastSent+" attempt="+host.retries);
              host.h.removeCallbacks(host.writeRetry);host.h.postDelayed(host.writeRetry,250L*host.retries);
              return;
            }
          }
          host.gattFailure(code);
          return;
        }
        if (host.refreshAfterWrite) {
          host.refreshSettings();
          return;
        }
        host.flush();
      }
    });
  }

  @Override
  public void onCharacteristicChanged(final BluetoothGatt source, BluetoothGattCharacteristic characteristic, byte[] value) {
    notification(source, characteristic, value);
  }

  @Override
  public void onCharacteristicChanged(final BluetoothGatt source, BluetoothGattCharacteristic characteristic) {
    notification(source, characteristic, characteristic.getValue());
  }

  private void notification(final BluetoothGatt source, final BluetoothGattCharacteristic tx, byte[] value) {
    final byte[] b = value == null ? null : value.clone();
    host.h.post(new Runnable() {

      public void run() {
        // The same GATT may rediscover a different TX with an identical UUID.
        // Keep early updates during hydration for the actual registered handle.
        if (source == host.gatt && tx != null && tx == host.notificationTx &&
            !host.serviceRefresh && !host.servicesRequested)
          host.notifyAck(b);
      }
    });
  }
}
