package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.view.*;
import android.widget.*;

/** Short game effect list with legacy profile decoding. */
final class EffectEditor {
 final MainActivity host;final LedSettings leds;final LightSettings lamp;final boolean lampMode;
 AlertDialog dialog;final LinearLayout box,body;Spinner scenes;int scene;boolean loading;
 final int generation;final byte[][] original=new byte[22][];TextView status;
 DeviceSettingsRequest pending;int switching=-1;long switchDeadline;
 final String[] originalPresets;
 EffectEditor(MainActivity h,boolean light){host=h;lampMode=light;generation=h.mini.connectionGeneration;leds=h.led.copy();lamp=h.lamp.copy();scene=light?10:0;box=h.col();body=h.col();for(int i=0;i<11;i++){EffectProfile p=i==10?lamp.profiles[lamp.effect]:leds.profile(i);int fx=i==10?lamp.effect:leds.effects[i];original[i*2]=p.packet(i,fx);original[i*2+1]=p.extraPacket(i,fx);}originalPresets=new String[(light?1:10)*WledCatalog.NAMES.length];for(int i=0;i<originalPresets.length;i++)if(WledCatalog.available(i%WledCatalog.NAMES.length))originalPresets[i]=(light?lamp.profiles[i]:leds.profiles[i/WledCatalog.NAMES.length][i%WledCatalog.NAMES.length]).encode();}
 int fx(){return scene==10?lamp.effect:leds.effects[scene];}
 EffectProfile profile(){return scene==10?lamp.profiles[lamp.effect]:leds.profile(scene);}
 /** Looks like the other drop-down fields: the choice on the left, the arrow on the right. */
 private TextView picker(String name){
  TextView v=host.button(name,host.SOFT,host.INK,b->choose());
  v.setTag(null);v.setBackground(new SelectBox(host.getResources().getDisplayMetrics().density));
  v.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);v.setPadding(host.dp(16),host.dp(12),host.dp(40),host.dp(12));
  return v;
 }
 LinearLayout card(String title){LinearLayout c=host.card();c.setBackground(host.shape(UiPalette.ROW,22,0));TextView heading=host.text(title,16,host.INK);host.bold(heading);c.addView(heading);host.gap(c,6);body.addView(c);host.gap(body,8);return c;}
 void show(){
  box.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));

  if(!lampMode){scenes=new Spinner(host);scenes.setAdapter(host.choices(LedSettings.SCENES));LinearLayout sceneCard=host.card();sceneCard.setBackground(host.shape(UiPalette.ROW,22,0));TextView sceneTitle=host.text("Подія гри",16,host.INK);host.bold(sceneTitle);sceneCard.addView(sceneTitle);sceneCard.addView(host.text("Для кожної події — окремий ефект.",12,host.MUTED));sceneCard.addView(scenes);box.addView(sceneCard);host.gap(box,8);scenes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?>a,View v,int p,long id){if(scene!=p){scene=p;render();}}public void onNothingSelected(AdapterView<?>a){}});}
  status=host.text("",13,host.ACC);box.addView(status);box.addView(body);render();
  ScrollView scroll=new ProductScrollView(host);scroll.addView(box);
  AlertDialog.Builder builder=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lampMode?"Світильник · WLED":"Світло гри").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null);
  if(lampMode&&host.controllerLampMode)builder.setNeutralButton("До гри",null); // entering lamp mode is no longer offered; only the way back to the game remains
  dialog=builder.create();
  ProductDialog.onShow(dialog,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->save());if(lampMode&&host.controllerLampMode)dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->switchMode());}});
  dialog.setOnDismissListener(d->host.handler.removeCallbacks(watch));dialog.show();
 }
 void render(){
  body.removeAllViews();final int id=fx();final EffectProfile p=profile();
  LinearLayout effect=card("Ефект");effect.addView(picker(WledCatalog.NAMES[id]));
  if(!WledCatalog.available(id)){
   effect.addView(host.text("Старий ефект. На новій лампі світло буде постійним. Виберіть інший ефект для заміни.",13,host.MUTED));
   ProductDialog.controls(body);
   return;
  }
  String[] meta=WledCatalog.controls(id);
  int sample=p.color==0?EffectProfile.sceneColor(scene,host.game.colors[0]):p.color;
  LinearLayout strip=host.row();strip.setGravity(Gravity.CENTER);
  for(int j=0;j<12;j++){View pixel=new View(host);pixel.setBackground(host.shape(sample,7,0));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(14),1);if(j>0)lp.leftMargin=host.dp(4);strip.addView(pixel,lp);}
  host.gap(effect,12);effect.addView(strip);host.gap(effect,14);
  if(lampMode){Switch on=new Switch(host);on.setText("Світло ввімкнене");on.setTextColor(host.INK);on.setChecked(lamp.on);effect.addView(on);on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){lamp.on=checked;}});
   toggle(effect,"Автоматично змінювати ефекти",lamp.cycle,b->lamp.cycle=b);
   slider(effect,"Інтервал зміни, с",lamp.interval,120,5,v->lamp.interval=v);
   effect.addView(host.text("Збереження змінює профіль світла.",12,host.MUTED));}
  slider(effect,"Яскравість",p.brightness,100,1,v->p.brightness=v);
  if(id!=0)slider(effect,"Швидкість",p.speed,255,v->p.speed=v);
  boolean hasColors=id==0||(meta.length>1&&!meta[1].isEmpty());
  if(hasColors){LinearLayout colors=card("Кольори ефекту");
   if(!lampMode){Switch automatic=new Switch(host);automatic.setText("Колір події / команди");automatic.setTextColor(host.INK);automatic.setChecked(p.color==0);colors.addView(automatic);automatic.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){p.color=checked?0:EffectProfile.sceneColor(scene,host.game.colors[0]);render();}});}
   String[] colorLabels=id==0?new String[]{"!"}:meta[1].split(",",-1);
   if(colorLabels.length>0&&!colorLabels[0].isEmpty()){final int index=0;int color=sample;String title=WledCatalog.label(colorLabels[0],"Колір 1");
    TextView swatch=host.button(title+String.format(" · #%06X",color&0xffffff),host.SOFT,host.INK,new View.OnClickListener(){public void onClick(View v){pickColor(p,index);}});swatch.setCompoundDrawablePadding(host.dp(12));android.graphics.drawable.GradientDrawable dot=host.shape(color,12,host.LINE);dot.setBounds(0,0,host.dp(24),host.dp(24));swatch.setCompoundDrawables(dot,null,null,null);colors.addView(swatch);host.gap(colors,8);
   }
  }
  body.addView(host.button("Стандартні параметри цього ефекту",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){EffectProfile fresh=WledCatalog.defaults(id);if(scene==10)lamp.profiles[id]=fresh;else leds.profiles[scene][id]=fresh;render();}}));
  host.gap(body,10);body.addView(host.text("Ефекти застосовуються після збереження.",12,host.MUTED));
  ProductDialog.controls(body);
 }
 interface Value{void set(int value);}interface Flag{void set(boolean value);}
 void toggle(LinearLayout box,String label,boolean checked,final Flag callback){Switch sw=new Switch(host);sw.setText(label);sw.setTextColor(host.INK);sw.setChecked(checked);sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean value){callback.set(value);}});box.addView(sw);}
 void slider(LinearLayout box,String name,int value,int max,Value cb){slider(box,name,value,max,0,cb);}
 void slider(LinearLayout box,final String name,int value,int max,final int min,final Value cb){final TextView label=host.text(name+" · "+value,14,host.INK);box.addView(label);SeekBar bar=new SeekBar(host);bar.setMax(max-min);bar.setProgress(value-min);box.addView(bar);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int progress,boolean user){label.setText(name+" · "+(progress+min));if(user)cb.set(progress+min);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});}

 void choose(){
  int[] ids=WledCatalog.ARENA_IDS;
  String[] labels=new String[ids.length];
  for(int i=0;i<ids.length;i++)labels[i]=WledCatalog.NAMES[ids[i]];
  // The dialog theme gives the rows their final height in the very first measure.
  android.content.Context themed=new android.view.ContextThemeWrapper(host,R.style.ProductDialog);
  ListView list=new ListView(themed);
  list.setAdapter(new ArrayAdapter<String>(themed,android.R.layout.simple_list_item_1,labels));
  AlertDialog picker=new ProductDialog.Builder(host,R.style.ProductDialog)
    .setTitle("Ефект світла").setView(list).setNegativeButton("Закрити",null).create();
  list.setOnItemClickListener((parent,view,pos,item)->{
   int id=ids[pos];
   if(scene==10){lamp.effect=id;syncLamp();}else leds.effects[scene]=id;
   picker.dismiss();
   render();
  });
  ProductDialog.rows(picker,list,host.getResources().getDisplayMetrics().density);
  picker.show();
 }
 void pickColor(final EffectProfile p,final int index){
  int initial=index==0?(p.color==0?EffectProfile.sceneColor(scene,host.game.colors[0]):p.color):index==1?p.color2:p.color3;
  final ColorPad pad=new ColorPad(host,initial);
  ScrollView sv=new ProductScrollView(host);sv.addView(pad.view);
  final AlertDialog picker=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Колір "+(index+1)).setView(sv).setNegativeButton("Скасувати",null).setPositiveButton("Вибрати",null).create();
  ProductDialog.onShow(picker,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View v){int c=pad.color();if(index==0)p.color=c;else if(index==1)p.color2=c;else p.color3=c;picker.dismiss();render();}});}});
  picker.show();
 }
 void syncLamp(){EffectProfile p=lamp.profiles[lamp.effect];lamp.speed=Math.max(1,p.speed*100/255);lamp.brightness=p.brightness;lamp.color=p.color==0?0xffffb36b:p.color;lamp.color2=p.color2;lamp.secondary[lamp.effect]=p.color2;}
 boolean current(){if(generation!=host.mini.connectionGeneration||!host.mini.connected()){host.toast("Підключення змінилося. Відкрийте ефекти знову");return false;}return true;}
 void save(){
  if(!current()||pending!=null||switching>=0)return;
  if(!leds.valid()||!profile().valid()){host.toast("Перевірте параметри ефекту");return;}
  if(!host.mini.profilesAvailable){host.toast("Лампа не підтримує профілі WLED");return;}
  byte[][] packets=new byte[22][];boolean changed=false;
  for(int i=lampMode?10:0;i<(lampMode?11:10);i++){
   EffectProfile p=i==10?lamp.profiles[lamp.effect]:leds.profile(i);int fx=i==10?lamp.effect:leds.effects[i];
   byte[] main=p.packet(i,fx),extra=p.extraPacket(i,fx);
   if(!DeviceSettingsRequest.same(main,original[i*2])||!DeviceSettingsRequest.same(extra,original[i*2+1])){packets[i*2]=main;packets[i*2+1]=extra;changed=true;}
  }
  byte[] light=null;
  if(lampMode){syncLamp();lamp.mode=host.lamp.mode;light=lamp.packet();}
  if(!changed&&light==null){host.toast(rememberPresets()?"Локальні профілі ефектів збережено":"Змін немає");dialog.dismiss();return;}
  pending=DeviceSettingsRequest.begin(host.mini,changed?packets:null,null,light);
  if(pending==null){host.toast("Дочекайтеся завершення передачі та повторіть");return;}
  setWaiting("Зберігаємо профіль і перечитуємо лампу…");host.handler.post(watch);
 }
 void setWaiting(String text){status.setText(text);dialog.getButton(-1).setEnabled(pending==null&&switching<0);if(lampMode&&dialog.getButton(-3)!=null)dialog.getButton(-3).setEnabled(pending==null&&switching<0);setEnabled(body,pending==null&&switching<0);if(scenes!=null)scenes.setEnabled(pending==null&&switching<0);}
 boolean rememberPresets(){
  boolean changed=false;int size=WledCatalog.NAMES.length;
  for(int i=0;i<originalPresets.length;i++){
   if(originalPresets[i]==null)continue;
   EffectProfile p=lampMode?lamp.profiles[i]:leds.profiles[i/size][i%size];
   if(!originalPresets[i].equals(p.encode())){changed=true;if(lampMode)host.lamp.profiles[i]=p.copy();else host.led.profiles[i/size][i%size]=p.copy();}
  }
  if(changed)host.getSharedPreferences("demo",0).edit().putString("ledSettings",host.led.encode()).putString("lampSettings",host.lamp.encode()).apply();
  return changed;
 }
 static void setEnabled(View v,boolean enabled){v.setEnabled(enabled);if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)setEnabled(((ViewGroup)v).getChildAt(i),enabled);}
 void switchMode(){
  if(!current()||pending!=null||switching>=0)return;
  if(host.controllerLampMode){beginMode(false);return;}
  new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Увімкнути режим світильника?")
    .setMessage("Використаємо збережений профіль. Активну Arena спочатку завершіть у пульті турніру. Незбережені зміни цього редактора не застосовуються.")
    .setNegativeButton("Скасувати",null).setPositiveButton("Увімкнути",(d,w)->beginMode(true)).show();
 }
 void beginMode(boolean enabled){
  if(!current()||host.mini.pendingChanges())return;
  LightSettings next=host.lamp.copy();next.mode=enabled;
  boolean sent=enabled?host.mini.lampCommand(next):host.mini.returnToQuiz(next);
  if(!sent){host.toast("Зачекайте завершення поточної дії");return;}
  switching=enabled?1:0;switchDeadline=android.os.SystemClock.elapsedRealtime()+15000;
  setWaiting("Очікуємо підтвердження режиму лампою…");host.handler.post(watch);
 }
 final Runnable watch=new Runnable(){public void run(){
  if(dialog==null||!dialog.isShowing()||host.destroyed)return;
  if(pending!=null){int result=pending.poll();if(result!=0){String error=pending.error;pending=null;if(result>0){rememberPresets();host.toast("Профіль збережено та підтверджено лампою");dialog.dismiss();host.render();return;}setWaiting(error);return;}}
  else if(switching>=0){
   if(host.controllerLampMode==(switching==1)&&!host.mini.pendingChanges()){switching=-1;setWaiting("Режим підтверджено лампою");{android.widget.Button b=dialog.getButton(-3);if(b!=null)b.setVisibility(host.controllerLampMode?android.view.View.VISIBLE:android.view.View.GONE);}return;}
   if(generation!=host.mini.connectionGeneration||android.os.SystemClock.elapsedRealtime()>=switchDeadline||host.mini.lastRejectedBody!=null&&(host.mini.lastRejectedBody[0]&255)==0x48||!host.mini.quizReturnError().isEmpty()){
    switching=-1;setWaiting("Режим не змінено. Завершіть активну гру або турнір та перевірте підключення");return;
   }
  }
  if(pending!=null||switching>=0)host.handler.postDelayed(this,250);
 }};
}
