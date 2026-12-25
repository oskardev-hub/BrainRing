package com.quizbuzzer.kolyademo;
import android.Manifest;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.net.wifi.*;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.*;

final class LocalWifiUpdater {
 static final int PERMISSION=96;
 UpdateCoordinator.Ticket ticket;
 static LocalWifiUpdater get(MainActivity h){
  LocalWifiUpdater u=UpdateCoordinator.processOwner(h,LocalWifiUpdater.class);
  return u!=null&&u.mini==h.mini&&h.ownsSession()&&!h.destroyed?u:null;
 }
 static boolean retained(MainActivity h){
  LocalWifiUpdater u=UpdateCoordinator.processOwner(h,LocalWifiUpdater.class);
  return u!=null&&u.mini==h.mini&&u.retained();
 }
 static void attach(MainActivity h){
  LocalWifiUpdater u=get(h);if(u!=null&&u.retained()){
   if(u.screen.get()!=h){u.detachUi();u.screen=new WeakReference<>(h);}
   u.stage(u.percent,u.stageText);
  }
 }
 static boolean matchesPlan(MainActivity h,String id,int phase,String address,int lamp,int button){
  LocalWifiUpdater u=get(h);
  if(u==null||!u.retained()||!u.confirmed||id==null||id.isEmpty()||!id.equals(u.planId)||!address.equals(u.address))return false;
  return phase==ManualUpdatePlan.LAMP_DOWNLOAD&&u.role==1&&lamp>0&&lamp==u.recoveryRelease
      ||phase==ManualUpdatePlan.BUTTON_DOWNLOAD&&u.role==2&&button>0&&button==u.requestedButtonRelease;
 }
 static void observeReceipt(MainActivity h){
  if(h.destroyed||!h.ownsSession()||!h.mini.connected()||h.mini.reconnectAddress()==null||get(h)!=null)return;
  String key="otaStageReceipt:"+h.mini.reconnectAddress()+"|"+h.mini.firmwareVersion;
  android.content.SharedPreferences prefs=h.getSharedPreferences("demo",0);
  String message=prefs.getString(key,"");
  if(!message.isEmpty()&&prefs.edit().remove(key).commit())h.otaNotice.preparationProblem(message);
 }
 boolean register(){
  MainActivity h=ui();if(ticket!=null||h==null)return false;
  ticket=UpdateCoordinator.claim(app,role==1?UpdateCoordinator.Kind.LAMP_STAGE:UpdateCoordinator.Kind.BUTTON_STAGE,this,null,address,role==1?recoveryRelease:requestedButtonRelease);
  if(ticket!=null)app.getSharedPreferences("demo",0).edit().remove("otaStageReceipt:"+connectionKey).apply();
  return ticket!=null;
 }
 private WeakReference<MainActivity> screen;
 final Context app;
 final MiniBle mini;
 final SessionRepository repository;
 final Handler work=new Handler(Looper.getMainLooper());
 final int role;final String connectionKey,address;
 boolean retained(){return repository.ownsStage(ticket);}
 MainActivity ui(){MainActivity h=screen.get();return h!=null&&!h.destroyed&&h.ownsSession()?h:null;}
 boolean foreground(){MainActivity h=ui();return h!=null&&h.foreground;}
 long now(){return SystemClock.elapsedRealtime();}
 boolean idleNow(){
  ControllerSnapshot snapshot=repository.stageSnapshot(ticket);
  if(snapshot!=null)return snapshot.idleForUpdate();
  MainActivity h=ui();return h!=null&&idle(h);
 }
 boolean promote(){
  if(retained())return true;
  MainActivity h=ui();
  if(h==null||!confirmed||permissionPending||!hasPermission()||!repository.pinStage(h.updateSessionLease(),ticket))return false;
  ConnectionService.start(h);work.postDelayed(lifecycleCheck,1000);return true;
 }
 final Runnable lifecycleCheck=new Runnable(){public void run(){
  if(!current())return;
  if(mini.userDetached){stopPreparation("Підключення припинено користувачем");return;}
  if(now()>=operationUntil){stopPreparation("Час підготовки вичерпано. Перевірте стан лампи.");return;}
  work.postDelayed(this,1000);
 }};
 final long operationUntil=SystemClock.elapsedRealtime()+10*60*1000L;
 final int recoveryRelease;
 final String planId;
 int requestedButtonRelease;
 boolean automaticCache,handingOffFirmware,quiet;
 AlertDialog dialog;TextView label,hotspotStatus;ExpressiveProgress progress;FirmwareBleLink link;
 WifiManager.LocalOnlyHotspotReservation reservation;
 volatile boolean closed=false;boolean ownsMetadata=false;boolean commandBusy=false,started=false,sending=false,permissionPending=false,launchIssued=false,confirmed=false,hotspotPending=false;
 String stageText="Готуємо оновлення…";
 int recoveryAttempts=0,launchRetries=0,percent=0;int lastOp=0,confirmedMeta=0;long bleReadyUntil=0;
 long busySince=0;int busyOp=0,busyReason=-1;
 volatile Socket socket;Thread network;
 final Object flowLock=new Object();boolean flashReady=false;volatile long acknowledgedBytes=0;
 static final int TCP_BUFFER=8192;
 static final int TCP_CHUNK=4096;
 static final int TCP_BYTES_PER_SECOND=20480;
 long transferStart=0;
 volatile long sentBytes=0;
 long lastDebugPoll=0;
 void debug(String msg){if(Looper.myLooper()==Looper.getMainLooper())mini.otaDebug("role="+role+" "+msg);else work.post(()->mini.otaDebug("role="+role+" "+msg));}

 boolean tcpVerified=false,buttonCacheSatisfied=false,importedFile=false;long resumeNextConnect=0;
 void flashProgress(long bytes){
  synchronized(flowLock){flashReady=true;acknowledgedBytes=Math.max(acknowledgedBytes,bytes);flowLock.notifyAll();}
 }
 boolean awaitFlashReady()throws IOException,InterruptedException{
  long until=android.os.SystemClock.elapsedRealtime()+18000;
  synchronized(flowLock){
   while(!closed&&!flashReady){
    long left=until-android.os.SystemClock.elapsedRealtime();
    if(left<=0)throw new IOException("Лампа не підтвердила готовність резервного розділу");
    flowLock.wait(Math.min(left,500));
   }
   return !closed;
  }
 }
SignedFirmwareFile file;byte[] config,token;int installed,at,cachedButtonRelease;
 LocalWifiUpdater(MainActivity h){this(h,1);}
 LocalWifiUpdater(MainActivity h,int role){this(h,role,0);}
 LocalWifiUpdater(MainActivity h,int role,int recovery){recoveryRelease=recovery;planId=h.otaNotice.manual.phase==(role==1?ManualUpdatePlan.LAMP_DOWNLOAD:ManualUpdatePlan.BUTTON_DOWNLOAD)?h.otaNotice.manual.planId:"";requestedButtonRelease=role==2?h.otaNotice.manual.requestedButtonRelease():0;screen=new WeakReference<>(h);app=h.getApplicationContext();mini=h.mini;repository=h.updateSessionLease().repository;this.role=role;installed=PhoneOtaCatalog.installed(h.mini.firmwareVersion);address=h.mini.reconnectAddress();connectionKey=address+"|"+h.mini.firmwareVersion;}
 boolean independentTcp(){return installed>=2160018;}
 byte[] image(){return role==1?file.lamp:file.button;}
 boolean sameController(){return !mini.userDetached&&mini.connected()&&connectionKey.equals(mini.reconnectAddress()+"|"+mini.firmwareVersion);}
 static boolean supported(MainActivity h){return Build.VERSION.SDK_INT>=26&&PhoneOtaCatalog.installed(h.mini.firmwareVersion)>0;}
 static boolean idle(MainActivity h){return h.controllerLampMode||h.game.phase==Game.READING||h.game.phase==Game.DONE||h.game.phase==Game.GAME_OVER;}
 static void start(MainActivity h){start(h,1,0,false);}
 static void startRecovery(MainActivity h,int release){start(h,1,release);}
 static void startButtonCache(MainActivity h){h.otaNotice.suspendedPreparationKey="";start(h,2,0,false);}
 static void startAutomaticButtonCache(MainActivity h){start(h,2,0,true);}
 static boolean permissionGranted(MainActivity h){String p=Build.VERSION.SDK_INT>=33?Manifest.permission.NEARBY_WIFI_DEVICES:Manifest.permission.ACCESS_FINE_LOCATION;return h.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}

 static void start(MainActivity h,int role,int recovery){start(h,role,recovery,false);}
 static void startFile(MainActivity h,int role,SignedFirmwareFile file){
  String problem=SignedFirmwareUploader.fileProblem(h);
  if(problem!=null){fileRejected(h,problem);return;}
  if(!h.foreground||UpdateLane.operationsBusy(h)||h.otaNotice.manual.active()){h.toast("Дочекайтеся завершення поточного оновлення");return;}
  if(file==null||role!=1&&role!=2){h.toast("Некоректний пакет оновлення");return;}
  try{file.verifyServerSignature();}catch(Exception e){fileRejected(h,"Підпис пакета не підтверджено");return;}
  int release=SignedFirmwareFile.word(file.envelope,12),installed=PhoneOtaCatalog.installed(h.mini.firmwareVersion);
  if(release<=0||role==1&&release<=installed){fileRejected(h,"Вибраний пакет не новіший за встановлену прошивку лампи");return;}
  if(role==2&&!PhoneOtaCatalog.unified(installed)){h.toast("Ця версія не підтримує оновлення кнопок");return;}
  LocalWifiUpdater u=new LocalWifiUpdater(h,role,role==1?release:0);
  u.importedFile=true;u.file=file;if(role==2)u.requestedButtonRelease=release;
  if(!u.register()){h.toast("Інше оновлення триває");return;}
  h.otaNotice.preparationMessage="";if(role==2)h.otaNotice.buttonPreparationMessage="";
  u.open();u.stage(0,"Перевіряємо готовність лампи до вибраного файлу…");u.preflight(h.now()+20000);
 }
 static void fileRejected(MainActivity h,String why){h.otaNotice.preparationProblem(why);h.toast(why);}
 static void start(MainActivity h,int role,int recovery,boolean automatic){
  if(automatic&&(role==1||!h.otaNotice.automaticButtonPreparationAllowed()))return;
  if(!h.otaNotice.firmwareAllowed()){
   if(!automatic)h.otaNotice.preparationProblem(h.otaNotice.appRequired()?"Спочатку оновіть застосунок.":"Спочатку перевірте версію застосунку.");
   return;
  }
  if(!h.foreground||!h.mini.connected()||UpdateLane.operationsBusy(h)){
   if(!automatic)h.otaNotice.preparationProblem("Інше оновлення триває або лампу не підключено.");
   return;
  }
  if(!supported(h)){h.toast("Для оновлення через Wi-Fi спочатку оновіть лампу через USB.");return;}
  if(!idle(h)){if(!automatic)h.otaNotice.preparationProblem("Спочатку завершіть поточне питання");return;}
  if(role==2&&!PhoneOtaCatalog.unified(PhoneOtaCatalog.installed(h.mini.firmwareVersion))){h.toast("Ця версія не підтримує оновлення кнопок");return;}
  LocalWifiUpdater u=new LocalWifiUpdater(h,role,recovery);u.automaticCache=automatic;u.quiet=recovery==0;if(!u.register()){h.otaNotice.preparationProblem("Інше оновлення триває.");return;}if(role==1){h.otaNotice.preparationMessage="";u.stage(0,"Перевіряємо готовність лампи…");}if(role==2)h.otaNotice.buttonPreparationMessage="";if(!u.quiet)u.open();u.preflight(h.now()+20000);
 }
 void preflight(final long until){
  if(!current())return;
  if(!foreground()||!sameController()||mini.userDetached||now()>=until){finish("Не вдалося перевірити стан лампи. Повторіть підключення.");return;}
  link=FirmwareBleLink.acquire(mini,new FirmwareBleLink.Failure(){public void failed(String why){finish(why);}},false);
  if(link==null){work.postDelayed(new Runnable(){public void run(){preflight(until);}},200);return;}
  final FirmwareBleLink active=link;byte[] hello=new byte[4];FirmwareFile.word(hello,0,active.nonce);
  active.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] ignored){
   active.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] s){
    if(role==2&&PhoneOtaCatalog.independentButtons(installed)&&(s[4]&255)==0){
     active.exchange(25,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] cached){
      if((cached[4]&255)!=0){active.release();link=null;finish("Не вдалося прочитати версію збережених кнопок");return;}
      cachedButtonRelease=FirmwareFile.word(cached,9);preflightResult(active,s);
     }});return;
    }
    preflightResult(active,s);
   }});
  }});
 }
 void preflightResult(FirmwareBleLink active,byte[] s){
    active.release();link=null;if(!current())return;
    int mode=(s[5]&255)-16,flags=s[6]&255;
    if(mode==8||mode==10){finish("Потрібно відновити стан лампи перед оновленням.");MainActivity host=ui();if(host!=null){if(!quiet&&ui()!=null)ManagedUpdateScreen.show(ui());else if(host.softwareUpdates!=null){host.softwareUpdates.mode=SoftwareUpdateScreen.RECOVER;host.softwareUpdates.render();}}return;}
    if((s[4]&255)!=0){finish("Не вдалося перевірити стан оновлення");return;}
    if(role==2&&mode==3&&(s[13]&255)==1){finish(null);return;}
    if(role==2&&!PhoneOtaCatalog.independentButtons(installed)&&(flags&64)!=0){buttonCacheSatisfied=true;finish(null);return;}
    if((flags&3)!=2||mode==6||mode==7||mode==12||mode==13){finish("Лампа виконує іншу операцію. Повторіть після завершення.");return;}
    confirm();
 }
 static void permission(MainActivity h){
  LocalWifiUpdater u=get(h);if(u!=null&&!u.closed){u.permissionPending=false;if(u.hasPermission())u.download();else {u.defer();u.finish("Дозвіл на локальну мережу не надано");}}
 }
 static void disconnect(MainActivity h){LocalWifiUpdater u=get(h);if(u!=null)u.cancelByUser();}
 static void destroy(MainActivity h){
  LocalWifiUpdater u=UpdateCoordinator.processOwner(h,LocalWifiUpdater.class);
  if(u==null||u.screen.get()!=h)return;
  if(u.retained()){u.detachUi();return;}
  u.finish("Екран закрито. Перевірте стан лампи перед повтором.");
 }
 void detachUi(){
  if(dialog!=null){dialog.setOnCancelListener(null);dialog.dismiss();}
  dialog=null;label=null;progress=null;hotspotStatus=null;screen.clear();
 }
 static void pause(MainActivity h){LocalWifiUpdater u=get(h);if(u!=null&&!u.confirmed&&!u.permissionPending&&!u.hotspotPending)u.finish(null);}
 boolean hasPermission(){String p=Build.VERSION.SDK_INT>=33?Manifest.permission.NEARBY_WIFI_DEVICES:Manifest.permission.ACCESS_FINE_LOCATION;return app.checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
 void open(){
  MainActivity host=ui();if(host==null)return;
  android.widget.LinearLayout panel=new android.widget.LinearLayout(host);
  panel.setOrientation(android.widget.LinearLayout.VERTICAL);panel.setPadding(host.dp(24),host.dp(12),host.dp(24),host.dp(12));
  label=new TextView(host);label.setTextSize(16);panel.addView(label);
  progress=new ExpressiveProgress(host,"Перебіг оновлення");progress.percent(0);
  panel.addView(progress,new android.widget.LinearLayout.LayoutParams(-1,host.dp(20)));
  hotspotStatus=host.text("",13,host.MUTED);hotspotStatus.setPadding(0,host.dp(14),0,0);hotspotStatus.setVisibility(android.view.View.GONE);panel.addView(hotspotStatus);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog)
   .setTitle("Оновлення ПЗ").setView(panel)
   .setNegativeButton("Скасувати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){defer();finish("Оновлення скасовано");}})
   .setOnCancelListener(new DialogInterface.OnCancelListener(){public void onCancel(DialogInterface d){defer();finish("Оновлення скасовано");}}).create();
  stage(0,"Готуємо оновлення…");
  dialog.setCanceledOnTouchOutside(false);
  OtaNotice.center(dialog);dialog.show();

 }
 void stage(int value,String text){percent=Math.max(percent,value);stageText=text;MainActivity host=ui();if(host!=null&&host.softwareUpdates!=null)host.softwareUpdates.render();if(progress!=null)progress.percent(percent);if(label!=null)label.setText(percent+"% · "+text);}
 void defer(){if(role==2)app.getSharedPreferences("demo",0).edit().putBoolean("buttonCacheDeferred:"+connectionKey,true).apply();}
 void confirm(){
  MainActivity host=ui();if(!current()||confirmed||host==null)return;
  if(dialog==null&&!quiet)open();
  confirmed=true;if(role==2)app.getSharedPreferences("demo",0).edit().putBoolean("automaticButtonCacheConsent",true).remove("buttonCacheDeferred:"+connectionKey).apply();if(dialog!=null)dialog.setTitle("Оновлення ПЗ");
  if(!hasPermission()){
   if(automaticCache){finish(null);return;}
   permissionPending=true;stage(percent,"Надайте системний дозвіл на підключення до пристроїв поблизу…");
   host.requestPermissions(Build.VERSION.SDK_INT>=33?new String[]{Manifest.permission.NEARBY_WIFI_DEVICES}:new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},PERMISSION);
  }else download();
 }
 boolean current(){return !closed&&UpdateCoordinator.owns(ticket)&&(retained()||ui()!=null);}
 void download(){
  if(!current()||!confirmed)return;
  MainActivity host=ui();if(host==null||!promote()){finish("Не вдалося зберегти сеанс оновлення");return;}
  if(importedFile){
   if(role==2&&cachedButtonRelease>requestedButtonRelease){finish("На лампі збережено новішу прошивку кнопок. Виберіть відповідний пакет.");return;}
   // The selected package is already bounded, hashed and signature-checked;
   // importing it must not silently replace it with a catalogue download.
   stage(0,"Передаємо перевірений файл із телефону…");hotspot();return;
  }
  stage(0,role==1?"Перевіряємо та зберігаємо файли лампи й кнопок…":"Перевіряємо збережену прошивку кнопок…");
  final int requestedButton=requestedButtonRelease;
  
  network=new Thread(new Runnable(){public void run(){
   Exception last=null;
   for(int i=0;i<3&&!closed;i++)try{
    final SignedFirmwareFile f;
    if(role==2){
     int requested=requestedButton;int target=requested>0?requested:PhoneOtaCatalog.buttonRelease(installed);
     if(cachedButtonRelease>target&&requested>0)throw new IllegalStateException("Збережено новішу прошивку кнопок. Перевірте оновлення.");
     if(cachedButtonRelease>=target){
      work.post(new Runnable(){public void run(){if(current()){buttonCacheSatisfied=true;finish(null);}}});return;
     }
     f=PhoneOtaCatalog.bundleFor(app,target);
    }
    else{int latest=recoveryRelease>0?recoveryRelease:PhoneOtaCatalog.latest();if(latest<=installed)throw new IllegalStateException("У вас актуальна версія.");f=PhoneOtaCatalog.bundleFor(app,latest);if(SignedFirmwareFile.word(f.envelope,12)<=installed)throw new IllegalStateException("Новішого випуску немає");}
    work.post(new Runnable(){public void run(){if(current()){file=f;hotspot();}}});return;
   }catch(Exception e){last=e;if(e instanceof IllegalStateException||e instanceof SecurityException||e instanceof IllegalArgumentException)break;try{Thread.sleep(600L*(i+1));}catch(InterruptedException stop){return;}}
   final String why=last==null?"Завантаження не вдалося":last.getMessage();work.post(new Runnable(){public void run(){if(current())finish(why);}});
  }},"br-local-download");network.start();
 }
 final Runnable deadline=new Runnable(){public void run(){if(current())stopPreparation(tcpVerified?"BIN перевірено лампою. Підключіться для перевірки стану та встановлення.":"Час очікування вичерпано · "+stageText);}};
 boolean reconnectController(){
  MainActivity h=ui();
  return repository.reconnectUpdate(h==null?null:h.updateSessionLease(),ticket,mini,address);
 }
 void stopPreparation(String why){
  MainActivity host=ui();if(host!=null)host.otaNotice.suspendPreparation(connectionKey);
  defer();
  // If a command is in flight, its delivery is uncertain. Do not send a
  // second command on the same lane. Reconnect only to clear the ATT owner.
  FirmwareBleLink active=link;boolean uncertain=active!=null&&(commandBusy||active.awaitRead||active.awaitWrite);
  if(uncertain)ownsMetadata=false;
  int generation=mini.connectionGeneration;
  finish(why);
  if(uncertain)repository.retireUncertainExchange(mini,active.session,generation);
 }
 void cancelByUser(){stopPreparation("Підготовку скасовано. Можна повторити вручну.");}

 // An open (even finished) game keeps the lamp busy for OTA. Say so before
 // a hotspot is created instead of retrying a START the lamp must refuse.
 static final String GAME_OPEN="Почалася гра, тому лампа не оновилася. Натисніть «Оновити» ще раз: застосунок сам завершить гру.";
 static final String GAME_STUCK="Спочатку відкрийте «Гра» й завершіть незакриту гру. Потім повторіть оновлення.";
 String gameOpenText(){MainActivity h=ui();return h==null||h.gameHub.scenario()?GAME_OPEN:GAME_STUCK;}
 boolean gameOpen(){
  MainActivity h=ui();if(h==null||h.controllerLampMode)return false;
  TeamRosterState.Owner owner=h.gameHub.owner();
  return owner.scenario()||owner==TeamRosterState.Owner.TOURNAMENT||owner==TeamRosterState.Owner.RECOVERY_BLOCKED;
 }
 void hotspot(){
  if(current()&&(gameOpen()||!idleNow())){debug("blocked_before_hotspot gameOpen="+gameOpen()+" idle="+idleNow());finish(gameOpen()?gameOpenText():GAME_OPEN);return;}
  if(!current()||(!foreground()&&!confirmed)||!idleNow()||!sameController()){finish("Лампа не готова до оновлення");return;}
  debug("hotspot_start installed="+installed+" target="+SignedFirmwareFile.word(file.envelope,12)+" bytes="+image().length);
  stage(20,"Створюємо тимчасову точку Wi-Fi…");hotspotPending=true;
  work.postDelayed(deadline,25000);
  WifiManager wifi=(WifiManager)app.getSystemService(Context.WIFI_SERVICE);
  if(wifi==null){finish("Wi-Fi недоступний");return;}
  try{wifi.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback(){
   @Override public void onStarted(WifiManager.LocalOnlyHotspotReservation r){
    if(!current()){r.close();return;}hotspotPending=false;reservation=r;work.removeCallbacks(deadline);debug("hotspot_started");
    try{
     String ssid,password;
     if(Build.VERSION.SDK_INT>=30){SoftApConfiguration c=r.getSoftApConfiguration();ssid=c.getSsid();password=c.getPassphrase();}
     else{WifiConfiguration c=r.getWifiConfiguration();if(c==null)throw new IllegalStateException("Непідтримувана точка Wi-Fi");ssid=c.SSID;password=c.preSharedKey;}
     token=new byte[16];new SecureRandom().nextBytes(token);config=encodeConfig(ssid,password,token);if(hotspotStatus!=null){hotspotStatus.setText("Точку Wi-Fi створено: "+ssid+"\nОчікуємо підключення лампи");hotspotStatus.setVisibility(android.view.View.VISIBLE);}waitForBle();
    }catch(Exception e){finish("Не вдалося створити захищену мережу: "+e.getMessage());}
   }
   @Override public void onFailed(int reason){debug("hotspot_failed code="+reason);if(current())finish("Тимчасова точка недоступна (код "+reason+"). Вимкніть іншу активну точку доступу й повторіть.");}
   @Override public void onStopped(){debug("hotspot_stopped verified="+tcpVerified);if(current()&&!tcpVerified)finish("Тимчасову точку Wi-Fi зупинено");}
  },work);}catch(Exception e){finish("Не вдалося запустити локальну мережу: "+e.getMessage());}
 }
 static byte[] encodeConfig(String ssid,String password,byte[] token){
  if(ssid==null||password==null||token==null||token.length!=16)throw new IllegalArgumentException("Немає захищених параметрів Wi-Fi");
  byte[] a=ssid.getBytes(StandardCharsets.UTF_8),b=password.getBytes(StandardCharsets.UTF_8);
  if(a.length<1||a.length>32||b.length<8||b.length>63||ssid.indexOf(0)>=0||password.indexOf(0)>=0)throw new IllegalArgumentException("Непідтримувані параметри Wi-Fi");
  byte[] out=new byte[113];out[0]=(byte)a.length;out[1]=(byte)b.length;System.arraycopy(a,0,out,2,a.length);System.arraycopy(b,0,out,34,b.length);System.arraycopy(token,0,out,97,16);return out;
 }
 // LocalOnlyHotspot creation may temporarily disturb a previously healthy
 // Android GATT link. Wait for a stable, fully hydrated lane before writing.
 void waitForBle(){
  if(!current())return;
  if(address==null){finish("Адреса лампи невідома");return;}
  stage(24,"Очікуємо стабільне з’єднання Bluetooth…");
  if(!mini.connected()&&!mini.active())reconnectController();
  bleReadyUntil=android.os.SystemClock.elapsedRealtime()+45000;
  work.removeCallbacks(bleReady);
  work.postDelayed(bleReady,1800);
 }
 final Runnable bleReady=new Runnable(){public void run(){
  if(!current())return;
  if(!idleNow()){finish("Оновлення зупинено");return;}
  long now=android.os.SystemClock.elapsedRealtime();
  if(now>=bleReadyUntil){
   String reason=!mini.connected()?"Немає з’єднання з лампою":!sameController()?"Не підтверджено версію лампи":!FirmwareBleLink.available(mini)?"Немає сервісу OTA":"Bluetooth зайнятий поточними командами";
   mini.record("OTA LOCAL wait timeout: "+reason+" busy="+mini.busy+" ack="+mini.awaitingAck+" pending="+mini.pendingChanges());
   finish(reason);return;
  }
  if(!foreground()&&!confirmed&&!mini.connected()){finish("Зв’язок перервано. Підключіться вручну.");return;}
  if(!mini.connected()&&!mini.active())reconnectController();
  if(mini.connected()&&!sameController()){
   // During reconnection the version may not yet be hydrated.
   if(mini.reconnectAddress()!=null&&!address.equals(mini.reconnectAddress())){finish("Підключено іншу лампу");return;}
   if(!mini.firmwareVersion.isEmpty()){finish("Версія лампи змінилася");return;}
  }
  // The game heartbeat reads GATT every second. Requiring a completely
  // idle lane for a full second can starve OTA forever. The hotspot has
  // already settled for 1.8s; take the exclusive lane at the first safe gap.
  boolean ready=sameController()&&FirmwareBleLink.available(mini)&&mini.ota==null&&!mini.busy&&!mini.awaitingAck&&!mini.pendingChanges()&&mini.soundTransfer==null;
  if(ready){begin();return;}
  stage(percent,!mini.connected()?"Відновлюємо з’єднання з лампою…":
   !sameController()?"Очікуємо дані про версію лампи…":
   !FirmwareBleLink.available(mini)?"Очікуємо сервіс оновлення Bluetooth…":
   "Очікуємо завершення поточних команд Bluetooth…");
  work.postDelayed(this,100);
 }};
 void recoverBle(String why){
  if(!current())return;
  commandBusy=false;link=null;ownsMetadata=false;
  // Never repeat an ambiguous START or write an image to another controller.
  // All pre-START data are metadata; disconnect invalidates the old BLE owner.
  if(launchIssued||started||sending){
   if(mini.userDetached){stopPreparation("Підключення припинено користувачем");return;}
   if(tcpVerified&&role==2){finish(null);return;}
   stage(percent,tcpVerified?"BIN перевірено · відновлюємо Bluetooth":"Bluetooth перервано · Wi-Fi не зупиняємо");
   work.removeCallbacks(poll);work.removeCallbacks(resumeStatus);
   work.postDelayed(resumeStatus,800);return;
  }
  if(reservation==null||address==null||(!foreground()&&!confirmed)||!idleNow()||recoveryAttempts>=1){stopPreparation(why);return;}
  recoveryAttempts++;
  mini.record("OTA LOCAL recovery before START attempt="+recoveryAttempts);
  stage(percent,"Відновлюємо Bluetooth · "+recoveryAttempts+"/1…");
  work.removeCallbacks(bleReady);
  work.postDelayed(new Runnable(){public void run(){
   if(!current())return;
   if((!foreground()&&!confirmed)||!idleNow()){finish("Оновлення зупинено");return;}
   reconnectController();waitForBle();
  }},1200);
 }
 final Runnable resumeStatus=new Runnable(){public void run(){
  if(!current())return;
  if(mini.userDetached){stopPreparation("Підключення припинено користувачем");return;}
  if(!foreground()&&!confirmed&&!sameController()){work.postDelayed(this,1000);return;}
  if(!sameController()){
   if(mini.connected()&&mini.reconnectAddress()!=null&&!address.equals(mini.reconnectAddress())){stopPreparation("Підключено іншу лампу");return;}
   if(mini.connected()&&address.equals(mini.reconnectAddress())&&!mini.firmwareVersion.isEmpty()){stopPreparation("Версія лампи змінилася");return;}
   if(!mini.active()&&address!=null&&now()>=resumeNextConnect){resumeNextConnect=now()+5000;reconnectController();}
   work.postDelayed(this,500);return;
  }
  link=FirmwareBleLink.acquire(mini,new FirmwareBleLink.Failure(){public void failed(String why){recoverBle(why);}},false);
  if(link==null){work.postDelayed(this,500);return;}
  link.exchangeTimeoutMs=12000;
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,link.nonce);
  link.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] status){if(current())poll.run();}});
 }};
 void begin(){
  if(!current()||(!foreground()&&!confirmed)||!idleNow()||!sameController()){finish("Лампа не готова");return;}
  link=FirmwareBleLink.acquire(mini,new FirmwareBleLink.Failure(){public void failed(String why){recoverBle(why);}},true);
  if(link==null){work.postDelayed(bleReady,100);return;}
  work.removeCallbacks(deadline);
  work.postDelayed(deadline,65000);
  link.exchangeTimeoutMs=12000;confirmedMeta=0;
  stage(28,"Bluetooth: початок сеансу OTA…");
  if(mini.negotiatedMtu>23){link.mtu=Math.min(247,mini.negotiatedMtu);sendMetadata();}
  else link.mtu(new Runnable(){public void run(){if(current())sendMetadata();}});
 }
 void sendMetadata(){
  if(!current()||link==null||!link.active)return;
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,link.nonce);
  // Keep the existing tested <=132 byte frame cap. ATT fallback remains 16 bytes.
  send(16,hello,new Runnable(){public void run(){send(38,new byte[]{(byte)role},new Runnable(){public void run(){at=0;chunks(33,file.envelope,new Runnable(){public void run(){at=0;chunks(39,config,new Runnable(){public void run(){launchIssued=true;stage(33,"Очікуємо запуск Wi-Fi на лампі…");send(40,new byte[0],new Runnable(){public void run(){started=true;link.restorePriority();work.removeCallbacks(deadline);work.postDelayed(deadline,240000);Arrays.fill(config,(byte)0);poll.run();}});}});}});}});}});
 }
 void chunks(final int op,final byte[] data,final Runnable done){
  if(at==data.length){done.run();return;}
  final int end=Math.min(at+link.chunk(),data.length);
  byte[] b=Arrays.copyOfRange(data,at,end);
  send(op,b,new Runnable(){public void run(){
   at=end;
   confirmedMeta+=b.length;int total=file.envelope.length+config.length;
   stage(28+Math.min(4,confirmedMeta*4/total),"Bluetooth: "+confirmedMeta+" / "+total+" байт підтверджено");
   chunks(op,data,done);
  }});
 }
 void send(final int op,final byte[] data,final Runnable done){
  if(!current()||link==null||!link.active)return;lastOp=op;commandBusy=true;
  link.exchange(op,data,new FirmwareBleLink.Reply(){public void received(byte[] s){
   commandBusy=false;if(!current())return;int e=s[4]&255;
   // Only an explicit rejected command may be repeated. A lost START
   // acknowledgement is ambiguous and must never cause an automatic restart.
   if(e==11&&(op==38||op==40)){
    long now=android.os.SystemClock.elapsedRealtime();
    if(busySince==0||busyOp!=op){busySince=now;busyOp=op;}
    int mode=(s[5]&255)-16,flags=s[6]&255,reason=s[19]&255;
    if(reason!=busyReason){busyReason=reason;debug("busy op="+op+" state="+mode+" flags="+flags+" reason="+reason+" error="+(s[7]&255));}
    // Firmware 2160066+ names the cause in byte 19 (60..64). Older lamps send 0.
    if(reason==60){finish(GAME_OPEN);return;}
    if(reason==61){finish("Лампою керує програма на комп’ютері. Закрийте пульт на комп’ютері й повторіть оновлення.");return;}
    String why=mode==8||mode==10||reason==64?"Спочатку завершіть попереднє встановлення":
      mode==6?"Лампа оновлює кнопку":
      (flags&1)!=0?"Лампа виконує попередню перевірку або завантаження":
      (flags&2)==0?"Лампа ще не готова до оновлення":
      reason==62?"Лампа підключається до Wi-Fi":
      reason==63?"Лампа завершує попереднє передавання":
      "Лампа зайнята іншою операцією";
    stage(percent,why+"…");
    // Without a named, temporary cause the refusal will not clear by itself:
    // stop after 20 s with the actions that do clear it.
    long limit=reason==62||reason==63||mode==6||(flags&1)!=0?60000:20000;
    if(mode==8||mode==10||now-busySince>=limit){
      boolean stuck=reason!=62&&reason!=63&&reason!=64&&mode!=6&&(flags&1)==0&&(flags&2)!=0;
      if(mode==8||mode==10){finish(null);if(!quiet&&ui()!=null)ManagedUpdateScreen.show(ui());}
      else finish(stuck?"Лампа не дозволяє почати оновлення. Завершіть і закрийте гру, перезапустіть лампу й повторіть.":why+". Повторіть після завершення поточної операції.");
      return;
    }
    // The existing firmware accepts another sequence after a definitive
    // busy response; no cancellation of another task or activation.
    work.postDelayed(new Runnable(){public void run(){
     if(!current())return;
     if((!foreground()&&!confirmed)||!idleNow()||!sameController()){finish("Лампа не готова до оновлення");return;}
     send(op,data,done);
    }},1800);
    return;
   }
   // Firmware 0.2.16 (11) returns 5 for an open metadata transaction.
   // A fresh GATT owner expires that transaction without touching flash.
   if(op==38&&e==5&&(s[6]&128)!=0&&(s[5]&255)==17){
    link.release();
    recoverBle("Лампа ще очікує завершення попередньої підготовки (код 5). Перепідключіть лампу й повторіть оновлення.");
    return;
   }
   if(op==40&&e==3&&(s[5]&255)==21&&(s[7]&255)==2){
    ownsMetadata=false;
    if(launchRetries++==0){
     launchIssued=false;
     link.release();link=null;
     stage(28,"Лампа не запустила передавання. Повторюємо підготовку…");
     work.postDelayed(new Runnable(){public void run(){if(current())waitForBle();}},1800);
    }else finish("Лампа не змогла запустити оновлення. Перезапустіть лампу і повторіть. Якщо помилка повториться, оновіть через USB.");
    return;
   }
   if(op==40&&e==6){
    int detail=s[7]&255;
    String why=detail==24||detail==25||detail==37||detail==38?ManagedUpdateScreen.errorText(detail):
      "Лампа відхилила пакет OTA: перевірте підпис, новизну випуску та відповідність BIN лампи підписаному комплекту (код 6).";
    stopPreparation(why);return;
   }
   if(e==5&&(op==38||op==33||op==39||op==40)){
    stopPreparation("Лампа відхилила підготовку (код 5). Перепідключіть лампу й повторіть у розділі «Оновлення».");
    return;
   }
   if(e!=0){stopPreparation("Лампа відхилила команду "+op+" (код "+e+")");return;}
   // ManagedOta reports the received envelope length at byte 9. Op 39
   // still reports that length, not a Wi-Fi cursor. Never send credentials
   // after an inconsistent envelope ACK, even with a matching nonce/sequence.
   if(op==33&&FirmwareFile.word(s,9)!=at+data.length){
    stopPreparation("Лампа не підтвердила обсяг отриманих даних. Перепідключіть лампу й повторіть оновлення.");
    return;
   }
   if(op==38)ownsMetadata=true;
   busySince=0;busyOp=0;busyReason=-1;done.run();
  }});
 }
 final Runnable poll=new Runnable(){public void run(){
  if(!current()||link==null||!link.active)return;
  if(!idleNow()){finish("Оновлення зупинено: розпочато питання");return;}
  commandBusy=true;link.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] s){
   commandBusy=false;if(!current())return;
   int state=(s[5]&255)-16;
   // Offset 9 is an IP address while waiting for TCP, and a token for checkpoints.
   if(sending&&state==5&&(s[4]&255)==0){
    long written=FirmwareFile.word(s,9)&0xffffffffL;
    if(written<=image().length)acknowledgedBytes=Math.max(acknowledgedBytes,written);
   }
   long debugNow=now();if(debugNow-lastDebugPoll>=2000||(s[4]&255)!=0||state==5){lastDebugPoll=debugNow;debug("controller state="+state+" status="+(s[4]&255)+" error="+(s[7]&255)+" confirmed="+acknowledgedBytes+" sent="+sentBytes+" mtu="+mini.negotiatedMtu);}

   if(!started&&(state==12||state==13||state==2)){started=true;work.removeCallbacks(deadline);work.postDelayed(deadline,240000);}
   if((s[4]&255)!=0||state==5){
    int error=s[7]&255;
    MainActivity host=ui();if(host!=null&&(error==26||error==23||error==39)){host.otaNotice.nextPrepare=Long.MAX_VALUE;host.otaNotice.nextButtonCacheCheck=Long.MAX_VALUE;}
    String message=ManagedUpdateScreen.errorText(error);
    if(error==23)message+="\nЛампа підтвердила "+acknowledgedBytes+" байт із "+image().length+".";
    if(error==26&&sending&&acknowledgedBytes==image().length)
     message="Лампа отримала весь файл, але завершення OTA не вдалося (код 26). Перезапустіть лампу. Якщо помилка повториться, потрібна USB-діагностика.";
    else if(error==26)message+="\nПерезапустіть лампу. Якщо помилка повториться, потрібна USB-діагностика.";
    // A terminal controller failure has already run cleanup. Do not
    // issue another discard or hide the actual result with a socket close.
    if(state==5&&(s[4]&255)==0)ownsMetadata=false;
    finish(message);return;
   }
   if((state==3||role==2&&state==6)&&(role==2?(s[6]&64)!=0||state==3&&(s[13]&255)==2:(s[13]&255)==1)){int seq=SignedFirmwareFile.word(file.envelope,12);handingOffFirmware=role==1;if(role==2)buttonCacheSatisfied=true;finish(null);return;}
   if(state==12)stage(34,"Лампа підключається до тимчасової мережі…");
   else if(state==13&&!sending){if(hotspotStatus!=null)hotspotStatus.setText("Лампа підключилася до локальної мережі");sending=true;push(new byte[]{s[9],s[10],s[11],s[12]});}
   else if(state==2){long bytes=FirmwareFile.word(s,9)&0xffffffffL;flashProgress(bytes);long now=android.os.SystemClock.elapsedRealtime();if(transferStart==0)transferStart=now;
    long speed=bytes*1000/Math.max(1,now-transferStart)/1024;
    stage(38+(int)Math.min(52,bytes*52/image().length),"Передавання по Wi-Fi · BIN "+Math.min(100,bytes*100/image().length)+"% · "+bytes+" / "+image().length+" байт"+(now-transferStart>=2000?" · "+speed+" КіБ/с":""));}
   if(state!=2&&state!=12&&state!=13&&state!=1&&state!=6){finish("Лампа не підтвердила активний сеанс OTA");return;}
   // The lamp can spend 25 seconds joining Wi-Fi on the shared radio.
   // Only STATUS gets this grace period. START is never replayed.
   link.exchangeTimeoutMs=state==12?28000:12000;
   work.postDelayed(poll,state==12?1500:state==2?1200:350);
  }});
 }};
 static int tcpResponse(InputStream in,int expected)throws IOException{
  int marker=in.read(),code=in.read();
  if(marker==0xa6&&code>0)return code;
  if(marker!=expected||code<0)throw new IOException("Немає підтвердження TCP від лампи");
  return code;
 }
 void tcpFinished(){
  if(!current())return;
  tcpVerified=true;if(role==2)buttonCacheSatisfied=true;stage(90,"BIN записано та перевірено лампою");
  if(role==2&&link==null){finish(null);return;}
  if(reservation!=null){reservation.close();reservation=null;}
 }
 void push(final byte[] ip){
  stage(38,"Очікуємо готовність резервного розділу…");
  network=new Thread(new Runnable(){public void run(){
   try{
    InetAddress addr=InetAddress.getByAddress(ip);if(!addr.isSiteLocalAddress()||addr.isLoopbackAddress())throw new IOException("Некоректна локальна адреса");
    Socket s=ArenaOperatorLan.socket(addr);socket=s;if(closed){s.close();return;}
    s.setSendBufferSize(TCP_BUFFER);debug("tcp_connect_start requestedBuffer="+TCP_BUFFER);s.connect(new InetSocketAddress(addr,48743),10000);s.setTcpNoDelay(true);debug("tcp_connected sendBuffer="+s.getSendBufferSize()+" receiveBuffer="+s.getReceiveBufferSize());
    OutputStream out=s.getOutputStream();out.write(token);out.flush();
    // Wait for actual flash readiness once. TCP receive-window backpressure
    // regulates the stream thereafter. Limit sender bursts as well; BLE
    // status remains telemetry so a transient GATT outage cannot deadlock TCP.
    if(independentTcp()){
     s.setSoTimeout(30000);int error=tcpResponse(s.getInputStream(),0xa5);
     debug("tcp_ready code="+error);if(error!=0)throw new IOException(ManagedUpdateScreen.errorText(error));
    }else if(!awaitFlashReady())return;
    byte[] payload=image();
    long lastReport=SystemClock.elapsedRealtime(),lastBytes=0;
    debug("tcp_pacing chunk="+TCP_CHUNK+" rate="+TCP_BYTES_PER_SECOND);
    for(int a=0;a<payload.length&&!closed;){
     int n=Math.min(TCP_CHUNK,payload.length-a);long begin=SystemClock.elapsedRealtime();out.write(payload,a,n);a+=n;sentBytes=a;long end=SystemClock.elapsedRealtime();
     if(a<payload.length){long wait=OtaSendPacing.delayMs(n,end-begin,TCP_BYTES_PER_SECOND);if(wait>0)Thread.sleep(wait);}
     if(end-lastReport>=2000||a==payload.length){debug("tcp_write bytes="+a+"/"+payload.length+" KiBps="+((a-lastBytes)*1000/Math.max(1,end-lastReport)/1024)+" lastWriteMs="+(end-begin));lastReport=end;lastBytes=a;}
    }
    if(closed)return;
    out.flush();
    if(independentTcp()){
     s.setSoTimeout(45000);debug("tcp_wait_final sent="+sentBytes);int error=tcpResponse(s.getInputStream(),0xa6);debug("tcp_final code="+error);
     if(error!=0)throw new IOException(ManagedUpdateScreen.errorText(error));
     work.post(new Runnable(){public void run(){tcpFinished();}});return;
    }
    s.shutdownOutput();
    // Keep the legacy socket alive until the final BLE verification or cleanup.
    synchronized(flowLock){while(!closed)flowLock.wait(500);}

   }catch(final Exception e){if(closed)return;debug("tcp_failure type="+e.getClass().getSimpleName()+" sent="+sentBytes+" confirmed="+acknowledgedBytes);work.post(new Runnable(){public void run(){if(current()){String why=e.getMessage();stage(percent,"Передавання перервано; перевіряємо стан лампи…");work.postDelayed(new Runnable(){public void run(){if(current())finish("Локальне Wi-Fi: "+why);}},2500);}}});}
   finally{Socket s=socket;if(s!=null)try{s.close();}catch(IOException ignored){}}
  }},"br-local-image");network.start();
 }
 void finish(String why){
  if(closed)return;
  mini.diag(DiagnosticJournal.OTA,file==null?0:SignedFirmwareFile.word(file.envelope,12),role,why==null?0:1,(int)acknowledgedBytes);
  debug("finish failed="+(why!=null)+" sent="+sentBytes+" confirmed="+acknowledgedBytes+" tcpVerified="+tcpVerified);
  MainActivity host=ui();boolean own=UpdateCoordinator.owns(ticket);boolean pinned=retained();
  closed=true;synchronized(flowLock){flowLock.notifyAll();}
  hotspotPending=false;work.removeCallbacksAndMessages(null);
  if(network!=null)network.interrupt();
  Socket s=socket;if(s!=null)try{s.close();}catch(IOException ignored){}
  if(reservation!=null){reservation.close();reservation=null;}
  if(link!=null){final FirmwareBleLink l=link;link=null;
   if(own&&why!=null&&ownsMetadata&&l.active&&!commandBusy&&sameController()){
    l.exchange(started?21:37,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] ignored){l.release();}});
   }else l.release();
  }
  if(config!=null)Arrays.fill(config,(byte)0);if(token!=null)Arrays.fill(token,(byte)0);
  repository.unpinStage(ticket);UpdateCoordinator.release(ticket);
  if(dialog!=null)dialog.dismiss();dialog=null;label=null;progress=null;hotspotStatus=null;
  if(!own)return;
  int release=file==null?cachedButtonRelease:SignedFirmwareFile.word(file.envelope,12);
  if(host!=null){
   if(role==1){
    if(handingOffFirmware&&why==null)host.otaNotice.firmwarePrepared(connectionKey,release,false);
    else{host.otaNotice.firmwareCancelled(false);host.otaNotice.suspendPreparation(connectionKey);host.otaNotice.preparationProblem(why==null?"Підготовку зупинено. Повторіть.":why);}
   }else{
    host.otaNotice.buttonPreparationMessage=why==null?"":why;
    if(why!=null){host.otaNotice.suspendPreparation(connectionKey);if(!automaticCache)host.toast(why);}
    if(buttonCacheSatisfied)host.otaNotice.buttonCacheCompleted(installed);

   }
   host.otaNotice.manual.stageResult(planId,address,role,role==1?recoveryRelease:requestedButtonRelease,release,why==null&&(role==1?handingOffFirmware:buttonCacheSatisfied),why);
   if(host.softwareUpdates!=null)host.softwareUpdates.render();
  }else if(pinned){
   // No Activity owns this result: keep only a diagnostic receipt, never
   // recreate an activation command or replay the old UI's manual plan.
   app.getSharedPreferences("demo",0).edit().putString("otaStageReceipt:"+connectionKey,
      (why==null?"Підготовку завершено. Перевірте стан лампи перед встановленням.":why)).apply();
  }
  if(host==null&&pinned){ManualUpdatePlan.detachedStageResult(app,planId,address,role,role==1?recoveryRelease:requestedButtonRelease);repository.finishDetachedUpdate();}
  if(host==null||!host.foreground){repository.pauseAfterUpdate(host==null?null:host.updateSessionLease(),mini);if((host==null||!mini.connected())&&!AppInstaller.needsService())app.stopService(new Intent(app,ConnectionService.class));}
  else if(pinned)repository.refreshAfterStage();
  if(importedFile&&why==null&&host!=null&&host.foreground&&(role==1?handingOffFirmware:buttonCacheSatisfied))showImportedResult(host,release);
  else if(importedFile&&why!=null&&host!=null&&host.foreground)new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Передавання зупинено").setMessage(why).setPositiveButton("Зрозуміло",null).show();
 }
 void showImportedResult(final MainActivity host,final int release){
  final boolean lamp=role==1;
  new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lamp?"Прошивку підготовлено":"Прошивку кнопок збережено")
   .setMessage(lamp?"Файл записано та перевірено лампою. Поточна прошивка ще працює; встановлення потребує окремого підтвердження.":"Файл збережено на лампі. У меню оновлень виберіть потрібні кнопки; їхні встановлені версії ще не змінилися.")
   .setNegativeButton("Пізніше",null).setPositiveButton(lamp&&host.otaNotice.firmwareAllowed()?"Встановити та перезапустити":"Відкрити оновлення",(d,w)->{
    if(host.destroyed||!host.foreground||!host.ownsSession()||!sameController()||lamp&&!host.otaNotice.prepared(release)){host.toast("Лампа змінилася. Перевірте стан оновлення.");return;}
    if(lamp&&host.otaNotice.firmwareAllowed())ManagedUpdateScreen.showAndInstall(host,release);
    else {SoftwareUpdateScreen.show(host);if(!lamp&&host.softwareUpdates!=null){host.softwareUpdates.cachedButtonRelease=release;host.softwareUpdates.buttonPanel();}}
   }).show();
 }
}
