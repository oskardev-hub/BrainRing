package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.content.DialogInterface;
import android.widget.TextView;

/** Approved server release -> inactive partition -> explicit single restart. */
final class ManagedUpdateScreen {
 UpdateCoordinator.Ticket ticket;
 static ManagedUpdateScreen get(MainActivity h){
  ManagedUpdateScreen s=UpdateCoordinator.processOwner(h,ManagedUpdateScreen.class);
  return s!=null&&s.mini==h.mini&&!h.destroyed&&h.ownsSession()?s:null;
 }
 // The UI is held only until submission; during a UI gap the in-flight
 // activation uses the process transport and the durable command journal.
 MainActivity host;
 final Context app;
 final MiniBle mini;
 final SessionRepository repository;
 final Handler work=new Handler(Looper.getMainLooper());
 boolean retained(){return repository.ownsStage(ticket);}
 static boolean retained(MainActivity h){
  ManagedUpdateScreen s=UpdateCoordinator.processOwner(h,ManagedUpdateScreen.class);
  return s!=null&&s.mini==h.mini&&s.retained();
 }
 static void attach(MainActivity h){
  ManagedUpdateScreen s=get(h);
  if(s!=null&&s.retained()&&s.host!=h){
   s.detachUi();s.host=h;s.openDialog();
   s.label.setText("Очікуємо підтвердження перезапуску лампи…");s.buttons(false,false);
  }
 }
 static void destroy(MainActivity h){
  ManagedUpdateScreen s=UpdateCoordinator.processOwner(h,ManagedUpdateScreen.class);
  if(s==null||s.host!=h)return;
  if(s.retained()){s.detachUi();return;}
  s.closeOperation();if(s.dialog!=null)s.dialog.dismiss();
 }
 void detachUi(){
  work.removeCallbacks(poll);work.removeCallbacks(saveCheckpoint);
  if(dialog!=null){dialog.setOnDismissListener(null);dialog.dismiss();}
  dialog=null;label=null;host=null;
 }
 boolean pinCommit(){
  return host!=null&&repository.pinStage(host.updateSessionLease(),ticket);
 }
 void releaseCommitPin(){
  if(retained())repository.unpinStage(ticket);
 }
 void detachedResult(String text){
  if(address!=null)app.getSharedPreferences("demo",0).edit().putString("otaActivationReceipt:"+address,text).apply();
  closeOperation();
  repository.finishDetachedUpdate();
 }
 static void observeReceipt(MainActivity h){
  if(!h.mini.connected()||h.mini.userDetached||h.destroyed||!h.ownsSession()||get(h)!=null)return;
  String key="otaActivationReceipt:"+h.mini.reconnectAddress();
  android.content.SharedPreferences prefs=h.getSharedPreferences("demo",0);
  String text=prefs.getString(key,"");
  if(!text.isEmpty()&&prefs.edit().remove(key).commit())h.otaNotice.preparationProblem(text);
 }

 String address;long reconnectUntil=0,nextReconnect=0;boolean recoveryOnly=false,committed=false,commitSent=false;
 AlertDialog dialog;
 TextView label;
 FirmwareBleLink link;
 boolean closed=false,installing=false,requesting=false,autoInstall=false;byte[] initialRecoveryStatus;int rejectedResume=0;int attemptedToken=0;
 int progressPercent=92;
 long healthWaitStarted=0;boolean bootReady=false;
 long laneWaitStarted=0;
 int expectedRelease=0;int state=-1,role=0,checkpointToken=0,frozenPhase=0,frozenTeam=0;long checkpointSeenAt=0,checkpointDeadline=0;
 final Runnable poll=new Runnable(){public void run(){refresh();}};
 ManagedUpdateScreen(MainActivity h){host=h;app=h.getApplicationContext();mini=h.mini;repository=h.updateSessionLease().repository;}
 static void show(MainActivity h){
  if(!h.requireEsp())return;
  if(!FirmwareVersion.managedState(h.mini.firmwareVersion)){
   h.toast("Для оновлення з цієї версії спочатку підключіть лампу через USB.");return;
  }
  if(get(h)!=null)return;ManagedUpdateScreen s=new ManagedUpdateScreen(h);s.recoveryOnly=true;s.open();
 }
 static void showRecoveryStatus(MainActivity h,byte[] b){
  if(!CheckpointRecovery.held(b)||h.destroyed||!h.foreground||get(h)!=null)return;
  ManagedUpdateScreen s=new ManagedUpdateScreen(h);s.recoveryOnly=true;s.initialRecoveryStatus=b.clone();s.open();
 }
 static void reviewStage(MainActivity h,int expected){
  if(!h.foreground||h.destroyed||get(h)!=null)return;
  ManagedUpdateScreen s=new ManagedUpdateScreen(h);s.expectedRelease=expected;s.reviewing=true;s.open();
 }
 boolean reviewing;
 /** Lamps 2160063 to 2160071 drop a confirmed activation themselves before they
  * restart and come back with the old image. The prepared image is already
  * verified in the other slot, and those lamps can start that slot directly:
  * 28 asks whether it is possible right now, 29 does it. Later lamps retired
  * both commands and activate normally. */
 static boolean dropsActivation(int installed){return installed>=2160063&&installed<=2160071;}
 private boolean slotSwitchRefused;
 private boolean useSlotSwitch(){
  int installed=PhoneOtaCatalog.installed(host.mini.firmwareVersion);
  return !slotSwitchRefused&&dropsActivation(installed)&&expectedRelease>installed;
 }
 static void showAndInstall(MainActivity h){showAndInstall(h,0);}
 static void showAndInstall(MainActivity h,int expected){if(!h.foreground||h.destroyed||get(h)!=null)return;ManagedUpdateScreen s=new ManagedUpdateScreen(h);s.autoInstall=true;s.expectedRelease=expected;s.open();}
 static void cancelForDetach(MainActivity h){ManagedUpdateScreen s=get(h);if(s!=null){s.closeOperation();if(s.dialog!=null)s.dialog.dismiss();}}
 void open(){
  if(ticket!=null)return;
  address=host.mini.reconnectAddress();
  ticket=UpdateCoordinator.claim(app,UpdateCoordinator.Kind.ACTIVATE,this,null,address,expectedRelease);
  if(ticket==null){host.toast("Інше оновлення триває");return;}
  openDialog();refresh();
 }
 void openDialog(){
  label=host.text("Читаємо стан лампи…",16,host.INK);
  android.widget.LinearLayout body=host.col();body.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));body.addView(label);
  android.widget.ScrollView scroll=new ProductScrollView(host);scroll.addView(body);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(recoveryOnly?"Відновлення лампи":"Оновлення системи")
   .setView(scroll).setPositiveButton("Перевірити",null).setNegativeButton("Закрити",null).create();
  dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){closeOperation();}});
  ProductDialog.onShow(dialog,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(-1).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){action();}});dialog.getButton(-2).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){if(state==10&&!recoveryOnly)command(20);else dialog.dismiss();}});}});
  OtaNotice.center(dialog);dialog.show();buttons(false,true);if(initialRecoveryStatus!=null){display(initialRecoveryStatus);initialRecoveryStatus=null;}
 }
 void closeOperation(){
  if(closed)return;closed=true;work.removeCallbacksAndMessages(null);
  if(link!=null){link.release();link=null;}
  releaseCommitPin();
  boolean released=UpdateCoordinator.release(ticket);
  if(released&&host!=null&&!host.destroyed&&expectedRelease>0&&!committed&&!commitSent)host.otaNotice.firmwareCancelled();
 }
 String progressText(int percent,String text){progressPercent=Math.max(progressPercent,percent);return expectedRelease>0?progressPercent+"% · "+text:text;}
 boolean current(){return !closed&&UpdateCoordinator.owns(ticket)&&(retained()||host!=null&&!host.destroyed&&host.ownsSession());}
 void schedule(){work.removeCallbacks(poll);if(current())work.postDelayed(poll,1500);}
 void buttons(boolean primary,boolean secondary){
  dialog.getButton(-1).setVisibility(android.view.View.VISIBLE);
  dialog.getButton(-2).setVisibility(android.view.View.VISIBLE);
  dialog.getButton(-1).setEnabled(primary);dialog.getButton(-2).setEnabled(secondary);
  dialog.setCancelable(secondary);dialog.setCanceledOnTouchOutside(false);
 }
 void refresh(){
  if(!current()||requesting||committed||host==null)return;
  if(host.mini.userDetached){dialog.dismiss();return;}
  if(!FirmwareBleLink.available(host.mini)){
   if(commitSent){showUnconfirmedRestart();return;}
   if(reconnectUntil==0)reconnectUntil=host.now()+120000;
   if(host.now()>=reconnectUntil){
    label.setText("Не вдалося відновити зв’язок. Стан гри збережено. Спробуйте підключитися ще раз.");
    dialog.getButton(-1).setText("Повторити підключення");dialog.getButton(-2).setText("Закрити");buttons(true,true);return;
   }
   label.setText(expectedRelease>0&&installing?progressText(96,"Лампа перезапускається. Очікуємо підключення…"):installing||recoveryOnly?"Відновлюємо підключення після перезапуску…":"Підключаємося до лампи…");dialog.getButton(-2).setText("Закрити");buttons(false,true);
   if(address!=null&&!host.mini.active()&&host.foreground&&host.now()>=nextReconnect){nextReconnect=host.now()+12000;repository.reconnectUpdate(host.updateSessionLease(),ticket,mini,address);}
   schedule();return;
  }
  if(address!=null&&!address.equals(host.mini.reconnectAddress())){label.setText("Підключено іншу лампу");buttons(false,true);return;}
  reconnectUntil=0;command(17);
 }
 void command(final int op){
  if(!current()||requesting||host==null)return;
  if(op!=17&&(address==null||!address.equals(host.mini.reconnectAddress())||host.mini.userDetached)){host.put(label,"Лампа змінилася. Повторіть перевірку.");buttons(false,true);return;}
  work.removeCallbacks(poll);
  link=FirmwareBleLink.acquire(host.mini,new FirmwareBleLink.Failure(){public void failed(String why){
   requesting=false;link=null;if(current()){if(commitSent){commitUnknown();return;}label.setText(installing?"Зв’язок перервано. Можна закрити й підключитися пізніше.":why);dialog.getButton(-2).setText("Закрити");buttons(false,true);schedule();}
  }},false);
  if(link==null){
   if(laneWaitStarted==0)laneWaitStarted=host.now();
   host.put(label,host.now()-laneWaitStarted>=15000?"Bluetooth зайнятий іншою операцією. Закрийте вікно та повторіть перевірку.":"Очікуємо завершення обміну Bluetooth…");
   dialog.getButton(-1).setText("Перевірити знову");dialog.getButton(-2).setText("Закрити");buttons(true,true);schedule();return;
  }
  laneWaitStarted=0;link.exchangeTimeoutMs=10000;
  requesting=true;final FirmwareBleLink active=link;
  final boolean commit=op==24||op==29;
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,active.nonce);
  active.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] ignored){
   if(!current()||(ignored[4]&255)!=0){active.release();link=null;requesting=false;if(current()){host.put(label,"Лампа не підтвердила сеанс OTA");buttons(false,true);schedule();}return;}
   if(commit&&(address==null||!address.equals(host.mini.reconnectAddress())||host.mini.userDetached)){active.release();link=null;requesting=false;installing=false;buttons(false,true);return;}
   final OtaCommandJournal journal=new OtaCommandJournal(host);
   final OtaCommandJournal.Entry entry=commit?journal.beforeSend(OtaCommandJournal.Kind.ACTIVATE,address,expectedRelease,null):null;
   if(commit&&entry==null){active.release();link=null;requesting=false;installing=false;host.put(label,"Не вдалося зберегти команду або попередню активацію не перевірено");buttons(true,true);return;}
   if(commit&&host.otaNotice.manual.manualLamp()&&!host.otaNotice.manual.armLampRestart()){
    journal.mark(entry,OtaCommandJournal.Phase.NOT_SENT,-1);active.release();link=null;requesting=false;installing=false;host.put(label,"Не вдалося зберегти план. Прошивку не активовано.");buttons(true,true);return;
   }
   if(commit&&!pinCommit()){
    journal.mark(entry,OtaCommandJournal.Phase.NOT_SENT,-1);active.release();link=null;requesting=false;installing=false;
    host.otaNotice.manual.lampCommitRejected(-1);host.put(label,"Не вдалося зберегти сеанс активації");buttons(true,true);return;
   }
   if(commit)ConnectionService.start(host);
   byte[] payload=op==24?new byte[4]:new byte[0];if(op==24)FirmwareFile.word(payload,0,attemptedToken);
   if(commit)commitSent=true;
   active.exchange(op,payload,new FirmwareBleLink.Reply(){public void received(byte[] status){
    if(commit)journal.mark(entry,(status[4]&255)==0?OtaCommandJournal.Phase.ACCEPTED:OtaCommandJournal.Phase.REJECTED,status[4]&255);
    active.release();if(link==active)link=null;requesting=false;if(!current())return;
    int error=status[4]&255;
    if(commit){
     if(host==null||host.destroyed||!host.ownsSession()){
      detachedResult(error==0?"Команду перезапуску прийнято. Перевірте версію та відновлення гри.":"Активацію відхилено · код "+error);return;
     }
     releaseCommitPin();
    }
    if((op==17||op==20)&&error==0)OtaCommandJournal.observe(host,status);
    if(op==28&&error!=12&&error!=11){
     // 0: the lamp can switch now. 5 or 3: it has no such command, install the usual way.
     if(error==0){installing=true;buttons(false,false);label.setText(progressText(94,"Перезапускаємо лампу з новою прошивкою…"));command(29);}
     else{slotSwitchRefused=true;command(19);}
     return;
    }
    if(error!=0){if(commit){commitSent=false;host.otaNotice.manual.lampCommitRejected(error);installing=false;}if(op==20&&++rejectedResume>=3){label.setText("Не вдалося відновити збережений стан (код "+error+"). Дані не видалено. Перевірте версію лампи та повторіть відновлення.");dialog.getButton(-1).setText("Повторити відновлення");buttons(true,true);return;}label.setText(error==12?"Стан ще не готовий до безпечного перезапуску. Якщо грою керує ПК, цей клієнт має підтримувати збереження перед оновленням.":error==11?"Інша операція ще триває. Повторіть пізніше.":"Операцію відхилено: "+error);dialog.getButton(-1).setEnabled(false);schedule();return;}
    if(op==19){installing=true;buttons(false,false);label.setText(progressText(94,"Зберігаємо стан лампи…"));dialog.getButton(-1).setEnabled(false);schedule();return;}
    if(op==20){
     boolean updated=state==8&&expectedRelease>0&&PhoneOtaCatalog.installed(host.mini.firmwareVersion)==expectedRelease;
     if(updated)host.otaNotice.firmwareSucceeded();
     installing=false;host.mini.checkpointProbeRequested=false;host.mini.status("Лампу підключено");dialog.dismiss();host.toast(updated?"100% · Прошивку лампи успішно оновлено":"Стан гри відновлено");host.otaNotice.start();return;
    }
    if(commit){restartAccepted();return;}
    if((status[5]&255)==26&&installing){
     display(status);schedule();
     final int token=FirmwareFile.word(status,9);
     if(attemptedToken!=token){
      attemptedToken=token;
      // The lamp is already frozen. Release the ATT lane first; let its frozen
      // status arrive, then durably save the phone model before activation.
      waitForCheckpoint();
      return;
     }
    }
    if(installing&&((status[5]&255)-16)==7){restartAccepted();return;}
    if(op==17&&(status[5]&255)==19&&(status[13]&255)==1){
     boolean tagged=(status[19]&255)==0xa3;
     int staged=tagged?FirmwareFile.word(status,9):0;
     if((tagged&&staged<=0)||(expectedRelease>0&&(tagged||reviewing)&&staged!=expectedRelease)){
      autoInstall=false;installing=false;state=-1;buttons(false,true);
      label.setText("Підготовлена прошивка змінилася. Закрийте вікно та перевірте оновлення.");return;
     }
     if(tagged)expectedRelease=staged;
    }
    display(status);schedule();
    if(rejectedResume<3&&(installing||recoveryOnly)&&state==8&&(status[6]&2)!=0&&(expectedRelease==0||PhoneOtaCatalog.installed(host.mini.firmwareVersion)==expectedRelease)){command(20);return;}
    if(autoInstall&&state==3&&role==1){autoInstall=false;if(LocalWifiUpdater.idle(host))action();}
   }});
  }});
 }
 void restartAccepted(){
  committed=true;installing=false;state=7;work.removeCallbacks(poll);work.removeCallbacks(saveCheckpoint);
  boolean hasApp=host.otaNotice.firmwareRestartIssued(expectedRelease);
  if(host.otaNotice.manual.manualLamp()){dialog.dismiss();return;}
  if(hasApp){
   dialog.dismiss();host.handler.post(new Runnable(){public void run(){if(host!=null&&host.foreground&&!host.destroyed&&host.otaNotice.readyApp!=null)host.otaNotice.show(true);}});return;
  }
  label.setGravity(android.view.Gravity.CENTER);label.setText("Лампа перезапускається.\nКоли зв’язок відновиться, покажемо встановлену версію.");
  dialog.getButton(-2).setText("Зрозуміло");buttons(false,true);
 }
 void commitUnknown(){
  if(host==null||host.destroyed||!host.ownsSession()){
   detachedResult("Відповідь активації втрачено. Перевірте стан лампи; повтор не надіслано.");return;
  }
  releaseCommitPin();showUnconfirmedRestart();
 }
 void showUnconfirmedRestart(){
  work.removeCallbacks(poll);
  if(host.otaNotice.manual.phase==ManualUpdatePlan.LAMP_WAIT){committed=true;dialog.dismiss();return;}
  label.setText("Зв’язок перервано. Перезапуск не підтверджено. Ви можете закрити вікно та перевірити версію пізніше.");
  dialog.getButton(-2).setText("Зрозуміло");buttons(false,true);
 }
 void display(byte[] s){
  state=(s[5]&255)-16;bootReady=(s[6]&2)!=0;
  if(state==8&&!bootReady){if(healthWaitStarted==0)healthWaitStarted=host.now();}else healthWaitStarted=0;
  frozenPhase=(s[6]>>2)&7;frozenTeam=s[19]&255;checkpointToken=FirmwareFile.word(s,9);role=s[13]&255;int pending=s[8]&255,detail=s[7]&255;
  String text;
  switch(state){
   case 0:text="Сервер перевірених оновлень ще не налаштовано. Автоматична видача вимкнена.";break;
   case 1:text="Перевіряємо оновлення…";break;
   case 2:text="Завантажуємо оновлення. Отримано: "+(FirmwareFile.word(s,9)&0xffffffffL)+" байт.";break;
   case 3:text=role==1?(expectedRelease>0?"Прошивка "+expectedRelease+" готова.":"Номер підготовленої прошивки невідомий.")+" Натисніть «Встановити», щоб перезапустити лампу.":"Перевірена прошивка кнопок готова для нових прив’язаних пристроїв.";break;
   case 4:text=(s[6]&32)!=0?"Доступна нова підписана прошивка. Підготуйте її без перезапуску.":"Можна перевірити та підготувати схвалене оновлення.";break;
   case 5:text=errorText(detail)+"\nПоточну прошивку не замінено.";break;
   case 6:text=SoftwareUpdateScreen.activityText(s);break;
   case 7:text="Лампа перезапускається. Застосунок залишається відкритим.";break;
   case 8:text=bootReady?"Лампа готова. Натисніть «Продовжити», щоб відновити збережений стан гри.":healthWaitStarted!=0&&host.now()-healthWaitStarted>=30000?"Лампа ще не підтвердила готовність. Гра залишається призупиненою. Закрийте вікно або перевірте стан знову; прошивка не змінюється.":"Стан гри збережено. Очікуємо підтвердження готовності лампи. Можна закрити це вікно без втрати стану.";break;
   case 12:text="Лампа підключається до тимчасової мережі…";break;
   case 13:text="Лампа очікує локальну передачу…";break;
   case 11:text="Нових оновлень поки немає.";break;
   case 10:text=recoveryOnly?"Попереднє оновлення не завершено. Поверніться до гри без встановлення прошивки. Збережені дані не видаляються.":installing?"Стан лампи зафіксовано. Зберігаємо стан застосунку перед перезапуском…":"Попереднє встановлення не завершено. Завершіть встановлення або поверніться до гри.";break;
   case 9:text="У вас актуальна версія.";break;
   default:text="Ця версія лампи не підтримує кероване оновлення.";
  }

  host.put(label,state!=5?progressText(state==8?99:committed?95:92,text):text);
  dialog.getButton(-2).setText(state==10&&!recoveryOnly?"Повернутися до гри":"Закрити");
  dialog.getButton(-1).setText(state==10?(recoveryOnly?"Повернутися до гри":"Завершити встановлення"):state==8?(bootReady?"Продовжити":"Очікуємо готовності"):state==11?"Перевірити знову":state==3&&role==1?"Встановити":state==5?"Повторити":"Перевірити");
  boolean working=state==1||state==2||state==6||state==7||state==12||state==13||state==8&&(s[6]&2)==0||state==10&&installing;
  if(working){buttons(false,state!=10&&state!=7);}else if(state==8){buttons(true,true);}else if(state==10){buttons(true,true);}else if(state==3&&role==1){buttons(true,!autoInstall);}else{buttons(state==5||state==4||state==11,true);}
  if(recoveryOnly&&state!=8&&state!=10&&state!=7){if(host.mini.connected())host.mini.status("Лампу підключено");dialog.dismiss();host.otaNotice.start();}

 }
 static String errorText(int code){
  String why;
  switch(code){
   case 1:why="Лампа не змогла перевірити або завантажити пакет. Перевірте Wi-Fi та повторіть. Якщо помилка залишається, можна передати підписаний файл.";break;
   case 11:why="Лампа не синхронізувала час. Перевірте доступ до інтернету.";break;
   case 20:why="Не вдалося встановити захищене HTTPS-з’єднання.";break;
   case 21:why="Сервер повернув помилку HTTP.";break;
   case 22:why="Розмір відповіді не відповідає підписаному пакету.";break;
   case 23:why="Завантаження перервалося. Перевірте Wi-Fi.";break;
   case 24:why="Підпис пакета не пройшов перевірку.";break;
   case 25:why="Випуск уже встановлено або він старіший за допустиму версію.";break;
   case 26:why="Не вдалося підготувати або очистити резервний розділ.";break;
   case 27:why="Не вдалося записати дані в резервний розділ.";break;
   case 39:why="Лампа не змогла зберегти або перечитати запис OTA в NVS. Перезапустіть лампу. Налаштування не стирайте.";break;
   case 28:why="Контрольна сума або структура образу не збігається.";break;
   case 29:why="Образ несумісний зі збереженням стану гри.";break;
   case 30:why="Передавання скасовано.";break;
   case 31:why="Час завантаження вичерпано.";break;
   case 32:why="Для цієї версії лампи немає відповідного пакета кнопок.";break;
   case 33:why="Лампа не підключена до Wi-Fi.";break;
   case 35:why="Лампа не підключилася до тимчасової мережі телефону.";break;
   case 36:why="Телефон не встановив локальне з’єднання.";break;
   case 37:why="Неповні метадані підписаного пакета.";break;
   case 38:why="Встановлений BIN лампи не збігається з підписаним комплектом кнопок. Потрібен сумісний випуск лампи та кнопок.";break;
   case 34:why="Лампа ще перевіряє стабільність після запуску.";break;
   default:why="Оновлення призупинено.";
  }
  return why+" (код "+code+")";
 }
 static boolean confirmedUpdate(byte[] s){
  if(s==null||s.length!=20||(s[4]&255)!=0)return false;
  int state=(s[5]&255)-16;
  return state==4&&(s[6]&32)!=0||state==3&&(s[13]&255)==1;
 }
 void waitForCheckpoint(){
  checkpointSeenAt=host.now();checkpointDeadline=checkpointSeenAt+15000;
  work.postDelayed(saveCheckpoint,500);
 }
 final Runnable saveCheckpoint=new Runnable(){public void run(){
  if(!current()||host==null||state!=10)return;
  boolean matches=host.controllerSnapshotAt>=checkpointSeenAt&&host.game.phase==frozenPhase&&((frozenPhase!=3&&frozenPhase!=6)||host.game.winner+1==frozenTeam);
  if(host.mini.receivingSettings()||!matches||requesting){
   if(host.now()<checkpointDeadline){work.postDelayed(this,500);return;}
   label.setText("Застосунок ще не підтвердив зафіксований стан. Прошивку не активовано. Повторіть або поверніться до гри.");installing=false;buttons(true,true);return;
  }
  if(!host.save(true)){label.setText("Не вдалося зберегти стан. Прошивку не активовано.");installing=false;buttons(true,true);return;}
  command(24);
 }};
 void action(){
  if(!current()||requesting||host==null)return;
  if(!FirmwareBleLink.available(host.mini)){reconnectUntil=0;nextReconnect=0;refresh();return;}
  if(state==8){if(!bootReady){refresh();return;}rejectedResume=0;command(20);return;}
  if(state==10){if(recoveryOnly||rejectedResume>=3){rejectedResume=0;command(20);return;}attemptedToken=checkpointToken;installing=true;waitForCheckpoint();return;}
  if(state==3&&role==1){
   if(!host.otaNotice.firmwareAllowed()){label.setText("Спочатку перевірте та оновіть застосунок.");buttons(false,true);return;}
   if(host.mini.receivingSettings()||!host.save(true)){label.setText("Не вдалося надійно зберегти стан. Перезапуск скасовано.");return;}
   command(useSlotSwitch()?28:19);return;
  }
  if(reviewing){refresh();return;}
  if(LocalWifiUpdater.supported(host)){dialog.dismiss();LocalWifiUpdater.start(host);return;}
  label.setText("Для оновлення цієї версії потрібне підключення через USB.");
 }
}
