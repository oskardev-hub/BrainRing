package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.widget.*;

/** Explicit destination, controller-owned state, and drafts protected from status readback. */
final class ArtNetScreen {
  private final MainActivity host;
  private ArtNetSettings settings=new ArtNetSettings();
  private TextView status,save,saveEvent,test;
  private CheckBox enabled;
  private EditText ip,universe,pulse,fixtures,channel,value,label;
  private Spinner events,mode,deliveryMode;
  private AlertDialog dialog;
  private boolean applying,draftDirty,eventDirty,initialEvent,globalConfirmed,rgbConfirmed;
  private String saveError="";
  private byte[] pendingGlobal;
  private final TextWatcher globalWatcher=new TextWatcher(){
    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    public void onTextChanged(CharSequence s,int start,int before,int count){if(!applying){draftDirty=true;pendingGlobal=null;globalConfirmed=rgbConfirmed=false;saveError="";}}
    public void afterTextChanged(Editable s){}
  };
  private final TextWatcher eventWatcher=new TextWatcher(){
    public void beforeTextChanged(CharSequence s,int start,int count,int after){}
    public void onTextChanged(CharSequence s,int start,int before,int count){if(!applying)eventDirty=true;}
    public void afterTextChanged(Editable s){}
  };
  private final Runnable poll=new Runnable(){public void run(){
    if(dialog==null||!dialog.isShowing())return;
    if (host.mini.connected()) {
      if (settings.globalRead && settings.rgbRead)
        host.mini.readArtNetStatus();
      else if (!host.mini.pendingChanges())
        host.mini.readArtNet();
    }
    host.handler.postDelayed(this,2500);
  }};
  ArtNetScreen(MainActivity host){this.host=host;}
  private EditText field(LinearLayout parent,String title,String initial,boolean number){
    parent.addView(host.text(title,13,host.INK));EditText v=new EditText(host);
    v.setSingleLine(true);v.setTextColor(host.INK);v.setText(initial);
    v.setInputType(number?InputType.TYPE_CLASS_NUMBER:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    parent.addView(v);return v;
  }
  private int number(EditText v){
    try{return Integer.parseInt(v.getText().toString().trim());}
    catch(NumberFormatException e){throw new IllegalArgumentException("Заповніть числові поля цілими числами");}
  }
  private boolean send(byte[] p){
    if(!host.requireEsp())return false;
    if(!host.mini.artNetCommand(p)){host.toast("Передача ще триває. Зачекайте й повторіть");return false;}
    status.setText("Очікуємо підтвердження від контролера…");return true;
  }
  private void updateActions(){
    boolean ready=host.mini.connected()&&settings.globalRead&&settings.rgbRead;
    save.setEnabled(ready);
    int e=events.getSelectedItemPosition();boolean loaded=ready&&e>=0&&(settings.loaded&(1<<e))!=0;
    saveEvent.setEnabled(loaded);test.setEnabled(loaded);
  }
  private void refresh(){
    if(!host.requireEsp())return;
    if(!host.mini.readArtNet()){host.toast("Зачекайте завершення передачі");return;}
    settings=new ArtNetSettings();saveError="";rgbConfirmed=false;draftDirty=eventDirty=false;initialEvent=false;pendingGlobal=null;globalConfirmed=false;
    updateActions();status.setText("Читаємо налаштування з контролера…");
  }
  void transportStatus(String message){
    if(dialog==null||!dialog.isShowing()||message==null)return;
    if(!host.mini.connected()||message.contains("не прийняв")||message.contains("відхил")||message.startsWith("Не вдалося")){
      if(pendingGlobal!=null)saveError=message;
      pendingGlobal=null;globalConfirmed=rgbConfirmed=false;
      if (!host.mini.linkEstablished()) {
        settings.globalRead = settings.rgbRead = false;
        settings.loaded = 0;
      }
      status.setText(message+(host.mini.connected()?"\nПеревірте параметри та повторіть збереження. Введені значення залишено.":""));
      updateActions();
    }
  }
  void receive(byte[] p){
    if(dialog==null||!dialog.isShowing()||!settings.read(p))return;
    int index=p[2]&255;boolean savedNow=false;
    if(pendingGlobal!=null){
      if(index==255)globalConfirmed=settings.enabled==(pendingGlobal[3]!=0)
          &&settings.target.equals((pendingGlobal[4]&255)+"."+(pendingGlobal[5]&255)+"."+(pendingGlobal[6]&255)+"."+(pendingGlobal[7]&255))
          &&settings.universe==((pendingGlobal[8]&255)|((pendingGlobal[9]&255)<<8))
          &&settings.pulse==((pendingGlobal[10]&255)|((pendingGlobal[11]&255)<<8))
          &&settings.broadcast==(pendingGlobal[12]==1);
      if(index==254)rgbConfirmed=settings.fixtures==(pendingGlobal[13]&255);
      if(globalConfirmed&&rgbConfirmed){
        savedNow=true;saveError="";draftDirty=false;pendingGlobal=null;globalConfirmed=rgbConfirmed=false;
      }
    }
    applying=true;
    if(index==255&&!draftDirty){
      deliveryMode.setSelection(settings.broadcast?1:0);enabled.setChecked(settings.enabled);ip.setText(settings.target);universe.setText(""+settings.universe);pulse.setText(""+settings.pulse);
    }
    if(index==254&&!draftDirty)fixtures.setText(""+settings.fixtures);
    applying=false;
    // A global status packet must never reset a half-edited event.
    if(index==events.getSelectedItemPosition()&&!eventDirty)showEvent();
    updateActions();
    String delivery=settings.error==1?"Не вдалося відкрити мережевий порт":settings.error==2?"Помилка відправлення UDP":settings.error==4?"Канали подій перекривають RGB":"Пакети відправляються";
    if(!settings.enabled)delivery="Передавання світла вимкнено";
    else if(!settings.online)delivery="Немає Wi-Fi. Відкрийте «Wi-Fi контролера»";
    String result=pendingGlobal!=null?"Зберігаємо — очікуємо адресу від ESP…\n":!saveError.isEmpty()?saveError+"\n":savedNow?"Збережено на ESP\n":"";
    String destination=settings.broadcast?"Broadcast (поточна підмережа ESP)":settings.target;
    status.setText(result+delivery+"\nESP: "+settings.localIp+" → MagicQ: "+destination+"\nОтримання сигналу перевірте в MagicQ."+(draftDirty?"\nЄ незбережені зміни":""));
  }
  private void showEvent(){
    int e=events.getSelectedItemPosition();if(e<0)return;
    applying=true;channel.setText(""+settings.channel[e]);value.setText(""+settings.value[e]);mode.setSelection(settings.hold[e]);
    label.setText(host.getSharedPreferences("demo",0).getString("artnetLabel"+e,""));applying=false;
    eventDirty=false;initialEvent=true;
  }
  void close(){host.handler.removeCallbacks(poll);AlertDialog old=dialog;dialog=null;if(old!=null)old.dismiss();}
  void show(){
    if(!host.requireEsp())return;close();
    settings=new ArtNetSettings();saveError="";rgbConfirmed=false;applying=true;draftDirty=eventDirty=initialEvent=false;pendingGlobal=null;globalConfirmed=false;
    LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(16));
    status=host.text("Читаємо налаштування…",13,host.ACC);box.addView(status);
    box.addView(host.text("Контролер і комп’ютер з MagicQ мають бути в одній мережі.",13,host.MUTED));
    TextView wifiLink=host.textAction("Wi-Fi контролера",new View.OnClickListener(){public void onClick(View v){close();host.wifiScreen.show();}});
    enabled=new CheckBox(host);enabled.setText("Передавати світло в MagicQ");enabled.setTextColor(host.INK);box.addView(enabled);
    enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean on){if(!applying){draftDirty=true;pendingGlobal=null;globalConfirmed=rgbConfirmed=false;saveError="";}}});
    box.addView(host.text("Спосіб надсилання",13,host.INK));
    deliveryMode=new Spinner(host);deliveryMode.setAdapter(host.choices(new String[]{"Звичайний IP — один комп’ютер","Broadcast — локальна мережа"}));box.addView(deliveryMode);
    box.addView(host.text("IP — адреса комп’ютера. Broadcast — усі пристрої локальної мережі.",12,host.MUTED));
    ip=field(box,"IPv4 комп’ютера з MagicQ","192.168.1.100",false);
    universe=field(box,"Art-Net Universe (від 0)","64",true);
    box.addView(host.text("У MagicQ вкажіть той самий Universe.",12,host.MUTED));
    fixtures=field(box,"Кількість RGB-світильників (1–165)","12",true);
    box.addView(host.text("RGB починається з каналу 17. Patch налаштовується у MagicQ.",12,host.MUTED));
    pulse=field(box,"Тривалість імпульсу, мс (50–5000)","100",true);
    box.addView(host.text("Тривалість сигналу події, не затримка RGB.",12,host.MUTED));
    
    save=host.button("Зберегти налаштування",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
      try{
        if(!settings.globalRead||!settings.rgbRead){host.toast("Дочекайтеся читання. Потрібна прошивка RGB165");return;}
        byte[] command=ArtNetSettings.global(enabled.isChecked(),ip.getText().toString(),number(universe),number(pulse),number(fixtures),deliveryMode.getSelectedItemPosition()==1);
        if(send(command)){pendingGlobal=command.clone();globalConfirmed=rgbConfirmed=false;saveError="";}
      }catch(IllegalArgumentException e){host.toast(e.getMessage());}
    }});
    box.addView(host.textAction("Перечитати з контролера",new View.OnClickListener(){public void onClick(View v){refresh();}}));box.addView(wifiLink);
    host.gap(box,12);
    final LinearLayout advanced=host.col();advanced.setVisibility(View.GONE);
    box.addView(host.button("Показати налаштування подій",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){
      boolean open=advanced.getVisibility()!=View.VISIBLE;advanced.setVisibility(open?View.VISIBLE:View.GONE);
      ((TextView)v).setText(open?"Сховати налаштування подій":"Показати налаштування подій");
    }}));box.addView(advanced);
    events=new Spinner(host);events.setAdapter(host.choices(SoundSettings.EVENTS));advanced.addView(events);
    label=field(advanced,"Назва сцени — ваша нотатка","",false);
    channel=field(advanced,"Канал події (1–16; 0 — вимкнути)","1",true);
    value=field(advanced,"Значення запуску (0–255)","255",true);
    mode=new Spinner(host);mode.setAdapter(host.choices(new String[]{"Імпульс із поверненням у 0","Утримувати до наступної події"}));advanced.addView(mode);
    saveEvent=host.button("Зберегти подію",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
      try{
        int e=events.getSelectedItemPosition();
        if((settings.loaded&(1<<e))==0){host.toast("Спочатку перечитайте подію");return;}
        int ch=number(channel);
        if(ch>=17&&ch<=16+3*settings.fixtures){host.toast("Цей канал зайнятий RGB. Використайте 1–16");return;}
        byte[] packet=ArtNetSettings.mapping(e,ch,number(value),mode.getSelectedItemPosition());
        if(send(packet)){
          host.getSharedPreferences("demo",0).edit().putString("artnetLabel"+e,label.getText().toString()).apply();eventDirty=false;
        }
      }catch(IllegalArgumentException e){host.toast(e.getMessage());}
    }});advanced.addView(saveEvent);
    test=host.button("Тест збереженої події",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){send(ArtNetSettings.packet(3,events.getSelectedItemPosition()));}});advanced.addView(test);
    advanced.addView(host.button("Скинути сигнали подій",host.WHITE,host.INK,new View.OnClickListener(){public void onClick(View v){send(ArtNetSettings.packet(4,255));}}));
    advanced.addView(host.text("Канали 1–16 запускають події; від 17 — RGB. IP комп’ютера, universe, імпульс і кількість можна зберігати під час гри. Карту подій змінюйте між раундами.",12,host.MUTED));
    deliveryMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(!applying&&pos!=(settings.broadcast?1:0)){draftDirty=true;pendingGlobal=null;globalConfirmed=rgbConfirmed=false;saveError="";}}public void onNothingSelected(AdapterView<?> p){}});
    enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton button,boolean checked){if(!applying){draftDirty=true;pendingGlobal=null;globalConfirmed=rgbConfirmed=false;saveError="";}}});
    for(EditText f:new EditText[]{ip,universe,pulse,fixtures})f.addTextChangedListener(globalWatcher);
    for(EditText f:new EditText[]{channel,value,label})f.addTextChangedListener(eventWatcher);
    mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){if(!applying&&initialEvent&&pos!=settings.hold[events.getSelectedItemPosition()])eventDirty=true;}public void onNothingSelected(AdapterView<?> p){}});
    events.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?> p,View v,int pos,long id){showEvent();updateActions();}public void onNothingSelected(AdapterView<?> p){}});
    applying=false;
    ScrollView scroll=new ProductScrollView(host);scroll.addView(box);
    final TextView saveCommand=save;
    dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("MagicQ / Art-Net").setView(scroll).setNegativeButton("Закрити",null).setPositiveButton("Зберегти налаштування",null).create();
    final AlertDialog shown=dialog;
    ProductDialog.onShow(shown,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){
      if(dialog!=shown||!shown.isShowing())return;
      save=shown.getButton(AlertDialog.BUTTON_POSITIVE);save.setOnClickListener(new View.OnClickListener(){public void onClick(View v){saveCommand.performClick();}});updateActions();
    }});
    shown.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){if(dialog!=shown)return;host.handler.removeCallbacks(poll);dialog=null;}});
    dialog.show();updateActions();refresh();host.handler.postDelayed(poll,2500);
  }
}
