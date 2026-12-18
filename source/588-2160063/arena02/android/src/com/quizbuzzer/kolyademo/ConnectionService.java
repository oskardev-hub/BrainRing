package com.quizbuzzer.kolyademo;
import android.app.*;
import android.content.*;
import android.os.*;
import android.content.pm.ServiceInfo;
/** Foreground lease for the current process transport. Keeps user-initiated discovery and linked devices alive. */
public final class ConnectionService extends Service {
 static final String CHANNEL="brainring_connection";
 static void start(MainActivity h){start(h,false);}
 static boolean startLink(MainActivity h){return start(h,true);}
 private static boolean start(MainActivity h,boolean linkOnly){
  try{
   Intent intent=new Intent(h,ConnectionService.class).putExtra("transportId",h.connectionServiceToken())
       .putExtra("linkOnly",linkOnly);
   return (Build.VERSION.SDK_INT>=26?h.startForegroundService(intent):h.startService(intent))!=null;
  }catch(RuntimeException e){
   h.mini.record("Background service unavailable: "+e.getClass().getSimpleName());
   return false;
  }
 }
 static void stop(MainActivity h){h.stopService(new Intent(h,ConnectionService.class));}
 @Override public void onDestroy(){SessionRepository.serviceStopped(this);super.onDestroy();}
 public IBinder onBind(Intent i){return null;}
 public int onStartCommand(Intent i,int flags,int id){
  NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE);
  if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel(CHANNEL,"З’єднання з лампою",NotificationManager.IMPORTANCE_LOW));
  Intent back=new Intent(this,MainActivity.class);back.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
  PendingIntent pi=PendingIntent.getActivity(this,0,back,PendingIntent.FLAG_UPDATE_CURRENT|(Build.VERSION.SDK_INT>=23?PendingIntent.FLAG_IMMUTABLE:0));
  Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,CHANNEL):new Notification.Builder(this);
  final long transportId=i==null?0:i.getLongExtra("transportId",0);
  final boolean linkOnly=i!=null&&i.getBooleanExtra("linkOnly",false)&&
      !AppInstaller.needsService()&&!UpdateCoordinator.firmwareBusy(this);
  Notification notification=b.setSmallIcon(android.R.drawable.stat_sys_data_bluetooth).setContentTitle("BrainRing")
      .setContentText(linkOnly?"Пошук або зв’язок із лампою через Bluetooth":"З’єднання або оновлення триває")
      .setContentIntent(pi).setOngoing(true).build();
  if(linkOnly&&Build.VERSION.SDK_INT>=29)
   startForeground(431,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
  else startForeground(431,notification);
  if(!SessionRepository.serviceStarted(this,transportId)&&!AppInstaller.needsService())stopSelf(id);
  return START_NOT_STICKY;
 }
}
