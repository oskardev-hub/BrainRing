package com.quizbuzzer.kolyademo;
import android.app.*;
import android.content.*;
import android.os.*;
/** Foreground lease for the current process transport. No background scan or new connection. */
public final class ConnectionService extends Service {
 static final String CHANNEL="brainring_connection";
 static void start(MainActivity h){
  try{Intent i=new Intent(h,ConnectionService.class).putExtra("transportId",h.connectionServiceToken());if(Build.VERSION.SDK_INT>=26)h.startForegroundService(i);else h.startService(i);}catch(RuntimeException e){h.mini.record("Background service unavailable: "+e.getClass().getSimpleName());}
 }
 static void stop(MainActivity h){h.stopService(new Intent(h,ConnectionService.class));}
 @Override public void onDestroy(){SessionRepository.serviceStopped(this);super.onDestroy();}
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
  NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
  if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"З’єднання Bible Arena",NotificationManager.IMPORTANCE_LOW));
  Intent back=new Intent(this,MainActivity.class);back.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  PendingIntent pi=PendingIntent.getActivity(this,0,back,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
  startForeground(431,b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("Bible Arena").setContentText("З’єднання або оновлення триває").setContentIntent(pi).setOngoing(true).build());
  if(!SessionRepository.serviceStarted(this,i==null?0:i.getLongExtra("transportId",0))&&!AppInstaller.needsService())stopSelf(id);
  return START_NOT_STICKY;
 }
}
