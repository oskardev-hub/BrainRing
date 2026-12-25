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
 TextView status,statusHint,version,appVersion,buttonVersion,primary,cancelWaiting;
 FrameLayout mark;
 int markStyle=-1;
 String layoutKey="";
 boolean stagedLamp;int stagedRelease,stagedGeneration=-1;
 boolean stagedHere(){return stagedLamp&&host.mini.connected()&&stagedGeneration==host.mini.connectionGeneration;}
 long nextActivity;boolean activityReading;
 int buttonPending=-1,buttonState=-1,buttonPhase=0,buttonLatest=0,cachedButtonRelease=-1,nextLampButton=0;
 boolean retryRequested=false,buttonCachePresent=false;
 ExpressiveProgress progress;
 AppUpdateCatalog appLatest;
 boolean closed=false,appChecking=false,appInstalling=false,appError=false,appChecked=false,checkingState=false;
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
  UpdateAlerts.clear(host);
  host.softwareUpdates=this;
  ScrollView scroll=new ProductScrollView(host);
  LinearLayout box=host.col();
  scroll.addView(box,new ScrollView.LayoutParams(-1,-2));
  box.setPadding(host.dp(16),host.dp(4),host.dp(16),host.dp(8));
  LinearLayout hero=host.col();
  hero.setPadding(host.dp(16),host.dp(16),host.dp(16),host.dp(16));
  hero.setBackground(host.shape(UiPalette.VIOLET,26,0));
  box.addView(hero,new LinearLayout.LayoutParams(-1,-2));

  mark=new FrameLayout(host);
  mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  LinearLayout.LayoutParams badge=new LinearLayout.LayoutParams(host.dp(52),host.dp(52));
  badge.rightMargin=host.dp(12);
  LinearLayout head=host.row();
  head.addView(mark,badge);hero.addView(head);
  status=host.text("",18,host.INK);status.setTypeface(UiType.display(host));status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
  if(android.os.Build.VERSION.SDK_INT>=28)status.setAccessibilityHeading(true);
  status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  head.addView(status,new LinearLayout.LayoutParams(0,-2,1));
  statusHint=host.text("",14,host.MUTED);
  statusHint.setGravity(Gravity.START);statusHint.setPadding(0,host.dp(10),0,0);
  hero.addView(statusHint,new LinearLayout.LayoutParams(-1,-2));
  progress=new ExpressiveProgress(host,"Триває оновлення або перевірка");
  primary=host.button("Перевірити оновлення",host.ACC,host.ON_ACC,v->action());
  primary.setMinimumHeight(host.dp(52));
  FrameLayout actionSlot=new FrameLayout(host);
  FrameLayout.LayoutParams under=new FrameLayout.LayoutParams(-1,-2);under.topMargin=host.dp(22);
  actionSlot.addView(primary,under);
  FrameLayout.LayoutParams indicator=new FrameLayout.LayoutParams(-1,host.dp(12),Gravity.TOP);
  indicator.topMargin=host.dp(5);
  actionSlot.addView(progress,indicator);
  hero.addView(actionSlot,new LinearLayout.LayoutParams(-1,-2));
  cancelWaiting=host.textAction("Скасувати очікування",v->{host.otaNotice.manual.cancel();render();});
  hero.addView(cancelWaiting);

  host.gap(box,16);
  TextView components=host.text("Компоненти",14,host.MUTED);host.bold(components);
  if(android.os.Build.VERSION.SDK_INT>=28)components.setAccessibilityHeading(true);
  box.addView(components);host.gap(box,6);
  LinearLayout card=host.col();
  box.addView(card,new LinearLayout.LayoutParams(-1,-2));
  appVersion=row(card,"Застосунок",6,v->componentPanel(2));
  version=row(card,"Лампа",20,v->componentPanel(1));
  buttonVersion=row(card,"Кнопки",7,v->buttonPanel());
  host.uiWidgets.segments(card,UiPalette.ROW);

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
 TextView row(LinearLayout card,String name,int icon,View.OnClickListener open){
  LinearLayout line=host.row(),copy=host.col();
  line.setGravity(Gravity.CENTER_VERTICAL);
  line.setPaddingRelative(host.dp(12),host.dp(10),host.dp(14),host.dp(10));
  line.setMinimumHeight(host.dp(66));line.setFocusable(true);line.setOnClickListener(open);
  line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
  copy.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  View tile=host.uiWidgets.iconSeat(icon,host.ACC,StageTheme.alpha(host.ACC,34),40,22);
  tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
  LinearLayout.LayoutParams il=new LinearLayout.LayoutParams(host.dp(40),host.dp(40));il.setMarginEnd(host.dp(12));
  line.addView(tile,il);
  TextView label=host.text(name,15,host.INK);host.bold(label);copy.addView(label);host.gap(copy,2);
  TextView value=host.text("",13,host.MUTED);value.setMinLines(1);copy.addView(value);
  line.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
  line.addView(new ProductIcon(host,21,host.MUTED),new LinearLayout.LayoutParams(host.dp(15),host.dp(15)));
  card.addView(line,new LinearLayout.LayoutParams(-1,-2));
  line.setTag(name);
  return value;
 }
 void showComponent(TextView label,String detail){
  host.put(label,detail);
  View line=(View)label.getParent().getParent();
  String description=line.getTag()+". "+detail;
  if(!description.contentEquals(line.getContentDescription()==null?"":line.getContentDescription()))
   line.setContentDescription(description);
 }
 void showMark(int style){
  if(style==markStyle)return;
  markStyle=style;mark.removeAllViews();
  boolean good=style==1,issue=style==2;
  mark.setBackground(new Scallop(good?UiPalette.SUCCESS:issue?UiPalette.DANGER:UiPalette.IRIS,good?8:issue?6:12,good?.07f:issue?.08f:.045f));
  mark.addView(new ProductIcon(host,good?4:issue?18:14,good?0xff04170f:issue?0xff230606:UiPalette.ON_IRIS),
      new FrameLayout.LayoutParams(host.dp(28),host.dp(28),Gravity.CENTER));
 }
 void close(){
  if(closed)return;closed=true;generation++;appGeneration++;host.handler.removeCallbacks(tick);
  if(host.softwareUpdates==this)host.softwareUpdates=null;
  AlertDialog child=childDialog;childDialog=null;if(child!=null)child.dismiss();
  if(dialog!=null&&dialog.isShowing())dialog.dismiss();
 }
 String key(){return host.mini.connected()?host.mini.reconnectAddress()+"|"+host.mini.firmwareVersion:"";}
 boolean active(int check){return !closed&&!host.destroyed&&check==generation;}
 final Runnable tick=new Runnable(){public void run(){if(closed||host.destroyed)return;String now=key();if(!now.equals(connectionKey)){generation++;connectionKey=now;installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);latest=0;buttonPending=-1;buttonState=-1;buttonPhase=0;buttonLatest=0;cachedButtonRelease=-1;nextLampButton=0;buttonCachePresent=false;retryRequested=false;checkingState=false;mode=now.isEmpty()?DISCONNECTED:UNCHECKED;render();if(host.foreground)check();}render();if(host.now()>=nextActivity)readActivity();host.handler.postDelayed(this,700);}};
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
  else if(buttonState==6&&buttonPending>0&&mode!=CURRENT){heading="Оновлення кнопок триває";action="Оновлення…";}
  else if(working){heading=host.mini.connected()?"Шукаємо нові версії застосунку, лампи й кнопок":"Перевіряємо каталог застосунку та прошивки";action="Зачекайте…";}
  else if(mode==RECOVER){heading="Потрібно відновити лампу";action="Відновити роботу";}
  else if(appNew()){
   boolean suite=plannedLamp()>0||plannedButtons()>0;
   heading=suite?"Доступні оновлення":"Доступне оновлення застосунку";
   action=suite?"Оновити все":"Оновити застосунок";
  }
  else if(stagedHere()){heading="Прошивка на лампі готова"+(stagedRelease>0?" · "+stagedRelease:"");action="Перевірити й встановити";}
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
  else{heading="Версії ще не перевірено";action="Перевірити оновлення";}
  boolean recentMessage=!installMessage.isEmpty()&&!working&&mode!=RECOVER;
  boolean preparationIssue=!working&&!appNew()&&mode==AVAILABLE&&!host.otaNotice.prepared(latest)&&!host.otaNotice.preparationMessage.isEmpty();
  if(recentMessage)heading=installMessage;
  else if(preparationIssue)heading=host.otaNotice.preparationMessage;
  host.put(status,heading);

  boolean buttonBusy=buttonState==6&&buttonPending>0;
  String hint=appInstalling?"Підтвердьте встановлення, якщо Android попросить.":
      preparing||buttonTransfer?"Не вимикайте лампу, поки триває оновлення.":
      planned||working?"":
      buttonBusy?buttonHint(buttonState,buttonPhase):
      mode==RECOVER?"Відновіть лампу перед наступним оновленням.":
      appNew()&&(plannedLamp()>0||plannedButtons()>0)?"Спочатку застосунок, потім пристрої. Перед початком покажемо весь список.":
      appNew()?"Лампу підключати не потрібно. Android попросить підтвердити встановлення.":
      host.otaNotice.prepared(host.otaNotice.preparedRelease)?"Під час встановлення лампа перезапуститься.":
      mode==ERROR||appError?"Перевірте інтернет на телефоні й спробуйте ще раз.":
      mode==DISCONNECTED?"Застосунок можна оновити окремо. Підключіть лампу, щоб перевірити її та кнопки.":
      mode==USB?"Застосунок оновлюється окремо, без кабелю.":
      buttonState==5?buttonHint(buttonState,buttonPhase):
      mode==AVAILABLE?"Покажемо, що оновиться, перед встановленням.":
      mode==UNKNOWN?(latest>0?catalogVersion(latest)+". ":"")+"Підключіться до лампи знову, щоб прочитати її версію.":
      mode==UNCHECKED||!appChecked&&!appNew()?"Перевірте, чи є нова версія застосунку або прошивки.":"";
  if(preparationIssue&&!recentMessage)hint="Спробуйте ще раз, коли лампа буде підключена.";
  host.put(statusHint,hint);statusHint.setVisibility(hint.isEmpty()?View.GONE:View.VISIBLE);
  boolean issue=!working&&(mode==RECOVER||mode==ERROR||appError||mode==UNKNOWN||preparationIssue||buttonState==5);
  boolean current=!working&&!recentMessage&&mode==CURRENT&&appChecked&&!appNew()
      &&buttonPending<=0&&!buttonUpdateAvailable()&&buttonState!=6;
  showMark(issue?2:current?1:0);

  showComponent(version,!host.mini.connected()?(mode==DISCONNECTED&&latest>0?"На сервері · "+catalogVersion(latest):"Не підключено"):mode==AVAILABLE?
      installedVersion(host.mini.firmwareVersion)+" → "+catalogVersion(latest):
      installedVersion(host.mini.firmwareVersion)+(mode==CURRENT?" · актуально":mode==USB?" · через USB":mode==ERROR?" · не перевірено":""));
  AppUpdateCatalog shown=appOffer();
  showComponent(appVersion,AppUpdateCatalog.installedLabel(host)+(appNew()&&shown!=null?" → "+shown.version+" ("+shown.code+")":
      appChecked&&!appError&&!appChecking?" · актуально":appError?" · не перевірено":""));
  showComponent(buttonVersion,!host.mini.connected()?"Потрібна лампа":
      !working&&suiteButtons>0?"Після лампи: "+catalogVersion(suiteButtons):
      !ManualUpdatePlan.supportsButtons(installed)&&(buttonUpdateAvailable()||buttonPending>0)?"Спочатку оновіть лампу":
      buttonUpdateAvailable()?"Доступне оновлення":buttonPending>0?(buttonState==6?"Оновлюються":
          buttonState==5?"Оновлення не завершено":"Очікують оновлення: "+buttonPending):
      buttonPending==0&&buttonCachePresent?"Перегляньте версії":mode==USB?"Версії — у меню кнопок":"Версії ще не перевірено");

  host.put(primary,action);
  boolean enabled=mode==RECOVER&&host.mini.connected()&&!planned&&!preparing&&!buttonTransfer||!working&&!retryRequested&&buttonState!=6;
  primary.setEnabled(enabled);primary.setAlpha(enabled?1f:.75f);
  cancelWaiting.setVisibility(host.otaNotice.manual.canCancelWaiting()&&buttonState!=6?View.VISIBLE:View.GONE);
  progress.busy(working||buttonState==6);
  // Resize only when visible copy changes. Polling must not keep remeasuring
  // or moving the controls below a tap while the progress marker animates.
  String nextLayout=heading+"\n"+hint+"\n"+action+"\n"+version.getText()+"\n"+
      appVersion.getText()+"\n"+buttonVersion.getText()+"\n"+cancelWaiting.getVisibility();
  if(!nextLayout.equals(layoutKey)){layoutKey=nextLayout;if(dialog!=null&&dialog.isShowing())ProductDialog.resize(dialog,true);}
 }
 static String buttonHint(int state,int phase){
  if(state==6){
   switch(phase){
    case 40:return "Готуємо з’єднання з кнопкою.";
    case 41:return "Очікуємо кнопку. Тримайте її поруч із лампою.";
    case 42:case 43:return "Передаємо прошивку. Не вимикайте живлення.";
    case 44:return "Кнопка перезапускається. Перевіряємо версію.";
    case 45:return "Перевіряємо сумісність і підпис прошивки.";
    default:return "Тримайте кнопку поруч із лампою до завершення.";
   }
  }
  if(state==5){
   if(phase==46)return "Розбудіть кнопку й перевірте заряд. Потрібно щонайменше 20 %.";
   if(phase==47)return "Дочекайтеся повторної спроби.";
   if(phase==48)return "Завершіть поточне питання перед оновленням.";
   return "Оновлення не завершено. Перевірте заряд кнопки й спробуйте ще раз.";
  }
  return "";
 }
 // Kept for the dedicated device recovery/transfer screen.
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
  if(stagedHere()||buttonState==4||buttonState==0)nextActivity=host.now()+15000;
  if(host.otaNotice.manual.phase==ManualUpdatePlan.BUTTON_WAIT||
      host.otaNotice.manual.startingButtons()||host.otaNotice.manual.phase==ManualUpdatePlan.LAMP_WAIT)return;
  if(closed||retryRequested||activityReading||appNew()||appChecking||appInstalling||!host.foreground||
      LocalWifiUpdater.get(host)!=null||!host.mini.connected()||host.mini.ota!=null||checkingState)return;
  // The main screen doesn't render protocol logs, but still reads the same
  // verified state for queued work, recovery and the update journal.
  FirmwareBleLink l=FirmwareBleLink.acquire(host.mini,why->activityReading=false,false);
  if(l==null)return;
  activityReading=true;l.exchangeTimeoutMs=10000;final String statusKey=key();
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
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
  l.release();activityReading=false;
  if(closed||!statusKey.equals(key())||b==null||b.length!=20||(b[4]&255)!=0)return;
  OtaCommandJournal.observe(host,b);buttonPending=b[8]&255;buttonCachePresent=(b[6]&64)!=0;
  buttonState=(b[5]&255)-16;buttonPhase=b[19]&255;
  stagedLamp=buttonState==3&&(b[13]&255)==1;
  stagedRelease=stagedLamp&&(b[19]&255)==0xa3?FirmwareFile.word(b,9):0;
  stagedGeneration=host.mini.connectionGeneration;
  if(buttonState==6&&(installMessage.equals("Оновлення кнопок запущено")||installMessage.equals(ManualUpdatePlan.startReply(0))))installMessage="";
  if(buttonState==8||buttonState==10)mode=RECOVER;
  else if(mode==RECOVER){mode=UNCHECKED;nextActivity=0;check();}
  render();
 }
 boolean buttonUpdateAvailable(){return PhoneOtaCatalog.independentButtons(installed)&&cachedButtonRelease>=0&&buttonLatest>cachedButtonRelease&&buttonState!=6;}
 void check(){
  if(closed)return;installMessage="";final int run=++generation;connectionKey=key();installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);
  final boolean linked=host.mini.connected();
  if(linked&&FirmwareVersion.usb(host.mini.firmwareVersion)){mode=USB;latest=buttonLatest=0;render();nextActivity=0;return;}
  final int connectedRelease=linked?installed:0;
  mode=CHECKING;render();
  new Thread(new Runnable(){public void run(){
   int found=0,buttons=0,newLampButtons=0;boolean success=false;
   try{found=PhoneOtaCatalog.latest();success=true;}catch(Exception ignored){}
   try{if(PhoneOtaCatalog.independentButtons(connectedRelease))buttons=PhoneOtaCatalog.buttonRelease(connectedRelease);}catch(Exception ignored){}
   try{if(linked&&found>connectedRelease&&PhoneOtaCatalog.independentButtons(found))newLampButtons=PhoneOtaCatalog.buttonRelease(found);}catch(Exception ignored){}
   final int value=found,buttonValue=buttons,nextButtons=newLampButtons;final boolean ok=success;
   host.handler.post(new Runnable(){public void run(){if(!active(run))return;if(!connectionKey.equals(key())){mode=DISCONNECTED;render();return;}latest=value;buttonLatest=buttonValue;nextLampButton=nextButtons;mode=!linked&&ok?DISCONNECTED:result(installed,value,ok);render();nextActivity=0;if(!activityReading)readActivity();}});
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
 private void signedFile(String controller){
  if(closed||!host.foreground||mode==RECOVER||!controller.equals(key()))return;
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
  return true;
 }
 // The app installs beside a running game; the lamp and buttons need it closed.
 static String updateLabel(boolean endsGame){return endsGame?GameLane.END_AND_UPDATE:"Оновити";}
 void approved(boolean endsGame,Runnable begin){
  if(endsGame){GameLane.endThen(host,begin);return;}
  if(GameLane.open(host)){host.toast("Щойно почалася гра. Натисніть «Оновити» ще раз");return;}
  begin.run();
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
  String current=lamp?(!host.mini.connected()?"Не підключено":installedVersion(host.mini.firmwareVersion)):AppUpdateCatalog.installedLabel(host);
  String next=lamp?catalogVersion(target)+"\n\nЛампа перезапуститься. Кнопки не оновлюватимуться. Не вимикайте живлення.":offer==null?"Невідома":offer.version+" ("+offer.code+")";
  final boolean endsGame=lamp&&available&&GameLane.open(host);
  AlertDialog.Builder b=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lamp?"Лампа":"Застосунок")
   .setMessage((endsGame?GameLane.END_NOTE+"\n\n":"")+"Встановлено: "+current+(available?"\nДоступно: "+next:"\n"+(lamp&&mode==DISCONNECTED&&latest>0?"На сервері · "+catalogVersion(latest)+". Підключіть лампу для порівняння.":lamp&&FirmwareVersion.usb(host.mini.firmwareVersion)?"Ця прошивка лампи оновлюється через USB. Ігрові функції доступні.":lamp&&appNew()?"Спочатку оновіть застосунок":mode==CHECKING||appChecking?"Перевіряємо оновлення…":(lamp?mode==CURRENT:appChecked&&!appError&&offer!=null)?"Встановлено актуальну версію":(lamp?mode==ERROR:appError)?"Не вдалося перевірити версію":"Версію ще не перевірено")))
   .setNegativeButton("Закрити",null);
  if(available)b.setPositiveButton(updateLabel(endsGame),new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){
   if(!canApprove(d))return;
   if(lamp?(session!=host.mini.connectionGeneration||!selectedController.equals(key())||
       target!=plannedLamp()||appNew()):(!appNew()||offer!=appOffer())){
    host.toast("Лампа або версія змінилася. Повторіть перевірку.");return;
   }
   if(lamp){
    approved(endsGame,()->{
     // Closing the game re-reads the lamp, so this screen may be checking again.
     // The plan itself verifies the same lamp, a newer release and its signature.
     if(!host.otaNotice.manual.begin(null,target,0,null))host.toast("Не вдалося розпочати оновлення. Натисніть «Оновити» ще раз.");
    });
   }else if(!host.otaNotice.manual.begin(offer,0,0,null))host.toast("Не вдалося розпочати оновлення");
  }});
  // Keep the signed file fallback on the lamp itself, not in a
  // second settings area on the update screen.
  if(lamp&&host.mini.connected()&&mode!=RECOVER&&PhoneOtaCatalog.installed(host.mini.firmwareVersion)>0)
   b.setNeutralButton("З файлу .brota",(d,w)->{
    if(session!=host.mini.connectionGeneration||!selectedController.equals(key())){
     host.toast("Лампа змінилася. Повторіть перевірку.");return;
    }
    if(!canApprove(d))return;
    GameLane.beforeUpdate(host,()->signedFile(selectedController));
   });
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
     final int index=i;LinearLayout card=cards[i]=host.card();card.setBackground(host.shape(UiPalette.ROW,22,0));
     details[i]=host.text("",14,host.INK);card.addView(details[i]);host.gap(card,8);
     actions[i]=host.button("Оновити",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
      if(!canApprove(child)||!controller.equals(key())||displayed[index]==null||!displayed[index].current()){child.dismiss();return;}
      if(displayedRelease[index]!=buttonTarget()){host.toast("Версія оновлення змінилася. Перевірте її знову.");return;}
      byte[] current=ws.rows[index];long t=android.os.SystemClock.elapsedRealtime();int release=buttonTarget();
      int ver=readyVersion(current,ws.versions[index],Math.max(0,t-ws.rowAt[index]),Math.max(0,t-ws.versionAt[index]));
      if(current==null||ver<=0||ver>=release){host.toast("Дані кнопки змінилися. Перевірте заряд і версію.");return;}
      byte[] mac=java.util.Arrays.copyOfRange(current,8,14);
      if(!ManualUpdatePlan.validMac(mac)){host.toast("Не підтверджено кнопку");return;}
      GameLane.beforeUpdate(host,()->{
       if(host.otaNotice.manual.begin(null,0,release,mac))child.dismiss();
       else host.toast("Не вдалося розпочати оновлення");
      });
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
  final boolean endsGame=GameLane.open(host);
  StringBuilder body=new StringBuilder();
  if(endsGame)body.append(GameLane.END_NOTE).append("\n\n");
  if(app!=null)body.append("Застосунок: ").append(app.version).append("\n");
  if(lamp>0)body.append("Лампа: ").append(catalogVersion(lamp)).append("\n");
  if(buttons>0)body.append("Сумісні кнопки: ").append(catalogVersion(buttons)).append("\n");
  body.append("\n");
  if(lamp>0)body.append("Лампа перезапуститься. ");
  body.append("Не починайте гру й не вимикайте живлення до завершення оновлення.");
  AlertDialog child=new ProductDialog.Builder(host,R.style.ProductDialog)
      .setTitle("Почати оновлення?").setMessage(body.toString())
      .setNegativeButton("Скасувати",null).setPositiveButton(updateLabel(endsGame),(d,w)->{
       if(!canApprove(d))return;
       if(session!=host.mini.connectionGeneration||!controller.equals(key())||
           lamp!=plannedLamp()||buttons!=plannedButtons()||app!=(appNew()?appOffer():null)){
        host.toast("Лампа або версія змінилася. Повторіть перевірку.");return;
       }
       approved(endsGame,()->{
        if(!host.otaNotice.manual.begin(app,lamp,buttons,null))host.toast("Не вдалося розпочати оновлення. Перевірте підключення.");
        render();
       });
      }).create();
  showChild(child);
 }
 void action(){
  if(closed||childDialog!=null&&childDialog.isShowing())return;
  if(mode==RECOVER&&host.mini.connected()&&!UpdateCoordinator.busy(host)){close();ManagedUpdateScreen.show(host);return;}
  if(!canOpenPanel()||appChecking||mode==CHECKING)return;
  installMessage="";
  if(!appNew()&&stagedHere()){
   if(!host.otaNotice.firmwareAllowed()){checkApp();return;}
   final int release=stagedRelease;GameLane.beforeUpdate(host,()->{close();ManagedUpdateScreen.reviewStage(host,release);});return;
  }
  if(!appNew()&&host.otaNotice.prepared(host.otaNotice.preparedRelease)){
   if(host.otaNotice.firmwareAllowed()){final int release=host.otaNotice.preparedRelease;GameLane.beforeUpdate(host,()->{close();ManagedUpdateScreen.showAndInstall(host,release);});}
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
