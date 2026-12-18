package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

/**
 * Internal BleTransactions module. Session/activity state is owned by MiniBle.
 */
final class BleTransactions {

  private final MiniBle host;

  BleTransactions(MiniBle host) {
    this.host = host;
  }

  private static final int QUIZ_RETURN=-2;
  private static final long QUIZ_RETURN_TIMEOUT_MS=10000;
  private byte[] quizReturnPacket;
  private boolean quizReturning,quizStatusRead;
  private String quizReturnError="";
  private final Runnable quizReturnDeadline=()->failQuizReturn("Лампа не підтвердила повернення. Спробуйте ще раз.");
  private final Runnable quizReturnProbe=new Runnable(){public void run(){
    if(!quizReturning||!host.ready||host.ota!=null||!host.foregroundAllowed)return;
    if(host.busy||host.awaitingAck){host.h.postDelayed(this,200);return;}
    BluetoothGatt gatt=host.gatt;
    if(gatt==null)return;
    try{
      BluetoothGattService svc=gatt.getService(host.SERVICE);
      BluetoothGattCharacteristic tx=svc==null?null:svc.getCharacteristic(host.readIds[0]);
      if(tx==null)return;
      host.readGate.begin(host.readIds[0]);host.busy=true;quizStatusRead=true;
      host.snapshotReadNotificationRevision=host.snapshotNotificationRevision;
      host.operationAt=android.os.SystemClock.elapsedRealtime();
      if(!gatt.readCharacteristic(tx)){
        // Android queued no ATT read, so no callback will schedule the next probe.
        // Retry only the readback; the mode command already received its ACK.
        host.readGate.cancel();host.busy=false;quizStatusRead=false;
        if(quizReturning&&host.foregroundAllowed)host.h.postDelayed(this,750);
        host.flush();
      }
    }catch(SecurityException|IllegalStateException e){
      if(quizStatusRead){host.readGate.cancel();host.busy=false;quizStatusRead=false;}
      host.flush();
    }
  }};

  boolean returnToQuiz(LightSettings settings) {
    if(!host.ready||!host.foregroundAllowed||host.ota!=null||host.soundTransfer!=null||settings==null||quizReturning)return false;
    ControllerSnapshot current=ControllerSnapshot.decode(host.boardSnapshot);
    if(current==null||!current.lampMode())return false;
    LightSettings next=settings.copy();next.mode=false;
    if(!next.valid())return false;
    quizReturnPacket=next.packet();quizReturning=true;quizReturnError="";
    // An older coalesced lamp state must not supersede this explicit action.
    host.newLamp=null;
    host.h.removeCallbacks(quizReturnDeadline);
    host.h.postDelayed(quizReturnDeadline,QUIZ_RETURN_TIMEOUT_MS);
    host.status("Повертаємося до гри…");host.flush();return true;
  }
  void pauseQuizReturn(){
    host.h.removeCallbacks(quizReturnDeadline);
    host.h.removeCallbacks(quizReturnProbe);
  }
  void resumeQuizReturn(){
    if(!quizReturning)return;
    pauseQuizReturn();
    host.h.postDelayed(quizReturnDeadline,QUIZ_RETURN_TIMEOUT_MS);
    if(quizReturnPacket==null&&!host.awaitingAck&&!quizStatusRead)
      host.h.postDelayed(quizReturnProbe,300);
  }
  boolean quizReturning(){return quizReturning;}
  String quizReturnError(){return quizReturnError;}
  void resetQuizReturn(){
    quizReturning=quizStatusRead=false;quizReturnPacket=null;quizReturnError="";
    host.h.removeCallbacks(quizReturnDeadline);host.h.removeCallbacks(quizReturnProbe);
  }
  private void failQuizReturn(String message){
    if(!quizReturning)return;
    quizReturning=false;quizReturnPacket=null;quizReturnError=message;
    host.h.removeCallbacks(quizReturnDeadline);host.h.removeCallbacks(quizReturnProbe);
    host.status(message);host.flush();
  }
  void acceptModeSnapshot(int[] board){
    ControllerSnapshot snapshot=ControllerSnapshot.decode(board);
    if(snapshot!=null&&!snapshot.lampMode()&&(quizReturning||!quizReturnError.isEmpty())){
      quizReturning=false;quizReturnPacket=null;quizReturnError="";host.newLamp=null;
      host.h.removeCallbacks(quizReturnDeadline);host.h.removeCallbacks(quizReturnProbe);
    }
  }
  boolean finishQuizStatusRead(byte[] value,int status){
    if(!quizStatusRead)return false;
    quizStatusRead=false;
    int[] board=status==0?MiniPacket.snapshot(value,MiniBle.SCOPED_TX.equals(host.readIds[0])):null;
    // A game-mode notification can confirm the switch before this GATT
    // read returns. An older lamp-mode read must not replace that snapshot.
    if(board!=null&&host.snapshotReadNotificationRevision==host.snapshotNotificationRevision&&(quizReturning||!quizReturnError.isEmpty())){
      host.boardSnapshot=board.clone();host.ackTime=android.os.SystemClock.elapsedRealtime();
      acceptModeSnapshot(board);
      if(host.ready)host.listener.snapshot(board);
    }
    if(quizReturning&&host.foregroundAllowed)
      host.h.postDelayed(quizReturnProbe,750);
    host.flush();return true;
  }

  // A protocol result may arrive after Android has scheduled a retry. Release
  // that reservation, never an ATT write still awaiting its platform callback.
  private void cancelWriteRetry() {
    host.h.removeCallbacks(host.writeRetry);
    host.writeStartFailures = 0;
    if (!host.writePending) host.busy = false;
  }

  void notifyAck(byte[] value) {
    if(MiniPacket.configValid(value,0x73)){host.listener.settings(value.clone());return;}
    if(TeamRosterState.response(value)){host.listener.settings(value.clone());return;}
    if (WirelessProtocol.response(value)) { host.listener.settings(value.clone()); return; }
    if (WifiSettings.response(value)) { host.observeLampWifi(value); host.listener.settings(value.clone()); return; }
    if (ArtNetSettings.response(value)) { host.listener.settings(value.clone()); return; }
    if (SoundSettings.read(value) != null) {
      host.listener.settings(value.clone());
      return;
    }
    int rejected = MiniPacket.nack(value);
    if (rejected >= 0) {
      if (host.awaitingAck && rejected == host.lastSent) {
        host.commandFailureRevision++;
        cancelWriteRetry();
      }
      if(host.awaitingAck&&rejected==host.lastSent&&host.inFlightKind==QUIZ_RETURN){
        host.awaitingAck=false;host.ackDeadline=0;host.retries=0;
        failQuizReturn(value[4]==2?"Не вдалося зберегти режим лампи. Спробуйте ще раз.":
          "Лампа не прийняла повернення до гри. Спробуйте ще раз.");
        host.flush();return;
      }
      if(host.awaitingAck&&rejected==host.lastSent&&host.inFlight!=null&&host.inFlight[0]==0x66){
        rejectWifi(host.inFlight[2]&255,value[4]&255);
        return;
      }
      if(host.awaitingAck&&rejected==host.lastSent&&host.inFlight!=null&&host.inFlight[0]==0x6a&&host.inFlight[2]==15&&host.diagnosticRequested)host.endDiagnostic("Button capture command rejected; wake button and finish active question");
      host.diag(DiagnosticJournal.RESULT,rejected,host.inFlight==null?-1:host.inFlight[0]&255,value[4]&255,host.inFlight==null?-1:host.inFlight[2]&255);
      if(host.awaitingAck&&rejected==host.lastSent)host.checkpointProbeRequested=true;
      if (value[4] == 2 && host.awaitingAck && rejected == host.lastSent) {
        host.record("ESP storage failure · seq=" + rejected + " · BLE remains connected");
        host.awaitingAck = false;
        host.ackDeadline = 0;
        host.h.removeCallbacks(host.flushLater);
        host.commands.clear();
        if(host.soundTransfer!=null){host.soundTransfer=null;host.audioError="Не вдалося зберегти звук. Повторіть завантаження";}
        Arrays.fill(host.newProfiles,null);
        host.newest = host.newColors = host.newEffects = host.newRules = host.newLamp = null;
        host.lastBody = host.lastRejectedBody = null;
        host.lastRejectedKind = -1;
        host.status("Не вдалося зберегти налаштування. Зв’язок працює — повторіть збереження");
        host.refreshAfterWrite = true;
        if(!host.busy)host.refreshSettings();
        return;
      }

      if (host.awaitingAck && rejected == host.lastSent && host.inFlightKind == 4 &&
          host.inFlight != null && host.inFlight[0] == 0x55 && host.inFlight[2] != 4) {
        if (!host.commands.isEmpty())
          host.commands.removeFirst();
        host.awaitingAck = false;
        host.ackDeadline = 0;
        host.record("LAMP NACK game command action=" + (host.inFlight[2] & 255) + " team=" + (host.inFlight[3] & 255) + " appPhase=" + (host.inFlight[5] & 255) + " bytes=" + java.util.Arrays.toString(host.inFlight));
        boolean open=host.inFlight[2]==0&&host.inFlight[5]==Game.READING;
        host.status(open&&host.classicRetrySupported()
          ?"Лампа не прийняла дозвіл. Якщо всі команди заблоковані, повторіть це питання або пропустіть його"
          :"Лампа не прийняла команду. Перевірте стан гри й повторіть дію");
        host.gameSnapshotRequested=true;
        host.flush();
        return;
      }
      if (host.awaitingAck && rejected == host.lastSent && host.inFlightKind == 4 && host.inFlight != null && host.inFlight[0] == 0x60) {
        host.awaitingAck = false;
        host.ackDeadline = 0;
        for (java.util.Iterator<byte[]> it = host.commands.iterator(); it.hasNext(); ) if (it.next()[0] == 0x60)
          it.remove();
        host.soundTransfer = null;
        host.audioError = "Не вдалося зберегти звук. Завершіть питання та повторіть завантаження";
        host.status(host.audioError);
        host.flush();
        return;
      }
      if (host.awaitingAck && rejected == host.lastSent) {
        host.record("ESP rejected sequence " + rejected + " kind " + host.inFlightKind);
        host.lastRejectedBody = host.inFlight == null ? null : host.inFlight.clone();
        if (host.inFlight != null) {
          StringBuilder hex = new StringBuilder();
          for (byte x : host.inFlight) hex.append(String.format("%02x", x & 255));
          host.record("LAMP NACK opcode=0x" + String.format("%02x", host.inFlight[0] & 255) + " kind=" + host.inFlightKind + " bytes=" + hex);
        }
        host.lastRejectedKind = host.inFlightKind;
        host.awaitingAck = false;
        host.ackDeadline = 0;
        host.commands.clear();
        host.lastBody = null;
        Arrays.fill(host.newProfiles,null);
        host.newest = host.newColors = host.newEffects = host.newRules = host.newLamp = null;
        host.status("Лампа не прийняла зміну: " + host.inFlightKind + " · перевірте налаштування та повторіть дію");
        host.refreshAfterWrite = true;
        if (!host.busy)
          host.refreshSettings();
      }
      return;
    }
    int[] board = MiniPacket.snapshot(value, MiniBle.SCOPED_TX.equals(host.readIds[0]));
    if (board != null) {
      host.snapshotNotificationRevision++;
      host.lastLiveBoard=android.os.SystemClock.elapsedRealtime();
      host.boardSnapshot = board.clone();
      acceptModeSnapshot(board);
      host.ackTime = android.os.SystemClock.elapsedRealtime();
      if (host.ready)
        host.listener.snapshot(board);
      return;
    }
    int[] event = MiniPacket.hardware(value);
    if (event != null) {
      int id = event[0];
      if (host.lastEvent >= 0 && (short) (id - host.lastEvent) <= 0)
        return;
      host.lastEvent = id;
      if (!host.ready && MiniBle.SCOPED_TX.equals(host.readIds[0])) {
        ControllerSnapshot seen = ControllerSnapshot.decode(host.boardSnapshot);
        int question = seen == null ? -1 : seen.questionFor(event[3]);
        int phase = question>0 ? host.boardSnapshot[0] : -1;
        host.listener.pendingHardware(new ControllerHardwareEvent(event[1],event[2]!=0,event[3],event[4],phase,question==0?-1:question));
      } else {
        host.listener.hardware(event[1], event[2] != 0, event[3], event[4]);
      }
      return;
    }
    int seq = MiniPacket.ack(value);
    if (seq < 0) {
      host.record("Ignored unknown TX frame · bytes=" + (value == null ? 0 : value.length));
      return;
    }
    if (host.awaitingAck && seq == host.lastSent) {
      if (host.inFlightKind == host.lastRejectedKind && (host.inFlightKind != 4 || host.lastRejectedBody == null || host.inFlight[0] == host.lastRejectedBody[0] && host.inFlight[2] == host.lastRejectedBody[2])) {
        host.lastRejectedBody = null;
        host.lastRejectedKind = -1;
      }
      cancelWriteRetry();
      if (host.inFlightKind >= 6){
        int i=host.inFlightKind-6;host.lastProfiles[i]=host.inFlight;
        if(i%2==0)host.lastProfiles[i+1]=null;
      }
      else if (host.inFlightKind == 5 || host.inFlightKind == QUIZ_RETURN)
        host.lastLamp = host.inFlight;
      else if (host.inFlightKind == 1)
        host.lastColors = host.inFlight;
      else if (host.inFlightKind == 2)
        host.lastEffects = host.inFlight;
      else if (host.inFlightKind == 3)
        host.lastRules = host.inFlight;
      else if (host.inFlightKind == 4 && !host.commands.isEmpty()) {
        byte[] sent = host.commands.removeFirst();
        if ((sent[0]&255) == 0x74) host.lastIndicator = sent.clone();
        if (sent[0] == 0x60 && host.soundTransfer != null) {
          host.soundTransfer.acknowledged(sent);
          if (host.soundTransfer.done) {
            boolean cancelled = host.soundTransfer.cancel;
            host.soundTransfer = null;
            host.audioError = cancelled ? "Завантаження скасовано" : "";
          }
        }
      }
      host.diag(DiagnosticJournal.RESULT,seq,host.inFlight==null?-1:host.inFlight[0]&255,0,(int)(android.os.SystemClock.elapsedRealtime()-host.lastWrite));
      host.record("ESP ACK · seq=" + seq + " latency=" + (android.os.SystemClock.elapsedRealtime() - host.lastWrite) + "ms");
      host.awaitingAck = false;
      host.retries = 0;
      host.ackDeadline = 0;
      host.ackTime = android.os.SystemClock.elapsedRealtime();
      if(host.inFlightKind==QUIZ_RETURN&&quizReturning){
        host.h.removeCallbacks(quizReturnProbe);host.h.postDelayed(quizReturnProbe,300);
      }
      host.status(host.soundTransfer != null ? "Завантаження звуку · " + host.soundTransfer.progress() + "%" : host.pendingChanges() ? "Зберігаємо зміни…" : host.inFlightKind == 4 && host.inFlight != null && host.inFlight[0] != 0x4e && host.inFlight[0] != 0x60 ? "Команду виконано" : "Збережено");
      host.flush();
    }
  }

  private void rejectWifi(int op,int reason){
    host.record("ESP Wi-Fi request rejected · op="+op+" · reason="+reason);
    if(op==LampHotspot.OP_READ)host.hotspot.unsupported=true;
    host.awaitingAck=false;
    host.ackDeadline=0;
    for(java.util.Iterator<byte[]> it=host.commands.iterator();it.hasNext();)
      if(it.next()[0]==0x66)it.remove();
    host.listener.wifiCommandRejected(op,reason);
    host.flush();
  }

  void refreshSettings() {
    if(host.ota!=null)return;
    if (host.gatt == null || host.busy)
      return;
    host.refreshAfterWrite = false;
    host.syncStartedAt=android.os.SystemClock.elapsedRealtime();host.diag(DiagnosticJournal.SYNC,0,1,0,0);
    host.ready = false;
    java.util.Arrays.fill(host.initialSettings, null);
    host.status("Перечитуємо налаштування пристрою…");
    host.readStage = 0;
    host.h.removeCallbacks(host.connectTimeout);
    host.h.postDelayed(host.connectTimeout, 30000);
    host.requestRead(host.gatt);
  }

  boolean command(int kind, int team) {
    if(host.ota!=null)return false;
    if (!host.ready)
      return false;
    if (host.commands.size() >= 32)
      return false;
    boolean scoped = MiniBle.SCOPED_TX.equals(host.readIds[0]);
    if(kind==7&&(!host.supportsScoreHistory()||host.scoreHistory==null||!host.scoreHistory.canUndo(host.boardSnapshot)))return false;
    byte[] command = MiniPacket.command(kind, team, host.boardSnapshot, scoped);
    if (command == null) return false;
    if (kind != 2 && kind != 4) {
      long now = android.os.SystemClock.elapsedRealtime();
      if (now - host.lastHostCommand < 800 || !host.commands.isEmpty() || host.awaitingAck && host.inFlightKind == 4)
        return false;
      host.lastHostCommand = now;
    }
    host.commands.addLast(command);
    host.flush();
    return true;
  }

  boolean audioCommand(byte[] p) {
    if(host.ota!=null)return false;
    if (!host.audioSupported() || host.soundTransfer != null || p == null || p.length != 20 || host.commands.size() >= 32)
      return false;
    host.commands.addLast(p.clone());
    if(p[0]==0x60&&p[2]!=5)host.audioError = "";
    host.flush();
    return true;
  }

  boolean uploadAudio(int event, byte[] pcm) {
    if(host.ota!=null)return false;
    if (!host.audioSupported() || host.soundTransfer != null || !host.commands.isEmpty())
      return false;
    host.soundTransfer = new SoundTransfer(event, pcm);
    host.audioError = "";
    host.flush();
    return true;
  }

  boolean canSaveName(int team, String name) {
    if(host.ota!=null)return false;
    try{return host.namesSupported()&&name.codePointCount(0,name.length())<=host.teamNameCodepoints
        && host.commands.size() + TeamNames.packets(team, name).size() <= 32;}
    catch(IllegalArgumentException|NullPointerException error){return false;}
  }

  boolean teamName(int team, String name) {
    if(host.ota!=null)return false;
    if (!canSaveName(team,name))
      return false;
    java.util.List<byte[]> packets = TeamNames.packets(team, name);
    if (host.commands.size() + packets.size() > 32)
      return false;
    for(byte[] packet:packets)host.retryExplicit(packet);
    host.commands.addAll(packets);
    host.flush();
    return true;
  }

  void state(Game g, LedSettings settings, LightSettings lamp) {
    if(host.ota!=null)return;
    if (!host.ready || host.hydrating)
      return;
    if(!quizReturning)host.newLamp = lamp.packet();
    host.newColors = MiniPacket.colors(g);
    host.newEffects = MiniPacket.effects(g, settings);
    host.newRules = MiniPacket.rules(g, settings);
    host.newest = MiniPacket.output(g, settings);
    if(host.profilesAvailable)for(int i=0;i<11;i++){EffectProfile p=i==10?lamp.profiles[lamp.effect]:settings.profile(i);int fx=i==10?lamp.effect:settings.effects[i];host.newProfiles[i*2]=p.packet(i,fx);host.newProfiles[i*2+1]=p.extraPacket(i,fx);}
    host.flush();
  }

  boolean flush() {
    if (host.ota != null || !host.foregroundAllowed || !host.ready
        || host.busy || host.awaitingAck || host.gatt == null || host.rx == null)
      return false;
    if (host.soundTransfer != null && host.commands.isEmpty()) {
      byte[] next = host.soundTransfer.packet();
      if (next != null)
        host.commands.addLast(next);
    }

    byte[] body;
    int kind;
    if(quizReturnPacket!=null) {
      body=quizReturnPacket;kind=QUIZ_RETURN;
    } else if (host.newLamp != null && !Arrays.equals(host.newLamp, host.lastLamp)) {
      body = host.newLamp;
      kind = 5;
    } else if (host.newColors != null && !Arrays.equals(host.newColors, host.lastColors)) {
      body = host.newColors;
      kind = 1;
    } else if (host.newEffects != null && !Arrays.equals(host.newEffects, host.lastEffects)) {
      body = host.newEffects;
      kind = 2;
    } else if (host.newRules != null && !Arrays.equals(host.newRules, host.lastRules)) {
      body = host.newRules;
      kind = 3;
    } else if (host.profilesPending()) {
      int index=host.nextProfile();body=host.newProfiles[index];kind=6+index;
    } else if (!host.commands.isEmpty()) {
      body = host.commands.peekFirst();
      kind = 4;
    } else {
      body = host.newest;
      kind = 0;
      if (body == null || Arrays.equals(body, host.lastBody))
        return false;
    }
    // A changed user payload or a new BLE session is allowed.
    if (kind != QUIZ_RETURN && kind == host.lastRejectedKind && host.lastRejectedBody != null && Arrays.equals(body, host.lastRejectedBody) && !(kind == 4 && body[0] == 0x66)) {
      host.record("Skip unchanged rejected packet kind=" + kind);
      // Drop this lane so a rejected frame cannot block later host actions.
      if(kind>=6)host.newProfiles[kind-6]=null;
      else if (kind == 5)
        host.newLamp = null;
      else if (kind == 1)
        host.newColors = null;
      else if (kind == 2)
        host.newEffects = null;
      else if (kind == 3)
        host.newRules = null;
      else if (kind == 4 && !host.commands.isEmpty())
        host.commands.removeFirst();
      else if (kind == 0)
        host.newest = null;
      return flush();
    }
    // The current lamp acknowledges one transaction at a time. Keep legacy
    // pacing for older boards and leave PCM timing on its existing path.
    long gap = writeGap(body, kind);
    long now = android.os.SystemClock.elapsedRealtime();
    if (host.lastWrite > 0 && now - host.lastWrite < gap) {
      host.h.removeCallbacks(host.flushLater);
      host.h.postDelayed(host.flushLater, gap - (now - host.lastWrite));
      return true;
    }
    host.h.removeCallbacks(host.flushLater);
    if(kind==QUIZ_RETURN){quizReturnPacket=null;host.newLamp=null;}
    byte[] payload = body.clone();
    host.inFlight = body.clone();
    host.inFlightKind = kind;
    host.serial = (host.serial + 1) & 65535;
    host.lastSent = host.serial;
    payload[17] = (byte) host.serial;
    payload[18] = (byte) (host.serial >> 8);
    MiniPacket.checksum(payload);
    if (kind == 0)
      host.lastBody = body.clone();
    host.sentPayload = payload.clone();
    host.retries = 0;
    host.startWrite();
    return true;
  }

  private long writeGap(byte[] body, int kind) {
    if (kind == 4 && body[0] == 0x60 && body[2] == 2)
      return 5;
    return host.fastWrites ? 30 : 80;
  }

  // A false initiation means Android queued no ATT operation. Retry locally before replacing the GATT session.
  void startWrite() {
    if (!host.ready || host.gatt == null || host.rx == null || host.sentPayload == null)
      return;
    host.diag(DiagnosticJournal.SEND,host.lastSent,host.inFlight==null?-1:host.inFlight[0]&255,host.inFlight==null?-1:host.inFlight[2]&255,host.commands.size());
    host.step("запис пакета " + host.inFlightKind + " · seq=" + host.lastSent);
    host.writePending = true;
    host.busy = true;
    host.awaitingAck = true;
    host.operationAt = android.os.SystemClock.elapsedRealtime();
    try {
      boolean initiated;
      if (android.os.Build.VERSION.SDK_INT >= 33) {
        int result = host.gatt.writeCharacteristic(host.rx, host.sentPayload.clone(), BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        initiated = result == BluetoothStatusCodes.SUCCESS;
        if (!initiated)
          host.record("ANDROID packet start status=" + result);
      } else {
        host.rx.setWriteType(BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT);
        host.rx.setValue(host.sentPayload);
        initiated = host.gatt.writeCharacteristic(host.rx);
      }
      if (initiated) {
        host.writeStartFailures = 0;
        host.lastWrite = host.operationAt;
        host.ackDeadline = host.operationAt + 4000;
        return;
      }
      host.writePending = false;
      host.record("ANDROID rejected write start · seq=" + host.lastSent);
      if (++host.writeStartFailures > 2) {
        host.connectionFailure(257);
        return;
      }
      host.h.removeCallbacks(host.writeRetry);
      host.h.postDelayed(host.writeRetry, 150L * host.writeStartFailures);
    } catch (SecurityException e) {
      host.disconnect();
      host.status("Надайте дозвіл Bluetooth");
    } catch (IllegalStateException e) {
      host.record("Write unavailable: " + e.getClass().getSimpleName());
      host.connectionFailure(257);
    }
  }
}
