package com.quizbuzzer.kolyademo;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.service.notification.StatusBarNotification;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
public final class AccessNotificationsIsolationTest {
 @Test public void connectedRequestCannotEraseBeaconNotification(){
  Application app=RuntimeEnvironment.getApplication();
  Shadows.shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
  NotificationManager manager=app.getSystemService(NotificationManager.class);
  String beacon="brainring-test-beacon";
  manager.createNotificationChannel(new NotificationChannel(beacon,"Fixture",NotificationManager.IMPORTANCE_DEFAULT));
  int id=AccessNotifications.ID;
  manager.notify(id,new Notification.Builder(app,beacon).setSmallIcon(android.R.drawable.ic_dialog_info).build());
  AccessNotifications requests=new AccessNotifications(app);
  assertTrue(requests.permitted());
  requests.pending(7);
  StatusBarNotification[] active=manager.getActiveNotifications();
  assertEquals("beacon and connected request must coexist",2,active.length);
  manager.notify(433,new Notification.Builder(app,beacon).setSmallIcon(android.R.drawable.ic_dialog_info).build());
  assertEquals(3,manager.getActiveNotifications().length);
  UpdateAlerts.clear(app);
  assertEquals(2,manager.getActiveNotifications().length);
  requests.clear();
  active=manager.getActiveNotifications();
  assertEquals(1,active.length);
  assertNull(active[0].getTag());
  assertEquals(beacon,active[0].getNotification().getChannelId());
 }
}
