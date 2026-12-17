package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.regex.Pattern;
import java.util.regex.Matcher;

/** Software update dialog with independent component states. */
final class SoftwareUpdateScreen {
 static final int CHECKING=0,CURRENT=1,AVAILABLE=2,ERROR=3,UNKNOWN=4,DISCONNECTED=5,UNCHECKED=6,RECOVER=7,USB=8;
 final MainActivity host;
 AlertDialog dialog,childDialog;
 TextView status,statusHint,version,appVersion,buttonVersion,primary,advanced,controllerActivity,cancelWaiting;
 long activityAt,nextActivity;boolean activityReading;
 int buttonPending=-1,buttonState=-1,buttonError=0,buttonLatest=0,cachedButtonRelease=-1,nextLampButton=0;boolean retryRequested=false,buttonCachePresent=false;
 LinearLayout extra;
 View activityGap;boolean layoutExpanded,layoutActivity,layoutCancel;boolean layoutReady;
 ExpressiveProgress progress;
 AppUpdateCatalog appLatest;
 boolean closed=false,appChecking=false,appInstalling=false,appError=false,appChecked=false,expanded=false,checkingState=false;
 int generation=0,appGeneration=0,installed=0,latest=0,mode=UNCHECKED;
 String connectionKey="",installMessage="";
 SoftwareUpdateScreen(MainActivity h){host=h;}
 static void show(MainActivity h){if(!h.destroyed&&h.softwareUpdates==null)new SoftwareUpdateScreen(h).open();}
 static String catalogVersion(int release){
  if(release<=0)return "Невідома";
  if(release/10000==216&&release<=2160037)return "0.2.16 ("+(release%10000)+")";
  return "Випуск "+release;
 }
 static String installedVersion(String raw){
  int sequence=PhoneOtaCatalog.installed(raw);
  if(sequence>0){
   Matcher identity=Pattern.compile("BrainRing_Arena_([0-9]+[.][0-9]+[.][0-9]+)_OTA2_LOCAL_[0-9]+").matcher(raw);
   if(sequence>2160037&&identity.matches())return identity.group(1)+" ("+sequence+")";
   return catalogVersion(sequence);
  }
  if(FirmwareVersion.usb(raw))return FirmwareVersion.usbLabel(raw);
  if(raw==null||raw.isEmpty())return "Невідома";
  Matcher m=Pattern.compile("[0-9]+[.][0-9]+[.][0-9]+").matcher(raw);
  return m.find()?m.group():"Невідома";
 }
 static int result(int installed,int latest,boolean success){
  if(!success)return ERROR;
  if(latest==0)return UNKNOWN;
  if(installed<=0)return UNKNOWN;
  return latest>installed?AVAILABLE:CURRENT;
 }
 void open(){open(true);}
 void open(boolean auto){
  if(host.root==null||host.softwareUpdates!=null)return;
  host.softwareUpdates=this;
  ScrollView scroll=new ProductScrollView(host);
  LinearLayout box=host.col();
  scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
  status=host.text("",14,host.MUTED);
  LinearLayout card=host.card();card.setPadding(host.dp(12),host.dp(4),host.dp(12),host.dp(4));card.setElevation(0);card.setBackground(host.shape(0xff262d28,14,0));
  version=row(card,"Лампа",5);host.divider(card);appVersion=row(card,"Застосунок",6);host.divider(card);
  buttonVersion=row(card,"Кнопки команд і ведучого",7);
  View buttonRow=(View)buttonVersion.getParent().getParent();
  View lampRow=(View)version.getParent().getParent(),appRow=(View)appVersion.getParent().getParent();
  for(View item:new View[]{buttonRow,lampRow,appRow}){item.setFocusable(true);item.setMinimumHeight(host.dp(58));item.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x3094b9ff),null,host.shape(0xffffffff,12,0)));}
  lampRow.setContentDescription("Оновлення лампи");lampRow.setOnClickListener(new View.OnClickListener(){public void onClick(View v){componentPanel(1);}});
  appRow.setContentDescription("Оновлення застосунку");appRow.setOnClickListener(new View.OnClickListener(){public void onClick(View v){componentPanel(2);}});
  buttonRow.setContentDescription("Оновлення безпроводових кнопок");buttonRow.setOnClickListener(new View.OnClickListener(){public void onClick(View v){buttonPanel();}});
  box.addView(card);host.gap(box,16);
  status.setTextSize(20);status.setMinLines(1);status.setTextColor(host.INK);host.bold(status);box.addView(status);
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  statusHint=host.text("",14,host.MUTED);box.addView(statusHint);
  statusHint.setVisibility(View.GONE);
  controllerActivity=host.text("Стан лампи: очікуємо дані…",13,host.MUTED);controllerActivity.setMinLines(1);
  activityGap=new View(host);box.addView(activityGap,new LinearLayout.LayoutParams(1,host.dp(4)));box.addView(controllerActivity);
  host.gap(box,10);
  progress=new ExpressiveProgress(host,"Оновлення");
  primary=host.button("Перевірити оновлення",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){action();}});
  primary.setMinimumHeight(host.dp(56));FrameLayout actionSlot=new FrameLayout(host);actionSlot.addView(primary,new FrameLayout.LayoutParams(-1,-2));FrameLayout.LayoutParams indicator=new FrameLayout.LayoutParams(-1,host.dp(6),Gravity.BOTTOM);indicator.bottomMargin=host.dp(3);actionSlot.addView(progress,indicator);box.addView(actionSlot,new LinearLayout.LayoutParams(-1,-2));host.gap(box,8);
  advanced=host.textAction("Додаткові параметри",new View.OnClickListener(){public void onClick(View v){expanded=!expanded;render();}});
  cancelWaiting=host.textAction("Скасувати очікування",new View.OnClickListener(){public void onClick(View v){host.otaNotice.manual.cancel();render();}});
  box.addView(cancelWaiting);
  box.addView(host.button("Оновити з файлу .brota",host.SOFT,host.ACC,v->signedFile()));
  box.addView(host.text("Один пакет для лампи й кнопок. Після перевірки виберіть пристрій. Встановлення підтверджується окремо.",13,host.MUTED));
  box.addView(advanced);
  extra=host.col();box.addView(extra);
  host.gap(extra,6);
  extra.addView(host.textAction("Відновити роботу лампи",new View.OnClickListener(){public void onClick(View v){if(host.mini.connected()){close();ManagedUpdateScreen.show(host);}}}));


  connectionKey=key();installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);mode=host.mini.connected()?UNCHECKED:DISCONNECTED;
  if(auto){check();checkApp();}
  render();
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog)
      .setTitle("Оновлення").setView(scroll).setNegativeButton("Закрити",null).create();
  dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
   public void onDismiss(DialogInterface ignored) { close(); }
  });
  ProductDialog.centerUpdatePanel(dialog);
  dialog.setCanceledOnTouchOutside(false);
  dialog.show();
  host.handler.postDelayed(tick,700);
 }
 TextView row(LinearLayout card,String name,int icon){
  LinearLayout line=host.row(),copy=host.col();line.setGravity(Gravity.CENTER_VERTICAL);line.setPadding(0,host.dp(8),0,host.dp(8));line.setMinimumHeight(host.dp(52));
  ProductIcon pic=new ProductIcon(host,icon,host.ACC);LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(host.dp(22),host.dp(22));il.rightMargin=host.dp(10);line.addView(pic,il);
  TextView label=host.text(name,15,host.INK);host.bold(label);copy.addView(label);host.gap(copy,2);TextView value=host.text("",13,host.MUTED);value.setMinLines(1);copy.addView(value);line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));TextView arrow=host.text("›",24,host.MUTED);arrow.setGravity(Gravity.CENTER);line.addView(arrow,new LinearLayout.LayoutParams(host.dp(20),-2));card.addView(line);return value;
 }
 void close(){
  if(closed)return;closed=true;generation++;appGeneration++;host.handler.removeCallbacks(tick);
  if(host.softwareUpdates==this)host.softwareUpdates=null;
  AlertDialog child=childDialog;childDialog=null;if(child!=null)child.dismiss();
  if(dialog!=null&&dialog.isShowing())dialog.dismiss();
 }
 String key(){return host.mini.connected()?host.mini.reconnectAddress()+"|"+host.mini.firmwareVersion:"";}
 boolean active(int check){return !closed&&!host.destroyed&&check==generation;}
 final Runnable tick=new Runnable(){public void run(){if(closed||host.destroyed)return;String now=key();if(!now.equals(connectionKey)){generation++;connectionKey=now;installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);latest=0;buttonPending=-1;buttonState=-1;buttonError=0;buttonLatest=0;cachedButtonRelease=-1;nextLampButton=0;buttonCachePresent=false;retryRequested=false;activityAt=0;checkingState=false;mode=now.isEmpty()?DISCONNECTED:UNCHECKED;render();if(!now.isEmpty()&&host.foreground)check();}render();if(host.now()>=nextActivity)readActivity();host.handler.postDelayed(this,700);}};
 boolean appNew(){return appLatest!=null&&appLatest.code>AppUpdateCatalog.installed(host)||host.otaNotice.appRequired();}
 void render(){
  if(closed||status==null)return;
  LocalWifiUpdater transfer=LocalWifiUpdater.get(host);
  boolean preparing=transfer!=null&&transfer.role==1;
  boolean buttonTransfer=transfer!=null&&transfer.role==2;
  boolean planned=host.otaNotice.manual.active();
  int suiteButtons=plannedLamp()>0?plannedButtons():0;
  appInstalling=AppInstaller.busy();
  if(appInstalling)installMessage=AppInstaller.state().message;
  boolean working=mode==CHECKING||appChecking||appInstalling||preparing||buttonTransfer||planned;
  String heading,action;
  if(appInstalling){heading=installMessage.isEmpty()?"Завантажуємо застосунок…":installMessage;action="Оновлення…";}
  else if(preparing){heading=transfer.percent+"% · "+transfer.stageText;action="Підготовка у фоні…";}
  else if(buttonTransfer){heading="Кнопки · "+transfer.percent+"% · "+transfer.stageText;action="Очікуємо…";}
  else if(planned){heading=host.otaNotice.manual.message;action="Оновлення…";}
  else if(working){heading=host.mini.connected()?"Шукаємо нові версії застосунку, лампи й кнопок":"Шукаємо нову версію застосунку";action="Зачекайте…";}
  else if(mode==RECOVER){heading="Потрібно відновити лампу";action="Відновити роботу";}
  else if(appNew()){
   boolean suite=plannedLamp()>0||plannedButtons()>0;
   heading=suite?"Доступні оновлення":"Доступне оновлення застосунку";
   action=suite?"Оновити все":"Оновити застосунок";
  }
  else if(host.otaNotice.prepared(host.otaNotice.preparedRelease)){heading="Прошивка готова до встановлення";action=host.otaNotice.firmwareAllowed()?"Встановити та перезапустити":"Перевірити застосунок";}
  else if(mode==AVAILABLE){
   heading=suiteButtons>0?"Оновлення лампи й кнопок":"Доступне оновлення лампи";
   action=suiteButtons>0?"Оновити комплект":"Оновити лампу";
  }
  else if(mode==ERROR||appError){heading="Не вдалося перевірити";action="Перевірити оновлення";}
  else if(mode==DISCONNECTED){heading="Лампу не підключено";action="Перевірити оновлення";}
  else if(mode==USB){heading="Прошивка лампи оновлюється через USB";action="Перевірити застосунок";}
  else if(mode==UNKNOWN){heading="Версія лампи невідома";action="Перевірити оновлення";}
  else if(mode==CURRENT&&appChecked&&!ManualUpdatePlan.supportsButtons(installed)&&(buttonUpdateAvailable()||buttonPending>0)){
   heading="Спочатку оновіть лампу до версії 0.2.16 (25)";action="Перевірити оновлення";
  }
  else if(mode==CURRENT&&appChecked&&buttonUpdateAvailable()){
   heading="Доступне оновлення кнопок";action="Оновити кнопки";
  }
  else if(mode==CURRENT&&appChecked){
   heading=buttonPending>0?(buttonState==6?"Оновлення кнопок триває":buttonState==5?"Оновлення кнопок не завершено":"Кнопки очікують оновлення"):"Лампа і застосунок актуальні";
   action=plannedButtons()>0?"Оновити кнопки":"Перевірити оновлення";
  }
  else{heading="Перевірте оновлення";action="Перевірити оновлення";}
  if(!installMessage.isEmpty()&&!working&&mode!=RECOVER)heading=installMessage;
  else if(!working&&!appNew()&&mode==AVAILABLE&&!host.otaNotice.prepared(latest)&&!host.otaNotice.preparationMessage.isEmpty())heading=host.otaNotice.preparationMessage;
  host.put(status,heading);if(mode==DISCONNECTED&&!working)host.put(controllerActivity,"");
  status.setVisibility(View.VISIBLE);
  String hint=working?"":mode==RECOVER?"Спочатку відновіть лампу.":mode==DISCONNECTED?
      "Застосунок можна оновити без лампи. Для перевірки прошивки підключіть Bluetooth.":
      mode==USB?"Ця версія лампи не приймає оновлення через OTA. Застосунок оновлюється окремо.":
      appNew()&&mode==AVAILABLE?"Спочатку Android, потім лампа.":mode==ERROR||appError?
      "Перевірте інтернет на телефоні й спробуйте ще раз.":"";
  host.put(statusHint,hint);statusHint.setVisibility(hint.isEmpty()?View.GONE:View.VISIBLE);
  host.put(version,mode==DISCONNECTED?"Не підключено":mode==AVAILABLE?installedVersion(host.mini.firmwareVersion)+" → "+catalogVersion(latest):installedVersion(host.mini.firmwareVersion)+(mode==CURRENT?" · ✓":mode==USB?" · USB":mode==ERROR?" · не перевірено":""));
  AppUpdateCatalog shown=host.otaNotice.appRequired()?host.otaNotice.app:appLatest;
  host.put(appVersion,AppUpdateCatalog.installedLabel(host)+(appNew()&&shown!=null?" → "+shown.version+" ("+shown.code+")":appChecked&&!appError?" · ✓":appError?" · не перевірено":""));
  host.put(buttonVersion,!host.mini.connected()?"Не підключено":
   !working&&suiteButtons>0?"Після лампи: "+catalogVersion(suiteButtons):
   !ManualUpdatePlan.supportsButtons(installed)&&(buttonUpdateAvailable()||buttonPending>0)?"Спочатку оновіть лампу":
   buttonUpdateAvailable()?"Доступне оновлення":buttonPending>0?(buttonState==6?"Оновлення триває":buttonState==5?"Не завершено · "+buttonPending:"Очікують оновлення: "+buttonPending):
   buttonPending==0&&buttonCachePresent?"Передачі немає · перевірте версії":mode==USB?"Версії — у меню кнопок":"Стан уточнюється");
  host.put(primary,action);primary.setEnabled(mode==RECOVER&&host.mini.connected()&&!planned&&!preparing&&!buttonTransfer||!working&&!retryRequested&&buttonState!=6);
  cancelWaiting.setVisibility(host.otaNotice.manual.canCancelWaiting()&&buttonState!=6?View.VISIBLE:View.GONE);
  progress.busy(working||buttonState==6);progress.setVisibility(working||buttonState==6?View.VISIBLE:View.GONE);
  host.put(advanced,expanded?"Згорнути параметри":"Додаткові параметри");

  extra.setVisibility(expanded?View.VISIBLE:View.GONE);
  layout();
  for(int i=0;i<extra.getChildCount();i++){View v=extra.getChildAt(i);v.setEnabled(!working&&host.mini.connected());v.setAlpha(v.isEnabled()?1f:.45f);}
 }
 void setActivity(String value){host.put(controllerActivity,value);if(dialog!=null)layout();}
 void layout(){
  boolean activity=controllerActivity.getText().length()>0, cancel=cancelWaiting.getVisibility()==View.VISIBLE;
  controllerActivity.setVisibility(activity?View.VISIBLE:View.GONE);activityGap.setVisibility(activity?View.VISIBLE:View.GONE);
  boolean structural=!layoutReady||layoutActivity!=activity||layoutCancel!=cancel||layoutExpanded!=expanded;
  layoutReady=true;layoutActivity=activity;layoutCancel=cancel;layoutExpanded=expanded;
  // Labels, progress and network responses can change every tick. Measure
  // only when rows are added/removed; the scroll container already handles
  // wrapped text. Re-measuring here used to move the controls under a tap
  // and cancel in-flight expansion animations on the next status callback.
  if(structural&&dialog!=null&&dialog.isShowing())ProductDialog.resize(dialog,true);
 }
 static String activityText(byte[] s){
  if(s==null||s.length!=20||(s[4]&255)!=0)return "Стан лампи: не вдалося прочитати";
  int st=(s[5]&255)-16,flags=s[6]&255,error=s[7]&255,n=s[8]&255,role=s[13]&255,phaseCode=s[19]&255;
  long bytes=FirmwareFile.word(s,9)&0xffffffffL;
  String cache=(flags&64)!=0?"Прошивка кнопок збережена":"Прошивку кнопок ще не збережено";
  switch(st){
   case 6:
    String phase=phaseCode==40?"Створюємо Wi-Fi":phaseCode==41?"Очікуємо підключення кнопки":phaseCode==42?"Передаємо через Wi-Fi":phaseCode==43?"Передаємо через ESP-NOW":phaseCode==44?"Перезапуск і перевірка кнопки":phaseCode==45?"Перевіряємо сумісність і підпис":"Оновлення кнопки";
    return "Лампа: "+phase+"\nПередано: "+bytes+" байт · записів у черзі: "+n;
   case 2:return "Лампа: приймає прошивку · "+bytes+" байт";
   case 12:return "Лампа: підключається до тимчасового Wi-Fi";
   case 13:return "Лампа: очікує передачу через Wi-Fi";
   case 5:return "Лампа: "+(error==3&&n>0&&(flags&64)!=0?"Оновлення кнопки не завершено (код 3)":"помилка OTA (код "+error+")")+"\n"+cache+" · "+(phaseCode==46?"очікуємо кнопку або заряд":phaseCode==47?"пауза перед повторною спробою":phaseCode==48?"очікуємо безпечний момент":phaseCode==49?"натисніть «Оновити»":"записів у черзі: "+n);
   case 7:return "Лампа: перезапускається";
   case 8:case 10:return "Лампа: очікує відновлення стану";
   case 3:if(role==1)return "Лампа: прошивка готова до встановлення";
   default:
    String reason=phaseCode==46?"очікування кнопки або достатнього заряду":phaseCode==47?"пауза до повторної спроби":phaseCode==48?"очікування безпечного моменту":phaseCode==49?"очікування вашої команди":"очікування готовності";
    return "Лампа: "+cache+"\n"+(n>0?"Записів у черзі: "+n+" · "+reason:"Активної передачі немає");
  }
 }
 void readActivity(){
  nextActivity=host.now()+4000;
  if(host.otaNotice.manual.phase==ManualUpdatePlan.BUTTON_WAIT){if(controllerActivity!=null)setActivity(host.otaNotice.manual.message);return;}
  if(host.otaNotice.manual.startingButtons()||host.otaNotice.manual.phase==ManualUpdatePlan.LAMP_WAIT){if(controllerActivity!=null)setActivity("Лампа: надсилаємо команду, попередній статус не актуальний");return;}
  if(closed||retryRequested||activityReading||controllerActivity==null||appNew()||appChecking||appInstalling||!host.foreground)return;
  LocalWifiUpdater u=LocalWifiUpdater.get(host);
  if(u!=null){setActivity((u.role==2?"Підготовка прошивки кнопок: ":"Підготовка лампи: ")+u.percent+"% · "+u.stageText);return;}
  if(!host.mini.connected()){setActivity("");return;}
  if(host.mini.ota!=null||checkingState){if(activityAt==0||host.now()-activityAt>12000)setActivity("Стан лампи: перевірка після завершення обміну");return;}
  FirmwareBleLink l=FirmwareBleLink.acquire(host.mini,new FirmwareBleLink.Failure(){public void failed(String why){activityReading=false;if(!closed&&activityAt==0)setActivity("Стан лампи: "+why);}},false);
  if(l==null){if(activityAt==0)setActivity("Стан лампи: очікуємо підтвердження команд");return;}
  activityReading=true;setActivity(activityAt==0?"Стан лампи: читаємо статус…":controllerActivity.getText().toString());l.exchangeTimeoutMs=10000;final String statusKey=key();byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  l.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] ignored){if((ignored[4]&255)!=0){l.release();activityReading=false;return;}l.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] b){if(PhoneOtaCatalog.independentButtons(installed)&&b!=null&&(b[4]&255)==0){
    l.exchange(25,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] c){
      if(!closed&&statusKey.equals(key())&&(c[4]&255)==0)cachedButtonRelease=FirmwareFile.word(c,9);
      acceptActivity(l,statusKey,b);
    }});return;
   }
   acceptActivity(l,statusKey,b);
  }});}});
 }
 void acceptActivity(FirmwareBleLink l,String statusKey,byte[] b){
  l.release();activityReading=false;if(!closed&&statusKey.equals(key())&&b!=null&&b.length==20&&(b[4]&255)==0){OtaCommandJournal.observe(host,b);activityAt=host.now();buttonPending=b[8]&255;buttonCachePresent=(b[6]&64)!=0;buttonState=(b[5]&255)-16;buttonError=b[7]&255;if(buttonState==6&&(installMessage.equals("Оновлення кнопок запущено")||installMessage.equals(ManualUpdatePlan.startReply(0))))installMessage="";if(buttonState==8||buttonState==10)mode=RECOVER;else if(mode==RECOVER){mode=UNCHECKED;nextActivity=0;check();}render();setActivity(activityText(b)+(!host.otaNotice.buttonPreparationMessage.isEmpty()&&(b[6]&64)==0?"\nКнопки: "+host.otaNotice.buttonPreparationMessage:""));}
 }
 boolean buttonUpdateAvailable(){return PhoneOtaCatalog.independentButtons(installed)&&cachedButtonRelease>=0&&buttonLatest>cachedButtonRelease&&buttonState!=6;}
 void check(){
  if(closed)return;installMessage="";final int run=++generation;connectionKey=key();installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);
  if(!host.mini.connected()){mode=DISCONNECTED;render();return;}
  if(FirmwareVersion.usb(host.mini.firmwareVersion)){mode=USB;latest=buttonLatest=0;render();nextActivity=0;return;}
  mode=CHECKING;render();
  new Thread(new Runnable(){public void run(){
   int found=0,buttons=0,newLampButtons=0;boolean success=false;int connectedRelease=installed;
   try{found=PhoneOtaCatalog.latest();success=true;}catch(Exception ignored){}
   try{if(PhoneOtaCatalog.independentButtons(connectedRelease))buttons=PhoneOtaCatalog.buttonRelease(connectedRelease);}catch(Exception ignored){}
   try{if(found>connectedRelease&&PhoneOtaCatalog.independentButtons(found))newLampButtons=PhoneOtaCatalog.buttonRelease(found);}catch(Exception ignored){}
   final int value=found,buttonValue=buttons,nextButtons=newLampButtons;final boolean ok=success;
   host.handler.post(new Runnable(){public void run(){if(!active(run))return;if(!connectionKey.equals(key())){mode=DISCONNECTED;render();return;}latest=value;buttonLatest=buttonValue;nextLampButton=nextButtons;mode=result(installed,value,ok);render();nextActivity=0;if(!activityReading)readActivity();}});
  }},"br-software-check").start();
 }
 void installApp(){
  if(closed||appChecking||appInstalling||!appNew())return;
  AppUpdateCatalog offer=host.otaNotice.appRequired()?host.otaNotice.app:appLatest;
  if(!AppInstaller.start(host,offer)){installMessage="Не вдалося розпочати оновлення";render();}

 }
 void checkApp(){
  if(closed||appChecking||appInstalling)return;appChecking=true;appError=false;appLatest=null;final int run=++appGeneration;render();
  new Thread(new Runnable(){public void run(){AppUpdateCatalog found=null;try{found=AppUpdateCatalog.latest();}catch(Exception ignored){}
   final AppUpdateCatalog value=found;host.handler.post(new Runnable(){public void run(){if(closed||host.destroyed||run!=appGeneration)return;appChecking=false;appLatest=value;appError=value==null||AppUpdateCatalog.installed(host)<=0;appChecked=!appError;host.otaNotice.observeApp(value);render();}});
  }},"br-app-update-check").start();
 }
 void signedFile(){
  if(closed||childDialog!=null&&childDialog.isShowing())return;
  String problem=SignedFirmwareUploader.fileProblem(host);
  if(problem!=null){host.toast(problem);return;}
  if(!canOpenPanel()){host.toast("Дочекайтеся завершення поточного оновлення");return;}
  close();
  SignedFirmwareUploader.pick(host);
 }
 int buttonTarget(){return Math.max(buttonLatest,cachedButtonRelease);}
 int plannedLamp(){return mode==AVAILABLE&&host.mini.connected()?latest:0;}
 int plannedButtons(){
  if(!host.mini.connected()||buttonState==6)return 0;
  int lamp=plannedLamp();
  // A missing catalogue result is not permission to invent a button target.
  if(lamp>0)return ManualUpdatePlan.supportsButtons(lamp)&&nextLampButton>=lamp?nextLampButton:0;
  if(mode!=CURRENT||!ManualUpdatePlan.supportsButtons(installed)||!appChecked&&!appNew())return 0;
  return buttonUpdateAvailable()||buttonPending>0&&buttonCachePresent?buttonTarget():0;
 }
 AppUpdateCatalog appOffer(){return host.otaNotice.appRequired()?host.otaNotice.app:appLatest;}
 boolean canOpenPanel(){return !closed&&buttonState!=6&&!host.otaNotice.manual.active()&&!appInstalling&&!UpdateCoordinator.busy(host);}
 // All three entry points can outlive the state shown on screen. Do not queue
 // a surprise update for after a question, recovery or Activity recreation.
 boolean canApprove(DialogInterface source){
  if(source!=childDialog||!canOpenPanel()||!host.foreground||!host.ownsSession())return false;
  if(mode==RECOVER){host.toast("Спочатку відновіть роботу лампи");return false;}
  if(!LocalWifiUpdater.idle(host)){host.toast("Завершіть питання перед оновленням");return false;}
  return true;
 }
 void showChild(final AlertDialog child){
  childDialog=child;child.setCanceledOnTouchOutside(false);
  child.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){if(childDialog==child)childDialog=null;}});
  child.show();
 }
 void componentPanel(int role){
  if(!canOpenPanel()||childDialog!=null&&childDialog.isShowing())return;
  final String selectedController=connectionKey;final int session=host.mini.connectionGeneration;
  boolean lamp=role==1;AppUpdateCatalog offer=appOffer();
  if(lamp&&!selectedController.equals(key())){host.toast("Лампа змінилася. Повторіть перевірку.");return;}
  int target=lamp?latest:offer==null?0:offer.code;
  boolean available=lamp?plannedLamp()>0&&!appNew():appNew()&&offer!=null;
  String current=lamp?installedVersion(host.mini.firmwareVersion):AppUpdateCatalog.installedLabel(host);
  String next=lamp?catalogVersion(target)+"\n\nЛампа перезапуститься. Кнопки не оновлюватимуться. Не вимикайте живлення.":offer==null?"Невідома":offer.version+" ("+offer.code+")";
  AlertDialog.Builder b=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lamp?"Лампа":"Застосунок")
   .setMessage("Встановлено: "+current+(available?"\nДоступно: "+next:"\n"+(lamp&&FirmwareVersion.usb(host.mini.firmwareVersion)?"Ця прошивка лампи оновлюється через USB. Ігрові функції доступні.":lamp&&appNew()?"Спочатку оновіть застосунок":mode==CHECKING||appChecking?"Перевіряємо оновлення…":(lamp?mode==CURRENT:appChecked&&!appError&&offer!=null)?"Встановлено актуальну версію":(lamp?mode==ERROR:appError)?"Не вдалося перевірити версію":"Версію ще не перевірено")))
   .setNegativeButton("Закрити",null);
  if(available)b.setPositiveButton("Оновити",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
   if(!canApprove(d))return;
   if(lamp?(session!=host.mini.connectionGeneration||!selectedController.equals(key())||
       target!=plannedLamp()||appNew()):(!appNew()||offer!=appOffer())){
    host.toast("Лампа або версія змінилася. Повторіть перевірку.");return;
   }
   if(lamp){
    if(!host.otaNotice.manual.begin(null,target,0,null))host.toast("Не вдалося розпочати оновлення");
   }else if(!host.otaNotice.manual.begin(offer,0,0,null))host.toast("Не вдалося розпочати оновлення");
  }});
  AlertDialog child=b.create();showChild(child);
 }
 static int readyVersion(byte[] row,byte[] ver,long rowQuiet,long versionQuiet){
  if(row==null||ver==null||row.length!=20||ver.length!=20||(row[6]&255)==255||rowQuiet>=18000)return 0;
  for(int j=0;j<6;j++)if(row[8+j]!=ver[3+j])return 0;
  int mv=(row[14]&255)|((row[15]&255)<<8);
  long batteryAge=((row[18]&128)!=0?(row[17]&255)*((row[18]&0x90)==0x90?4L:1L):0)+rowQuiet/1000;
  long versionAge=((ver[17]&255)|((ver[18]&255)<<8))+versionQuiet/1000;
  if(mv<3600||mv>4500||batteryAge>=30||versionAge>=30)return 0;
  return FirmwareFile.word(ver,9);
 }
 void buttonPanel(){
  if(!canOpenPanel()||childDialog!=null&&childDialog.isShowing())return;
  if(!host.mini.connected()){host.toast("Підключіть лампу");return;}
  if(FirmwareVersion.usb(host.mini.firmwareVersion)){host.toast("OTA-канал цієї USB-прошивки недоступний. Версії пристроїв — у меню «Кнопки команд і ведучого».");return;}
  if(!ManualUpdatePlan.supportsButtons(installed)){host.toast("Спочатку оновіть лампу до 0.2.16 (25)");return;}
  final String controller=connectionKey;final int session=host.mini.connectionGeneration;
  if(!controller.equals(key())){host.toast("Лампа змінилася. Повторіть перевірку.");return;}
  LinearLayout list=host.col();ScrollView scroll=new ProductScrollView(host);scroll.addView(list);
  AlertDialog child=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Оновлення кнопок").setView(scroll).setNegativeButton("Закрити",null).create();
  WirelessScreen ws=host.wirelessScreen;
  list.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));
  list.addView(host.text("Мінімальний заряд — 20%. Оберіть кнопку для оновлення.",13,host.MUTED));
  TextView empty=host.text("Очікуємо список кнопок… Розбудіть потрібну кнопку.",14,host.MUTED);list.addView(empty);
  showChild(child);
  final LinearLayout[] cards=new LinearLayout[128];final TextView[] details=new TextView[128],actions=new TextView[128];
  final WirelessScreen.Selection[] displayed=new WirelessScreen.Selection[128];
  final int[] displayedRelease=new int[128];
  Runnable refresh=new Runnable(){public void run(){
   if(!child.isShowing()||closed||session!=host.mini.connectionGeneration||!controller.equals(key())){child.dismiss();return;}
   long now=android.os.SystemClock.elapsedRealtime();int target=buttonTarget(),count=0;
   for(int i=0;i<128;i++){
    byte[] row=ws.rows[i];boolean exists=row!=null&&(row[6]&255)!=255;
    if(!exists){displayed[i]=null;if(cards[i]!=null)cards[i].setVisibility(View.GONE);continue;}
    count++;
    if(cards[i]==null){
     final int index=i;LinearLayout card=cards[i]=host.card();
     details[i]=host.text("",14,host.INK);card.addView(details[i]);host.gap(card,8);
     actions[i]=host.button("Оновити",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
      if(!canApprove(child)||!controller.equals(key())||displayed[index]==null||!displayed[index].current()){child.dismiss();return;}
      if(displayedRelease[index]!=buttonTarget()){host.toast("Версія оновлення змінилася. Перевірте її знову.");return;}
      byte[] current=ws.rows[index];long t=android.os.SystemClock.elapsedRealtime();int release=buttonTarget();
      int ver=readyVersion(current,ws.versions[index],Math.max(0,t-ws.rowAt[index]),Math.max(0,t-ws.versionAt[index]));
      if(current==null||ver<=0||ver>=release){host.toast("Дані кнопки змінилися. Перевірте заряд і версію.");return;}
      byte[] mac=java.util.Arrays.copyOfRange(current,8,14);
      if(!ManualUpdatePlan.validMac(mac)){host.toast("Не підтверджено кнопку");return;}
      if(host.otaNotice.manual.begin(null,0,release,mac))child.dismiss();else host.toast("Не вдалося розпочати оновлення");
     }});card.addView(actions[i]);
     int position=2;for(int j=0;j<i;j++)if(cards[j]!=null)position++;
     LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=host.dp(8);list.addView(card,position,lp);
    }
    cards[i].setVisibility(View.VISIBLE);
    int ver=readyVersion(row,ws.versions[i],Math.max(0,now-ws.rowAt[i]),Math.max(0,now-ws.versionAt[i]));
    boolean eligible=ver>0&&ver<target&&ManualUpdatePlan.validMac(java.util.Arrays.copyOfRange(row,8,14));
    displayed[i]=eligible?ws.new Selection(i):null;displayedRelease[i]=target;
    host.put(details[i],ws.description(i)+(eligible?"\nДоступно: "+catalogVersion(target):ver>=target&&target>0?"\nАктуальна версія":"\nПотрібні актуальні дані та заряд ≥20%"));
    actions[i].setEnabled(eligible);actions[i].setAlpha(eligible?1f:.45f);
   }
   empty.setVisibility(count==0?View.VISIBLE:View.GONE);
   host.handler.postDelayed(this,1200);
  }};
  refresh.run();if(!ws.listed&&host.mini.ota==null)ws.send(0,0,0);
 }
 void confirmPlan(final AppUpdateCatalog app,final int lamp,final int buttons){
  final String controller=connectionKey;
  final int session=host.mini.connectionGeneration;
  if(!controller.equals(key())){host.toast("Лампа змінилася. Повторіть перевірку.");return;}
  if(!LocalWifiUpdater.idle(host)){host.toast("Завершіть питання перед оновленням");return;}
  StringBuilder body=new StringBuilder();
  if(app!=null)body.append("Застосунок: ").append(app.version).append("\n");
  if(lamp>0)body.append("Лампа: ").append(catalogVersion(lamp)).append("\n");
  if(buttons>0)body.append("Сумісні кнопки: ").append(catalogVersion(buttons)).append("\n");
  body.append("\n");
  if(lamp>0)body.append("Лампа перезапуститься. ");
  body.append("Не починайте гру й не вимикайте живлення до завершення оновлення.");
  AlertDialog child=new ProductDialog.Builder(host,R.style.ProductDialog)
      .setTitle("Почати оновлення?").setMessage(body.toString())
      .setNegativeButton("Скасувати",null).setPositiveButton("Оновити",(d,w)->{
       if(!canApprove(d))return;
       if(session!=host.mini.connectionGeneration||!controller.equals(key())||
           lamp!=plannedLamp()||buttons!=plannedButtons()||app!=(appNew()?appOffer():null)){
        host.toast("Лампа або версія змінилася. Повторіть перевірку.");return;
       }
       if(!host.otaNotice.manual.begin(app,lamp,buttons,null))host.toast("Не вдалося розпочати оновлення. Перевірте підключення.");
       render();
      }).create();
  showChild(child);
 }
 void action(){
  if(closed||childDialog!=null&&childDialog.isShowing())return;
  if(mode==RECOVER&&host.mini.connected()&&!UpdateCoordinator.busy(host)){close();ManagedUpdateScreen.show(host);return;}
  if(!canOpenPanel()||appChecking||mode==CHECKING)return;
  installMessage="";
  if(!appNew()&&host.otaNotice.prepared(host.otaNotice.preparedRelease)){
   if(host.otaNotice.firmwareAllowed()){int release=host.otaNotice.preparedRelease;close();ManagedUpdateScreen.showAndInstall(host,release);}
   else checkApp();
   return;
  }
  AppUpdateCatalog app=appNew()?appOffer():null;
  int lamp=plannedLamp(),buttons=plannedButtons();
  if(lamp>0||buttons>0){confirmPlan(app,lamp,buttons);return;}
  if(app!=null){
   if(!host.otaNotice.manual.begin(app,0,0,null))host.toast("Не вдалося розпочати оновлення. Перевірте підключення.");
   render();return;
  }
  check();checkApp();
 }
}
