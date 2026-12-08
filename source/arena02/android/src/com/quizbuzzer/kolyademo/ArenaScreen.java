package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.view.View;
import android.widget.*;
import org.json.JSONArray;
import org.json.JSONObject;
/**
 * Bible Arena from the phone: approves computers that ask for access to the
 * lamp's web console (the lamp shows "Підтвердіть доступ через Android"),
 * lists and revokes trusted devices, and opens the console in this phone's
 * browser with a one-time ticket. Everything goes over the BLE tunnel; the lamp
 * stays the only authority.
 */
final class ArenaScreen {
 final MainActivity host;
 AlertDialog dialog,request;LinearLayout pendingBox,devicesBox;TextView status;
 long lastPoll;boolean polling;long requestShownId;final java.util.Map<Long,Long> snoozed=new java.util.HashMap<>();
 final String cid="android-"+Long.toHexString(new java.security.SecureRandom().nextLong()&0xffffffffffL);int n=0;
 String address="",firmware="";
 ArenaScreen(MainActivity h){host=h;}

 boolean live(){return !host.destroyed&&host.foreground&&host.mini!=null&&host.mini.connected()&&ArenaTunnel.available(host.mini);}
 /** Called from the activity ticker: look for computers waiting for approval. */
 void tick(){
  long now=android.os.SystemClock.elapsedRealtime();
  boolean open=dialog!=null&&dialog.isShowing();
  if(polling||now-lastPoll<(open?2000:4000)||!live()||!ArenaTunnel.idle(host.mini))return;
  lastPoll=now;polling=true;
  ArenaTunnel.call(host.mini,"GET","/arena/api/v2/pairing",null,(code,body)->{polling=false;if(code==200)pairing(body);});
 }
 void pairing(String body){
  try{
   JSONArray list=new JSONObject(body).optJSONArray("pair");
   if(pendingBox!=null&&dialog!=null&&dialog.isShowing())renderPending(list);
   if(list==null||list.length()==0||(request!=null&&request.isShowing()))return;
   long now=android.os.SystemClock.elapsedRealtime();
   for(int i=0;i<list.length();i++){
    JSONObject q=list.getJSONObject(i);long id=q.optLong("id");Long until=snoozed.get(id);
    if(until!=null&&until>now)continue;
    ask(id,q.optString("name","Комп’ютер"),q.optInt("code"));return;
   }
  }catch(Exception e){host.mini.record("ARENA pairing parse "+e.getClass().getSimpleName());}
 }
 // ---- In the background (screen off, another app): a computer waiting for access
 // must not wait unseen. Poll gently over the live BLE session and notify once per request.
 static final String ACCESS_CHANNEL="brainring_arena_access";static final int ACCESS_NOTIFICATION=432;
 final java.util.Set<Long> notified=new java.util.HashSet<>();
 final Runnable background=new Runnable(){public void run(){
  if(host.destroyed||host.foreground)return;
  if(!polling&&host.mini!=null&&host.mini.connected()&&ArenaTunnel.available(host.mini)&&ArenaTunnel.idle(host.mini)){
   polling=true;
   ArenaTunnel.call(host.mini,"GET","/arena/api/v2/pairing",null,(code,body)->{polling=false;if(code==200&&!host.foreground)notifyPending(body);});
  }
  host.handler.postDelayed(this,5000);
 }};
 void backgrounded(){host.handler.removeCallbacks(background);host.handler.postDelayed(background,3000);}
 void foregrounded(){
  host.handler.removeCallbacks(background);lastPoll=0;
  android.app.NotificationManager nm=(android.app.NotificationManager)host.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
  if(nm!=null)nm.cancel(ACCESS_NOTIFICATION);
 }
 void notifyPending(String body){
  android.app.NotificationManager nm=(android.app.NotificationManager)host.getSystemService(android.content.Context.NOTIFICATION_SERVICE);
  if(nm==null)return;
  try{
   JSONArray list=new JSONObject(body).optJSONArray("pair");
   if(list==null||list.length()==0){nm.cancel(ACCESS_NOTIFICATION);return;}
   JSONObject q=list.getJSONObject(list.length()-1);long id=q.optLong("id");
   if(!notified.add(id))return;
   if(android.os.Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new android.app.NotificationChannel(ACCESS_CHANNEL,"Запити доступу Arena",android.app.NotificationManager.IMPORTANCE_HIGH));
   android.content.Intent back=new android.content.Intent(host,MainActivity.class).setFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP|android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
   android.app.PendingIntent pi=android.app.PendingIntent.getActivity(host,1,back,android.app.PendingIntent.FLAG_UPDATE_CURRENT|android.app.PendingIntent.FLAG_IMMUTABLE);
   android.app.Notification.Builder b=android.os.Build.VERSION.SDK_INT>=26?new android.app.Notification.Builder(host,ACCESS_CHANNEL):new android.app.Notification.Builder(host);
   b.setSmallIcon(android.R.drawable.ic_lock_lock).setContentTitle("Запит доступу до пульта Arena")
    .setContentText("«"+q.optString("name","Комп’ютер")+"» · код "+q.optInt("code")+". Відкрийте Bible Arena, щоб дозволити чи відхилити.")
    .setContentIntent(pi).setAutoCancel(true).setCategory(android.app.Notification.CATEGORY_MESSAGE);
   if(android.os.Build.VERSION.SDK_INT<26)b.setPriority(android.app.Notification.PRIORITY_HIGH).setDefaults(android.app.Notification.DEFAULT_ALL);
   nm.notify(ACCESS_NOTIFICATION,b.build());
  }catch(Exception e){host.mini.record("ARENA notify "+e.getClass().getSimpleName());}
 }
 /** Android 13+: ask once, when the person opens Arena, for permission to show access requests. */
 void askNotificationPermission(){
  if(android.os.Build.VERSION.SDK_INT<33)return;
  if(host.checkSelfPermission("android.permission.POST_NOTIFICATIONS")==android.content.pm.PackageManager.PERMISSION_GRANTED)return;
  android.content.SharedPreferences p=host.getSharedPreferences("arena",0);
  if(p.getBoolean("askedNotifications",false))return;
  p.edit().putBoolean("askedNotifications",true).apply();
  host.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},84);
 }

 void ask(final long id,String name,int code){
  if(host.destroyed||!host.foreground)return;
  requestShownId=id;
  request=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Доступ до пульта Arena")
   .setMessage("«"+name+"» просить керувати грою з браузера.\n\nКод на екрані комп’ютера: "+code+"\n\nДозволяйте лише якщо код збігається і це ваш комп’ютер.")
   .setNegativeButton("Відхилити",(d,w)->command("pair.deny",id,"Запит відхилено"))
   .setNeutralButton("Пізніше",(d,w)->snoozed.put(id,android.os.SystemClock.elapsedRealtime()+60000))
   .setPositiveButton("Дозволити",(d,w)->command("pair.approve",id,"Доступ надано · комп’ютер відкриє пульт"))
   .create();
  request.setCanceledOnTouchOutside(false);
  request.setOnCancelListener(d->snoozed.put(id,android.os.SystemClock.elapsedRealtime()+60000));
  request.show();
 }
 void command(String op,long id,final String ok){
  String body="{\"cid\":\""+cid+"\",\"n\":"+(++n)+",\"op\":\""+op+"\""+(id!=0?",\"id\":"+id:"")+"}";
  ArenaTunnel.call(host.mini,"POST","/arena/api/v2/cmd",body,(code,text)->{
   if(code==200&&text.contains("\"ok\":true"))host.toast(ok);
   else host.toast(code==0?text:"Лампа відхилила дію: застарілий запит");
   lastPoll=0;if(dialog!=null&&dialog.isShowing())refresh();
  });
 }

 void show(){
  // A remembered lamp is reachable over Wi‑Fi without Bluetooth: go straight to the console.
  if((host.mini==null||!host.mini.connected())&&host.arenaConsole.remembered()){host.arenaConsole.show();return;}
  if(!host.requireEsp())return;
  askNotificationPermission();
  if(!ArenaTunnel.available(host.mini)){
   // This lamp serves the PC console over the local network (address + 4-digit code in Wi-Fi settings).
   new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Пульт на комп’ютері").setMessage("Лампа відкриває пульт ведучого та екран для залу в браузері через локальну мережу. Підключіть лампу до роутера, а адресу й код підключення дивіться в розділі Wi‑Fi.").setNegativeButton("Закрити",null).setPositiveButton("Відкрити Wi‑Fi",(d,w)->host.wifiScreen.show()).show();return;
  }
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));
  status=host.text("Зв’язуємося з лампою…",13,host.ACC);box.addView(status);host.gap(box,8);
  box.addView(host.button("Відкрити пульт Arena",host.ACC,host.ON_ACC,v->{if(dialog!=null)dialog.dismiss();host.arenaConsole.show();}));host.gap(box,6);
  box.addView(host.button("Відкрити в браузері телефона",host.SOFT,host.ACC,v->openHere()));host.gap(box,6);
  box.addView(host.button("Адреса для комп’ютера",host.SOFT,host.ACC,v->shareAddress()));host.gap(box,12);
  TextView ph=host.text("Запити на доступ",14,host.MUTED);host.bold(ph);box.addView(ph);
  pendingBox=host.col();box.addView(pendingBox);host.gap(box,12);
  TextView dh=host.text("Довірені пристрої",14,host.MUTED);host.bold(dh);box.addView(dh);
  devicesBox=host.col();box.addView(devicesBox);host.gap(box,12);
  box.addView(host.text("Комп’ютер відкриває http://brainring.local/arena (або IP лампи), натискає «Запросити доступ», а цей телефон підтверджує. "
   +"Втрачено телефон: підключіть інший Android до лампи — Bluetooth-власник лампи довірений автоматично. Без телефона: утримуйте BOOT на лампі 3 с, щоб підтвердити найновіший запит.",12,host.MUTED));
  ScrollView scroll=new ScrollView(host);scroll.addView(box);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Arena · сценарії та комп’ютери").setView(scroll).setPositiveButton("Готово",null).create();
  dialog.show();refresh();
 }
 void refresh(){
  ArenaTunnel.call(host.mini,"GET","/arena/api/v2/hello",null,(code,body)->{
   if(code!=200){if(status!=null)host.put(status,code==0?body:"Лампа відповіла кодом "+code);return;}
   try{JSONObject j=new JSONObject(body);address=j.optString("address","");firmware=j.optString("fw","");
    if(status!=null)host.put(status,(address.isEmpty()?"Лампа не в мережі Wi‑Fi: налаштуйте Wi‑Fi у розділі «Wi‑Fi».":"Пульт: http://"+address+"/arena")+"\nArena "+firmware);
   }catch(Exception e){if(status!=null)host.put(status,"Невідома відповідь лампи");}
  });
  ArenaTunnel.call(host.mini,"GET","/arena/api/v2/pairing",null,(code,body)->{if(code==200)try{renderPending(new JSONObject(body).optJSONArray("pair"));}catch(Exception ignored){}});
  ArenaTunnel.call(host.mini,"GET","/arena/api/v2/devices",null,(code,body)->{if(code==200)try{renderDevices(new JSONObject(body).optJSONArray("devices"));}catch(Exception ignored){}});
 }
 void renderPending(JSONArray list)throws org.json.JSONException{
  if(pendingBox==null)return;pendingBox.removeAllViews();
  if(list==null||list.length()==0){pendingBox.addView(host.text("Немає запитів",13,host.MUTED));return;}
  for(int i=0;i<list.length();i++){
   final JSONObject q=list.getJSONObject(i);final long id=q.optLong("id");
   LinearLayout row=host.row();
   row.addView(host.text(q.optString("name")+" · код "+q.optInt("code"),13,host.INK),new LinearLayout.LayoutParams(0,-2,1));
   row.addView(host.button("Так",host.ACC,host.ON_ACC,v->command("pair.approve",id,"Доступ надано")));
   row.addView(host.button("Ні",host.SOFT,UiPalette.DANGER,v->command("pair.deny",id,"Запит відхилено")));
   pendingBox.addView(row);
  }
 }
 void renderDevices(JSONArray list)throws org.json.JSONException{
  if(devicesBox==null)return;devicesBox.removeAllViews();
  if(list==null||list.length()==0){devicesBox.addView(host.text("Жодного комп’ютера ще не підтверджено",13,host.MUTED));return;}
  for(int i=0;i<list.length();i++){
   final JSONObject d=list.getJSONObject(i);final long id=d.optLong("id");
   LinearLayout row=host.row();
   row.addView(host.text(d.optString("name")+("android".equals(d.optString("kind"))?" · телефон":""),13,host.INK),new LinearLayout.LayoutParams(0,-2,1));
   row.addView(host.button("Відкликати",host.SOFT,UiPalette.DANGER,v->command("device.revoke",id,"Доступ відкликано")));
   devicesBox.addView(row);
  }
  devicesBox.addView(host.button("Відкликати всі",host.SOFT,UiPalette.DANGER,v->new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Відкликати всі пристрої?")
   .setMessage("Усі комп’ютери та браузери втратять доступ до пульта. Гра на лампі не зупиняється.").setNegativeButton("Скасувати",null)
   .setPositiveButton("Відкликати",(dd,w)->command("device.revokeAll",0,"Усі пристрої відкликано")).show()));
 }
 void openHere(){
  if(address.isEmpty()){host.toast("Лампа ще не в мережі Wi‑Fi");return;}
  ArenaTunnel.call(host.mini,"POST","/arena/api/v2/ticket","{}",(code,body)->{
   if(code!=200){host.toast(code==0?body:"Лампа не видала посилання");return;}
   try{
    String t=new JSONObject(body).getString("ticket");
    if(!t.matches("[0-9a-f]{32}"))throw new IllegalArgumentException();
    host.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,android.net.Uri.parse("http://"+address+"/arena/api/v2/claim?t="+t)));
   }catch(Exception e){host.toast("Не вдалося відкрити браузер");}
  });
 }
 void shareAddress(){
  final String url=address.isEmpty()?"http://brainring.local/arena":"http://"+address+"/arena";
  android.content.ClipboardManager clip=(android.content.ClipboardManager)host.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
  if(clip!=null){clip.setPrimaryClip(android.content.ClipData.newPlainText("Bible Arena",url));host.toast("Скопійовано: "+url);}
 }
}
