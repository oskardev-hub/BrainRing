package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.os.Looper;
import android.view.View;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class BrowserAccessScreenTest {
 private ActivityController<MainActivity> controller;
 private MainActivity activity;

 @Before public void open(){
  controller=Robolectric.buildActivity(MainActivity.class).setup();
  activity=controller.get();
  activity.mini.ready=true;
  activity.mini.physicalConnected=true;
 }
 @After public void close(){
  activity.mini.ready=activity.mini.physicalConnected=false;
  if(activity.foreground)controller.pause();
  controller.stop().destroy();
 }
 private static byte[] summary(long id,int compare){
  byte[] frame=WifiSettings.packet(0,0,0);
  frame[0]=0x67;frame[2]=3;frame[3]=(byte)BrowserAccessFrame.SUMMARY;
  frame[4]=(byte)(id==0?0:1);
  for(int i=0;i<4;i++)frame[5+i]=(byte)(id>>(8*i));
  frame[9]=(byte)compare;frame[10]=(byte)(compare>>8);
  frame[11]=1;
  MiniPacket.checksum(frame);return frame;
 }
 @Test public void foregroundPromptsOnceAndDenialUsesMatchingId(){
  byte[] message=summary(0xf8012345L,5731);
  activity.mini.listener.settings(message);
  AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
  assertNotNull(prompt);
  assertEquals("Дозволити",prompt.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());
  activity.mini.listener.settings(message);
  assertSame(prompt,ShadowAlertDialog.getLatestAlertDialog());
  prompt.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
  Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertArrayEquals(BrowserAccessFrame.decision(BrowserAccessFrame.DENY,0xf8012345L),activity.mini.commands.peekLast());
 }
 @Test public void expiryDismissesAndPermissionNotificationContainsNoCode(){
  NotificationManager manager=activity.getSystemService(NotificationManager.class);
  Shadows.shadowOf(activity.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
  activity.mini.listener.settings(summary(75,5731));
  AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
  assertTrue(prompt.isShowing());
  activity.mini.listener.settings(summary(0,0));
  assertFalse(prompt.isShowing());

  AccessNotifications notifications=activity.updateSessionLease().repository.accessNotifications;
  notifications.pending(75);
  Notification message=Shadows.shadowOf(manager).getNotification(AccessNotifications.ID);
  assertNotNull(message);
  assertFalse(message.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains("5731"));
  assertEquals(AccessNotifications.OPEN,Shadows.shadowOf(message.contentIntent).getSavedIntent().getAction());
  notifications.clear();
  assertNull(Shadows.shadowOf(manager).getNotification(AccessNotifications.ID));
 }
 @Test public void openNetworkHidesPasswordAndHiddenSsidIsASeparateAction(){
  activity.wifiScreen.show();
  WifiScreen wifi=activity.wifiScreen;
  assertEquals(View.GONE,wifi.manual.getVisibility());
  wifi.manualButton.performClick();
  assertEquals(View.VISIBLE,wifi.ssid.getVisibility());
  assertEquals(View.VISIBLE,wifi.password.getVisibility());
  wifi.showPassword.setChecked(true);
  assertTrue(wifi.password.getTransformationMethod() instanceof android.text.method.HideReturnsTransformationMethod);
  wifi.openNetwork.setChecked(true);
  assertEquals(View.GONE,wifi.password.getVisibility());
  assertEquals(View.GONE,wifi.showPassword.getVisibility());
  Shadows.shadowOf(Looper.getMainLooper()).idle();
 }
}
