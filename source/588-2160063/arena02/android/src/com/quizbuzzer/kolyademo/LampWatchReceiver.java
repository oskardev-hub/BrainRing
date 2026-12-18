package com.quizbuzzer.kolyademo;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanResult;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.ArrayList;

/** Receives passive scan results, and restarts the watch after boot or an app update. */
public final class LampWatchReceiver extends BroadcastReceiver {
  static final String ACTION_RESULT = "com.quizbuzzer.kolyademo.LAMP_WATCH_RESULT";
  static final String CHANNEL = "brainring_lamp_request";
  private static final int NOTIFICATION = 432;

  @Override
  public void onReceive(Context context, Intent intent) {
    String action = intent == null ? null : intent.getAction();
    if (Intent.ACTION_BOOT_COMPLETED.equals(action) || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
      LampWatch.ensure(context);
      return;
    }
    if (!ACTION_RESULT.equals(action) || Build.VERSION.SDK_INT < 26) return;
    ArrayList<ScanResult> results = intent.getParcelableArrayListExtra(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT);
    if (results == null) return;
    SharedPreferences prefs = context.getSharedPreferences(LampWatch.PREFS, 0);
    String remembered = prefs.getString("controllerAddress", "");
    boolean rememberedOn = prefs.getBoolean("rememberController", false);
    NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
    if (nm == null) return;
    boolean allowed = nm.areNotificationsEnabled()
        && (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED);
    long now = System.currentTimeMillis();
    for (ScanResult r : results) {
      if (r == null || r.getDevice() == null || r.getScanRecord() == null) continue;
      int flags = LampBeacon.flags(r.getScanRecord().getBytes());
      long last = prefs.getLong("lampWatchNotifiedAt", 0);
      if (!LampWatchPolicy.shouldNotify(flags, r.getDevice().getAddress(), remembered, rememberedOn, LampWatch.appVisible, allowed, now, last))
        continue;
      prefs.edit().putLong("lampWatchNotifiedAt", now).apply();
      notifyRequest(context, nm);
      return;
    }
  }

  private static void notifyRequest(Context context, NotificationManager nm) {
    nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Запити від комп’ютера", NotificationManager.IMPORTANCE_HIGH));
    Intent open = new Intent(context, MainActivity.class).setAction(AccessNotifications.OPEN).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
    PendingIntent pi = PendingIntent.getActivity(context, 1, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    Notification n = new Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
        .setContentTitle("Запит на вхід з комп’ютера")
        .setContentText("Відкрийте BrainRing і звірте код із комп’ютером.")
        .setContentIntent(pi).setAutoCancel(true).setTimeoutAfter(LampWatchPolicy.COOLDOWN_MS).build();
    nm.notify(NOTIFICATION, n);
  }
}
