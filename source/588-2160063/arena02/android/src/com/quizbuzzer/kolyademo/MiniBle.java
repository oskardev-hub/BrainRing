package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import java.util.*;

/**
 * One GATT operation at a time; only latest state is queued. Call public methods on main.
 */
public final class MiniBle {

  static final UUID SCOPED_TX = UUID.fromString("91510019-19aa-4410-b503-74da6065c010");
  public static final UUID SERVICE = UUID.fromString("91510001-19aa-4410-b503-74da6065c010"), RX = UUID.fromString("91510002-19aa-4410-b503-74da6065c010"), TX = UUID.fromString("91510003-19aa-4410-b503-74da6065c010"), CCCD = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

  public interface Listener {

    void status(String s);

    void snapshot(int[] values);

    void settings(byte[] frame);

    void devices(List<BluetoothDevice> devices);

    void hardware(int team, boolean down, int token, int action);

    // During scoped settings hydration the visible Activity can still show the old question.
    default void pendingHardware(ControllerHardwareEvent event){hardware(event.team,event.down,event.token,event.action);}
    default void historicalHardware(ControllerHardwareEvent event){}
    default void historyGap(int dropped){}
    default void hydrationComplete(){}
    default void sessionReset(){}
    default void scoreHistoryChanged(){}
    default void lampNetworkChanged(){}
    default void wifiCommandRejected(int op,int reason){}
    default void roster(TeamRosterState.Update update,boolean historical){}
  }

  final Context context;

  final Listener listener;
  interface AccessRefusal { void refused(MiniBle owner,String address); }
  final AccessRefusal accessRefusal;
  final LampNetwork lampNetwork=new LampNetwork();
  final LampHotspot hotspot=new LampHotspot();

  final Handler h = new Handler(Looper.getMainLooper());

  final BleScanBudget scanBudget = new BleScanBudget();

  boolean handshakeMtuPending, handshakeMtuAttempted, metadataUnavailable;
  int negotiatedMtu=23, resourceReadRetries;
  long metadataRetryAt;

  // Main-thread only. Survives manual cancellation, never persists a device address.
  static final class PairingRecovery {
    String address;
    long until;
    int failures;
    boolean matches(String target, long now) {
      return address != null && address.equals(target) && now < until;
    }
    void timeout(String target, long now) {
      failures = matches(target, now) ? failures + 1 : 1;
      address = target;
      until = now + 60000;
    }
    void clear() { address = null; failures = 0; }
  }
  final PairingRecovery pairingRecovery = new PairingRecovery();
  int setupBond = -1;
  boolean freshSelection(BluetoothDevice device) {
    return pixelHandshake() && bleDiscovery.consumeSelection(device);
  }
  void observeBond(int bond) {
    if (setupBond != bond) {
      record("SETUP bond=" + setupBond + "->" + bond);
      setupBond = bond;
    }
  }
  boolean adaptiveConnection=true;
  public boolean adaptiveConnection(){return adaptiveConnection;}
  public boolean setAdaptiveConnection(boolean enabled){
    if(active()||ota!=null)return false;
    adaptiveConnection=enabled;return true;
  }

  boolean compatibilityMode;

  public boolean compatibilityMode() { return compatibilityMode; }

  public boolean setCompatibilityMode(boolean enabled) {
    if (active() || ota != null) return false;
    compatibilityMode = enabled;
    record("Bluetooth connection policy configured");
    return true;
  }

  boolean serviceRefresh;

  boolean nativeDisconnected;
  boolean userDetached=false;
  // A foreground service may own the transport without owning any UI.
  boolean manualLookup, serviceBackground;
  long pickerUntil;
  void deliverPendingPicker() {
    long deadline=pickerUntil;
    pickerUntil=0;
    if(deadline>android.os.SystemClock.elapsedRealtime()&&!active()&&!userDetached&&!found.isEmpty())
      listener.devices(new ArrayList<BluetoothDevice>(found.values()));
  }

  long attemptAt, retireUntil;

  long recoveryDeadline;

  void recoveryWindow(long deadline) {
    recoveryDeadline = deadline;
    h.removeCallbacks(recoveryTimeout);
    h.postDelayed(recoveryTimeout, Math.max(1, deadline - android.os.SystemClock.elapsedRealtime()));
  }

  void recoveryFinished() {
    recoveryDeadline = 0;
    h.removeCallbacks(recoveryTimeout);
  }

  final Runnable recoveryTimeout = new Runnable() {
    public void run() {
      if (!ready && active()) {
        record("APP recovery deadline reached; return to idle");
        boolean remembered = mayRestore(reconnectAddress());
        disconnect();
        // The app keeps looking for a remembered lamp on its own (SessionRepository), so
        // say that instead of asking the host to do something.
        status(remembered ? "Лампа поки не відповідає · продовжуємо шукати. Перевірте, чи вона увімкнена"
            :"Не вдалося відновити зв’язок. Перевірте, чи лампа увімкнена, і спробуйте знову");
      }
    }
  };

  public void restartConnection() {
    manualLookup=true;
    userDetached=false;
    BluetoothDevice target = retryDevice != null ? retryDevice : radioRestoreDevice;
    disconnect();
    if (target != null) bleRecovery.connect(target, true);
    else scan();
  }

  boolean physicalConnected;

  boolean discoveryStarted, subscriptionWritePending;

  int discoveryStartFailures, subscriptionStartFailures;

  boolean hydrating, servicesRequested, subscribing, writePending;

  final byte[][] initialSettings = new byte[12][];
  final int[] configReadRevision = new int[16];
  boolean indicatorCharacteristic, indicatorCapability;
  byte[] lastIndicator;
  boolean indicatorSettingsSupported() { return ready && indicatorCharacteristic && indicatorCapability; }

  BluetoothDevice radioRestoreDevice;

  boolean receiverRegistered;

  boolean foregroundAllowed = true;
  // Initial encrypted access may display Android's system PIN activity.
  // Neither flag grants access or allows background subscriptions.
  boolean accessPending, parkedAccess, waitingForBond;
  boolean pixelHandshake() {
    return compatibilityMode && adaptiveConnection && android.os.Build.VERSION.SDK_INT >= 37;
  }

  int scanEpoch;

  ScanCallback activeScan;
  long scanStartedNanos;

  int connectionGeneration;

  final ArrayList<BluetoothGatt> retiring = new ArrayList<BluetoothGatt>();

  final BleReadGate readGate = new BleReadGate();

  boolean reconnectScan, seekFreshAdvertisement;

  int[] boardSnapshot;
  boolean scoreHistoryAvailable, scoreHistoryRequested;
  boolean diagnosticAvailable,buttonDiagnosticAvailable,diagnosticRequested;int diagnosticField=13,diagnosticTarget=-1;final DiagnosticArchive diagnosticArchive=new DiagnosticArchive();long diagnosticDeadline,diagnosticNotBefore;DiagnosticCapture diagnosticCapture;String controllerDiagnostic="Not requested";
  boolean collectDiagnostic(){if(!ready||!diagnosticAvailable||negotiatedMtu<247||ota!=null||diagnosticRequested)return false;diagnosticField=13;diagnosticTarget=-1;diagnosticNotBefore=0;diagnosticCapture=new DiagnosticCapture();diagnosticRequested=true;diagnosticDeadline=android.os.SystemClock.elapsedRealtime()+45000;controllerDiagnostic="Reading controller snapshot…";return true;}
  boolean collectButtonDiagnostic(int slot){if(!ready||!buttonDiagnosticAvailable||negotiatedMtu<247||ota!=null||diagnosticRequested||slot<0||slot>=128||pendingChanges())return false;
    int tag=new java.security.SecureRandom().nextInt();if(tag==0)tag=1;byte[] request=WirelessProtocol.packet(15,slot,0);for(int i=0;i<4;i++)request[4+i]=(byte)(tag>>>(8*i));MiniPacket.checksum(request);if(!wirelessCommand(request))return false;diagnosticField=14;diagnosticTarget=slot;diagnosticCapture=new DiagnosticCapture(tag&0xffffffffL);diagnosticRequested=true;long now=android.os.SystemClock.elapsedRealtime();diagnosticNotBefore=now+7500;diagnosticDeadline=now+45000;controllerDiagnostic="Reading button slot "+(slot+1)+" via controller…";return true;}
  void endDiagnostic(String why){diagnosticRequested=false;controllerDiagnostic=why+"\n"+(diagnosticCapture==null?"":diagnosticCapture.report());diagnosticArchive.put(diagnosticTarget,controllerDiagnostic);diagnosticCapture=null;}
  void receiveDiagnostic(byte[] data,int code){if(!diagnosticRequested||diagnosticCapture==null)return;if(code!=0||!diagnosticCapture.accept(data)){endDiagnostic("Controller snapshot rejected/busy/interrupted");return;}if(diagnosticCapture.done())endDiagnostic("Controller snapshot read");}

  ControllerScoreHistory scoreHistory;
  long scoreHistoryPollAt;
  boolean supportsScoreHistory(){return ready&&scoreHistoryAvailable&&SCOPED_TX.equals(readIds[0]);}
  void requestScoreHistory(){if(supportsScoreHistory())scoreHistoryRequested=true;}
  void cancelScoreHistoryRequest(){scoreHistoryRequested=false;}
  void resetScoreHistory(){diagnosticAvailable=buttonDiagnosticAvailable=false;if(diagnosticRequested)endDiagnostic("Disconnected during capture");scoreHistoryAvailable=false;scoreHistoryRequested=false;scoreHistory=null;scoreHistoryPollAt=0;}
  boolean undoScore(ControllerScoreHistory displayed,int[] board){
    if(!supportsScoreHistory()||pendingChanges()||displayed==null||scoreHistory!=displayed||
       board==null||!Arrays.equals(board,boardSnapshot)||!displayed.canUndo(boardSnapshot))return false;
    return command(7,255);
  }

  BluetoothDevice retryDevice;

  int connectRetries;

  boolean namesAvailable, deviceMetadata, profilesAvailable;

  String stage = "очікування";

  final ArrayDeque<String> trace = new ArrayDeque<String>();
  final ArrayDeque<String> connectionTrace = new ArrayDeque<String>();
  final ArrayDeque<String> otaDebugTrace = new ArrayDeque<String>();

  public String reconnectAddress() {
    try {
      return (retryDevice != null ? retryDevice : radioRestoreDevice) == null ? null : (retryDevice != null ? retryDevice : radioRestoreDevice).getAddress();
    } catch (SecurityException e) {
      return null;
    }
  }

  boolean mayRestore(String address) {
    if(userDetached||address==null)return false;
    android.content.SharedPreferences prefs=context.getSharedPreferences("demo",0);
    return prefs.getBoolean("rememberController",false)&&address.equals(prefs.getString("controllerAddress",""));
  }

  boolean mayRestore(BluetoothDevice device){
    try{return device!=null&&mayRestore(device.getAddress());}catch(SecurityException e){return false;}
  }

  public void reconnect(String address) {
    if(userDetached||!foregroundAllowed)return;
    manualLookup=false;pickerUntil=0;
    try {
      BluetoothAdapter a = adapter();
      if (a != null && a.isEnabled()) {
        bleRecovery.reconnectKnown(a.getRemoteDevice(address));
      }
    } catch (SecurityException e) {
      status("Потрібен дозвіл Bluetooth");
    } catch (IllegalArgumentException e) {
      status("Повторіть пошук лампи");
    }
  }

  public boolean namesSupported() {
    return ready && namesAvailable;
  }

  final DiagnosticJournal diagnosticJournal=new DiagnosticJournal(512,android.os.SystemClock.elapsedRealtime());
  long syncStartedAt=0,diagnosticPeerBoot=-1,diagnosticPeerEpoch=-1,diagnosticPeerGeneration=-1;
  void bindDiagnosticPeer(long boot,long epoch){if(boot<1||boot>0xffffffffL||epoch<0||epoch>0xffffffffL)return;if(diagnosticPeerBoot==boot&&diagnosticPeerEpoch==epoch&&diagnosticPeerGeneration==connectionGeneration)return;diagnosticPeerBoot=boot;diagnosticPeerEpoch=epoch;diagnosticPeerGeneration=connectionGeneration;diag(DiagnosticJournal.LINK,boot,100,(int)epoch,0); }
  android.content.SharedPreferences diagnosticPrefs;String previousFaults="";boolean faultWritePending;
  final Runnable saveDiagnosticFaults=()->{faultWritePending=false;if(diagnosticPrefs!=null){String faults=diagnosticJournal.faults();if(!faults.isEmpty())diagnosticPrefs.edit().putString("faults",faults).apply();}};
  void diag(int code,long seq,int a,int b,int c){diagnosticJournal.add(android.os.SystemClock.elapsedRealtime(),connectionGeneration,seq,code,a,b,c);if(DiagnosticJournal.critical(code,a,b,c)&&diagnosticPrefs!=null&&!faultWritePending){faultWritePending=true;h.postDelayed(saveDiagnosticFaults,500);}}
  public String diagnostics() {
    StringBuilder b = new StringBuilder(android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + " · BrainRing " + BuildInfo.VERSION + " · Android " + android.os.Build.VERSION.RELEASE + " · SDK " + android.os.Build.VERSION.SDK_INT + " · build=" + android.os.Build.DISPLAY + " · patch=" + android.os.Build.VERSION.SECURITY_PATCH + " · profile=" + (compatibilityMode ? (adaptiveConnection ? "compatible" : "legacy-compatible") : "standard") + "\n");
    b.append("\n=== CONNECTION HISTORY (preserved separately) ===\n");
    for (String line : connectionTrace) b.append(line).append('\n');
    b.append("\n=== OTA DEBUG ===\n");
    for(String line:otaDebugTrace)b.append(line).append('\n');
    b.append("\n=== STRUCTURED EVENTS BRD1 ===\n").append(diagnosticJournal.export());
    b.append("\n=== PREVIOUS SESSION CRITICAL EVENTS ===\n").append(previousFaults);
    b.append("\n=== CAPTURE STATUS ===\n").append(diagnosticRequested?controllerDiagnostic:"Idle").append('\n');
    b.append("\n=== DEVICE CAPTURES (latest per target) ===\n").append(diagnosticArchive.export());
    b.append("\n=== RECENT OPERATIONS ===\n");
    for (String line : trace) b.append(line).append('\n');
    return b.toString().replaceAll("(?i)(?:[0-9a-f]{2}:){5}[0-9a-f]{2}","[device]");
  }

  void step(String value) {
    stage = value;
    record(value);
  }

  void otaDebug(String value){
    if(otaDebugTrace.size()>=256)otaDebugTrace.removeFirst();
    String line=android.os.SystemClock.elapsedRealtime()+" · session="+connectionGeneration+" · "+value;
    otaDebugTrace.addLast(line);android.util.Log.d("BrainRingOTA",line);
  }
  void record(String value) {
    if (trace.size() >= 400)
      trace.removeFirst();
    String line=android.os.SystemClock.elapsedRealtime() + " · session=" + connectionGeneration + " · " + value;
    trace.addLast(line);
    if(value.startsWith("OTA retry ")||value.startsWith("OTA FAIL ")||value.startsWith("TEST profile=")||value.startsWith("DEVICE ")||value.startsWith("PROFILE ")||
       value.startsWith("ADV ")||value.startsWith("GATT ")||value.startsWith("ANDROID GATT=")||
       value.startsWith("FAIL ")||value.startsWith("APP deadline")||value.startsWith("APP recovery")||
       value.startsWith("SETUP ")||value.startsWith("LAMP BOOT ")||value.startsWith("ANDROID MTU=")||value.startsWith("MTU completed")||value.startsWith("RECOVERY ")||
       value.startsWith("ATT insufficient")||value.startsWith("OPTIONAL metadata")||value.equals("готово")){
      if(connectionTrace.size()>=160)connectionTrace.removeFirst();
      connectionTrace.addLast(line);
    }
  }

  final Runnable retryConnect = new Runnable() {

    public void run() {
      if (foregroundAllowed && retryDevice != null && gatt == null && !scanning) {
        if (connectRetries <= 1 && !seekFreshAdvertisement)
          beginConnect(retryDevice);
        else
          rediscover();
      }
    }
  };

  SoundTransfer soundTransfer;

  boolean audioAvailable;

  String audioError = "";

  int snapshotReadRetries, readStartFailures, writeStartFailures;
  long snapshotNotificationRevision,snapshotReadNotificationRevision;
  boolean gameSnapshotRequested, pollSnapshot;
  long lastSnapshotPoll,lastLiveBoard,lastAuxRead;
  int accessGeneration=-1;
  boolean liveBoardFresh(long now){
    return lastLiveBoard>0&&now-lastLiveBoard<2500&&now-lastSnapshotPoll<9000;
  }
  /** Re-read the controller status once; used when the app returns to the screen. */
  void requestSnapshot(){gameSnapshotRequested=true;}

  long lastMetadataPoll;

  boolean refreshAfterWrite;

  BluetoothLeScanner scanner;

  BluetoothGatt gatt;

  BluetoothGattCharacteristic rx;
  // One physical GATT can discover a new set of objects with the same UUIDs.
  // A callback belongs to the subscribed characteristic, not just its UUID.
  BluetoothGattCharacteristic notificationTx;

  String firmwareVersion = "";

  final ArrayDeque<byte[]> commands = new ArrayDeque<byte[]>();

  long lastHostCommand = -800;

  int readStage;

  final UUID[] readIds = { TX, UUID.fromString("91510004-19aa-4410-b503-74da6065c010"), UUID.fromString("91510005-19aa-4410-b503-74da6065c010"), UUID.fromString("91510006-19aa-4410-b503-74da6065c010"), UUID.fromString("91510007-19aa-4410-b503-74da6065c010"), UUID.fromString("91510008-19aa-4410-b503-74da6065c010"), UUID.fromString("91510009-19aa-4410-b503-74da6065c010"), UUID.fromString("91510010-19aa-4410-b503-74da6065c010"), UUID.fromString("91510011-19aa-4410-b503-74da6065c010"), UUID.fromString("91510012-19aa-4410-b503-74da6065c010"), UUID.fromString("91510013-19aa-4410-b503-74da6065c010"), UUID.fromString("91510016-19aa-4410-b503-74da6065c010"), UUID.fromString("91510020-19aa-4410-b503-74da6065c010"), UUID.fromString("91510021-19aa-4410-b503-74da6065c010"), UUID.fromString("91510022-19aa-4410-b503-74da6065c010"), UUID.fromString("91510023-19aa-4410-b503-74da6065c010") };

  boolean ready, busy, scanning, awaitingAck;

  byte[] newLamp, lastLamp;

  byte[] newest, newColors, newEffects, newRules, lastColors, lastEffects, lastRules, inFlight;

  byte[][] newProfiles=new byte[22][], lastProfiles=new byte[22][];
  boolean profilesPending(){for(int i=0;i<22;i++)if(newProfiles[i]!=null&&!Arrays.equals(newProfiles[i],lastProfiles[i]))return true;return false;}
  int nextProfile(){for(int i=0;i<22;i++)if(newProfiles[i]!=null&&!Arrays.equals(newProfiles[i],lastProfiles[i]))return i;return -1;}
  int inFlightKind;

  int lastEvent = -1;

  int serial, lastSent = -1;

  long ackTime, lastWrite, operationAt;

  byte[] sentPayload;

  byte[] lastRejectedBody;

  int lastRejectedKind = -1;
  // Monotonic outcome marker for UI transactions. Readback never erases a NACK.
  int commandFailureRevision;

  int retries;

  long ackDeadline;

  String label = "Лампу не підключено";

  boolean hadReadySession;

  int recoveryRounds;

  boolean sawNonConnectable;

  final HashMap<String, String> names = new HashMap<String, String>();

  boolean resultsScheduled;

  public String deviceName(BluetoothDevice d) {
    return bleDiscovery.deviceName(d);
  }

  final LinkedHashMap<String, BluetoothDevice> found = new LinkedHashMap<String, BluetoothDevice>();

  final android.content.BroadcastReceiver radioReceiver = new android.content.BroadcastReceiver() {

    public void onReceive(Context c, android.content.Intent i) {
      final int state = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1);
      h.post(new Runnable() {

        public void run() {
          if (state == BluetoothAdapter.STATE_TURNING_OFF || state == BluetoothAdapter.STATE_OFF) {
            BluetoothDevice device = retryDevice != null ? retryDevice : radioRestoreDevice;
            disconnect();
            radioRestoreDevice = mayRestore(device)?device:null;
            status("Bluetooth вимкнений на телефоні");
          } else if (state == BluetoothAdapter.STATE_ON && foregroundAllowed && radioRestoreDevice != null) {
            BluetoothDevice device = radioRestoreDevice;
            radioRestoreDevice = null;
            if(mayRestore(device))bleRecovery.reconnectKnown(device);
          }
        }
      });
    }
  };

  public MiniBle(Context c, Listener l) { this(c,l,null); }
  MiniBle(Context c, Listener l, AccessRefusal refusal) {
    accessRefusal = refusal;
    context = c;
    listener = l;
    diagnosticPrefs=c.getSharedPreferences("br-diag-private",Context.MODE_PRIVATE);previousFaults=diagnosticPrefs.getString("faults","");if(previousFaults.length()>7000)previousFaults="";
    try {
      android.content.IntentFilter filter = new android.content.IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED);
      if (android.os.Build.VERSION.SDK_INT >= 33)
        context.registerReceiver(radioReceiver, filter, Context.RECEIVER_EXPORTED);
      else
        context.registerReceiver(radioReceiver, filter);
      receiverRegistered = true;
    } catch (SecurityException e) {
      record("Radio receiver unavailable");
    }
    h.postDelayed(heartbeat, 1000);
  }

  public String label() {
    return label;
  }

  public boolean connected() {
    return ready;
  }

  boolean keepGatt(){return gatt!=null&&physicalConnected&&!userDetached&&(ready||hadReadySession);}

  public boolean linkEstablished() {
    return physicalConnected;
  }

  public boolean receivingSettings() {
    return hydrating;
  }

  public boolean active() {
    return scanning || gatt != null || retryDevice != null;
  }

  public boolean pendingChanges() {
    return quizReturning() || profilesPending() || soundTransfer != null || !commands.isEmpty() || awaitingAck || newLamp != null && !Arrays.equals(newLamp, lastLamp) || newColors != null && !Arrays.equals(newColors, lastColors) || newEffects != null && !Arrays.equals(newEffects, lastEffects) || newRules != null && !Arrays.equals(newRules, lastRules) || newest != null && !Arrays.equals(newest, lastBody);
  }

  public boolean syncing() {
    return ready && pendingChanges();
  }

  void status(String value) {
    if (label.equals(value))
      return;
    label = value;
    record(value);
    listener.status(value);
  }

  BluetoothAdapter adapter() {
    BluetoothManager m = (BluetoothManager) context.getSystemService(Context.BLUETOOTH_SERVICE);
    return m == null ? null : m.getAdapter();
  }

  public void scan() {
    manualLookup=true;pickerUntil=0;userDetached=false;
    bleDiscovery.scan();
  }

  void launchScan(final List<ScanFilter> filters, final long timeout) {
    bleDiscovery.launchScan(filters, timeout);
  }

  ScanCallback makeScanCallback(final int epoch) {
    return bleDiscovery.makeScanCallback(epoch);
  }

  final Runnable showResults = new Runnable() {

    public void run() {
      if (!scanning || found.isEmpty())
        return;
      if (!bleDiscovery.finishScan()) return;
      if(serviceBackground){
        pickerUntil=android.os.SystemClock.elapsedRealtime()+30000;
        status("Лампу знайдено. Відкрийте BrainRing для вибору.");
        return;
      }
      status("Оберіть лампу зі списку");
      listener.devices(new ArrayList<BluetoothDevice>(found.values()));
    }
  };

  final Runnable scanEnd = new Runnable() {

    public void run() {
      if (!scanning)
        return;
      if (reconnectScan) {
        record("APP deadline · selected advertisement 10000ms");
        if (!bleDiscovery.finishScan()) return;
        reconnectScan = false;
        connectionFailure(147);
        return;
      }
      if (!found.isEmpty()) {
        showResults.run();
        return;
      }
      if (!bleDiscovery.finishScan()) return;
      if (sawNonConnectable) {
        status("Лампа поки не приймає підключення. Можливо, до неї підключений інший телефон");
        return;
      }
      status("Лампу не знайдено. Перевірте, чи вона увімкнена й поруч, та повторіть пошук");
    }
  };

  void stopScan() {
    bleDiscovery.stopScan();
  }

  public void connect(BluetoothDevice d) {
    if(!foregroundAllowed)return;
    userDetached=false;
    manualLookup=true;pickerUntil=0;
    bleRecovery.connect(d);
  }

  void rediscover() {
    bleRecovery.rediscover();
  }

  void beginConnect(BluetoothDevice d) {
    bleRecovery.beginConnect(d);
  }

  void connectionFailure(int code) {
    bleRecovery.connectionFailure(code, false);
  }

  // Only status values supplied by BluetoothGattCallback are Android errors.
  void gattFailure(int code) {
    bleRecovery.connectionFailure(code, true);
  }

  // Only call after matching the current session and its pending ATT request.
  // A timeout or Android GATT_FAILURE is not a stale handle, a smaller MTU
  // or a refusal from the lamp. Retire once and preserve the native status.
  boolean retireFailedAtt(int code) {
    if (code != 147 && code != 257) return false;
    gattFailure(code);
    return true;
  }

  final Runnable connectTimeout = new Runnable() {

    public void run() {
      if (!ready&&(foregroundAllowed||parkedAccess||!keepGatt())) {
        record("APP deadline · connection/handshake · stage=" + stage + "");
        connectionFailure(147);
      }
    }
  };

  void notifyAck(byte[] value) {
    bleTransactions.notifyAck(value);
  }

  void refreshSettings() {
    bleTransactions.refreshSettings();
  }

  void requestRead(BluetoothGatt source) {
    bleHandshake.requestRead(source);
  }

  final Runnable readRetry = new Runnable() {

    public void run() {
      if (gatt != null && physicalConnected && !nativeDisconnected && busy && !writePending &&
          !awaitingAck && !subscribing && !serviceRefresh && !servicesRequested && !readGate.pending()
          && !handshakeMtuPending && ota==null && arena==null)
        requestRead(gatt);
    }
  };

  // Allow the controller/Android link setup to settle before starting ATT discovery.
  final Runnable discoveryLater = new Runnable() {

    public void run() {
      if (gatt != null && physicalConnected && servicesRequested && !discoveryStarted)
        startDiscovery(gatt);
    }
  };

  void startDiscovery(BluetoothGatt source) {
    bleHandshake.startDiscovery(source);
  }

  final Runnable subscribeRetry = new Runnable() {

    public void run() {
      if (gatt != null && subscribing && !subscriptionWritePending)
        startSubscription(gatt);
    }
  };

  void prepareSubscription(BluetoothGatt source) { bleHandshake.prepareSubscription(source); }

  void startSubscription(BluetoothGatt source) {
    bleHandshake.startSubscription(source);
  }

  void rediscoverServices(BluetoothGatt source) {
    bleHandshake.rediscoverServices(source);
  }

  final BluetoothGattCallback callbacks = new BleGattCallbacks(this);

  public boolean command(int kind, int team) {
    return bleTransactions.command(kind, team);
  }

  public boolean returnToQuiz(LightSettings lamp){return bleTransactions.returnToQuiz(lamp);}
  public boolean quizReturning(){return bleTransactions.quizReturning();}
  public String quizReturnError(){return bleTransactions.quizReturnError();}
  void resetQuizReturn(){bleTransactions.resetQuizReturn();}
  boolean finishQuizStatusRead(byte[] value,int status){return bleTransactions.finishQuizStatusRead(value,status);}
  void acceptModeSnapshot(int[] snapshot){bleTransactions.acceptModeSnapshot(snapshot);}
  public boolean lampCommand(LightSettings lamp) {if(ota!=null||quizReturning())return false;
    if(!ready || soundTransfer!=null || lamp==null || !lamp.valid()) return false;
    newLamp=lamp.packet();retryExplicit(newLamp);flush(); return true;
  }

  // A deliberate retry after the operator resolves a rejection is a new request.
  // Automatic state() retries retain their existing unchanged-packet guard.
  void retryExplicit(byte[] packet) {
    if(packet==null||lastRejectedBody==null||packet.length!=20||lastRejectedBody.length!=20)return;
    for(int i=0;i<17;i++)if(packet[i]!=lastRejectedBody[i])return;
    lastRejectedBody=null;lastRejectedKind=-1;
  }

  FirmwareBleLink ota;
  boolean suiteAvailable, fastWrites, checkpointProbeRequested;
  void clearFirmwareCapabilities() {
    suiteAvailable = fastWrites = indicatorCapability = classicRetryCapability = false;
    firmwareVersion = "";
    teamNameCodepoints = 24;
  }
  public boolean suiteSupported(){return ready&&suiteAvailable;}
  // A changed boot id means that the lamp restarted between two sessions.
  private long lampBootId = -1;
  private String lampBootAdvice;
  void observeLampBoot(long bootId, LampBoot boot) {
    if (bootId <= 0 || bootId == lampBootId) return;
    record("LAMP BOOT id=" + bootId + (lampBootId < 0 ? " first seen" : " restarted, previous id=" + lampBootId));
    boolean restarted = lampBootId >= 0;
    lampBootId = bootId;
    if (boot == null) return;
    record(boot.trace());
    if (restarted) lampBootAdvice = boot.advice();
  }
  /** Status for a completed connection; a restart explanation is shown once. */
  String connectedText() {
    String advice = lampBootAdvice;
    lampBootAdvice = null;
    return advice == null ? "Лампу підключено" : advice;
  }
  boolean classicRetryCapability;
  int teamNameCodepoints=24;
  public boolean classicRetrySupported(){return ready&&classicRetryCapability;}
  public boolean teamCommand(int kind,int index,int color,int enabled){if(ota!=null)return false;byte[]p=MiniPacket.packet(0x6e,0);p[2]=(byte)kind;p[3]=(byte)index;p[4]=(byte)(color>>16);p[5]=(byte)(color>>8);p[6]=(byte)color;p[7]=(byte)(kind==3?color>>>24:enabled);if(kind==3){p[4]=(byte)color;p[5]=(byte)(color>>>8);p[6]=(byte)(color>>>16);}MiniPacket.checksum(p);if(!ready||commands.size()>=32)return false;retryExplicit(p);commands.addLast(p);flush();return true;}
  public boolean wirelessCommand(byte[]p) {if(ota!=null)return false;
    if(!ready||soundTransfer!=null||p==null||p.length!=20||p[0]!=0x6a||commands.size()>=31)return false;
    int op=p[2]&255;if(op==1||op==2||op==3||op==4||op==7||op==11||op==13)retryExplicit(p);
    commands.addLast(p.clone());flush();return true;
  }

  public boolean wifiCommands(byte[][] packets) {if(ota!=null)return false;
    if(!ready || soundTransfer!=null || packets==null || commands.size()+packets.length>32) return false;
    for(byte[] p:packets) if(p==null || p.length!=20 || p[0]!=0x66) return false;
    for(byte[] p:packets) commands.addLast(p.clone()); flush(); return true;
  }

  public boolean artNetCommand(byte[] p) {if(ota!=null)return false;
    if (!ready || soundTransfer != null || p == null || p.length != 20 || p[0] != 0x64 || commands.size() >= 31) return false;
    if(p[2]!=0)retryExplicit(p);
    commands.addLast(p.clone());
    if(p[2]==1) commands.addLast(ArtNetSettings.packet(0,254));
    flush(); return true;
  }
  void observeLampWifi(byte[] status){
    if(status!=null&&status.length==20&&status[14]==(byte)0xa7&&status[16]==(byte)0xc2)
      accessGeneration=connectionGeneration;
    long now=android.os.SystemClock.elapsedRealtime();
    if(LampHotspot.response(status)){if(hotspot.update(status,now))listener.lampNetworkChanged();return;}
    if(lampNetwork.update(status,now))listener.lampNetworkChanged();
  }
  /** Reads the lamp's own network name, password and mode (newer lamps only). */
  public boolean readHotspot() {
    if(!ready || !foregroundAllowed || busy || pendingChanges() || hotspot.unsupported) return false;
    return wifiCommands(LampHotspot.readAll());
  }
  public boolean setHotspotMode(int mode) {
    if(!ready || hotspot.unsupported || mode<LampHotspot.OFF || mode>LampHotspot.ON) return false;
    return wifiCommands(new byte[][]{LampHotspot.setMode(mode),WifiSettings.packet(LampHotspot.OP_READ,0,0),WifiSettings.packet(LampHotspot.OP_READ,1,0),WifiSettings.packet(LampHotspot.OP_READ,2,0)});
  }
  void observeLampWifi(org.json.JSONObject metadata){
    if(lampNetwork.update(metadata,android.os.SystemClock.elapsedRealtime()))listener.lampNetworkChanged();
  }

  public boolean readWifiStatus() {
    if(!ready || !foregroundAllowed || busy || pendingChanges()) return false;
    return wifiCommands(new byte[][]{WifiSettings.packet(0,0,0)});
  }
  public boolean readArtNetStatus() { return readArtNetField(255); }
  boolean readArtNetField(int index) {
    if(!ready || !foregroundAllowed || busy || pendingChanges() ||
        (index!=254 && index!=255 && (index<0||index>=16))) return false;
    return artNetCommand(ArtNetSettings.packet(0,index));
  }
  public boolean readArtNet() {
    if (!ready || !foregroundAllowed || ota != null || soundTransfer != null || commands.size() > 14) return false;
    commands.addLast(ArtNetSettings.packet(0,255));
    commands.addLast(ArtNetSettings.packet(0,254));
    for(int i=0;i<16;i++) commands.addLast(ArtNetSettings.packet(0,i));
    flush(); return true;
  }

  boolean readConfig(int field) {
    if (!ready || !foregroundAllowed || busy || pendingChanges() || ota != null
        || gatt == null || (field != 3 && field != 5 && field != 11 && field != 15)
        || field == 11 && !profilesAvailable || field == 15 && !indicatorSettingsSupported()) return false;
    readStage = field;
    requestRead(gatt);
    return true;
  }

  public boolean audioSupported() {
    return ready && audioAvailable;
  }

  public boolean audioBusy() {
    return soundTransfer != null;
  }

  public int audioProgress() {
    return soundTransfer == null ? 100 : soundTransfer.progress();
  }

  public String audioError() {
    return audioError;
  }

  public void cancelAudio() {
    if (soundTransfer != null)
      soundTransfer.cancel = true;
    flush();
  }

  public boolean audioCommand(byte[] p) {
    return bleTransactions.audioCommand(p);
  }

  public boolean uploadAudio(int event, byte[] pcm) {
    return bleTransactions.uploadAudio(event, pcm);
  }

  public boolean canSaveName(int team, String name) {
    return bleTransactions.canSaveName(team, name);
  }

  public boolean teamName(int team, String name) {
    return bleTransactions.teamName(team, name);
  }

  public void state(Game g, LedSettings settings, LightSettings lamp) {
    bleTransactions.state(g, settings, lamp);
  }

  boolean flush() {
    return bleTransactions.flush();
  }

  // A false initiation means Android queued no ATT operation. Retry locally before replacing the GATT session.
  void startWrite() {
    bleTransactions.startWrite();
  }

  final Runnable writeRetry = new Runnable() {

    public void run() {
      if (foregroundAllowed && busy && !writePending && awaitingAck)
        startWrite();
    }
  };

  ArenaTunnel arena;
  final java.util.ArrayDeque<ArenaTunnel.Call> arenaCalls=new java.util.ArrayDeque<>();
  final Runnable arenaPump=new Runnable(){public void run(){ArenaTunnel.pump(MiniBle.this);}};
  byte[] lastBody;

  final Runnable flushLater = new Runnable() {

    public void run() {
      flush();
    }
  };

  final Runnable heartbeat = new Runnable() {

    public void run() {
      if (ota!=null){h.postDelayed(this,1000);return;}
      if (gatt != null && (ready || physicalConnected)) {
        long now = android.os.SystemClock.elapsedRealtime();
        // Android can delay callbacks while the UI is hidden. Keep the existing
        // link and resume the local deadlines when the activity returns.
        if (foregroundAllowed && (busy || servicesRequested) && now - operationAt > 10000) {
          record("APP deadline · GATT operation 10000ms · " + stage);
          connectionFailure(147);
        } else if (ready && foregroundAllowed && awaitingAck && now >= ackDeadline) {
          if (!busy && retries < 2) {
            retries++;
            startWrite();
          } else if (!busy) {
            record("APP ACK timeout · seq=" + lastSent + " · opcode=" + (sentPayload == null ? -1 : sentPayload[0] & 255) + " · command=" + (sentPayload == null ? -1 : sentPayload[2] & 255));
            connectionFailure(147);
          }
        } else if (ready && foregroundAllowed && !busy && !awaitingAck && now - ackTime > 15000) {
          record("APP live-state timeout · 15000ms");
          connectionFailure(147);
        } else if (ready && foregroundAllowed) {
          boolean writeQueued = flush();
          if (!writeQueued && !busy && !awaitingAck && !quizReturning()) {
            if(diagnosticRequested&&now>=diagnosticDeadline)endDiagnostic("Capture deadline");
            if(gameSnapshotRequested){gameSnapshotRequested=false;readStage=0;}
            else if(diagnosticRequested&&now>=diagnosticNotBefore&&readStage!=diagnosticField){readStage=diagnosticField;}else if(scoreHistoryRequested&&supportsScoreHistory()&&now>=scoreHistoryPollAt){
              scoreHistoryRequested=false;scoreHistoryPollAt=now+2000;readStage=12;
            } else if (now - lastSnapshotPoll >= 3000 && !liveBoardFresh(now)) {
              // Status arrives by notification, which can be lost. Re-read it so a missed frame
              // (phase, buttons, queue) cannot leave the phone out of step with the lamp.
              lastSnapshotPoll = now;
              pollSnapshot = true;
              readStage = 0;
            } else if (liveBoardFresh(now)&&now-lastAuxRead<2000&&!diagnosticRequested) {
              h.postDelayed(this,1000);return;
            } else if (readStage == 4)
              readStage = 5;
            else if (deviceMetadata && now >= metadataRetryAt && now - lastMetadataPoll >= 15000) {
              readStage = 10;
              lastMetadataPoll = now;
            } else
              readStage = 4;
            lastAuxRead=now;
            requestRead(gatt);
          }
        }
      }
      h.postDelayed(this, 1000);
    }
  };

  public void pauseDiscovery() {
    bleRecovery.pauseDiscovery();
    bleTransactions.pauseQuizReturn();
  }

  public void resumeDiscovery() {
    bleRecovery.resumeDiscovery();
    bleTransactions.resumeQuizReturn();
  }


  public void detachByUser(){userDetached=true;manualLookup=false;pickerUntil=0;disconnect();}

  public void disconnect() {
    bleRecovery.disconnect();
  }

  public void close() {
    h.removeCallbacks(saveDiagnosticFaults);saveDiagnosticFaults.run();
    bleRecovery.close();
  }

  private final BleDiscovery bleDiscovery = new BleDiscovery(this);

  private final BleHandshake bleHandshake = new BleHandshake(this);

  private final BleTransactions bleTransactions = new BleTransactions(this);

  private final BleRecovery bleRecovery = new BleRecovery(this);
}
