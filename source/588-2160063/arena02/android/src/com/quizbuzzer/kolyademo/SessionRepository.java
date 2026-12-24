package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/** Process-scoped transport owner. UI and foreground service hold distinct leases. */
final class SessionRepository {
 // RECOVERY_MS: pause between automatic reconnect cycles to a remembered lamp. Each
 // cycle itself scans for up to ~85 s, so 10 s keeps the search almost continuous while
 // the lamp is off or rebooting, without hammering Android's scan limits.
 private static final long HANDOFF_MS=15000, RECOVERY_MS=10000;
 private static SessionRepository instance;
 private static long nextId;
 final Context context;
 final AccessNotifications accessNotifications;
 final Handler main=new Handler(Looper.getMainLooper());
 private TransportEvents events;
 private MiniBle transport;
 private Lease owner;
 private LoadingHold loading;
 private ConnectionService service;
 private UpdateCoordinator.Ticket stagePin;
 private long transportId,nextReconnect,nextUpdateReconnect;
 private boolean recoveryPermitted,serviceRequested;
 // Bound only the initial lookup of a saved device. Once a real connection
 // has succeeded, recovery during a live game retains its existing policy.
 private static final long INITIAL_LOOKUP_MS=30000;
 private long initialLookupUntil,initialLookupPausedAt=-1;
 private boolean connectedInVisit;
 private long nextRoster,backgroundDeadline;
 private boolean manualWork(){
  return transport!=null&&!transport.userDetached&&transport.manualLookup&&transport.active();
 }
 private boolean backgroundHeld(){
  return transport!=null&&transport.serviceBackground&&!transport.userDetached&&(service!=null||serviceRequested);
 }
 boolean keepOnClose(Lease lease){return owns(lease)&&backgroundHeld();}
 private void endBackground(){
  main.removeCallbacks(backgroundTick);
  if(transport!=null)transport.serviceBackground=false;
 }
 static String linkLabel(){
  MiniBle t=instance==null?null:instance.transport;
  if(t==null)return "Запускаємо Bluetooth";
  if(t.connected())return "Bluetooth у фоні";
  if(t.linkEstablished())return "Синхронізуємо лампу";
  return t.gatt!=null?"Підключаємо лампу":"Шукаємо лампу";
 }
 private long nextAccess;
 private final Runnable backgroundTick=new Runnable(){
  public void run(){
   if(!backgroundHeld())return;
   long now=SystemClock.elapsedRealtime();
   if(stagePinned()||UpdateCoordinator.firmwareBusy(context)||transport.ota!=null){
    main.postDelayed(this,2000);return;
   }
   if(transport.connected()){
    connectedInVisit=true;
    backgroundDeadline=now+300000;
    nextReconnect=now+RECOVERY_MS;
    if(now>=nextRoster&&!transport.busy&&!transport.pendingChanges()&&!transport.awaitingAck){
     nextRoster=now+30000;
     transport.wirelessCommand(WirelessProtocol.packet(0,0,0));
    }else if(now>=nextAccess&&transport.accessGeneration==transport.connectionGeneration
        &&!transport.busy&&!transport.pendingChanges()&&!transport.awaitingAck){
     nextAccess=now+6000;
     transport.wifiCommands(new byte[][]{BrowserAccessFrame.read(BrowserAccessFrame.SUMMARY)});
    }
   }else if(!transport.active()){
    String address=savedController(context);
    if(transport.pickerUntil>now){
     // Keep the chooser result for a short return to the app.
    }else if(!connectedInVisit||address==null||address.equals(accessRefusedPeer)||now>=backgroundDeadline){
     endBackground();
     if(owner==null)retireOrphan();else {transport.pauseDiscovery();stopUnusedService();}
     return;
    }else if(now>=nextReconnect){
     nextReconnect=now+30000;
     transport.reconnect(address);
    }
   }
   if(backgroundHeld())main.postDelayed(this,2000);
  }
 };

 // A native refusal on a protected read applies only to that peer, not every radio failure.
 // Process-scoped: a new Activity must not immediately re-open the pairing flow.
 private String accessRefusedPeer;
 private void onAccessRefused(MiniBle source,String address){
  if(source!=transport||!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address))return;
  accessRefusedPeer=address;
  clearInitialLookup();
 }
 private final Runnable recoveryClock=new Runnable(){public void run(){
  if(owner==null||!recoveryPermitted)return;
  recoverKnown();
  if(owner!=null&&recoveryPermitted)main.postDelayed(this,1000);
 }};

 private int removalCount=-1,removalIndex=-1,removalGeneration;
 private long removalAt;
 private static final long REMOVAL_MS=20000;

 private final Runnable expire=new Runnable(){public void run(){
  if(loading==null&&owner==null&&service==null)retireOrphan();
 }};
 private void scheduleExpiryIfUnheld(){
  if(loading!=null||owner!=null||service!=null||transport==null||stagePinned())return;
  main.removeCallbacks(expire);
  main.postDelayed(expire,HANDOFF_MS);
 }
 static final class LoadingHold {
  private final SessionRepository repository;
  private LoadingHold(SessionRepository repository){this.repository=repository;}
  Lease promote(MiniBle.Listener listener){
   if(instance!=repository||repository.loading!=this)return null;
   repository.loading=null;
   return repository.attach(listener);
  }
  void abandon(){
   if(instance!=repository||repository.loading!=this)return;
   repository.loading=null;
   repository.scheduleExpiryIfUnheld();
  }
 }
 static final class Lease {
  final SessionRepository repository; final MiniBle transport; final boolean reused;
  final long transportId;
  private Lease(SessionRepository r,MiniBle t,boolean reused){repository=r;transport=t;this.reused=reused;transportId=r.transportId;}
 }
 private SessionRepository(Context context){
  this.context=context.getApplicationContext();
  accessNotifications=new AccessNotifications(this.context);
 }
 private static SessionRepository forContext(Context context){
  Context app=context.getApplicationContext();
  if(instance==null||instance.context!=app){if(instance!=null)instance.retire();instance=new SessionRepository(app);}
  return instance;
 }
 static Lease acquire(Context context,MiniBle.Listener listener){
  SessionRepository r=forContext(context);
  r.loading=null;
  return r.attach(listener);
 }
 static LoadingHold holdForRestore(Context context){
  SessionRepository r=forContext(context);
  LoadingHold hold=new LoadingHold(r);
  r.loading=hold;
  r.main.removeCallbacks(r.expire);
  return hold;
 }
 private Lease attach(MiniBle.Listener listener){
  main.removeCallbacks(expire);
  boolean reuse=stagePinned()||owner==null&&canHandoff();
  if(reuse&&owner!=null)events.beginGap();
  if(!reuse){retire();transportId=++nextId;events=new TransportEvents(null,this::transportStatusChanged,this::browserAccess);transport=new MiniBle(context,events,this::onAccessRefused);transport.setAdaptiveConnection(true);transport.setCompatibilityMode(true);}
  if(!reuse){connectedInVisit=false;clearInitialLookup();}
  owner=new Lease(this,transport,reuse);events.attach(listener);nextReconnect=SystemClock.elapsedRealtime()+RECOVERY_MS;return owner;
 }
 private boolean liveLink(){return transport!=null&&transport.keepGatt();}
 private boolean retainable(){return liveLink()&&transport.connected()&&!transport.busy&&!transport.awaitingAck&&!transport.pendingChanges()&&transport.ota==null;}
 private boolean canHandoff(){return backgroundHeld()||retainable()||liveLink()&&service!=null;}
 // onPause requests a service before the UI gives up its transport lease.
 void releaseVisibleLink(Lease lease){
  if(!owns(lease)||!LampWatch.appVisible||transport.serviceBackground||stagePinned()||
      transport.ota!=null||UpdateCoordinator.firmwareBusy(context)||AppInstaller.needsService())return;
  if(service!=null){
   ConnectionService running=service;
   service=null;
   running.stopForeground(true);
   running.stopSelf();
  }
 }
 void ensureLinkService(Lease lease,MainActivity activity){
  if(!owns(lease)||!activity.foreground)return;
  if(!liveLink()&&!manualWork()){stopUnusedService();return;}
  if(service!=null||serviceRequested)return;
  serviceRequested=ConnectionService.startLink(activity);
 }
 private boolean keepService(){return backgroundHeld()||manualWork()||liveLink()||stagePinned()||
     transport!=null&&transport.ota!=null||UpdateCoordinator.firmwareBusy(context)||AppInstaller.needsService();}
 private void browserAccess(BrowserAccessFrame frame){
  if(frame.index==BrowserAccessFrame.SUMMARY&&liveLink()&&transport!=null&&
      (transport.serviceBackground||!transport.foregroundAllowed||owner==null))accessNotifications.pending(frame.id);
 }
 private void transportStatusChanged(){
  if(!liveLink())accessNotifications.clear();
  if(owner==null&&!stagePinned()&&!canHandoff()){retireOrphan();return;}
  stopUnusedService();
 }
 private void stopUnusedService(){
  if(service!=null&&!keepService()){
   ConnectionService active=service;service=null;
   active.stopSelf();
  }
 }
 boolean stagePinned(){return stagePin!=null&&UpdateCoordinator.owns(stagePin)&&transport!=null;}
 boolean pinStage(Lease lease,UpdateCoordinator.Ticket ticket){
  if(!owns(lease)||!UpdateCoordinator.owns(ticket)||stagePinned())return false;
  stagePin=ticket;main.removeCallbacks(expire);stopRecovery();return true;
 }
 boolean ownsStage(UpdateCoordinator.Ticket ticket){return stagePinned()&&stagePin==ticket;}
 ControllerSnapshot stageSnapshot(UpdateCoordinator.Ticket ticket){return ownsStage(ticket)&&events!=null?events.latest():null;}
 void refreshAfterStage(){
  final MiniBle target=transport;
  if(owner==null||target==null)return;
  // Do not invalidate a still-outstanding cancellation exchange.
  final long until=SystemClock.elapsedRealtime()+10000;
  main.post(new Runnable(){public void run(){
   if(owner==null||target!=transport||stagePinned()||UpdateCoordinator.busy(context)||!target.connected())return;
   if(target.busy||target.ota!=null||target.awaitingAck||target.pendingChanges()){
    if(SystemClock.elapsedRealtime()<until)main.postDelayed(this,200);return;
   }
   target.refreshSettings();
  }});
 }
 void unpinStage(UpdateCoordinator.Ticket ticket){
  if(stagePin!=ticket)return;
  stagePin=null;
  if(owner==null){
   if(!canHandoff()){retireOrphan();return;}
   scheduleExpiryIfUnheld();
  }
 }
 boolean owns(Lease lease){return lease!=null&&owner==lease&&transport==lease.transport;}
 boolean exactResetPeer(UpdateCoordinator.Ticket ticket,MiniBle expected,android.bluetooth.BluetoothGatt peer,int generation,String address){
  if(!ownsStage(ticket)||ticket.kind!=UpdateCoordinator.Kind.FACTORY_RESET||transport!=expected
      ||transport.gatt!=peer||transport.connectionGeneration!=generation)return false;
  try{return address.equals(peer.getDevice().getAddress());}catch(SecurityException denied){return false;}
 }
 void disconnectResetPeer(UpdateCoordinator.Ticket ticket,MiniBle expected,android.bluetooth.BluetoothGatt peer,int generation,String address){
  if(!exactResetPeer(ticket,expected,peer,generation,address))return;
  stopRecovery();resetRemoval();transport.detachByUser();stopUnusedService();
 }
 boolean normalConnectionAllowed(Lease lease){return owns(lease)&&transport.foregroundAllowed&&!stagePinned()&&!UpdateCoordinator.firmwareBusy(context)&&transport.ota==null;}
 // An OTA runner may recover only the transport and peer covered by its
 // current capability. Before pinning it also needs the current UI lease.
 boolean updateRecoveryAllowed(Lease lease,UpdateCoordinator.Ticket ticket,MiniBle expected,String address){
  if(transport==null||transport!=expected||!UpdateCoordinator.owns(ticket)
      ||ticket.kind==UpdateCoordinator.Kind.APK||ticket.kind==UpdateCoordinator.Kind.FACTORY_RESET||!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)
      ||!address.equals(ticket.address)||address.equals(accessRefusedPeer)||transport.userDetached)return false;
  if(!ownsStage(ticket)&&(!owns(lease)||stagePinned()))return false;
  String peer=transport.reconnectAddress();
  return peer==null||address.equals(peer);
 }
 boolean reconnectUpdate(Lease lease,UpdateCoordinator.Ticket ticket,MiniBle expected,String address){
  if(!updateRecoveryAllowed(lease,ticket,expected,address)||!transport.foregroundAllowed
      ||transport.active()||transport.connected()||transport.ota!=null)return false;
  long now=SystemClock.elapsedRealtime();
  if(now<nextUpdateReconnect)return false;
  nextUpdateReconnect=now+1000;
  transport.reconnect(address);return true;
 }
 // Cleanup after retirement must not affect a replacement GATT or a successor job.
 void retireUncertainExchange(MiniBle expected,android.bluetooth.BluetoothGatt session,int generation){
  if(transport!=expected||session==null||transport.gatt!=session||transport.connectionGeneration!=generation
      ||transport.userDetached||UpdateCoordinator.busy(context)||stagePinned()||transport.ota!=null)return;
  transport.connectionFailure(257);
 }
 void pauseAfterUpdate(Lease lease,MiniBle expected){
  if(transport!=expected||stagePinned()||UpdateCoordinator.busy(context)
      ||(lease==null?owner!=null:!owns(lease)))return;
  if(transport.connected())transport.pauseDiscovery();
 }
 boolean scan(Lease lease){
  if(!normalConnectionAllowed(lease))return false;
  connectedInVisit=false;clearInitialLookup();transport.scan();return true;
 }
 boolean connect(Lease lease,android.bluetooth.BluetoothDevice device){
  if(!normalConnectionAllowed(lease)||device==null)return false;
  clearInitialLookup();transport.connect(device);
  clearAccessRefusalAfterUserAttempt(transport.reconnectAddress());
  return true;
 }
 private void clearAccessRefusalAfterUserAttempt(String address){
  if(address!=null&&address.equals(accessRefusedPeer)&&transport.active())accessRefusedPeer=null;
 }
 boolean reconnectSaved(Lease lease,String address){return reconnectSaved(lease,address,false);}
 private boolean reconnectSaved(Lease lease,String address,boolean explicit){
  if(!explicit&&address!=null&&address.equals(accessRefusedPeer))return false;
  if(!normalConnectionAllowed(lease)||transport.userDetached||transport.active()||transport.connected()||!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)||!transport.mayRestore(address))return false;
  transport.reconnect(address);
  if(explicit)clearAccessRefusalAfterUserAttempt(address);
  if(!connectedInVisit&&initialLookupUntil==0&&transport.active())
   initialLookupUntil=SystemClock.elapsedRealtime()+INITIAL_LOOKUP_MS;
  return true;
 }
 private void clearInitialLookup(){initialLookupUntil=0;initialLookupPausedAt=-1;}
 // A host can leave a saved kit disconnected for this visit without forgetting it.
 // Preserve that choice only across Android's restoration of the same screen.
 String suppressedPeer(Lease lease){
  return owns(lease)&&transport.userDetached?savedController(context):null;
 }
 void restoreSuppressedPeer(Lease lease,String peer){
  if(owns(lease)&&!lease.reused&&peer!=null&&peer.equals(savedController(context))
      &&!transport.active()&&!transport.connected()&&!stagePinned())transport.userDetached=true;
 }
 static String savedController(Context context){
  android.content.SharedPreferences prefs=context.getSharedPreferences("demo",0);
  if(!prefs.getBoolean("rememberController",false))return null;
  String address=prefs.getString("controllerAddress","");
  return android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)?address:null;
 }
 // Only a new explicit tap can resume after the user cancelled discovery.
 // Re-read the identity here: a permission sheet can outlive the original UI.
 boolean retrySaved(Lease lease,String displayed){
  if(displayed==null||!normalConnectionAllowed(lease)||transport.active()||transport.connected()||
      !displayed.equals(savedController(context)))return false;
  boolean wasDetached=transport.userDetached;
  transport.userDetached=false;
  clearInitialLookup();
  boolean started=reconnectSaved(lease,displayed,true)&&transport.active();
  if(started)transport.manualLookup=true;
  if(!started)transport.userDetached=wasDetached;
  return started;
 }
 // Neither operation deletes the saved lamp nor unbinds its watch.
 enum SearchStop { CANCEL, TEMPORARY }
 boolean stopSearch(Lease lease,SearchStop reason){
  if(!owns(lease)||stagePinned()||transport.ota!=null||UpdateCoordinator.firmwareBusy(context))return false;
  if(transport.connected()&&(reason!=SearchStop.TEMPORARY||transport.pendingChanges()))return false;
  stopRecovery();resetRemoval();clearInitialLookup();
  // Only a deliberate cancel or temporary detach ends this visit.
  // An unplanned loss keeps the existing live recovery policy.
  connectedInVisit=false;
  transport.detachByUser();
  stopUnusedService();return true;
 }
 boolean disconnectByUser(Lease lease){
  if(!owns(lease))return false;
  stopRecovery();resetRemoval();
  context.getSharedPreferences("demo",0).edit().putBoolean("rememberController",false).remove("controllerAddress").apply();
  LampWatch.stop(context);
  transport.detachByUser();stopUnusedService();return true;
 }
 void rememberConnected(Lease lease){
  if(!owns(lease)||!transport.connected()||transport.userDetached)return;
  connectedInVisit=true;clearInitialLookup();
  String address=transport.reconnectAddress();
  if(!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address))return;
  boolean changed = !address.equals(savedController(context));
  context.getSharedPreferences("demo",0).edit().putString("controllerAddress",address).putBoolean("rememberController",true).apply();
  if(changed){
   // The foreground entry hook ran before the first handshake, or with the old kit.
   // Stop the old PendingIntent registration before installing its replacement.
   LampWatch.stop(context);
   LampWatch.ensure(context);
  }
 }
 void pause(Lease lease,boolean retainUpdate){
  if(!owns(lease))return;
  stopRecovery();
  if(!retainUpdate&&!stagePinned()){
   if((service!=null||serviceRequested)&&!transport.userDetached&&
      (transport.connected()||manualWork()||connectedInVisit&&liveLink())){
    transport.serviceBackground=true;
    if(transport.connected())connectedInVisit=true;
    backgroundDeadline=SystemClock.elapsedRealtime()+300000;
    nextRoster=SystemClock.elapsedRealtime()+1000;
    main.removeCallbacks(backgroundTick);
    main.post(backgroundTick);
    return;
   }
   if(initialLookupUntil!=0&&initialLookupPausedAt<0)initialLookupPausedAt=SystemClock.elapsedRealtime();
   transport.pauseDiscovery();
  }
 }
 ControllerSnapshot snapshot(Lease lease){return owns(lease)&&events!=null?events.latest():null;}
 enum CommandResult { ACCEPTED, NOT_GAME, BUSY, INVALID, RETIRED }
 CommandResult gameCommand(Lease lease,int kind,int team,boolean legacyGameMode){
  if(!owns(lease))return CommandResult.RETIRED;
  if(kind<0||kind>6||team<0||team>255||kind==2&&team>=Game.MAX_TEAMS)return CommandResult.INVALID;
  ControllerSnapshot current=events.latest();
  if(!transport.connected()||!legacyGameMode||current!=null&&current.lampMode())return CommandResult.NOT_GAME;
  return transport.command(kind,team)?CommandResult.ACCEPTED:CommandResult.BUSY;
 }
 TeamRosterState roster(Lease lease){return owns(lease)&&events!=null?events.roster:null;}
 boolean teamCommand(Lease lease,int kind,int index,int color,int enabled){
  if(!owns(lease)||!transport.connected()||!transport.suiteSupported()||transport.ota!=null)return false;
  if(kind==4)return false; // Deletion must pass the transaction-specific path below.
  return transport.teamCommand(kind,index,color,enabled);
 }
 boolean teamName(Lease lease,int index,String name){return owns(lease)&&transport.teamName(index,name);}
 boolean canSaveName(Lease lease,int index,String name){return owns(lease)&&transport.canSaveName(index,name);}
 void sendSettings(Lease lease,Game game,LedSettings led,LightSettings lamp){
  if(owns(lease))transport.state(game,led,lamp);
 }
 boolean sendRules(Lease lease,Game candidate,LedSettings led){
  if(!normalConnectionAllowed(lease)||candidate==null||led==null||!transport.connected()||transport.hydrating
      ||transport.ota!=null||transport.busy||transport.writePending||transport.pendingChanges())return false;
  byte[] effects=MiniPacket.effects(candidate,led),rules=MiniPacket.rules(candidate,led);
  if(!MiniPacket.configValid(effects,0x46)||!MiniPacket.configValid(rules,0x47)
      ||candidate.points<1||candidate.seconds!=0&&candidate.seconds<5)return false;
  transport.retryExplicit(effects);transport.retryExplicit(rules);
  // An explicit retry after a failed durable write must be sent even if the
  // lamp's current RAM/readback already happens to contain the chosen values.
  transport.lastEffects=transport.lastRules=null;
  transport.newEffects=effects;transport.newRules=rules;
  transport.flush();refreshAfterStage();return true;
 }
 private void resetRemoval(){removalCount=-1;removalIndex=-1;}
 private boolean sameRemovalSession(){return transport!=null&&removalGeneration==transport.connectionGeneration;}
 boolean removalPending(Lease lease,long now){
  if(!owns(lease))return false;
  if(!sameRemovalSession()||now-removalAt>=REMOVAL_MS){resetRemoval();return false;}
  return removalCount>=0;
 }
 boolean removeTeam(Lease lease,int index,int count,boolean arbitrary,long now){
  if(!owns(lease)||!transport.connected()||!transport.suiteSupported()||transport.ota!=null||count<=1||count>Game.MAX_TEAMS||index<0||index>=count||!arbitrary&&index!=count-1||removalPending(lease,now))return false;
  boolean sent=arbitrary?transport.teamCommand(4,index,count<<16,0):transport.teamCommand(2,count-1,0,0);
  if(sent){removalCount=count-1;removalIndex=index;removalGeneration=transport.connectionGeneration;removalAt=now;}
  return sent;
 }
 boolean applyRemoval(Lease lease,Game game,int count,long now){
  if(!removalPending(lease,now)||removalCount!=count||game.teamCount!=count+1)return false;
  int index=removalIndex;resetRemoval();return game.removeTeam(index,true);
 }
 void rosterConfirmed(Lease lease,int count){if(owns(lease)&&sameRemovalSession()&&removalCount==count)resetRemoval();}
 void clearRemoval(Lease lease){if(owns(lease))resetRemoval();}
 void detachUi(Lease lease){if(owns(lease))events.beginGap();}
 boolean release(Lease lease,boolean allowHandoff){
  if(!owns(lease))return false;
  stopRecovery();events.beginGap();owner=null;
  if(stagePinned())return true;
  if(allowHandoff&&canHandoff()){
   if(!backgroundHeld())transport.pauseDiscovery();scheduleExpiryIfUnheld();return true;
  }
  retire();return false;
 }
 void finishDetachedUpdate(){if(owner==null&&!stagePinned())retireOrphan();}
 private void retireOrphan(){if(owner!=null||stagePinned())return;retire();if(!AppInstaller.needsService())context.stopService(new Intent(context,ConnectionService.class));}
 private void retire(){endBackground();accessNotifications.clear();stagePin=null;nextUpdateReconnect=0;serviceRequested=false;stopRecovery();main.removeCallbacks(expire);owner=null;service=null;resetRemoval();if(events!=null){events.retire();events=null;}if(transport!=null){MiniBle old=transport;transport=null;old.close();}}
 static boolean hasLiveTransport(){SessionRepository r=instance;return r!=null&&r.transport!=null&&(r.stagePinned()||r.transport.connected()||r.transport.ota!=null);}
 static boolean serviceStarted(ConnectionService s,long id){
  SessionRepository r=instance;
  if(r==null||r.transport==null)return false;
  if(id!=r.transportId)return r.service==s&&r.keepService();
  r.serviceRequested=false;
  if(!r.keepService())return false;
  r.service=s;r.main.removeCallbacks(r.expire);return true;
 }
 static boolean releaseVisibleService(ConnectionService running){
  SessionRepository r=instance;
  if(r==null||r.service!=running||r.owner==null)return false;
  r.releaseVisibleLink(r.owner);
  return r.service!=running;
 }
 static void serviceStopped(ConnectionService s){
  SessionRepository r=instance;if(r==null||r.service!=s)return;
  r.service=null;r.serviceRequested=false;
  if(r.transport!=null&&r.transport.serviceBackground){
   r.endBackground();
   if(!r.stagePinned()&&r.transport.ota==null)r.transport.pauseDiscovery();
  }
  r.scheduleExpiryIfUnheld();
 }
 void resume(Lease lease){resume(lease,true);}
 void resume(Lease lease,boolean rehydrate){
  if(!owns(lease))return;
  if(stagePinned())return;
  if(initialLookupPausedAt>=0){
   // No scan runs while hidden. The user gets the remaining foreground time,
   // not a new allowance on each return or an immediate timeout on unlocking.
   if(initialLookupUntil!=0)initialLookupUntil+=SystemClock.elapsedRealtime()-initialLookupPausedAt;
   initialLookupPausedAt=-1;
  }
  boolean continuous=transport.serviceBackground;
  endBackground();
  if(!continuous)transport.resumeDiscovery();
  else if(transport.pickerUntil>0){
   nextReconnect=SystemClock.elapsedRealtime()+30000;
   transport.deliverPendingPicker();
  }
  if(rehydrate&&lease.reused&&transport.connected()){
   if(retainable())transport.refreshSettings();else refreshAfterStage();
  }else if(lease.reused&&transport.connected())transport.requestSnapshot();
 }
 void setRecoveryPermitted(Lease lease,boolean permitted){
  if(!owns(lease)||stagePinned()||permitted==recoveryPermitted)return;
  if(!permitted){stopRecovery();return;}
  recoveryPermitted=true;
  main.removeCallbacks(recoveryClock);
  main.post(recoveryClock);
 }
 private void stopRecovery(){recoveryPermitted=false;main.removeCallbacks(recoveryClock);}
 private void recoverKnown(){
  if(owner==null||!recoveryPermitted||transport==null||transport.userDetached||stagePinned()||UpdateCoordinator.firmwareBusy(context))return;
  long now=SystemClock.elapsedRealtime();
  if(transport.connected()){
   transport.manualLookup=false;connectedInVisit=true;clearInitialLookup();nextReconnect=now+RECOVERY_MS;return;
  }
  if(!transport.manualLookup&&!connectedInVisit&&initialLookupUntil!=0&&now>=initialLookupUntil&&transport.gatt==null&&
      !transport.linkEstablished()&&transport.ota==null){
   if(stopSearch(owner,SearchStop.CANCEL))
    transport.status("Лампа не відповідає. Перевірте живлення або виберіть її зі списку.");
   return;
  }
  if(now<transport.pickerUntil||transport.active()||transport.radioRestoreDevice!=null||now<nextReconnect||transport.ota!=null)return;
  String address=savedController(context);if(address==null)return;
  nextReconnect=now+RECOVERY_MS;reconnectSaved(owner,address);
 }
}
