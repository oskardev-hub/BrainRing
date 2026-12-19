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
  private byte[] pendingEvent;
  private String pendingLabel;
  private boolean eventConfirmed;
  private long saveDeadline;
  private int editorGeneration;
  private int displayedEvent=-1, missingCursor, lastReadback=-1;
  private final String[][] eventDrafts=new String[16][];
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
    if(editorGeneration!=host.mini.connectionGeneration){status.setText("Підключення змінилося. Відкрийте Art-Net знову");updateActions();return;}
    confirmPending();
    if((pendingGlobal!=null||pendingEvent!=null)&&android.os.SystemClock.elapsedRealtime()>=saveDeadline){pendingGlobal=pendingEvent=null;globalConfirmed=rgbConfirmed=eventConfirmed=false;saveError="Лампа не підтвердила збереження. Введені параметри залишено";status.setText(saveError);updateActions();}
    if (host.foreground && host.mini.connected()) readBack();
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
  private boolean currentEditor(){
    if(editorGeneration==host.mini.connectionGeneration)return true;
    host.toast("Підключення змінилося. Відкрийте Art-Net знову");return false;
  }
  private boolean send(byte[] p){
    if(!currentEditor()||!host.requireEsp())return false;
    if(!host.mini.artNetCommand(p)){host.toast("Передача ще триває. Зачекайте й повторіть");return false;}
    status.setText("Очікуємо підтвердження від лампи…");return true;
  }
  private void updateActions(){
    boolean ready=editorGeneration==host.mini.connectionGeneration&&host.mini.connected()&&settings.globalRead&&settings.rgbRead&&pendingGlobal==null&&pendingEvent==null;
    save.setEnabled(ready);
    enabled.setEnabled(ready);deliveryMode.setEnabled(ready);events.setEnabled(ready);
    for(EditText field:new EditText[]{ip,universe,pulse,fixtures})field.setEnabled(ready);
    int e=events.getSelectedItemPosition();boolean loaded=ready&&e>=0&&(settings.loaded&(1<<e))!=0;
    saveEvent.setEnabled(loaded);test.setEnabled(loaded);
    for(EditText field:new EditText[]{channel,value,label})field.setEnabled(loaded);mode.setEnabled(loaded);
  }
  // Acknowledging an ATT command does not prove that its separate status
  // notification arrived. Repeat only the outstanding read, never a write.
  private void readBack(){
    if (editorGeneration!=host.mini.connectionGeneration || !host.mini.foregroundAllowed ||
        host.mini.busy || host.mini.pendingChanges()) return;
    int index=255;
    if(pendingEvent!=null&&!eventConfirmed)index=pendingEvent[3]&255;
    else if(pendingGlobal!=null&&(!globalConfirmed||!rgbConfirmed)){
      if(globalConfirmed)index=254;
      else if(rgbConfirmed)index=255;
      else index=lastReadback==255?254:255;
    }else if(!settings.globalRead||!settings.rgbRead||settings.loaded!=0xffff){
      // Round robin: an unavailable row cannot starve a different missing one.
      for(int step=0;step<18;step++){
        int slot=(missingCursor+step)%18;
        boolean missing=slot==0 ? !settings.globalRead : slot==1 ? !settings.rgbRead : (settings.loaded&(1<<(slot-2)))==0;
        if(missing){
          index=slot==0?255:slot==1?254:slot-2; missingCursor=(slot+1)%18;break;
        }
      }
    }
    if(host.mini.readArtNetField(index))lastReadback=index;
  }
  private void refresh(){
    if(!currentEditor()||!host.requireEsp())return;
    if(pendingGlobal!=null||pendingEvent!=null){readBack();return;}
    if(!host.mini.readArtNet()){host.toast("Зачекайте завершення передачі");return;}
    missingCursor=0;lastReadback=-1;displayedEvent=-1;java.util.Arrays.fill(eventDrafts,null);settings=new ArtNetSettings();saveError="";rgbConfirmed=false;draftDirty=eventDirty=false;initialEvent=false;pendingGlobal=pendingEvent=null;globalConfirmed=eventConfirmed=false;
    updateActions();status.setText("Читаємо налаштування з лампи…");
  }
  void transportStatus(String message){
    if(dialog==null||!dialog.isShowing()||message==null)return;
    if(!host.mini.connected()||message.contains("не прийня")||message.contains("відхил")||message.startsWith("Не вдалося")){
      if(pendingGlobal!=null||pendingEvent!=null)saveError=message;
      pendingGlobal=pendingEvent=null;globalConfirmed=rgbConfirmed=eventConfirmed=false;
      if (!host.mini.linkEstablished()) {
        settings.globalRead = settings.rgbRead = false;
        settings.loaded = 0;
      }
      status.setText(message+(host.mini.connected()?"\nПеревірте параметри та повторіть збереження. Введені значення залишено.":""));
      updateActions();
    }
  }
  void receive(byte[] p){
    if(dialog==null||!dialog.isShowing()||editorGeneration!=host.mini.connectionGeneration||!settings.read(p))return;
    int index=p[2]&255;boolean savedNow=false;
    if(pendingGlobal!=null){
      if(index==255)globalConfirmed=settings.enabled==(pendingGlobal[3]!=0)
          &&settings.target.equals((pendingGlobal[4]&255)+"."+(pendingGlobal[5]&255)+"."+(pendingGlobal[6]&255)+"."+(pendingGlobal[7]&255))
          &&settings.universe==((pendingGlobal[8]&255)|((pendingGlobal[9]&255)<<8))
          &&settings.pulse==((pendingGlobal[10]&255)|((pendingGlobal[11]&255)<<8))
          &&settings.broadcast==(pendingGlobal[12]==1);
      if(index==254)rgbConfirmed=settings.fixtures==(pendingGlobal[13]&255);
    }
    if(pendingEvent!=null&&index==(pendingEvent[3]&255))eventConfirmed=settings.channel[index]==((pendingEvent[4]&255)|((pendingEvent[5]&255)<<8))&&settings.value[index]==(pendingEvent[6]&255)&&settings.hold[index]==(pendingEvent[7]&255);
    savedNow=confirmPending();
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
    else if(!settings.online)delivery="Немає Wi-Fi. Відкрийте «Wi-Fi лампи»";
    String result=pendingGlobal!=null||pendingEvent!=null?"Зберігаємо — очікуємо підтвердження ESP…\n":!saveError.isEmpty()?saveError+"\n":savedNow?"Збережено на ESP\n":"";
    String destination=settings.broadcast?"Broadcast (поточна підмережа ESP)":settings.target;
    status.setText(result+delivery+"\nESP: "+settings.localIp+" → MagicQ: "+destination+"\nОтримання сигналу перевірте в MagicQ."+(draftDirty?"\nЄ незбережені зміни":""));
  }
  private boolean confirmPending(){
    if(host.mini.awaitingAck&&host.mini.inFlight!=null&&host.mini.inFlight[0]==0x64)return false;
    for(byte[] p:host.mini.commands)if(p[0]==0x64&&(p[2]==1||p[2]==2))return false;
    boolean saved=false;
    if(pendingGlobal!=null&&globalConfirmed&&rgbConfirmed){pendingGlobal=null;globalConfirmed=rgbConfirmed=false;draftDirty=false;saved=true;}
    if(pendingEvent!=null&&eventConfirmed){int event=pendingEvent[3]&255;host.getSharedPreferences("demo",0).edit().putString("artnetLabel"+event,pendingLabel).apply();pendingEvent=null;eventConfirmed=false;eventDrafts[event]=null;if(events.getSelectedItemPosition()==event)eventDirty=false;saved=true;}
    if(saved){saveError="";status.setText("Збережено та підтверджено лампою");updateActions();}
    return saved;
  }
  private void showEvent(){
    int e=events.getSelectedItemPosition();if(e<0)return;
    if(displayedEvent>=0&&displayedEvent!=e&&eventDirty)eventDrafts[displayedEvent]=new String[]{channel.getText().toString(),value.getText().toString(),label.getText().toString(),String.valueOf(mode.getSelectedItemPosition())};
    displayedEvent=e;String[] draft=eventDrafts[e];
    applying=true;channel.setText(draft==null?""+settings.channel[e]:draft[0]);value.setText(draft==null?""+settings.value[e]:draft[1]);mode.setSelection(draft==null?settings.hold[e]:Integer.parseInt(draft[3]));
    label.setText(draft==null?host.getSharedPreferences("demo",0).getString("artnetLabel"+e,""):draft[2]);applying=false;
    eventDirty=draft!=null;initialEvent=true;
  }
  void close(){host.handler.removeCallbacks(poll);AlertDialog old=dialog;dialog=null;if(old!=null)old.dismiss();}
  void show(){
    if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}close();
    editorGeneration=host.mini.connectionGeneration;
    displayedEvent=-1;java.util.Arrays.fill(eventDrafts,null);
    settings=new ArtNetSettings();saveError="";rgbConfirmed=false;applying=true;draftDirty=eventDirty=initialEvent=false;pendingGlobal=pendingEvent=null;globalConfirmed=eventConfirmed=false;
    LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(16));
    status=host.text("Читаємо налаштування…",13,host.ACC);box.addView(status);
    box.addView(host.text("Лампа і комп’ютер з MagicQ мають бути в одній мережі.",13,host.MUTED));
    TextView wifiLink=host.textAction("Wi-Fi лампи",new View.OnClickListener(){public void onClick(View v){close();host.wifiScreen.show();}});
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
        if(!currentEditor())return;
        if(!settings.globalRead||!settings.rgbRead){host.toast("Дочекайтеся читання. Потрібна прошивка RGB165");return;}
        int count=number(fixtures);
        byte[] command=ArtNetSettings.global(enabled.isChecked(),ip.getText().toString(),number(universe),number(pulse),count,deliveryMode.getSelectedItemPosition()==1);
        int conflict=settings.newRgbConflict(count);
        if(conflict>=0){
          fixtures.setError("Канал "+settings.channel[conflict]+" уже призначено події «"+SoundSettings.EVENTS[conflict]+"». Оберіть для неї канал поза RGB 17–"+(16+3*count)+".");
          fixtures.requestFocus();host.mini.readArtNetField(conflict);return;
        }
        fixtures.setError(null);
        if(send(command)){pendingGlobal=command.clone();globalConfirmed=rgbConfirmed=false;saveError="";saveDeadline=android.os.SystemClock.elapsedRealtime()+20000;updateActions();}
      }catch(IllegalArgumentException e){host.toast(e.getMessage());}
    }});
    box.addView(host.textAction("Перечитати з лампи",new View.OnClickListener(){public void onClick(View v){refresh();}}));box.addView(wifiLink);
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
          pendingEvent=packet.clone();pendingLabel=label.getText().toString();eventConfirmed=false;eventDirty=true;saveError="";saveDeadline=android.os.SystemClock.elapsedRealtime()+20000;updateActions();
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
    dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("MagicQ / Art‑Net").setView(scroll).setNegativeButton("Закрити",null).setPositiveButton("Зберегти налаштування",null).create();
    final AlertDialog shown=dialog;
    ProductDialog.onShow(shown,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){
      if(dialog!=shown||!shown.isShowing())return;
      save=shown.getButton(AlertDialog.BUTTON_POSITIVE);save.setOnClickListener(new View.OnClickListener(){public void onClick(View v){saveCommand.performClick();}});updateActions();
    }});
    shown.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){if(dialog!=shown)return;host.handler.removeCallbacks(poll);dialog=null;}});
    dialog.show();updateActions();refresh();host.handler.postDelayed(poll,2500);
  }
}
