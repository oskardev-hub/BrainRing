package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.SharedPreferences;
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
 private String address,ip;
 private static SharedPreferences journal(MainActivity host){
  return host.getSharedPreferences("lamp-reset",0);
 }

 static void receipt(MainActivity host){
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

 private void open(){
  LinearLayout body=host.col();
  int pad=host.dp(18);body.setPadding(pad,host.dp(8),pad,host.dp(12));
  body.addView(host.text("З лампи зникнуть Wi-Fi, прив’язки кнопок і телефонів, доступ до пульта, команди, ігри, історія, власні звуки та всі налаштування. Прошивка залишиться.",16,host.INK));
  body.addView(host.text("\nПісля перезапуску забудьте лампу в Bluetooth. Підключіть її кабелем до телефона й відкрийте «PIN лампи через USB». Кнопки потрібно буде прив’язати знову.",15,host.INK));
  confirm=new CheckBox(host);
  confirm.setText("Розумію, що дані не відновити. Маю USB-кабель.");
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
  if(submitted){
   SharedPreferences prefs=journal(host);
   if(operation.equals(prefs.getString("id","")))prefs.edit().putString("message",message).apply();
   host.resetInFlight=false;
   if(!closed&&!host.destroyed)dialog.dismiss();
   receipt(host);
   return;
  }
  if(closed||host.destroyed)return;
  dialog.dismiss();
  if(host.foreground)new ProductDialog.Builder(host,R.style.ProductDialog)
    .setTitle("Заводське скидання").setMessage(message).setPositiveButton("Зрозуміло",null).show();
 }

 private void send(){
  if(link!=null||submitted||!confirm.isChecked())return;
  if(!allowed()){finish("З’єднання змінилося. Відкрийте скидання заново.");return;}
  FirmwareBleLink lane=FirmwareBleLink.acquire(mini,why->finish(submitted?
    "Немає підтвердження. Перевірте лампу, перш ніж повторювати скидання.":
    "Не вдалося підключитися до лампи. Скидання не надіслано."),false);
  if(lane==null){host.toast("Bluetooth зайнятий. Завершіть іншу операцію.");return;}
  link=lane;lane.exchangeTimeoutMs=8000;
  confirm.setEnabled(false);dialog.getButton(-1).setEnabled(false);
  status.setText("Перевіряємо підключення…");
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,lane.nonce);
  lane.exchange(16,hello,reply->{
   if(!allowed()||link!=lane||reply[4]!=0){finish("Скидання не надіслано. Перевірте з’єднання.");return;}
   try{address=peer.getDevice().getAddress();}catch(SecurityException denied){finish("Немає доступу до Bluetooth. Скидання не надіслано.");return;}
   ip=mini.lampNetwork.fresh(android.os.SystemClock.elapsedRealtime())?mini.lampNetwork.address:"";
   SharedPreferences prefs=journal(host);
   if(address==null||prefs.contains("id")||!prefs.edit().putString("id",operation).putString("device",address)
       .putString("message","Немає підтвердження. Перевірте лампу перед повторним скиданням.").commit()){
     finish("Не вдалося записати стан. Скидання не надіслано.");return;
   }
   host.resetInFlight=true;
   submitted=true;dialog.setCancelable(false);dialog.getButton(-2).setEnabled(false);
   status.setText("Чекаємо підтвердження лампи…");
   byte[] command={0,0,0,0,'B','R','F','R'};
   FirmwareFile.word(command,0,lane.nonce);
   lane.exchange(FirmwareAck.FACTORY_RESET,command,ack->{
    int error=ack[4]&255;
    if(error==0&&(ack[19]&255)==0xfa){
     release();
     SharedPreferences web=host.getSharedPreferences("arena-local",0);
     if(ip!=null&&!ip.isEmpty()&&ip.equals(web.getString("ip","")))
       web.edit().remove("ip").remove("token:"+ip).apply();
     SharedPreferences saved=host.getSharedPreferences("demo",0);
     if(address.equals(saved.getString("controllerAddress","")))
       saved.edit().remove("controllerAddress").putBoolean("rememberController",false).apply();
     if(sameLamp()){
      SessionRepository.Lease lease=host.updateSessionLease();
      lease.repository.disconnectByUser(lease);
     }
     finish("Лампа прийняла команду. Не вимикайте живлення до перезапуску. Забудьте її в Bluetooth і отримайте новий PIN через USB.");
    }else if(error==9)finish("Помилка пам’яті. Перевірте лампу через USB перед повторною спробою.");
    else if(error==12||error==11)finish("Лампа зайнята. Завершіть гру або оновлення й повторіть.");
    else if(error==2||error==5)finish("Оновіть прошивку лампи через USB, щоб увімкнути скидання.");
    else finish("Не вдалося підтвердити скидання. Перевірте стан лампи.");
   });
  });
 }
}
