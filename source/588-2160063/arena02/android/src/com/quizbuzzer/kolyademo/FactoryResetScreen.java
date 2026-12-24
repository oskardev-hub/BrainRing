package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import java.lang.ref.WeakReference;
import android.bluetooth.BluetoothGatt;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A reset is never queued for a later connection or another controller. */
final class FactoryResetScreen {
 private final MainActivity host;
 private final MiniBle mini;
 private final BluetoothGatt peer;
 private final int generation;
 private AlertDialog dialog;
 private CheckBox confirm;
 private TextView status;
 private FirmwareBleLink link;
 private boolean submitted,closed;

 private final String operation=java.util.UUID.randomUUID().toString();
 private static SharedPreferences journal(Context host){
  return host.getSharedPreferences("lamp-reset",0);
 }

 /** An unfinished reset still has something to show without a lamp. */
 static boolean hasReceipt(MainActivity host){return journal(host).contains("id");}

 static boolean retained(MainActivity host){
  return UpdateCoordinator.processOwner(host,ResetOperation.class)!=null;
 }
 static void receipt(MainActivity host){
  ResetOperation pending=UpdateCoordinator.processOwner(host,ResetOperation.class);
  if(pending!=null){pending.watch(host);return;}
  if(host.destroyed||host.isFinishing()||!host.foreground||host.resetInFlight||host.resetReceiptVisible)return;
  SharedPreferences prefs=journal(host);
  String id=prefs.getString("id","");
  if(id.isEmpty())return;
  String device=prefs.getString("device","");
  AlertDialog result=new ProductDialog.Builder(host,R.style.ProductDialog)
    .setTitle("Заводське скидання · "+device.substring(Math.max(0,device.length()-5)))
    .setMessage(prefs.getString("message",""))
    .setPositiveButton("Зрозуміло",(d,w)->{
      if(id.equals(prefs.getString("id","")))prefs.edit().clear().apply();
    }).create();
  result.setCancelable(false);
  result.setOnDismissListener(d->host.resetReceiptVisible=false);
  host.resetReceiptVisible=true;
  result.show();
 }

 static void show(MainActivity host){
  if(journal(host).contains("id")){receipt(host);return;}
  if(!host.mini.connected()||host.mini.gatt==null){host.toast("Спочатку підключіть лампу через Bluetooth");return;}
  if(UpdateCoordinator.busy(host)){host.toast("Дочекайтеся завершення оновлення");return;}
  new FactoryResetScreen(host).open();
 }

 private FactoryResetScreen(MainActivity h){
  host=h;mini=h.mini;peer=mini.gatt;generation=mini.connectionGeneration;
 }

 private boolean sameLamp(){
  return !host.destroyed&&host.ownsSession()&&mini==host.mini&&mini.connected()
    &&mini.gatt==peer&&generation==mini.connectionGeneration;
 }

 private boolean allowed(){
  return !closed&&dialog.isShowing()&&host.foreground&&sameLamp()&&!UpdateCoordinator.busy(host);
 }

 static boolean retainsPin(String version){return FirmwareVersion.build(version)>=2160071;}
 private void open(){
  LinearLayout body=host.col();
  int pad=host.dp(18);body.setPadding(pad,host.dp(8),pad,host.dp(12));
  body.addView(host.text("З лампи зникнуть Wi-Fi, прив’язки кнопок і телефонів, доступ до пульта, команди, ігри, історія, власні звуки та всі налаштування. Прошивка залишиться.",16,host.INK));
  boolean keep=retainsPin(mini.firmwareVersion);
  body.addView(host.text(keep?"\nPIN не зміниться. Після перезапуску забудьте лампу в Bluetooth і підключіться з попереднім PIN. Знову прив’яжіть кнопки.":"\nПісля перезапуску забудьте лампу в Bluetooth. Підключіть її кабелем до телефона й відкрийте «PIN лампи через USB». Кнопки потрібно буде прив’язати знову.",15,host.INK));
  confirm=new CheckBox(host);
  confirm.setText(keep?"Розумію, що дані не відновити. PIN збережеться.":"Розумію, що дані не відновити. Маю USB-кабель.");
  confirm.setTextColor(host.INK);confirm.setMinHeight(host.dp(48));confirm.setSaveEnabled(false);
  body.addView(confirm);
  status=host.text("",15,host.INK);body.addView(status);
  ScrollView content=new ScrollView(host);content.addView(body);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Скинути лампу до заводських?")
    .setView(content).setNegativeButton("Скасувати",null).setPositiveButton("Скинути лампу",null).create();
  dialog.setOnDismissListener(d->{closed=true;host.resetInFlight=false;release();});
  ProductDialog.onShow(dialog,d->{
   dialog.getButton(-1).setEnabled(false);
   confirm.setOnCheckedChangeListener((v,on)->dialog.getButton(-1).setEnabled(on&&link==null));
   dialog.getButton(-1).setOnClickListener(v->send());
  });
  dialog.show();
 }

 private void release(){
  if(link!=null){link.release();link=null;}
 }

 private void finish(String message){
  release();
  if(closed||host.destroyed)return;
  dialog.dismiss();
  if(host.foreground)new ProductDialog.Builder(host,R.style.ProductDialog)
    .setTitle("Заводське скидання").setMessage(message).setPositiveButton("Зрозуміло",null).show();
 }

 private void send(){
  if(link!=null||submitted||!confirm.isChecked())return;
  if(!allowed()){finish("З’єднання змінилося. Відкрийте скидання заново.");return;}
  FailureRelay failure=new FailureRelay();
  failure.target=why->finish("Не вдалося підключитися до лампи. Скидання не надіслано.");
  FirmwareBleLink lane=FirmwareBleLink.acquire(mini,failure,false);
  if(lane==null){host.toast("Bluetooth зайнятий. Завершіть іншу операцію.");return;}
  link=lane;lane.exchangeTimeoutMs=8000;
  confirm.setEnabled(false);dialog.getButton(-1).setEnabled(false);
  status.setText("Перевіряємо підключення…");
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,lane.nonce);
  lane.exchange(16,hello,reply->{
   if(!allowed()||link!=lane||reply[4]!=0){finish("Скидання не надіслано. Перевірте з’єднання.");return;}
   String address;
   try{address=peer.getDevice().getAddress();}catch(SecurityException denied){finish("Немає доступу до Bluetooth. Скидання не надіслано.");return;}
   String ip=mini.lampNetwork.fresh(android.os.SystemClock.elapsedRealtime())?mini.lampNetwork.address:"";
   SessionRepository.Lease owner=host.updateSessionLease();
   ResetOperation reset=new ResetOperation(this,owner,lane,failure,address,ip);
   if(!reset.prepare(owner)){
    finish("Не вдалося безпечно підготувати запис. Скидання не надіслано.");return;
   }
   // Consent has now crossed the durable, single-submit boundary. The
   // process owns the pending ACK; dismissal only detaches the old UI.
   submitted=true;link=null;host.resetInFlight=true;
   dialog.setCancelable(false);dialog.getButton(-2).setEnabled(false);
   status.setText("Чекаємо підтвердження лампи…");
   reset.dispatch();
  });
 }

 private static final class FailureRelay implements FirmwareBleLink.Failure{
  FirmwareBleLink.Failure target;
  public void failed(String reason){FirmwareBleLink.Failure f=target;if(f!=null)f.failed(reason);}
 }

 private static final class ResetOperation {
  private final Context context;
  private final SessionRepository repository;
  private final FirmwareBleLink lane;
  private final FailureRelay failure;
  private final BluetoothGatt peer;
  private final int generation;
  private final String id,address,ip;
  private final boolean keepPin;
  private final WeakReference<FactoryResetScreen> screen;
  private WeakReference<MainActivity> view;
  private UpdateCoordinator.Ticket ticket;
  private boolean dispatched,terminal;

  ResetOperation(FactoryResetScreen h,SessionRepository.Lease owner,FirmwareBleLink lane,FailureRelay failure,String address,String ip){
   context=h.host.getApplicationContext();repository=owner.repository;this.lane=lane;this.failure=failure;
   keepPin=retainsPin(h.mini.firmwareVersion);peer=h.peer;generation=h.generation;id=h.operation;this.address=address;this.ip=ip;
   screen=new WeakReference<>(h);view=new WeakReference<>(h.host);
  }
  boolean prepare(SessionRepository.Lease owner){
   SharedPreferences prefs=journal(context);
   if(address==null||prefs.contains("id"))return false;
   ticket=UpdateCoordinator.claim(context,UpdateCoordinator.Kind.FACTORY_RESET,this,null,address,0);
   if(ticket==null)return false;
   boolean saved=false;
   try{
    if(!repository.pinStage(owner,ticket))return false;
    saved=prefs.edit().putString("id",id).putString("device",address)
       .putString("message","Немає підтвердження. Перевірте лампу перед повторним скиданням.").commit();
    return saved;
   }finally{
    if(!saved){try{repository.unpinStage(ticket);}finally{UpdateCoordinator.release(ticket);}}
   }
  }
  void watch(MainActivity host){
   if(!terminal&&!host.destroyed&&!host.isFinishing()&&host.foreground)view=new WeakReference<>(host);
  }
  void dispatch(){
   if(dispatched||terminal)return;
   dispatched=true;
   failure.target=why->complete(null);
   byte[] command={0,0,0,0,'B','R','F','R'};
   FirmwareFile.word(command,0,lane.nonce);
   lane.exchange(FirmwareAck.FACTORY_RESET,command,this::complete);
  }
  void complete(byte[] ack){
   if(terminal)return;
   terminal=true;failure.target=null;
   SharedPreferences prefs=journal(context);
   boolean matched=id.equals(prefs.getString("id",""));
   boolean same=repository.exactResetPeer(ticket,lane.host,peer,generation,address);
   int error=ack==null?-1:ack[4]&255;
   boolean accepted=same&&error==0&&(ack[19]&255)==0xfa;
   String result="Немає підтвердження. Перевірте лампу, перш ніж повторювати скидання.";
   if(accepted)result=keepPin?"Лампа прийняла команду. Дочекайтеся перезапуску. Забудьте лампу в Bluetooth та підключіться з попереднім PIN.":"Лампа прийняла команду. Не вимикайте живлення до перезапуску. Забудьте її в Bluetooth і отримайте новий PIN через USB.";
   else if(same&&error==9)result="Помилка пам’яті. Перевірте лампу через USB перед повторною спробою.";
   else if(same&&(error==12||error==11))result="Лампа зайнята. Завершіть гру або оновлення й повторіть.";
   else if(same&&(error==2||error==5))result="Оновіть прошивку лампи через USB, щоб увімкнути скидання.";
   try{
    if(matched)prefs.edit().putString("message",result).apply();
    if(accepted&&matched){
     lane.releaseAfterReset();
     SharedPreferences web=context.getSharedPreferences("arena-local",0);
     if(ip!=null&&!ip.isEmpty()&&ip.equals(web.getString("ip","")))
       web.edit().remove("ip").remove("token:"+ip).apply();
     SharedPreferences saved=context.getSharedPreferences("demo",0);
     if(address.equals(saved.getString("controllerAddress","")))
       saved.edit().remove("controllerAddress").putBoolean("rememberController",false).apply();
     repository.disconnectResetPeer(ticket,lane.host,peer,generation,address);
    }
   }finally{
    try{lane.release();}
    finally{try{repository.unpinStage(ticket);}finally{UpdateCoordinator.release(ticket);}}
   }
   // The recreated owner skipped resume hydration while this exact reset held the lane.
   if(matched&&same&&ack!=null&&error!=0)repository.refreshAfterStage();
   FactoryResetScreen old=screen.get();
   if(old!=null){
    old.host.resetInFlight=false;
    if(!old.closed&&!old.host.destroyed)old.dialog.dismiss();
   }
   MainActivity current=view.get();
   if(current!=null)receipt(current);
  }
 }
}
