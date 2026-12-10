package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.*;
/** Shared WLED editor. Metadata decides which controls are actually visible. */
final class EffectEditor {
 final MainActivity host;final LedSettings leds;final LightSettings lamp;final boolean lampMode;
 AlertDialog dialog;final LinearLayout box,body;Spinner scenes;int scene;boolean loading;
 final int generation;final byte[][] original=new byte[22][];TextView status;
 DeviceSettingsRequest pending;int switching=-1;long switchDeadline;
 final String[] originalPresets;
 EffectEditor(MainActivity h,boolean light){host=h;lampMode=light;generation=h.mini.connectionGeneration;leds=h.led.copy();lamp=h.lamp.copy();scene=light?10:0;box=h.col();body=h.col();for(int i=0;i<11;i++){EffectProfile p=i==10?lamp.profiles[lamp.effect]:leds.profile(i);int fx=i==10?lamp.effect:leds.effects[i];original[i*2]=p.packet(i,fx);original[i*2+1]=p.extraPacket(i,fx);}originalPresets=new String[(light?1:10)*WledCatalog.NAMES.length];for(int i=0;i<originalPresets.length;i++)originalPresets[i]=(light?lamp.profiles[i]:leds.profiles[i/WledCatalog.NAMES.length][i%WledCatalog.NAMES.length]).encode();}
 int fx(){return scene==10?lamp.effect:leds.effects[scene];}
 EffectProfile profile(){return scene==10?lamp.profiles[lamp.effect]:leds.profile(scene);}
 LinearLayout card(String title){LinearLayout c=host.card();c.setBackground(host.shape(0xff262d28,18,host.LINE));TextView heading=host.text(title,16,host.INK);host.bold(heading);c.addView(heading);host.gap(c,6);body.addView(c);host.gap(body,8);return c;}
 void show(){
  box.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));

  if(!lampMode){scenes=new Spinner(host);scenes.setAdapter(host.choices(LedSettings.SCENES));box.addView(scenes);scenes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?>a,View v,int p,long id){if(scene!=p){scene=p;render();}}public void onNothingSelected(AdapterView<?>a){}});}
  status=host.text("",13,host.ACC);box.addView(status);box.addView(body);render();
  ScrollView scroll=new ProductScrollView(host);scroll.addView(box);
  AlertDialog.Builder builder=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lampMode?"Світильник · WLED":"Ефекти подій · WLED").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null);
  if(lampMode)builder.setNeutralButton(host.controllerLampMode?"До гри":"Режим світильника",null);
  dialog=builder.create();
  ProductDialog.onShow(dialog,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->save());if(lampMode)dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->switchMode());}});
  dialog.setOnDismissListener(d->host.handler.removeCallbacks(watch));dialog.show();
 }
 void render(){
  body.removeAllViews();final int id=fx();final EffectProfile p=profile();
  LinearLayout effect=card("Ефект");effect.addView(host.button(WledCatalog.NAMES[id]+"  ›",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){choose();}}));
  String[] meta=WledCatalog.controls(id);String flags=meta.length>3?meta[3]:"";
  String help=flags.contains("2")?"Для матриці 2D. На звичайній стрічці WLED застосовує обмежене відображення або статичний колір.":"Налаштування зберігаються для цієї події.";
  if(flags.matches(".*[vf].*"))help+=" Звуковий ефект: без аудіовходу використовується симуляція WLED.";
  if(flags.contains("2")||flags.matches(".*[vf].*")){host.gap(effect,6);effect.addView(host.text(help,12,host.MUTED));}
  int sample=p.color==0?EffectProfile.sceneColor(scene,host.game.colors[0]):p.color;
  LinearLayout strip=host.row();strip.setGravity(Gravity.CENTER);
  for(int j=0;j<12;j++){View pixel=new View(host);pixel.setBackground(host.shape(sample,5,0));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(14),1);if(j>0)lp.leftMargin=host.dp(4);strip.addView(pixel,lp);}
  host.gap(effect,8);effect.addView(strip);
  if(lampMode){Switch on=new Switch(host);on.setText("Світло ввімкнене");on.setTextColor(host.INK);on.setChecked(lamp.on);effect.addView(on);on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){lamp.on=checked;}});
   toggle(effect,"Автоматично змінювати ефекти",lamp.cycle,b->lamp.cycle=b);
   slider(effect,"Інтервал зміни, с",lamp.interval,120,5,v->lamp.interval=v);
   effect.addView(host.text("Збереження змінює профіль. Режим світильника вмикається окремою кнопкою після завершення турніру.",12,host.MUTED));}
  String[] controls=WledCatalog.sliders(id);LinearLayout params=null;
  String[] fallback={"Швидкість","Інтенсивність","Параметр 1","Параметр 2","Параметр 3"};
  for(int i=0;i<5;i++){String raw=i<controls.length?controls[i]:"";if(raw.length()==0)continue;if(params==null)params=card("Рух і яскравість");final int index=i;slider(params,WledCatalog.label(raw,fallback[i]),get(p,i),i==4?31:255,new Value(){public void set(int value){setValue(p,index,value);}});}
  if(params==null)params=card("Яскравість");slider(params,"Яскравість",p.brightness,100,1,new Value(){public void set(int v){p.brightness=v;}});
  boolean hasColors=id==0||(meta.length>1&&!meta[1].isEmpty());
  if(hasColors){LinearLayout colors=card("Кольори ефекту");
   if(!lampMode){Switch automatic=new Switch(host);automatic.setText("Колір події / команди");automatic.setTextColor(host.INK);automatic.setChecked(p.color==0);colors.addView(automatic);automatic.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){p.color=checked?0:EffectProfile.sceneColor(scene,host.game.colors[0]);render();}});}
   String[] colorLabels=id==0?new String[]{"!"}:meta[1].split(",",-1);
   for(int i=0;i<Math.min(3,colorLabels.length);i++){if(colorLabels[i].isEmpty())continue;final int index=i;int color=i==0?(p.color==0?EffectProfile.sceneColor(scene,host.game.colors[0]):p.color):i==1?p.color2:p.color3;String title=WledCatalog.label(colorLabels[i],"Колір "+(i+1));
    TextView swatch=host.button(title+String.format(" · #%06X",color&0xffffff),host.SOFT,host.INK,new View.OnClickListener(){public void onClick(View v){pickColor(p,index);}});swatch.setCompoundDrawablePadding(host.dp(12));android.graphics.drawable.GradientDrawable dot=host.shape(color,12,host.LINE);dot.setBounds(0,0,host.dp(24),host.dp(24));swatch.setCompoundDrawables(dot,null,null,null);colors.addView(swatch);host.gap(colors,8);
   }
  }
  if(meta.length>2&&!meta[2].isEmpty()){
   LinearLayout palettes=card("Палітра");Spinner choice=new Spinner(host);choice.setAdapter(host.choices(WledCatalog.PALETTES));choice.setSelection(p.palette);palettes.addView(choice);choice.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?>a,View v,int pos,long item){p.palette=pos;}public void onNothingSelected(AdapterView<?>a){}});
   palettes.addView(host.text("Default — палітра самого ефекту. Colors Only / Color 1 використовують вибрані кольори.",12,host.MUTED));
  }
  LinearLayout direction=card("Напрямок і параметри");toggle(direction,"Зворотний напрямок",p.reverse,new Flag(){public void set(boolean b){p.reverse=b;}});toggle(direction,"Дзеркальне відображення",p.mirror,new Flag(){public void set(boolean b){p.mirror=b;}});
  for(int i=5;i<Math.min(8,controls.length);i++){if(controls[i].isEmpty())continue;final int bit=1<<(i-5);toggle(direction,WledCatalog.label(controls[i],"Опція "+(i-4)),(p.options&bit)!=0,new Flag(){public void set(boolean b){p.options=b?p.options|bit:p.options&~bit;}});}
  body.addView(host.button("Стандартні параметри цього ефекту",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){EffectProfile fresh=WledCatalog.defaults(id);if(scene==10)lamp.profiles[id]=fresh;else leds.profiles[scene][id]=fresh;render();}}));
  host.gap(body,10);body.addView(host.text("Ефекти застосовуються після збереження.",12,host.MUTED));
  ProductDialog.controls(body);
 }
 interface Value{void set(int value);}interface Flag{void set(boolean value);}
 void toggle(LinearLayout box,String label,boolean checked,final Flag callback){Switch sw=new Switch(host);sw.setText(label);sw.setTextColor(host.INK);sw.setChecked(checked);sw.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean value){callback.set(value);}});box.addView(sw);}
 void slider(LinearLayout box,String name,int value,int max,Value cb){slider(box,name,value,max,0,cb);}
 void slider(LinearLayout box,final String name,int value,int max,final int min,final Value cb){final TextView label=host.text(name+" · "+value,14,host.INK);box.addView(label);SeekBar bar=new SeekBar(host);bar.setMax(max-min);bar.setProgress(value-min);box.addView(bar);bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int progress,boolean user){label.setText(name+" · "+(progress+min));if(user)cb.set(progress+min);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});}
 static int get(EffectProfile p,int i){return i==0?p.speed:i==1?p.intensity:i==2?p.c1:i==3?p.c2:p.c3;}
 static void setValue(EffectProfile p,int i,int v){if(i==0)p.speed=v;else if(i==1)p.intensity=v;else if(i==2)p.c1=v;else if(i==3)p.c2=v;else p.c3=v;}

 void choose(){
  LinearLayout content=host.col();content.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));EditText search=new EditText(host);search.setSingleLine();search.setHint("Знайти ефект WLED…");content.addView(search);
  final ListView list=new ListView(host);final ArrayList<Integer> ids=new ArrayList<Integer>();final ArrayList<String> names=new ArrayList<String>();final ArrayAdapter<String> adapter=new ArrayAdapter<String>(host,android.R.layout.simple_list_item_1,names);list.setAdapter(adapter);content.addView(list,new LinearLayout.LayoutParams(-1,host.dp(340)));
  final Runnable filter=new Runnable(){public void run(){ids.clear();names.clear();String q=search.getText().toString().trim().toLowerCase(Locale.ROOT);for(int id:WledCatalog.ids(host.mini!=null&&ArenaTunnel.available(host.mini)))if(WledCatalog.NAMES[id].toLowerCase(Locale.ROOT).contains(q)){ids.add(id);names.add(WledCatalog.NAMES[id]);}adapter.notifyDataSetChanged();}};
  filter.run();search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int st,int c,int a){}public void onTextChanged(CharSequence s,int st,int before,int count){filter.run();}public void afterTextChanged(Editable e){}});
  final AlertDialog picker=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Бібліотека WLED").setView(content).setNegativeButton("Закрити",null).create();
  list.setOnItemClickListener(new AdapterView.OnItemClickListener(){public void onItemClick(AdapterView<?>a,View v,int pos,long item){int id=ids.get(pos);if(scene==10){lamp.effect=id;syncLamp();}else leds.effects[scene]=id;picker.dismiss();render();}});picker.show();
 }
 void pickColor(final EffectProfile p,final int index){
  LinearLayout content=host.col();content.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));final EditText hex=new EditText(host);hex.setSingleLine();int initial=index==0?(p.color==0?EffectProfile.sceneColor(scene,host.game.colors[0]):p.color):index==1?p.color2:p.color3;hex.setText(String.format("#%06X",initial&0xffffff));
  ColorWheel wheel=new ColorWheel(host,initial,new ColorWheel.Listener(){public void changed(int c){hex.setText(String.format("#%06X",c&0xffffff));}});content.addView(wheel,new LinearLayout.LayoutParams(-1,host.dp(220)));content.addView(hex);
  final AlertDialog picker=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Колір "+(index+1)).setView(content).setNegativeButton("Скасувати",null).setPositiveButton("Вибрати",null).create();ProductDialog.onShow(picker,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View v){String value=hex.getText().toString().trim();if(!value.matches("#?[0-9a-fA-F]{6}")){hex.setError("#RRGGBB");return;}int c=0xff000000|Integer.parseInt(value.replace("#",""),16);if(index==0)p.color=c;else if(index==1)p.color2=c;else p.color3=c;picker.dismiss();render();}});}});picker.show();
 }
 void syncLamp(){EffectProfile p=lamp.profiles[lamp.effect];lamp.speed=Math.max(1,p.speed*100/255);lamp.brightness=p.brightness;lamp.color=p.color==0?0xffffb36b:p.color;lamp.color2=p.color2;lamp.secondary[lamp.effect]=p.color2;}
 boolean current(){if(generation!=host.mini.connectionGeneration||!host.mini.connected()){host.toast("Підключення змінилося. Відкрийте ефекти знову");return false;}return true;}
 void save(){
  if(!current()||pending!=null||switching>=0)return;
  if(!leds.valid()||!profile().valid()){host.toast("Перевірте параметри ефекту");return;}
  if(!host.mini.profilesAvailable){host.toast("Контролер не підтримує профілі WLED");return;}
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
  setWaiting("Зберігаємо профіль і перечитуємо контролер…");host.handler.post(watch);
 }
 void setWaiting(String text){status.setText(text);dialog.getButton(-1).setEnabled(pending==null&&switching<0);if(lampMode)dialog.getButton(-3).setEnabled(pending==null&&switching<0);setEnabled(body,pending==null&&switching<0);if(scenes!=null)scenes.setEnabled(pending==null&&switching<0);}
 boolean rememberPresets(){
  boolean changed=false;int size=WledCatalog.NAMES.length;
  for(int i=0;i<originalPresets.length;i++){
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
  setWaiting("Очікуємо підтвердження режиму контролером…");host.handler.post(watch);
 }
 final Runnable watch=new Runnable(){public void run(){
  if(dialog==null||!dialog.isShowing()||host.destroyed)return;
  if(pending!=null){int result=pending.poll();if(result!=0){String error=pending.error;pending=null;if(result>0){rememberPresets();host.toast("Профіль збережено та підтверджено контролером");dialog.dismiss();host.render();return;}setWaiting(error);return;}}
  else if(switching>=0){
   if(host.controllerLampMode==(switching==1)&&!host.mini.pendingChanges()){switching=-1;setWaiting("Режим підтверджено контролером");dialog.getButton(-3).setText(host.controllerLampMode?"До гри":"Режим світильника");return;}
   if(generation!=host.mini.connectionGeneration||android.os.SystemClock.elapsedRealtime()>=switchDeadline||host.mini.lastRejectedBody!=null&&(host.mini.lastRejectedBody[0]&255)==0x48||!host.mini.quizReturnError().isEmpty()){
    switching=-1;setWaiting("Режим не змінено. Завершіть активну гру або турнір та перевірте підключення");return;
   }
  }
  if(pending!=null||switching>=0)host.handler.postDelayed(this,250);
 }};
}
