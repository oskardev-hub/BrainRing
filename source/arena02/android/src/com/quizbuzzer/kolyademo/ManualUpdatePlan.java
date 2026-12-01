package com.quizbuzzer.kolyademo;

import android.content.SharedPreferences;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.UUID;
import org.json.JSONObject;
import java.util.Arrays;

/** A finite, explicitly requested update job. No catalogue or pairing event
 * grants permission to install firmware. Persist only the user's exact plan
 * so Android replacement and the controller reboot can finish that job. */
final class ManualUpdatePlan {
 static final String KEY="manualUpdatePlan457";
 static final int APP=UpdatePhase.APP,APP_WAIT=UpdatePhase.APP_WAIT,LAMP=UpdatePhase.LAMP,LAMP_DOWNLOAD=UpdatePhase.LAMP_DOWNLOAD,LAMP_INSTALL=UpdatePhase.LAMP_INSTALL,LAMP_WAIT=UpdatePhase.LAMP_WAIT,BUTTON=UpdatePhase.BUTTON,BUTTON_DOWNLOAD=UpdatePhase.BUTTON_DOWNLOAD,BUTTON_SEND=UpdatePhase.BUTTON_SEND,BUTTON_WAIT=UpdatePhase.BUTTON_WAIT;
 private static ManualUpdatePlan process;
 private static Context processContext;
 MainActivity h;
 private Context app;
 final Handler work=new Handler(Looper.getMainLooper());
 String planId="";
 static ManualUpdatePlan attach(MainActivity host){
  Context context=host.getApplicationContext();
  if(process==null||processContext!=context){
   if(process!=null){process.operation.renew();process.work.removeCallbacksAndMessages(null);process.h=null;}
   processContext=context;process=new ManualUpdatePlan(host);process.app=context;
  }else{
   if(process.h!=null&&process.h!=host)process.detach(process.h);
   process.h=host;process.work.removeCallbacks(process.detachedDeadline);
  }
  return process;
 }
 boolean attached(){return h!=null&&!h.destroyed&&h.ownsSession();}
 void detach(MainActivity host){
  if(h!=host)return;
  // A pre-submit observation cannot authorize a write after its UI retires.
  // The journal callback of an already submitted write remains independent.
  boolean interruptedBeforeSend=phase==BUTTON_SEND&&sending;
  operation.renew();sending=false;work.removeCallbacks(buttonStartRetry);h=null;
  if(interruptedBeforeSend){finish("Перевірку перед запуском перервано. Команду не надіслано.");return;}
  if(active())work.postDelayed(detachedDeadline,Math.max(1,Math.min(expires-System.currentTimeMillis(),phaseUntil>0?phaseUntil-now():Long.MAX_VALUE)));
 }
 final Runnable detachedDeadline=()->{if(h==null&&active())finish("Час плану минув. Перевірте стан контролера; повтор не надіслано.");};
 // A detached preparation has no fresh UI/session evidence authorizing its
 // next mutation. Complete the old plan conservatively; its receipt survives.
 static void detachedStageResult(Context c,String id,String address,int role,int target){
  ManualUpdatePlan p=process;
  if(p==null||processContext!=c.getApplicationContext())return;
  if(p.stageMatches(id,address,role,target))
   p.finish("Підготовка завершилася без екрана. Перевірте стан контролера перед продовженням.");
 }
 long now(){return SystemClock.elapsedRealtime();}

 final SharedPreferences store;
 int phase,appTarget,lampTarget,buttonTarget,controllerRelease;
 long expires,notBefore,nextReconnect,buttonSendUntil,phaseUntil;
 static final long PLAN_TTL=30*60*1000L;
 static final long RESUME_TIMEOUT=120000;
 static final long PREPARE_TIMEOUT=180000;
 static final long BUTTON_START_TIMEOUT=15000;
 final Runnable buttonStartRetry=new Runnable(){public void run(){if(phase==BUTTON_SEND)tryButtonStart();}};
 String address="",message="",buttonJournalId="";
 byte[] mac;
 AppUpdateCatalog appOffer;
 boolean sending;
 final OperationEpoch operation=new OperationEpoch();
 boolean current(long ticket,int expectedPhase){return attached()&&operation.current(ticket)&&phase==expectedPhase;}
 boolean expired(){return expires>0&&System.currentTimeMillis()>=expires||phaseUntil>0&&now()>=phaseUntil;}
 boolean stageMatches(String id,String controller,int role,int target){
  return active()&&id!=null&&!id.isEmpty()&&id.equals(planId)&&address.equals(controller)
   &&(role==1&&phase==LAMP_DOWNLOAD&&target==lampTarget&&target>0
      ||role==2&&phase==BUTTON_DOWNLOAD&&target==buttonTarget&&target>0);
 }
 ManualUpdatePlan(MainActivity h){this(h,null);}
 ManualUpdatePlan(MainActivity h,SharedPreferences store){this.h=h;this.store=store;}
 SharedPreferences prefs(){return store!=null?store:app!=null?app.getSharedPreferences("demo",0):h.getSharedPreferences("demo",0);}
 boolean active(){return phase!=0;}
 boolean firmwareAuthorized(){return attached()&&active()&&!expired()&&appTarget>0&&appTarget<=AppUpdateCatalog.installed(h)&&sameController()&&(lampTarget>0||buttonTarget>0);}
 boolean manualLamp(){return active()&&lampTarget>0;}
 int requestedButtonRelease(){return phase==BUTTON_DOWNLOAD?buttonTarget:0;}
 boolean sameController(){return attached()&&!address.isEmpty()&&address.equals(h.mini.reconnectAddress())&&h.mini.connected()&&!h.mini.userDetached;}
 static boolean validMac(byte[] m){if(m==null||m.length!=6||(m[0]&1)!=0)return false;int bits=0;for(byte b:m)bits|=b;return bits!=0;}
 static byte[] decodeMac(String s){if(s.isEmpty())return null;if(!s.matches("[0-9a-f]{12}"))throw new IllegalArgumentException("MAC");byte[] m=new byte[6];for(int i=0;i<6;i++)m[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);if(!validMac(m))throw new IllegalArgumentException("MAC");return m;}
 static boolean validTargets(int app,int lamp,int button,int controller,String address,byte[] mac){
  if(app<0||lamp<0||button<0||app==0&&lamp==0&&button==0)return false;
  if(mac!=null&&(button==0||!validMac(mac)))return false;
  if(lamp>0||button>0){
   if(address==null||!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)||controller<=0)return false;
   if(lamp>0&&controller!=lamp||button>0&&controller<2160025)return false;
  }
  return true;
 }
 void restore(){
  if(!attached()||active())return;String raw=prefs().getString(KEY,"");if(raw.isEmpty())return;
  try{
   JSONObject j=new JSONObject(raw);int p=j.getInt("phase");long end=j.getLong("expires");
   if(end<=System.currentTimeMillis()||end-System.currentTimeMillis()>PLAN_TTL ){prefs().edit().remove(KEY).apply();return;}
   address=j.getString("address");appTarget=j.getInt("app");lampTarget=j.getInt("lamp");buttonTarget=j.getInt("button");controllerRelease=j.getInt("controller");mac=decodeMac(j.optString("mac",""));buttonJournalId=j.optString("buttonJournalId","");if(!buttonJournalId.isEmpty())java.util.UUID.fromString(buttonJournalId);
   
   if(!validTargets(appTarget,lampTarget,buttonTarget,controllerRelease,address,mac)
     ||p==APP_WAIT&&appTarget==0||p==LAMP_WAIT&&lampTarget==0||p==BUTTON_WAIT&&buttonTarget==0)throw new IllegalArgumentException("plan");
   String restoredId=j.optString("id","");if(restoredId.isEmpty())restoredId=UUID.randomUUID().toString();else UUID.fromString(restoredId);
   if(!UpdatePhase.restorable(p)&&!LocalWifiUpdater.matchesPlan(h,restoredId,p,address,lampTarget,buttonTarget)){prefs().edit().remove(KEY).apply();return;}
   long wall=System.currentTimeMillis(),maxPhase=UpdatePhase.timeout(p,PREPARE_TIMEOUT,RESUME_TIMEOUT);
   long phaseEnd=j.optLong("phaseExpires",Math.min(end,wall+maxPhase));
   if(phaseEnd<=wall||phaseEnd>end||phaseEnd-wall>maxPhase)throw new IllegalArgumentException("phase deadline");
   long earliest=j.optLong("notBeforeWall",wall+1500);
   if(earliest>end||earliest-wall>maxPhase)throw new IllegalArgumentException("notBefore");
   operation.renew();planId=restoredId;phase=p;expires=end;notBefore=now()+Math.max(0,earliest-wall);phaseUntil=now()+phaseEnd-wall;message=p==LAMP_DOWNLOAD||p==BUTTON_DOWNLOAD?"Підготовка прошивки триває":p==BUTTON_WAIT?"Перевіряємо результат запуску кнопок":p==LAMP_WAIT?"Перевіряємо перезапуск контролера":"Перевіряємо встановлення застосунку";
  }catch(Exception e){prefs().edit().remove(KEY).apply();phase=0;planId="";}
 }
 void save(){
  if(!active()){prefs().edit().remove(KEY).apply();return;}
  try{
   if(planId.isEmpty())planId=UUID.randomUUID().toString();
   long wall=System.currentTimeMillis(),mono=now();
   JSONObject j=new JSONObject();j.put("id",planId);j.put("phaseExpires",Math.min(expires,wall+Math.max(0,phaseUntil>0?phaseUntil-mono:UpdatePhase.timeout(phase,PREPARE_TIMEOUT,RESUME_TIMEOUT))));j.put("notBeforeWall",Math.min(expires,wall+Math.max(0,notBefore-mono)));j.put("phase",phase);j.put("expires",expires);j.put("address",address);j.put("app",appTarget);j.put("lamp",lampTarget);j.put("button",buttonTarget);j.put("controller",controllerRelease);j.put("mac",mac==null?"":AppInstaller.hex(mac));j.put("buttonJournalId",buttonJournalId);
   if(!prefs().edit().putString(KEY,j.toString()).commit())throw new IllegalStateException("persist");
  }catch(Exception e){finish("Не вдалося зберегти план оновлення");}
 }
 boolean move(int p,String text){if(!UpdatePhase.allows(phase,p))return false;if(active()&&expired()){finish("Час плану минув. Перевірте стан контролера.");return false;}phase=p;phaseUntil=now()+UpdatePhase.timeout(p,PREPARE_TIMEOUT,RESUME_TIMEOUT);message=text;save();render();return phase==p;}
 void render(){if(attached()&&h.softwareUpdates!=null)h.softwareUpdates.render();}
 void finish(String text){operation.renew();work.removeCallbacksAndMessages(null);buttonSendUntil=phaseUntil=0;phase=0;sending=false;planId="";buttonJournalId="";mac=null;appOffer=null;appTarget=lampTarget=buttonTarget=controllerRelease=0;prefs().edit().remove(KEY).apply();message=text;if(attached()){if(h.softwareUpdates!=null){h.softwareUpdates.installMessage=text;h.softwareUpdates.nextActivity=0;render();}else h.toast(text);}}
 boolean canCancelWaiting(){return active()&&!sending&&!laneBusy()&&(phase==APP_WAIT||phase==LAMP_WAIT||phase==LAMP||phase==BUTTON||phase==BUTTON_SEND||phase==BUTTON_WAIT);}
 void cancel(){if(canCancelWaiting())finish(phase==BUTTON_WAIT?"Спостереження зупинено. Контролер може продовжувати оновлення кнопок.":"План оновлення скасовано. Можна запустити оновлення знову.");}
 static int resumedLampDecision(int installed,int target){return installed<=0?0:installed==target?1:installed>target?-1:0;}

 boolean begin(AppUpdateCatalog app,int lamp,int button,byte[] selected){
  if(!attached()||active()||UpdateLane.transferBusy(h))return false;
  if(lamp<0||button<0||selected!=null&&(button==0||!validMac(selected)))return false;
  int installed=PhoneOtaCatalog.installed(h.mini.firmwareVersion);
  if((lamp>0||button>0)&&(!h.mini.connected()||h.mini.userDetached||h.mini.reconnectAddress()==null))return false;
  if(button>0&&Math.max(installed,lamp)<2160025){h.toast("Спочатку оновіть контролер до версії 0.2.16 (25)");return false;}
  address=h.mini.reconnectAddress()==null?"":h.mini.reconnectAddress();controllerRelease=lamp>0?lamp:installed;mac=selected==null?null:selected.clone();
  int requestedApp=app==null?0:app.code;
  if(!validTargets(requestedApp,lamp,button,controllerRelease,address,mac))return false;
  if(requestedApp<=AppUpdateCatalog.installed(h)&&lamp<=installed&&button==0)return false;
  if(lamp>0&&lamp<installed)return false;
  operation.renew();planId=UUID.randomUUID().toString();buttonJournalId="";nextReconnect=0;notBefore=0;appOffer=app;appTarget=requestedApp;lampTarget=lamp;buttonTarget=button;expires=System.currentTimeMillis()+PLAN_TTL;
  move(appTarget>AppUpdateCatalog.installed(h)?APP:lampTarget>installed?LAMP:BUTTON,"Оновлення запущено");if(!active())return false;tick();return true;
 }
 boolean laneBusy(){return !attached()||UpdateLane.transferBusy(h);}
 void tick(){
  if(!active()||!attached()||!h.foreground)return;
  if(System.currentTimeMillis()>=expires){finish(phase==BUTTON_WAIT?"Час спостереження минув. Результат кнопок не підтверджено.":"Час оновлення минув. Запустіть його повторно.");return;}
  if(!address.isEmpty()&&h.mini.userDetached){finish("Контролер від’єднано. План скасовано.");return;}
  if(phase==BUTTON_SEND){tryButtonStart();return;}
  if(phaseUntil>0&&h.now()>=phaseUntil&&!laneBusy()&&!sending){
   finish(phase==BUTTON_WAIT?"Час спостереження минув. Перевірте стан кнопок; повтор не надіслано.":"Очікування завершено. Перевірте стан і повторіть оновлення.");return;
  }
  if(laneBusy()||sending)return;
  if(phase==APP){
   if(appOffer==null){finish("Перевірте оновлення застосунку ще раз");return;}
   if(!move(APP_WAIT,"Встановіть застосунок у системному вікні Android"))return;
   if(!AppInstaller.start(h,appOffer))finish("Не вдалося розпочати оновлення застосунку");
   return;
  }
  if(phase==APP_WAIT){
   if(AppUpdateCatalog.installed(h)<appTarget){message="Очікуємо встановлення застосунку";render();return;}
   if(lampTarget==0&&buttonTarget==0){finish("Застосунок оновлено");return;}
   if(!move(lampTarget>0?LAMP:BUTTON,"Застосунок оновлено"))return;
  }
  if(!sameController()){
   if(h.mini.connected()&&!address.equals(h.mini.reconnectAddress())){finish("Підключено інший контролер. План скасовано.");return;}
   message="Очікуємо підключення контролера";render();
   if(!address.isEmpty()&&!h.mini.active()&&h.now()>=nextReconnect){nextReconnect=h.now()+12000;h.updateSessionLease().repository.reconnectSaved(h.updateSessionLease(),address);}
   return;
  }
  int installed=PhoneOtaCatalog.installed(h.mini.firmwareVersion);
  // A frozen checkpoint can report a non-idle game. Verify and release it
  // before testing gameplay readiness, or a resumed plan can deadlock.
  if(phase==LAMP_WAIT){
   int decision=resumedLampDecision(installed,lampTarget);
   if(decision<0){finish("Версія контролера змінилася. Перевірте оновлення знову.");return;}
   message=decision==1?"Перевіряємо стан оновленого контролера":"Очікуємо підтвердження версії контролера";render();
   if(installed>0&&h.now()>=notBefore)verifyLamp();
   return;
  }
  if(phase==BUTTON_WAIT){
   if(installed!=controllerRelease){finish("Версія контролера змінилася. Результат кнопок не підтверджено.");return;}
   if(h.now()>=notBefore)pollButtons();return;
  }
  if(!LocalWifiUpdater.idle(h)){message="Очікуємо завершення поточного питання";render();return;}
  if(phase==LAMP){
   if(installed==lampTarget){notBefore=h.now();if(!move(LAMP_WAIT,"Перевіряємо стан контролера"))return;}
   else if(installed>lampTarget){finish("Версія контролера змінилася. Перевірте оновлення.");return;}
   else if(!h.otaNotice.appCatalogueChecked){h.otaNotice.nextCheck=0;return;}
   else if(h.otaNotice.prepared(lampTarget)){if(!move(LAMP_INSTALL,"Контролер готовий до встановлення"))return;}
   else{
    h.otaNotice.firmware=lampTarget;if(!move(LAMP_DOWNLOAD,"Завантажуємо прошивку контролера"))return;
    LocalWifiUpdater.start(h,1,lampTarget,false);
    if((LocalWifiUpdater.get(h)==null))finish("Не вдалося розпочати оновлення контролера");return;
   }
  }
  if(phase==LAMP_INSTALL){
   if(!h.otaNotice.prepared(lampTarget)){finish("Підготовка контролера не підтверджена");return;}
   if(h.softwareUpdates!=null)h.softwareUpdates.close();
   ManagedUpdateScreen.showAndInstall(h,lampTarget);return;
  }

  if(phase==BUTTON){
   if(buttonTarget==0){finish("Оновлення завершено");return;}
   if(installed!=controllerRelease||installed<2160025){finish("Контролер змінився. Перевірте оновлення.");return;}
   if(!h.otaNotice.appCatalogueChecked){h.otaNotice.nextCheck=0;return;}
   if(!move(BUTTON_DOWNLOAD,"Перевіряємо збережений BIN кнопок"))return;LocalWifiUpdater.startButtonCache(h);
   if((LocalWifiUpdater.get(h)==null))finish("Не вдалося підготувати прошивку кнопок");return;
  }

 }
 void stageResult(String id,String controller,int role,int target,int reported,boolean ok,String why){
  if(!attached()||!stageMatches(id,controller,role,target))return;
  if(expired()||!sameController()){finish("План прострочено або контролер змінився. Перевірте стан.");return;}
  if(role==1){if(ok&&reported==target)lampPrepared(reported);else lampFailed();}
  else buttonPrepared(reported,ok,why);
 }
 void lampPrepared(int release){if(phase==LAMP_DOWNLOAD&&release==lampTarget)move(LAMP_INSTALL,"Контролер готовий до встановлення");}
 boolean armLampRestart(){
  if(phase!=LAMP_INSTALL)return false;
  notBefore=h.now()+18000;
  return move(LAMP_WAIT,"Очікуємо підтвердження перезапуску контролера");
 }
 void lampRestart(){if(phase==LAMP_INSTALL)armLampRestart();}
 void lampCommitRejected(int code){if(phase==LAMP_WAIT)finish("Контролер відхилив активацію · код "+code+". Перевірте стан.");}
 void lampFailed(){if(phase==LAMP_DOWNLOAD||phase==LAMP_INSTALL)finish("Оновлення контролера не завершено");}
 void buttonPrepared(int release,boolean ok,String why){
  if(!attached()||phase!=BUTTON_DOWNLOAD)return;
  if(!ok||release!=buttonTarget){finish(why==null?"Прошивку кнопок не підтверджено":why);return;}
  if(!move(BUTTON_SEND,"Надсилаємо команду запуску кнопок"))return;buttonSendUntil=h.now()+BUTTON_START_TIMEOUT;work.removeCallbacks(buttonStartRetry);work.post(buttonStartRetry);
 }
 void verifyLamp(){
  final long ticket=operation.capture();
  FirmwareBleLink l=FirmwareBleLink.acquire(h.mini,new FirmwareBleLink.Failure(){public void failed(String why){if(current(ticket,LAMP_WAIT)){sending=false;finish(why);}}},false);
  if(l==null){message="Очікуємо вільний Bluetooth-канал";render();return;}sending=true;l.exchangeTimeoutMs=10000;byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  l.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] ignored){if(!current(ticket,LAMP_WAIT)){l.release();return;}if((ignored[4]&255)!=0){l.release();sending=false;notBefore=h.now()+2000;return;}l.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] b){
   if(!current(ticket,LAMP_WAIT)){l.release();return;}
   int st=(b[5]&255)-16;
   if((b[4]&255)!=0||!sameController()){l.release();sending=false;finish("Не підтверджено стан контролера");return;}
   OtaCommandJournal.observe(h,b);
   if(st==8&&(b[6]&2)!=0){l.exchange(20,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] r){l.release();if(!current(ticket,LAMP_WAIT))return;sending=false;if((r[4]&255)==0&&((r[5]&255)-16)!=8&&((r[5]&255)-16)!=10){OtaCommandJournal.observe(h,r);if(PhoneOtaCatalog.installed(h.mini.firmwareVersion)==lampTarget)lampDone();else finish("Стан гри відновлено. Нову прошивку не підтверджено; повторіть оновлення.");}else {message="Перевіряємо відновлення стану";notBefore=h.now()+2000;render();}}});return;}
   l.release();sending=false;
   if(st==10){finish("Попереднє встановлення не завершено");ManagedUpdateScreen.showRecoveryStatus(h,b);return;}
   if(st==7||st==8){message="Очікуємо підтвердження готовності контролера";notBefore=h.now()+2000;render();return;}
   if(st==5){finish("Контролер повідомив про помилку OTA · код "+(b[7]&255));return;}
   if(st!=0&&st!=3&&st!=4&&st!=11){message="Очікуємо завершення операції контролера";render();notBefore=h.now()+2000;return;}
   if(PhoneOtaCatalog.installed(h.mini.firmwareVersion)==lampTarget)lampDone();else{message="Очікуємо підтвердження нової версії";notBefore=h.now()+2000;render();}
  }});}});
 }
 void lampDone(){if(buttonTarget>0)move(BUTTON,"Контролер оновлено");else finish("Контролер оновлено");}
 boolean startingButtons(){return phase==BUTTON_SEND;}
 static boolean startTimedOut(long now,long until){return until>0&&now>=until;}
 void tryButtonStart(){
  work.removeCallbacks(buttonStartRetry);
  if(phase!=BUTTON_SEND||!attached()||sending)return;
  if(expired()||startTimedOut(h.now(),buttonSendUntil)){
   finish("Не вдалося надіслати команду за 15 секунд. Натисніть «Оновити все» повторно.");return;
  }
  if(!h.foreground||!sameController()||laneBusy()||!LocalWifiUpdater.idle(h)){
   message="Очікуємо Bluetooth та готовність контролера";render();work.postDelayed(buttonStartRetry,200);return;
  }
  sendButtons();
  if(phase==BUTTON_SEND&&!sending)work.postDelayed(buttonStartRetry,200);
 }
 static String startReply(int error){
  switch(error){
   case 0:return "Команду прийнято · оновлення кнопок запущено";
   case 3:return "Контролер не зміг зберегти чергу (код 3). Повторіть.";
   case 6:return "Збережена прошивка не відповідає вибраній версії (код 6).";
   case 11:return "Контролер зайнятий (код 11). Повторіть після завершення.";
   case 12:return "Завершіть поточне питання (код 12).";
   case 13:return "Немає готових кнопок. Розбудіть кнопку; потрібно щонайменше 20% заряду.";
   default:return "Не вдалося запустити оновлення кнопок · код "+error;
  }
 }
 void sendButtons(){
  if(!sameController()||PhoneOtaCatalog.installed(h.mini.firmwareVersion)!=controllerRelease){finish("Контролер змінився");return;}
  final long ticket=operation.capture();
  FirmwareBleLink l=FirmwareBleLink.acquire(h.mini,new FirmwareBleLink.Failure(){public void failed(String why){
   if(current(ticket,BUTTON_WAIT)){sending=false;notBefore=h.now()+3000;message="Відповідь втрачено. Перевіряємо стан без повторного запуску";render();}
   else if(current(ticket,BUTTON_SEND)){sending=false;finish(why);}
  }},false);
  if(l==null){message="Очікуємо вільний Bluetooth-канал";render();return;}
  sending=true;message="Перевіряємо стан перед запуском кнопок";render();l.exchangeTimeoutMs=10000;byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  final byte[] selected=mac==null?null:mac.clone();final int release=buttonTarget;
  l.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] reply){
   if(!current(ticket,BUTTON_SEND)){l.release();return;}
   if(!h.foreground){l.release();sending=false;finish("Запуск кнопок не надіслано: екран закрито.");return;}
   if((reply[4]&255)!=0){l.release();finish("Контролер не підтвердив сеанс OTA");return;}
   l.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] status){
    if(!current(ticket,BUTTON_SEND)){l.release();return;}
   if(!h.foreground){l.release();sending=false;finish("Запуск кнопок не надіслано: екран закрито.");return;}
    if(!sameController()||PhoneOtaCatalog.installed(h.mini.firmwareVersion)!=controllerRelease||!LocalWifiUpdater.idle(h)){l.release();finish("Контролер не готовий до запуску кнопок");return;}
    OtaCommandJournal.observe(h,status);
    if(!OtaCommandJournal.buttonQuiet(status)){l.release();finish("Контролер виконує іншу операцію. Повтор не надіслано.");return;}
    if(ButtonOtaTargets.supported(reply)){
     ButtonOtaTargets.capture(l,selected,()->current(ticket,BUTTON_SEND),targets->{
      if(targets==null){l.release();finish("Не вдалося підтвердити список кнопок. Запуск не надіслано.");return;}
      submitButtons(l,ticket,selected,release,targets);
     });
    }else submitButtons(l,ticket,selected,release,"");
   }});
  }});
 }
 void submitButtons(FirmwareBleLink l,long ticket,byte[] selected,int release,String targets){
    if(!current(ticket,BUTTON_SEND)||!h.foreground||expired()||startTimedOut(h.now(),buttonSendUntil)||!sameController()||!LocalWifiUpdater.idle(h)||PhoneOtaCatalog.installed(h.mini.firmwareVersion)!=controllerRelease){l.release();if(current(ticket,BUTTON_SEND))finish("Контролер не готовий до запуску кнопок");return;}
    OtaCommandJournal journal=new OtaCommandJournal(h);
    OtaCommandJournal.Entry entry=journal.beforeSend(OtaCommandJournal.Kind.BUTTON_START,address,release,selected,targets);
    if(entry==null){l.release();finish("Не вдалося зберегти команду або попередній запуск не перевірено");return;}
    buttonJournalId=entry.id;notBefore=now()+4000;
    if(!move(BUTTON_WAIT,"Очікуємо підтвердження запуску кнопок")){journal.mark(entry,OtaCommandJournal.Phase.NOT_SENT,-1);l.release();return;}
    byte[] payload=new byte[selected==null?4:10];if(selected!=null)System.arraycopy(selected,0,payload,0,6);FirmwareFile.word(payload,selected==null?0:6,release);
    l.exchange(selected==null?27:26,payload,new FirmwareBleLink.Reply(){public void received(byte[] b){
     int error=b[4]&255;
     journal.mark(entry,error==0?OtaCommandJournal.Phase.ACCEPTED:OtaCommandJournal.Phase.REJECTED,error);
     l.release();if(!current(ticket,BUTTON_WAIT))return;sending=false;
     if(error!=0){finish(startReply(error));return;}
     message="Команду прийнято. Перевіряємо стан кнопок";render();
    }});
 }
 void pollButtons(){
  final long ticket=operation.capture();
  FirmwareBleLink l=FirmwareBleLink.acquire(h.mini,new FirmwareBleLink.Failure(){public void failed(String why){if(current(ticket,BUTTON_WAIT)){sending=false;notBefore=h.now()+4000;message="Очікуємо зв’язок для перевірки кнопок";render();}}},false);
  if(l==null){notBefore=h.now()+1000;return;}
  sending=true;l.exchangeTimeoutMs=10000;byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  l.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] r){
   if(!current(ticket,BUTTON_WAIT)){l.release();return;}
   if((r[4]&255)!=0){l.release();sending=false;notBefore=h.now()+4000;return;}
   l.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] b){
    if(!current(ticket,BUTTON_WAIT)){l.release();return;}notBefore=h.now()+4000;
    if(!sameController()||PhoneOtaCatalog.installed(h.mini.firmwareVersion)!=controllerRelease||!OtaCommandJournal.validStatus(b)){l.release();sending=false;return;}
    OtaCommandJournal.observe(h,b);
    String report=buttonObservation(b);
    if(OtaCommandJournal.buttonQuiet(b)){
     OtaCommandJournal journal=new OtaCommandJournal(h);OtaCommandJournal.Entry entry=null;
     try{entry=journal.read(OtaCommandJournal.Kind.BUTTON_START,address);}catch(Exception ignored){}
     if(ButtonOtaTargets.supported(r)&&entry!=null&&entry.release==buttonTarget&&entry.id.equals(buttonJournalId)&&!entry.targets.isEmpty()){
      final OtaCommandJournal.Entry expected=entry;
      ButtonOtaTargets.verify(l,entry.targets,buttonTarget,()->current(ticket,BUTTON_WAIT)&&sameController()&&PhoneOtaCatalog.installed(h.mini.firmwareVersion)==controllerRelease,(evidence,exact,newer,unknown,total)->{
       l.release();if(!current(ticket,BUTTON_WAIT))return;sending=false;
       String summary=ButtonOtaTargets.summary(exact,newer,unknown,total);
       if(!journal.recordEvidence(expected,evidence))summary+=" · результат не збережено";
       finish(summary+" · записів у черзі: "+(b[8]&255));
      });return;
     }
     l.release();sending=false;finish(report);return;
    }
    l.release();sending=false;message=report;render();
   }});
  }});
 }
 static String buttonObservation(byte[] b){
  if(!OtaCommandJournal.validStatus(b))return "Стан кнопок не підтверджено";
  int pending=b[8]&255;
  if(!OtaCommandJournal.buttonQuiet(b))return "Контролер виконує OTA · записів у черзі: "+pending;
  if(pending>0)return "Активної передачі немає · записів у черзі: "+pending+". Версії кнопок не підтверджено.";
  return "Контролер не повідомляє про активну передачу чи чергу. Версії окремих кнопок не підтверджено.";
 }
}
