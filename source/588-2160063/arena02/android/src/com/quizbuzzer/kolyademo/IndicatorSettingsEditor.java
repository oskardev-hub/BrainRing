package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.view.View;
import android.widget.*;

/** A wired-indicator presentation edit cannot rewrite tournament scoring rules. */
final class IndicatorSettingsEditor {
  final MainActivity host;
  final int generation;
  AlertDialog dialog;
  Spinner effect;
  SeekBar speed;
  TextView status;
  DeviceSettingsRequest pending;
  boolean loaded, requested;
  int field, revision;
  long deadline;

  IndicatorSettingsEditor(MainActivity host) { this.host=host;generation=host.mini.connectionGeneration; }

  void show() {
    if(!host.mini.connected()){host.toast("Підключіть лампу для налаштування індикаторів");return;}
    field=host.mini.indicatorSettingsSupported()?15:3;
    LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));
    status=host.text("Читаємо індикатори лампи…",13,host.ACC);box.addView(status);
    box.addView(host.text("Кольори задаються на вкладці «Команди». Яскравість індикаторів — 100%.",12,host.MUTED));
    effect=new Spinner(host);effect.setAdapter(host.choices(new String[]{"Постійне світло","Плавне дихання","Плавна пробіжка"}));box.addView(effect);
    TextView label=host.text("Швидкість",14,host.INK);box.addView(label);
    speed=new SeekBar(host);speed.setMax(99);box.addView(speed);
    speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
      public void onProgressChanged(SeekBar bar,int value,boolean user){label.setText("Швидкість · "+(value+1)+"%");}
      public void onStartTrackingTouch(SeekBar bar){} public void onStopTrackingTouch(SeekBar bar){}
    });
    ScrollView scroll=new ProductScrollView(host);scroll.addView(box);
    dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Індикатори команд").setView(scroll)
        .setNegativeButton("Закрити",null).setPositiveButton("Зберегти",null).setNeutralButton("Перечитати",null).create();
    dialog.setOnDismissListener(d->host.handler.removeCallbacks(poll));
    ProductDialog.onShow(dialog,d->{dialog.getButton(-1).setOnClickListener(v->save());dialog.getButton(-3).setOnClickListener(v->refresh());refresh();});
    dialog.show();
  }

  void refresh() {
    if(pending!=null)return;
    loaded=requested=false;deadline=android.os.SystemClock.elapsedRealtime()+15000;
    status.setText("Читаємо індикатори лампи…");controls(false);host.handler.removeCallbacks(poll);host.handler.post(poll);
  }

  void controls(boolean enabled){effect.setEnabled(enabled);speed.setEnabled(enabled);dialog.getButton(-1).setEnabled(enabled);dialog.getButton(-3).setEnabled(pending==null);}

  void save() {
    if(!loaded||pending!=null)return;
    if(generation!=host.mini.connectionGeneration||!host.mini.connected()){status.setText("Підключення змінилося. Відкрийте індикатори знову");controls(false);return;}
    byte[] packet;
    if(field==15){packet=MiniPacket.packet(0x74,0);packet[2]=1;packet[3]=(byte)effect.getSelectedItemPosition();packet[4]=(byte)(speed.getProgress()+1);packet[5]=100;}
    else{
      if(host.mini.lastRules==null||host.mini.lastRules[5]==0){status.setText("Для індикаторів під час Arena оновіть ПЗ світильника. Правила турніру залишаються на лампі");return;}
      packet=host.mini.lastRules.clone();packet[12]=(byte)effect.getSelectedItemPosition();packet[13]=100;packet[14]=(byte)(speed.getProgress()+1);packet[17]=packet[18]=0;
    }
    MiniPacket.checksum(packet);
    pending=DeviceSettingsRequest.begin(host.mini,null,packet,null);
    if(pending==null){status.setText("Дочекайтеся завершення передачі та повторіть");return;}
    controls(false);status.setText("Зберігаємо та перечитуємо індикатори…");host.handler.removeCallbacks(poll);host.handler.post(poll);
  }

  final Runnable poll=new Runnable(){public void run(){
    if(dialog==null||!dialog.isShowing()||host.destroyed)return;
    if(generation!=host.mini.connectionGeneration){status.setText("Підключення змінилося. Відкрийте індикатори знову");controls(false);return;}
    if(pending!=null){int result=pending.poll();if(result!=0){String error=pending.error;pending=null;controls(result>0||loaded);status.setText(result>0?"Індикатори збережено та підтверджено лампою":error);return;}}
    else if(!loaded){
      if(android.os.SystemClock.elapsedRealtime()>=deadline){status.setText("Немає підтвердження. Перевірте Bluetooth та натисніть «Перечитати»");return;}
      if(!requested){int before=host.mini.configReadRevision[field];if(host.mini.readConfig(field)){revision=before;requested=true;}}
      else if(host.mini.configReadRevision[field]!=revision){
        byte[] p=field==15?host.mini.lastIndicator:host.mini.lastRules;
        if(p!=null){effect.setSelection(p[field==15?3:12]&255);speed.setProgress(Math.max(1,p[field==15?4:14]&255)-1);loaded=true;controls(true);status.setText("Параметри прочитано з лампи");return;}
      }
    }
    host.handler.postDelayed(this,250);
  }};
}
