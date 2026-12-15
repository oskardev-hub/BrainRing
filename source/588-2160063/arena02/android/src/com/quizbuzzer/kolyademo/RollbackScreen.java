package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Returns the lamp to the firmware it ran before the last update. After an update the previous signed
 * image still sits in the other app slot; the lamp only switches the boot slot (ops 28 = check, 29 = go back).
 * The lamp itself refuses while a game is running. Nothing is erased, and a new update can be installed again.
 */
final class RollbackScreen {
 private final MainActivity host;
 private AlertDialog dialog;
 private TextView label;
 private FirmwareBleLink link;
 private boolean busy,closed;

 private RollbackScreen(MainActivity host){this.host=host;}

 static void show(MainActivity host){
  if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}
  if(!FirmwareVersion.managedState(host.mini.firmwareVersion)){
   host.toast("Ця версія лампи не підтримує відкат. Оновіть її через USB.");return;
  }
  new RollbackScreen(host).open();
 }

 private void open(){
  label=host.text("Перевіряємо, чи є попередня версія…",15,host.INK);
  LinearLayout body=host.col();body.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));body.addView(label);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Відкат прошивки")
   .setView(body).setPositiveButton("Повернути",null).setNegativeButton("Закрити",null).create();
  dialog.setOnDismissListener(d->{closed=true;release();});
  ProductDialog.onShow(dialog,d->{
   dialog.getButton(-1).setOnClickListener(v->confirm());
   dialog.getButton(-2).setOnClickListener(v->dialog.dismiss());
   dialog.getButton(-1).setEnabled(false);
  });
  dialog.show();
  run(28);
 }

 private void release(){if(link!=null){link.release();link=null;}busy=false;}

 private void confirm(){
  new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Повернути попередню версію?")
   .setMessage("Лампа перезапуститься на прошивці, з якої ви оновлювалися. Рахунок і налаштування збережуться. Нову версію можна буде встановити знову.")
   .setNegativeButton("Скасувати",null).setPositiveButton("Повернути",(d,w)->run(29)).show();
 }

 private void say(String text,boolean canGo){
  if(closed)return;
  label.setText(text);
  dialog.getButton(-1).setEnabled(canGo);
 }

 private void run(final int op){
  if(busy||closed)return;
  final FirmwareBleLink l=FirmwareBleLink.acquire(host.mini,why->{release();say(why,false);},false);
  if(l==null){say("Bluetooth зайнятий іншою операцією. Закрийте вікно й повторіть.",false);return;}
  link=l;busy=true;l.exchangeTimeoutMs=10000;
  dialog.getButton(-1).setEnabled(false);
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  l.exchange(16,hello,ignored->{
   if((ignored[4]&255)!=0){release();say("Лампа не підтвердила сеанс. Повторіть.",false);return;}
   l.exchange(op,new byte[0],status->{
    int error=status[4]&255;release();
    if(closed)return;
    if(op==28){
     if(error==0)say("Є попередня версія прошивки. Її можна повернути.",true);
     else if(error==5)say("Попередньої версії немає: лампа ще не оновлювалась через застосунок.",false);
     else if(error==12)say("Зараз повернення неможливе: триває гра або інша операція. Завершіть питання й повторіть.",false);
     else say("Лампа відмовила (код "+error+").",false);
    }else{
     if(error==0){
      host.toast("Лампа перезапускається на попередній версії");
      dialog.dismiss();
     }else say(error==12?"Зараз повернення неможливе: триває гра або інша операція.":"Не вдалося повернути (код "+error+"). Лампа лишилась на поточній версії.",false);
    }
   });
  });
 }
}
