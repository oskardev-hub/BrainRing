package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Network access stays with the lamp. The phone only confirms requests over its owner link. */
final class ArenaScreen {
 private final MainActivity host;
 private final BrowserAccessFrame[] devices=new BrowserAccessFrame[BrowserAccessFrame.LIMIT];
 private AlertDialog dialog,request;
 private LinearLayout pendingBox,devicesBox,ipBox,hotspotBox;
 private TextView status,addressLabel,ipLabel,networkLabel,setupNetwork;
 private TextView copyControl,copyHall,openRemote;
 private HotspotPassword password;
 private String shownIp = "";
 private BrowserAccessFrame pending;
 private int nextRead,action;
 private long hotspotReadAt;
 private long actionId,actionUntil,nextAt,shownId,snoozedId,snoozedUntil,lastNetworkStatus;
 private boolean approvedFlow,https,tapRequested;
 private int legacyCode=-1;
 private boolean quiet;
 private long pendingRevoke;
 /** Comparison code of the remote console's own request on this phone: approved without a question. */
 private int ownCode;
 private long ownUntil;

 ArenaScreen(MainActivity host){this.host=host;}

 void tick(){
  if(host.destroyed||!host.foreground||host.mini==null||!host.mini.connected())return;
  final long now=SystemClock.elapsedRealtime();
  if(open() && !shownIp.equals(lampIp())) renderNetwork();
  if(action!=0&&now>=actionUntil){
   snoozedId=actionId;snoozedUntil=now+4000;action=0;
   if(quiet){quiet=false;}
   else host.toast("Не вдалося підтвердити дію. Повторіть її.");
  }
  if(now<nextAt||host.mini.busy||host.mini.awaitingAck||host.mini.pendingChanges())return;
  if(action!=0){
   if(send(BrowserAccessFrame.read(BrowserAccessFrame.RESULT)))nextAt=now+550;
   return;
  }
  if(ownCode!=0){if(now>=ownUntil)ownCode=0;else tapRequested=true;}
  if(pendingRevoke!=0){
   long id=pendingRevoke;pendingRevoke=0;quiet=true;decide(BrowserAccessFrame.REVOKE,id);
   if(action==0)quiet=false;
   return;
  }
  // Learn once per connection whether the lamp has its own Wi‑Fi network (newer lamps).
  LampHotspot spot=host.mini.hotspot;
  if(!spot.unsupported&&(!spot.known||now-spot.observedAt>60000)&&now>=hotspotReadAt){
   hotspotReadAt=now+15000;
   if(host.mini.readHotspot()){nextAt=now+900;return;}
  }
  if(!open()&&!tapRequested){
   return;
  }
  if(!approvedFlow||lastNetworkStatus==0||now-lastNetworkStatus>=12000){
   if(host.mini.readWifiStatus())nextAt=now+(approvedFlow?650:3000);
   return;
  }
  if(tapRequested||nextRead==BrowserAccessFrame.LIMIT){
   if(send(BrowserAccessFrame.read(BrowserAccessFrame.SUMMARY))){
    nextRead=0;tapRequested=false;nextAt=now+650;
   }
  }else if(send(BrowserAccessFrame.read(nextRead))){
   nextRead++;nextAt=now+(nextRead==BrowserAccessFrame.LIMIT?4500:400);
  }
 }

 void networkStatus(byte[] p){
  if(p.length!=20||p[14]!=(byte)0xa7)return;
  lastNetworkStatus=SystemClock.elapsedRealtime();
  if(p[16]==(byte)0xc2){
   approvedFlow=true;https=p[17]!=0;legacyCode=-1;
  }else if(p[16]==(byte)0xc1){
   int code=(p[17]&255)|((p[18]&255)<<8);
   if(code>=1000&&code<=9999)legacyCode=code;
  }
  renderNetwork();
 }

 void receive(BrowserAccessFrame frame){
  if(host.mini==null||!host.mini.linkEstablished())return;
  approvedFlow=true;
  if(frame.index==BrowserAccessFrame.SUMMARY){
   pending=frame.id==0?null:frame;
   if(pending!=null&&ownCode!=0&&pending.comparison==ownCode&&action==0){
    // The phone's own remote asked a moment ago (codes are unique among waiting requests).
    ownCode=0;quiet=true;decide(BrowserAccessFrame.APPROVE,pending.id);
    if(action!=0){pending=null;renderPending();return;}
    quiet=false;
   }
   renderPending();
   if(shownId!=0&&(pending==null||shownId!=pending.id))closeRequest();
   if(pending!=null&&host.foreground&&action==0&&
       (snoozedId!=pending.id||SystemClock.elapsedRealtime()>=snoozedUntil))ask(pending);
  }else if(frame.index==BrowserAccessFrame.RESULT){
   if(action!=0&&frame.action==action&&frame.id==actionId&&frame.value!=BrowserAccessFrame.WAITING){
    final int completed=action;
    action=0;nextRead=0;nextAt=0;
    if(quiet){
     quiet=false;
     return;
    }
    if(frame.value==BrowserAccessFrame.APPROVED)
     host.toast(completed==BrowserAccessFrame.APPROVE?"Доступ надано":"Доступ відкликано");
    else if(frame.value==BrowserAccessFrame.DENIED)host.toast("Запит відхилено");
    else {
     snoozedId=actionId;snoozedUntil=SystemClock.elapsedRealtime()+4000;
     host.toast(frame.value==BrowserAccessFrame.FULL?"Список заповнений. Відкличте один старий доступ.":
         frame.value==BrowserAccessFrame.STORAGE?"Лампа не зберегла зміну. Повторіть.":"Запит уже завершився.");
    }
    renderPending();
   }
  }else{
   BrowserAccessFrame previous=devices[frame.index];
   devices[frame.index]=frame.id==0?null:frame;
   if((previous==null)!=(devices[frame.index]==null)||
       (previous!=null&&previous.id!=frame.id)||frame.index==BrowserAccessFrame.LIMIT-1)renderDevices();
  }
 }

 private boolean send(byte[] packet){
  return host.mini!=null&&host.mini.connected()&&host.foreground&&
      host.mini.wifiCommands(new byte[][]{packet});
 }
 private void decide(int selected,long id){
  if(action!=0||!send(BrowserAccessFrame.decision(selected,id))){
   host.toast("Bluetooth зайнятий або від’єднаний. Повторіть дію.");return;
  }
  action=selected;actionId=id;actionUntil=SystemClock.elapsedRealtime()+7000;nextAt=0;
 }
 private void decide(int selected,long id,int generation){
  if(host.destroyed||host.mini==null||generation!=host.mini.connectionGeneration){host.toast("Підключення змінилося. Перевірте доступ поточної лампи");return;}
  decide(selected,id);
 }
 void commandRejected(int op){
  if(op==10&&action!=0){
   action=0;snoozedId=actionId;snoozedUntil=SystemClock.elapsedRealtime()+4000;
   if(quiet)quiet=false;else host.toast("Лампа зараз зайнята. Повторіть дію.");
  }
  nextAt=SystemClock.elapsedRealtime()+1500;
 }
 void backgrounded(){hidePassword();closeRequest();}
 void foregrounded(){
  if(host.updateSessionLease()!=null)host.updateSessionLease().repository.accessNotifications.clear();
  pending=null;tapRequested=approvedFlow;nextAt=0;renderPending();
 }
 void openPending(){
  tapRequested=true;snoozedId=0;nextAt=0;
  if(host.foreground){if(!open())show();tick();}
 }
 /** The remote console on this phone filed a request with this code: approve it when it shows up. */
 void approveOwn(int comparison){
  if(comparison<1000||comparison>9999)return;
  ownCode=comparison;ownUntil=SystemClock.elapsedRealtime()+15000;tapRequested=true;nextAt=0;
 }
 void pollAccessSoon(){tapRequested=true;nextAt=0;}
 void revokeQuietly(long id){pendingRevoke=id;nextAt=0;}
 void linkChanged(){
  if (host.mini == null || !host.mini.connected()) {
   hidePassword();
   renderNetwork();
  }
  if(host.mini==null||host.mini.linkEstablished())return;
  // A self-approval remembered for the old link must not approve a request on the next lamp.
  quiet=false;pendingRevoke=0;ownCode=0;ownUntil=0;
  pending=null;approvedFlow=https=false;legacyCode=-1;action=0;nextRead=0;nextAt=0;lastNetworkStatus=0;
  java.util.Arrays.fill(devices,null);
  closeRequest();renderNetwork();renderPending();renderDevices();
 }
 void destroy(){
  hidePassword();
  closeRequest();
  if(dialog!=null)dialog.dismiss();
 }
 private boolean open(){return dialog!=null&&dialog.isShowing();}
 private void closeRequest(){
  AlertDialog current=request;
  request=null;shownId=0;
  if(current!=null)current.dismiss();
 }

 private void ask(BrowserAccessFrame item){
  if(request!=null||host.destroyed||!host.foreground)return;
  final int generation=host.mini.connectionGeneration;
  shownId=item.id;
  AlertDialog window=new ProductDialog.Builder(host,R.style.ProductDialog)
      .setTitle("Дозволити доступ до пульта?")
      .setMessage("На комп’ютері має бути цей код\n\n"+item.comparison+"\n\n"+
          browserLabel(item)+"\nПідтверджуйте лише запит, який ви щойно надіслали.")
      .setNegativeButton("Відхилити",(d,w)->decide(BrowserAccessFrame.DENY,item.id,generation))
      .setNeutralButton("Пізніше",(d,w)->snooze(item.id))
      .setPositiveButton("Дозволити",(d,w)->decide(BrowserAccessFrame.APPROVE,item.id,generation))
      .create();
  request=window;
  window.setCanceledOnTouchOutside(false);
  window.setOnCancelListener(d->snooze(item.id));
  window.setOnDismissListener(d->{if(request==window){request=null;shownId=0;}});
  window.show();
 }
 private void snooze(long id){
  snoozedId=id;snoozedUntil=SystemClock.elapsedRealtime()+30000;
 }
 private String browserLabel(BrowserAccessFrame item){
  return (item.address.isEmpty()?"Браузер":("Браузер · "+item.address))+(item.tls?" · HTTPS":" · HTTP");
 }
 private void requestNotifications(){
  AccessNotifications access=host.updateSessionLease().repository.accessNotifications;
  if(access.permitted()){host.toast("Сповіщення про запити ввімкнено");return;}
  if(Build.VERSION.SDK_INT>=33&&host.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
      !=android.content.pm.PackageManager.PERMISSION_GRANTED){
   host.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},84);
   return;
  }
  Intent settings=Build.VERSION.SDK_INT>=26?
      new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,host.getPackageName()):
      new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+host.getPackageName()));
  host.startActivity(settings);
 }

 void show(){
  if(open())return;
  if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(4),host.dp(16),host.dp(12));
  box.addView(section("1. Спільна мережа"));
  status=host.text("",14,host.INK);
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  box.addView(status);
  hotspotBox=host.col();
  networkLabel=host.text("",15,host.INK);
  host.bold(networkLabel);
  hotspotBox.addView(networkLabel);
  password = new HotspotPassword(host, null);
  hotspotBox.addView(password);

  setupNetwork=host.button("Налаштувати Wi‑Fi",host.ACC,host.ON_ACC,v->{
   if(v!=setupNetwork||!open()||!host.mini.connected()||!host.foreground||!host.ownsSession())return;

   dialog.dismiss();
   host.wifiScreen.showForProjector();
  });
  LinearLayout.LayoutParams setup=new LinearLayout.LayoutParams(-1,-2);
  setup.topMargin=host.dp(10);
  box.addView(setupNetwork,setup);
  hotspotBox.addView(host.button("Перейти на Wi‑Fi лампи без роутера",host.SOFT,host.INK,v->{
   if(!open()||!hotspotAvailable()||!host.foreground||!host.ownsSession())return;
   dialog.dismiss();
   host.remote.joinLampNetworkByRequest();
  }));
  box.addView(hotspotBox);
  box.addView(section("2. Відкрийте пульт на ноутбуці"));
  addressLabel=host.text("",17,host.INK);
  addressLabel.setTypeface(UiType.medium());
  addressLabel.setTextIsSelectable(true);
  box.addView(addressLabel);
  host.gap(box,6);
  box.addView(host.text("Введіть адресу в Chrome. Якщо ноутбук запросить доступ, звірте код із телефоном.",14,host.MUTED));
  host.gap(box,10);
  copyControl=host.button("Копіювати адресу пульта",host.SOFT,host.INK,v->copy(nameUrl()));
  box.addView(copyControl);
  ipBox=host.col();
  ipLabel=host.text("",14,host.MUTED);
  ipLabel.setTextIsSelectable(true);
  ipBox.addView(ipLabel);
  ipBox.addView(host.textAction("Копіювати IP-адресу",v->copy(ipUrl())));
  box.addView(ipBox);
  box.addView(section("3. Покажіть гру в залі"));
  box.addView(host.text("Розширте робочий стіл. Перенесіть на проєктор лише вікно «Екран залу».",14,host.INK));
  host.gap(box,6);
  TextView privacy=host.text("Не дублюйте екран: відповіді має бачити лише ведучий.",14,host.INK);
  host.bold(privacy);
  box.addView(privacy);
  host.gap(box,10);
  copyHall=host.button("Копіювати адресу екрана залу",host.SOFT,host.INK,v->copy(nameUrl()+"/public"));
  box.addView(copyHall);
  host.gap(box,12);
  openRemote=host.button("Керувати з телефона",host.ACC,host.ON_ACC,v->{
   if(v!=openRemote||!open()||!host.foreground||!host.ownsSession()||!host.mini.connected())return;
   dialog.dismiss();
   host.remote.show();
  });
  box.addView(openRemote);
  host.gap(box,14);
  box.addView(section("Доступ браузерів"));
  box.addView(host.text("Запит на підтвердження",15,host.INK));
  pendingBox=host.col();box.addView(pendingBox);host.gap(box,10);
  box.addView(host.text("Довірені браузери",15,host.INK));
  devicesBox=host.col();box.addView(devicesBox);
  box.addView(host.textAction("Сповіщати про нові запити",v->requestNotifications()));
  box.addView(host.text("Доступ діє для цього профілю браузера й тієї самої адреси. Після відкликання або очищення даних браузера знадобиться нове підтвердження.",12,host.MUTED));
  ProductScrollView scroll=new ProductScrollView(host);scroll.addView(box);
  AlertDialog window=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Ноутбук і проєктор")
      .setView(scroll).setPositiveButton("Готово",null).create();
  dialog=window;
  window.setOnDismissListener(d->{
   if(dialog!=window)return;
   hidePassword();
   dialog=null;
   pendingBox=devicesBox=ipBox=hotspotBox=null;
   status=addressLabel=ipLabel=networkLabel=setupNetwork=null;
   copyControl=copyHall=openRemote=null;
   password=null;
   shownIp="";
  });
  window.show();nextAt=0;nextRead=0;
  renderNetwork();renderPending();renderDevices();tick();
 }
 private TextView section(String title){
  TextView t=host.text(title,16,host.ACC);
  host.bold(t);
  if(Build.VERSION.SDK_INT>=28)t.setAccessibilityHeading(true);
  t.setPadding(0,host.dp(12),0,host.dp(6));
  return t;
 }
 private boolean hotspotAvailable(){
  return host.mini!=null && host.mini.connected() && host.mini.hotspot.joinable();
 }
 private void hidePassword(){if(password!=null)password.hide();}
 private String lampIp(){
  if(host.mini==null||!host.mini.connected())return "";
  LampNetwork lan=host.mini.lampNetwork;
  if(lan.fresh(SystemClock.elapsedRealtime())&&ArenaOperatorLan.privateAddress(lan.address))return lan.address;
  return hotspotAvailable()?LampHotspot.ADDRESS:"";
 }
 private String nameUrl(){return (https?"https":"http")+"://brainring.local/arena";}
 private String ipUrl(){String ip=lampIp();return ip.isEmpty()?"":"http://"+ip+"/arena";}
 private void copy(String url){
  if(url.isEmpty()||host.mini==null||!host.mini.connected()){
   host.toast("Перевірте підключення лампи");
   renderNetwork();
   return;
  }
  ClipboardManager clipboard=host.getSystemService(ClipboardManager.class);
  if(clipboard!=null){clipboard.setPrimaryClip(ClipData.newPlainText("BrainRing",url));host.toast("Адресу скопійовано");}
 }
 void renderNetwork(){
  if(!open()||status==null)return;
  boolean linked=host.mini!=null&&host.mini.connected();
  boolean ap=hotspotAvailable();
  String ip=lampIp();
  shownIp=ip;
  password.refresh();
  for(TextView button:new TextView[]{copyControl,copyHall,openRemote}){
   button.setEnabled(linked);
   button.setAlpha(linked?1f:.5f);
  }
  hotspotBox.setVisibility(ap?View.VISIBLE:View.GONE);
  host.put(networkLabel,ap?"Wi‑Fi лампи: "+host.mini.hotspot.ssid:"");
  setupNetwork.setVisibility(linked&&(ip.isEmpty()||LampHotspot.ADDRESS.equals(ip))?View.VISIBLE:View.GONE);
  // Leave a manual phone route for legacy lamps, but do not suggest that
  // everything is ready when the lamp has not confirmed a usable address.
  boolean ready=linked&&!ip.isEmpty();
  host.style(openRemote,ready?host.ACC:host.SOFT,0);
  openRemote.setTextColor(ready?host.ON_ACC:host.INK);
  String message;
  if(!linked)message="Зв’язок із лампою втрачено. Підключіть її через Bluetooth.";
  else if(ip.isEmpty())message="Під’єднайте лампу, телефон і ноутбук до однієї мережі Wi‑Fi.";
  else if(ap&&LampHotspot.ADDRESS.equals(ip))message="Підключіть лампу до вашого Wi‑Fi. Без роутера можна окремо вибрати мережу лампи.";
  else message="Лампа в мережі. Під’єднайте ноутбук і телефон до того самого Wi‑Fi.";
  host.put(status,message);
  host.put(addressLabel,nameUrl()+(linked&&legacyCode>=1000?"\nКод для попередньої версії лампи: "+legacyCode:""));
  ipBox.setVisibility(ip.isEmpty()?View.GONE:View.VISIBLE);
  host.put(ipLabel,ip.isEmpty()?"":"Якщо не відкривається: "+ip+"/arena");
 }
 private void renderPending(){
  if(!open()||pendingBox==null)return;
  pendingBox.removeAllViews();
  if(pending==null)pendingBox.addView(host.text("Немає активних запитів",13,host.MUTED));
  else{
   BrowserAccessFrame item=pending;
   pendingBox.addView(host.button(browserLabel(item)+" · "+item.comparison,host.SOFT,host.INK,v->ask(item)));
   if(item.value>1)pendingBox.addView(host.text("Запитів у черзі: "+item.value,12,host.MUTED));
  }
 }
 private void renderDevices(){
  if(!open()||devicesBox==null)return;
  devicesBox.removeAllViews();
  boolean any=false;
  for(BrowserAccessFrame device:devices){
   if(device==null)continue;
   any=true;
   devicesBox.addView(host.button(browserLabel(device)+" · Відкликати",host.SOFT,host.INK,
       v->confirmRevocation(device)));
  }
  if(any)devicesBox.addView(host.textAction("Відкликати всі браузери",v->confirmRevocation(null)));
  else devicesBox.addView(host.text("Ще немає довірених браузерів",13,host.MUTED));
 }
 private void confirmRevocation(BrowserAccessFrame device){
  final int generation=host.mini.connectionGeneration;
  new ProductDialog.Builder(host,R.style.ProductDialog)
      .setTitle(device==null?"Відкликати всі браузери?":"Відкликати доступ браузера?")
      .setMessage(device==null?"Пульт у всіх браузерах знову запитає дозвіл. Поточна гра триватиме.":browserLabel(device))
      .setNegativeButton("Скасувати",null).setPositiveButton("Відкликати",(d,w)->{
       decide(device==null?BrowserAccessFrame.REVOKE_ALL:BrowserAccessFrame.REVOKE,device==null?0:device.id,generation);
      }).show();
 }
}
