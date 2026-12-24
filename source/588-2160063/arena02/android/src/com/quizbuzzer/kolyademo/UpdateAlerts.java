package com.quizbuzzer.kolyademo;

import android.app.*;
import android.content.*;
import android.os.Build;

final class UpdateAlerts {
 static final String OPEN="com.quizbuzzer.kolyademo.OPEN_UPDATES";
 private static final String CHANNEL="brainring_releases";
 private static final int ID=433;

 // Only the release card is acknowledged. Browser access and transfers have separate IDs.
 static void clear(Context context){
  NotificationManager nm=context.getSystemService(NotificationManager.class);
  if(nm!=null)nm.cancel(ID);
 }
 static void offer(MainActivity h,AppUpdateCatalog app,int firmware){
  if(h.softwareUpdates!=null)return;
  int installed=AppUpdateCatalog.installed(h);
  if(installed<=0)return;
  SharedPreferences prefs=h.getSharedPreferences("demo",0);
  boolean apk=app!=null&&app.code>installed&&app.code>prefs.getInt("noticedApk",0);
  boolean lamp=firmware>prefs.getInt("noticedLamp",0);
  if(!apk&&!lamp)return;
  NotificationManager nm=h.getSystemService(NotificationManager.class);
  if(nm==null||Build.VERSION.SDK_INT>=24&&!nm.areNotificationsEnabled())return;
  if(Build.VERSION.SDK_INT>=26){
   nm.createNotificationChannel(new NotificationChannel(CHANNEL,"Нові версії",NotificationManager.IMPORTANCE_DEFAULT));
   if(nm.getNotificationChannel(CHANNEL).getImportance()==NotificationManager.IMPORTANCE_NONE)return;
  }
  Intent intent=new Intent(h,MainActivity.class).setAction(OPEN)
    .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(h,CHANNEL):new Notification.Builder(h);
  String text=(apk?"BrainRing "+app.version:"")+(apk&&lamp?"  ·  ":"")+(lamp?"Лампа "+firmware:"");
  b.setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("Доступне оновлення")
   .setContentText(text).setAutoCancel(true).setContentIntent(PendingIntent.getActivity(h,ID,intent,
    PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
  if(Build.VERSION.SDK_INT>=26)b.setTimeoutAfter(86400000L);
  try{nm.notify(ID,b.build());}catch(SecurityException e){return;}
  SharedPreferences.Editor ed=prefs.edit();
  if(apk)ed.putInt("noticedApk",app.code);
  if(lamp)ed.putInt("noticedLamp",firmware);
  ed.apply();
 }
 static void consume(MainActivity h){
  Intent i=h.getIntent();
  if(i==null||!OPEN.equals(i.getAction()))return;
  i.setAction(null);
  if(h.arenaScreen.asking()||UpdateCoordinator.firmwareBusy(h))return;
  if(h.otaNotice.notice!=null)h.otaNotice.notice.dismiss();
  SoftwareUpdateScreen.show(h);
 }
}
