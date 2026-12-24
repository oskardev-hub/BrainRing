package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.bluetooth.BluetoothGatt;
import android.content.SharedPreferences;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.view.Gravity;

final class OtaNotice {
 static final long CHECK_INTERVAL_MS=60_000L;
 final MainActivity host;ManualUpdatePlan manual;final CheckpointRecovery recovery;
 BluetoothGatt checkedGatt;
 String checkedVersion="";
 long nextCheck,nextButtonCacheCheck,nextPrepare;
 String preparationMessage="",buttonPreparationMessage="";String suspendedPreparationKey="";
 String preparedKey="",restartKey="";int preparedRelease;boolean restartIssued;BluetoothGatt preparedGatt,restartGatt;int restartRelease;
 int epoch,firmware;
 boolean querying,deferred,appCatalogueChecked,firmwareCatalogueChecked;
 AppUpdateCatalog app,afterFirmware,readyApp;
 AlertDialog notice;

 OtaNotice(MainActivity host){this.host=host;manual=new ManualUpdatePlan(host);recovery=new CheckpointRecovery(host);}

 void attachPlan(){manual=ManualUpdatePlan.attach(host);}
 void detachPlan(){manual.detach(host);manual=new ManualUpdatePlan(host);}
 void migratePreferences(SharedPreferences preferences){
  // The old global timer has no release ID. Never apply it to a new offer.
  if(preferences.contains(UpdateReminder.LEGACY))preferences.edit().remove(UpdateReminder.LEGACY).apply();
  if(preferences.getBoolean("buttonCachePromptRemoved432",false))return;
  SharedPreferences.Editor edit=preferences.edit();
  for(String key:preferences.getAll().keySet())
   if(key.startsWith("buttonCacheDeferred:"))edit.remove(key);
  edit.putBoolean("buttonCachePromptRemoved432",true).apply();
 }

 void start(){
  manual.restore();nextCheck=0;
  appCatalogueChecked=false;firmwareCatalogueChecked=false;
  host.handler.removeCallbacks(tick);
  host.handler.post(tick);
 }

 void stop(){
  epoch++;
  deferred=false;
  host.handler.removeCallbacks(tick);
  if(notice!=null){notice.dismiss();notice=null;}
 }

 boolean busy(){
  return host.softwareUpdates!=null||UpdateLane.transferBusy(host);
 }

 BluetoothGatt connection(){
  return host.mini.connected()&&!host.mini.userDetached?host.mini.gatt:null;
 }

 final Runnable tick=new Runnable(){
  public void run(){
   if(host.destroyed||!host.foreground)return;
   host.handler.postDelayed(this,1000);
   AppInstaller.retryRestore(host);
   LocalWifiUpdater.observeReceipt(host);
   ManagedUpdateScreen.observeReceipt(host);
   SignedFirmwareUploader.observeReceipt(host);
   BluetoothGatt gatt=connection();
   reportRestart(gatt);
   String version=gatt==null?"":host.mini.firmwareVersion;
   if(gatt!=checkedGatt||!version.equals(checkedVersion)){
    if(gatt!=null&&PhoneOtaCatalog.installed(version)>0&&
       PhoneOtaCatalog.installed(version)>=host.getSharedPreferences("demo",0).getInt("noticedLamp",Integer.MAX_VALUE))
      UpdateAlerts.clear(host);
    checkedGatt=gatt;
    checkedVersion=version;
    firmware=0;firmwareCatalogueChecked=false;
    nextCheck=0;nextPrepare=0;nextButtonCacheCheck=0;
    nextButtonCacheCheck=host.now()+8000;
    epoch++;
    if(notice!=null&&readyApp==null&&!restartIssued){notice.dismiss();notice=null;}
   }
   if((!busy()||manual.active()&&!manual.laneBusy())&&!querying&&host.now()>=nextCheck)check();
   SoftwareUpdateScreen menu=host.softwareUpdates;
   boolean transferBusy=UpdateLane.transferBusy(host);
   if(manual.active()){manual.tick();return;}
   if(recovery.tick(transferBusy))return;
   if(transferBusy||(notice!=null&&notice.isShowing())||ProductDialog.hasOpen(host)&&menu==null)return;
   if(menu!=null||host.arenaScreen.asking()||!canOfferUpdate())return;
   // Catalogue checks and notices are read-only. No background preparation.
   if(!querying&&!deferred&&appCatalogueChecked&&canRemind())show(false);
  }
 };

 /** An accepted restart is not an installed update: say which version came back. */
 void reportRestart(BluetoothGatt gatt){
  if(!restartIssued||restartRelease<=0||gatt==null||gatt==restartGatt||manual.active())return;
  String address=host.mini.reconnectAddress();
  int installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);
  if(installed<=0||address==null)return;
  int expected=restartRelease;restartRelease=0;restartGatt=null;
  if(!restartKey.startsWith(address+"|"))return;
  restartIssued=false;deferred=false;
  if(installed==expected)host.toast("Лампу оновлено до "+SoftwareUpdateScreen.catalogVersion(installed));
  else{
   preparationProblem("Лампа запустилася з попередньою прошивкою "+installed+". Повторіть встановлення.");
   host.toast("Прошивка лампи не змінилася. Відкрийте «Оновлення» та повторіть.");
  }
 }

 // A routine catalogue result must never cover the live remote, the
 // answer buttons or a recovery decision. Keep the offer (no 24 h snooze)
 // for the chooser or settings, without deferring an explicit update.
 private boolean canOfferUpdate(){
  if(!host.ownsSession()||host.remote.visible())return false;
  if(!host.mini.connected())return !host.localMode&&!host.pendingMiniScan&&!host.mini.active();
  if(host.controllerLampMode)return true;
  TeamRosterState.Owner owner=host.gameHub.owner();
  if(owner.scenario()||owner==TeamRosterState.Owner.TOURNAMENT||
     owner==TeamRosterState.Owner.RECOVERY_BLOCKED)return false;
  boolean atRest=host.game.phase==Game.GAME_OVER||
      host.game.phase==Game.READING&&host.game.round==1;
  return atRest&&(host.gameHub.showing()||host.page==2);
 }

 void check(){
  querying=true;
  nextCheck=host.now()+CHECK_INTERVAL_MS;
  final int request=epoch;
  final int installed=connection()==null?0:PhoneOtaCatalog.installed(checkedVersion);

  new Thread(new Runnable(){public void run(){
   int latest=0;
   AppUpdateCatalog candidate=null;
   try{candidate=AppUpdateCatalog.latest();}catch(Exception ignored){}
   if(installed>0)try{latest=PhoneOtaCatalog.latest();}catch(Exception ignored){}
   final int found=latest;
   final AppUpdateCatalog foundApp=candidate;
   host.handler.post(new Runnable(){public void run(){
    querying=false;
    if(host.destroyed||!host.foreground||request!=epoch)return;
    firmwareCatalogueChecked=found>0&&installed>0;
    if(firmwareCatalogueChecked)firmware=found>installed?found:0;
    if(firmwareCatalogueChecked&&firmware==0&&foundApp!=null&&foundApp.code<=AppUpdateCatalog.installed(host))UpdateAlerts.clear(host);
    observeApp(foundApp);
    if(!deferred&&canRemind())UpdateAlerts.offer(host,foundApp,firmwareCatalogueChecked?firmware:0);
    nextCheck=host.now()+CHECK_INTERVAL_MS;
   }});
  }},"br-update-catalogues").start();
 }

 void show(final boolean completed){
  if(notice!=null&&notice.isShowing())return;
  final AppUpdateCatalog apk=completed?readyApp:app;
  final int release=completed||appRequired()?0:firmware;
  final BluetoothGatt controller=checkedGatt;
  final String version=checkedVersion;
  if(apk!=null&&apk.code<=AppUpdateCatalog.installed(host)){
   if(completed)readyApp=null;else app=null;
   if(release==0)return;
  }
  final AppUpdateCatalog offer=apk!=null&&apk.code>AppUpdateCatalog.installed(host)?apk:null;
  // Even when both catalogues advance, the action still installs the APK first.
  final int shownFirmware=completed?0:(offer==null||firmwareCatalogueChecked?firmware:0);
  final UpdateReminder shown=new UpdateReminder(offer==null?0:offer.code,shownFirmware);
  LinearLayout content=host.col();
  content.setPadding(host.dp(24),host.dp(24),host.dp(24),host.dp(20));
  boolean staged=release>0&&prepared(release);
  TextView title=host.text(completed||offer!=null?"Оновлення застосунку":staged?"Прошивка готова до встановлення":"Доступне оновлення",24,host.INK);
  title.setGravity(Gravity.CENTER);
  host.bold(title);content.addView(title);
  if(completed){
   host.gap(content,8);
   TextView msg=host.text("Лампа прийняла команду перезапуску. Підключення можна відновити пізніше.",14,host.MUTED);msg.setGravity(Gravity.CENTER);content.addView(msg);
   host.gap(content,12);TextView hint=host.text("Натисніть «Оновити»",17,host.INK);hint.setGravity(Gravity.CENTER);host.bold(hint);content.addView(hint);
   TextView arrow=host.text("↓",34,host.ACC);arrow.setGravity(Gravity.CENTER);content.addView(arrow);
  }
  if(shownFirmware>0)versionCard(content,"Лампа",SoftwareUpdateScreen.installedVersion(version),SoftwareUpdateScreen.catalogVersion(shownFirmware));
  if(offer!=null)versionCard(content,"Застосунок",AppUpdateCatalog.installedLabel(host),offer.version+" ("+offer.code+")");

  int installed=PhoneOtaCatalog.installed(version);
  if(release>=2160013&&installed>0&&installed<2160014){
   host.gap(content,16);
   TextView changes=host.text("Що змінилося",14,host.INK);
   host.bold(changes);content.addView(changes);
   if(installed<2160013){
    detail(content,"Вибір дротових або бездротових кнопок.");
    detail(content,"Індикація заряду й фальстарту та оновлені звуки гри.");
   }
   if(release>=2160014)detail(content,"Виправлено запуск оновлення через Wi-Fi (команда 40).");
  }
  if(release>0||offer!=null){
   host.gap(content,16);
   String next=release>0?(offer!=null
       ?"Спочатку оновіть застосунок."
       :staged?"Після встановлення лампа перезапуститься. Підключіться пізніше вручну.":"Спочатку збережемо перевірені файли лампи й кнопок у телефоні. Встановлення лампи та оновлення кнопок запускаються окремими діями в меню оновлень.")
       :"Спочатку встановіть нову версію застосунку. Після цього можна оновити лампу та кнопки.";
   content.addView(host.text(next,13,host.MUTED));
  }
  host.gap(content,20);
  LinearLayout actions=host.row();
  actions.setGravity(Gravity.TOP);
  LinearLayout postpone=host.col();
  TextView later=host.button("Пізніше",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){later(completed,shown);notice.dismiss();}});
  postpone.addView(later);host.gap(postpone,6);
  TextView caption=host.text("Цю версію нагадаємо через 24 години",12,host.MUTED);
  caption.setGravity(Gravity.CENTER);postpone.addView(caption);
  TextView update=host.button(staged?"Встановити та перезапустити":release>0?"Оновити прошивку":"Оновити",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
   deferred=true;
   if(completed)readyApp=null;
   notice.dismiss();
   if(release>0){
    if(controller==connection()&&version.equals(host.mini.firmwareVersion)){
     if(!staged){SoftwareUpdateScreen.show(host);if(host.softwareUpdates!=null)host.softwareUpdates.installMessage="";deferred=false;}
     startFirmware(offer);
    }else{nextCheck=0;host.toast("Лампа змінилася. Перевірте оновлення ще раз.");}
   }else if(offer!=null)installApp(offer);
  }});
  LinearLayout.LayoutParams right=new LinearLayout.LayoutParams(0,-2,1);
  content.addView(update,new LinearLayout.LayoutParams(-1,-2));host.gap(content,10);content.addView(postpone,new LinearLayout.LayoutParams(-1,-2));
  android.widget.ScrollView scroll=new android.widget.ScrollView(host);
  scroll.addView(content);
  notice=new ProductDialog.Builder(host,R.style.ProductDialog).setView(scroll).create();
  notice.setCanceledOnTouchOutside(false);
  notice.setOnCancelListener(new android.content.DialogInterface.OnCancelListener(){
   public void onCancel(android.content.DialogInterface dialog){later(completed,shown);}
  });
  center(notice);
  android.view.Window window=notice.getWindow();
  if(window!=null){
   int width=host.getResources().getDisplayMetrics().widthPixels;
   window.setLayout(Math.min(width-host.dp(12),host.dp(560)),-2);
  }
  notice.show();
 }

 private void versionCard(LinearLayout parent,String device,String installed,String available){
  host.gap(parent,14);
  LinearLayout card=host.col();
  card.setBackground(host.shape(host.SOFT,18,0));
  card.setPadding(host.dp(14),host.dp(12),host.dp(14),host.dp(12));
  TextView name=host.text(device,15,host.INK);
  host.bold(name);card.addView(name);host.gap(card,9);
  LinearLayout versions=host.row();
  versions.addView(versionColumn("Встановлено",installed,host.INK),new LinearLayout.LayoutParams(0,-2,1));
  versions.addView(versionColumn("Доступно",available,host.ACC),new LinearLayout.LayoutParams(0,-2,1));
  card.addView(versions);parent.addView(card);
 }

 private LinearLayout versionColumn(String caption,String value,int color){
  LinearLayout column=host.col();
  column.addView(host.text(caption,12,host.MUTED));
  host.gap(column,3);
  TextView version=host.text(value,15,color);
  host.bold(version);column.addView(version);
  return column;
 }

 private void detail(LinearLayout content,String text){
  host.gap(content,5);
  content.addView(host.text("• "+text,14,host.MUTED));
 }

 static void center(AlertDialog dialog){
  android.view.Window window=dialog.getWindow();
  if(window!=null){window.setGravity(Gravity.CENTER);android.view.WindowManager.LayoutParams attrs=window.getAttributes();attrs.y=0;window.setAttributes(attrs);}
 }

 boolean canRemind(){
  int apk=appRequired()?app.code:0;
  int lamp=firmwareCatalogueChecked&&connection()!=null?firmware:0;
  if(apk<=0&&lamp<=0)return false;
  return new UpdateReminder(apk,lamp).due(host.getSharedPreferences("demo",0),System.currentTimeMillis());
 }

 private void later(boolean completed,UpdateReminder shown){
  deferred=false;
  shown.postpone(host.getSharedPreferences("demo",0),System.currentTimeMillis());
  if(completed)readyApp=null;
 }

 String currentKey(){return host.mini.reconnectAddress()+"|"+host.mini.firmwareVersion;}
 boolean prepared(int release){return release>0&&preparedRelease==release&&preparedKey.equals(currentKey())&&preparedGatt==host.mini.gatt&&host.mini.connected();}
 String pendingButtonKey(){return "otaPendingButtons:"+host.mini.reconnectAddress();}
 void rememberButtonContinuation(int release){
  if(release<=0||host.mini.reconnectAddress()==null)return;
  host.getSharedPreferences("demo",0).edit().putInt(pendingButtonKey(),release).apply();
 }
 boolean pendingButtonContinuation(){
  if(!host.mini.connected()||host.mini.userDetached||host.mini.reconnectAddress()==null||appRequired()||firmware>0)return false;
  int installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);
  return installed>0&&host.getSharedPreferences("demo",0).getInt(pendingButtonKey(),0)==installed;
 }
 void buttonCacheCompleted(int release){
  if(host.getSharedPreferences("demo",0).getInt(pendingButtonKey(),0)==release)
   host.getSharedPreferences("demo",0).edit().remove(pendingButtonKey()).apply();
 }
 void firmwarePrepared(String key,int release,boolean notifyPlan){if(host.destroyed||!host.ownsSession())return;preparedKey=key;preparedGatt=host.mini.gatt;preparedRelease=release;firmware=release;preparationMessage="";deferred=false;if(notifyPlan)manual.lampPrepared(release);if(host.softwareUpdates!=null)host.softwareUpdates.render();}
 void suspendPreparation(String key){suspendedPreparationKey=key;}
 void preparationProblem(String why){preparationMessage=why;deferred=false;if(host.softwareUpdates!=null)host.softwareUpdates.render();else host.mini.record("OTA: "+why);}
 void observeApp(AppUpdateCatalog found){
  appCatalogueChecked=found!=null&&AppUpdateCatalog.installed(host)>0;
  if(found!=null){
   int installed=AppUpdateCatalog.installed(host);
   if(found.code>installed&&(app==null||found.code>=app.code))app=found;
   else if(app!=null&&app.code<=installed)app=null;
  }
 }
 boolean appRequired(){return app!=null&&app.code>AppUpdateCatalog.installed(host);}
 boolean firmwareAllowed(){return appCatalogueChecked&&(!appRequired()||manual.firmwareAuthorized());}
 boolean automaticButtonPreparationAllowed(){return false;}
 void startFirmware(AppUpdateCatalog nextApp){
  if(nextApp!=null&&nextApp.code>AppUpdateCatalog.installed(host)){observeApp(nextApp);}
  if(!firmwareAllowed()){preparationProblem(appRequired()?"Спочатку оновіть застосунок.":"Спочатку перевірте версію застосунку.");return;}
  suspendedPreparationKey="";
  restartKey="";restartIssued=false;
  afterFirmware=null;
  if(prepared(preparedRelease)&&preparedRelease==firmware){if(host.softwareUpdates!=null)host.softwareUpdates.close();ManagedUpdateScreen.showAndInstall(host,preparedRelease);return;}
  preparationMessage="";
  LocalWifiUpdater.start(host);
  if((LocalWifiUpdater.get(host)==null))deferred=false;
  if(host.softwareUpdates!=null)host.softwareUpdates.render();
 }
 boolean firmwareRestartIssued(int release){
  restartRelease=release;restartGatt=host.mini.gatt;
  manual.lampRestart();restartIssued=true;restartKey=currentKey();firmware=0;preparedRelease=0;preparedKey="";nextCheck=host.now()+30000;deferred=true;
  readyApp=afterFirmware!=null?afterFirmware:app;afterFirmware=null;
  if(readyApp!=null&&readyApp.code<=AppUpdateCatalog.installed(host))readyApp=null;
  return readyApp!=null;
 }

 void firmwareCancelled(){firmwareCancelled(true);}
 void firmwareCancelled(boolean notifyPlan){if(host.destroyed||!host.ownsSession())return;afterFirmware=null;deferred=false;if(notifyPlan)manual.lampFailed();}

 void firmwareSucceeded(){
  readyApp=afterFirmware;
  afterFirmware=null;
  firmware=0;
  deferred=true;
 }

 void installApp(AppUpdateCatalog release){
  SoftwareUpdateScreen.show(host);
  if(!AppInstaller.start(host,release))host.toast("Не вдалося розпочати оновлення");
 }
}
