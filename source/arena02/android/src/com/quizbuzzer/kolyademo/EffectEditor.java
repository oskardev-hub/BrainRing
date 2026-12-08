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
 EffectEditor(MainActivity h,boolean light){host=h;lampMode=light;leds=h.led.copy();lamp=h.lamp.copy();scene=light?10:0;box=h.col();body=h.col();}
 int fx(){return scene==10?lamp.effect:leds.effects[scene];}
 EffectProfile profile(){return scene==10?lamp.profiles[lamp.effect]:leds.profile(scene);}
 LinearLayout card(String title){LinearLayout c=host.card();c.setBackground(host.shape(0xff262d28,18,host.LINE));TextView heading=host.text(title,16,host.INK);host.bold(heading);c.addView(heading);host.gap(c,6);body.addView(c);host.gap(body,8);return c;}
 void show(){
  box.setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(12));

  if(!lampMode){scenes=new Spinner(host);scenes.setAdapter(host.choices(LedSettings.SCENES));box.addView(scenes);scenes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onItemSelected(AdapterView<?>a,View v,int p,long id){if(scene!=p){scene=p;render();}}public void onNothingSelected(AdapterView<?>a){}});}
  box.addView(body);render();
  ScrollView scroll=new ProductScrollView(host);scroll.addView(box);
  AlertDialog.Builder builder=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(lampMode?"Світильник · WLED":"Ефекти подій · WLED").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null);
  if(lampMode)builder.setNeutralButton("До гри",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){if(!host.requireEsp())return;LightSettings current=host.lamp.copy();current.mode=false;if(host.mini.lampCommand(current)){host.lamp=current;host.getSharedPreferences("demo",0).edit().putString("lampSettings",current.encode()).commit();host.render();}}});
  dialog=builder.create();
  ProductDialog.onShow(dialog,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View v){save();}});}});dialog.show();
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
  if(lampMode){Switch on=new Switch(host);on.setText("Світло ввімкнене");on.setTextColor(host.INK);on.setChecked(lamp.on);effect.addView(on);on.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){lamp.on=checked;}});}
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
 void save(){if(!host.requireEsp())return;if(!leds.valid()||!profile().valid()){host.toast("Перевірте параметри ефекту");return;}if(!host.mini.profilesAvailable){host.toast("Контролер не підтримує профілі WLED");return;}if(lampMode){syncLamp();lamp.mode=true;host.lamp=lamp;host.getSharedPreferences("demo",0).edit().putString("lampSettings",lamp.encode()).commit();}else{host.led=leds;host.getSharedPreferences("demo",0).edit().putString("ledSettings",leds.encode()).commit();}host.sendControllerSettings();dialog.dismiss();host.render();}
}
