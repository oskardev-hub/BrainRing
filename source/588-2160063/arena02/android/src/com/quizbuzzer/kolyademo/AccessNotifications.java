package com.quizbuzzer.kolyademo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

/** The process transport can report a live request even after its Activity is stopped. */
final class AccessNotifications {
 static final String CHANNEL="brainring_arena_access";
 static final String OPEN="com.quizbuzzer.kolyademo.OPEN_BROWSER_REQUEST";
 static final int ID=432;
 private static final String TAG="brainring.connected-browser-request";
 private final Context context;
 private long shown;
 AccessNotifications(Context context){this.context=context;}
 boolean permitted(){
  NotificationManager manager=context.getSystemService(NotificationManager.class);
  if(manager==null||(Build.VERSION.SDK_INT>=24&&!manager.areNotificationsEnabled()))return false;
  if(Build.VERSION.SDK_INT>=33&&context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
      !=PackageManager.PERMISSION_GRANTED)return false;
  if(Build.VERSION.SDK_INT>=26){
   NotificationChannel channel=manager.getNotificationChannel(CHANNEL);
   return channel==null||channel.getImportance()!=NotificationManager.IMPORTANCE_NONE;
  }
  return true;
 }
 void pending(long id){
  if(id==0){clear();return;}
  if(shown==id||!permitted())return;
  NotificationManager manager=context.getSystemService(NotificationManager.class);
  if(Build.VERSION.SDK_INT>=26)manager.createNotificationChannel(new NotificationChannel(
      CHANNEL,"Запити доступу до пульта",NotificationManager.IMPORTANCE_HIGH));
  Intent back=new Intent(context,MainActivity.class).setAction(OPEN)
      .setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
  PendingIntent open=PendingIntent.getActivity(context,ID,back,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
  Notification.Builder builder=Build.VERSION.SDK_INT>=26?new Notification.Builder(context,CHANNEL):new Notification.Builder(context);
  builder.setSmallIcon(android.R.drawable.ic_lock_lock).setContentTitle("Запит доступу до пульта")
      .setContentText("Звірте код із комп’ютером у BrainRing.")
      .setContentIntent(open).setAutoCancel(true)
      .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_MESSAGE);
  if(Build.VERSION.SDK_INT>=26)builder.setTimeoutAfter(60000);
  if(Build.VERSION.SDK_INT<26)builder.setPriority(Notification.PRIORITY_HIGH)
      .setDefaults(Notification.DEFAULT_ALL);
  try{manager.notify(TAG,ID,builder.build());shown=id;}catch(SecurityException ignored){}
 }
 void clear(){
  if(shown==0)return;
  NotificationManager manager=context.getSystemService(NotificationManager.class);
  if(manager!=null)manager.cancel(TAG,ID);
  shown=0;
 }
}
