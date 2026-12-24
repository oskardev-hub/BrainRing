package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.*;import android.view.*;import android.widget.*;import android.app.*;import android.content.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class PixelBleTestUi {
 static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 static AlertDialog dialog(){idle();AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertNotNull(d);assertTrue(d.isShowing());return d;}
 @Test public void standardConnectionIgnoresOldTestPreferences(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  a.getSharedPreferences("ble-test",0).edit().putBoolean("compatibility",false).putBoolean("adaptiveConnection",false).commit();
  c.pause().stop().destroy();c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();
  assertTrue(a.mini.compatibilityMode());assertTrue(a.mini.adaptiveConnection());c.pause().stop().destroy();
 }
 @Test public void connectionPageHasNoTestControls(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.page=0;a.build();
  assertNull(ActivitySmokeTest.findText(a.root,"Bluetooth: сумісний · Test 4"));assertNull(ActivitySmokeTest.findText(a.root,"Звіт Bluetooth"));
  assertNotNull(ActivitySmokeTest.findText(a.root,"Знайти лампу"));c.pause().stop().destroy();
 }
 @Test public void settingsAreProductFocused(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.page=2;a.settingsSection=1;a.build();
  assertNull(ActivitySmokeTest.findText(a.root,"Світильник"));assertNull(ActivitySmokeTest.findText(a.root,"Підключення та оновлення"));
  assertNotNull(ActivitySmokeTest.findText(a.root,"Оновлення"));
  View wifi=ActivitySmokeTest.findText(a.root,"Wi‑Fi лампи");
  for(View at=wifi;at!=a.body;at=(View)at.getParent())assertFalse("named, but not a button without a lamp",at.isClickable());
  a.mini.ready=true;a.mini.physicalConnected=true;a.build();
  assertNotNull(ActivitySmokeTest.findText(a.root,"Wi‑Fi лампи"));a.mini.ready=false;c.pause().stop().destroy();
 }
 @Test public void firmwareRateUsesConfirmedBytesAndHandlesZeroProgress(){
  SuiteUpdater u=new SuiteUpdater(null);u.began=android.os.SystemClock.elapsedRealtime()-123000;u.at=35968;
  String rate=u.transferRate(797328);assertTrue(rate.contains("292 Б/с"));assertTrue(rate.contains("44 хв"));
  u.at=0;assertEquals("",u.transferRate(797328));u.at=100;u.began=android.os.SystemClock.elapsedRealtime();assertEquals("",u.transferRate(797328));
 }
 @Test public void noProfileSwitchWhileActive(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.mini.scanning=true;a.page=0;a.build();
  assertTrue(a.mini.compatibilityMode());assertTrue(a.mini.adaptiveConnection());assertFalse(a.mini.setCompatibilityMode(false));assertFalse(a.mini.setAdaptiveConnection(false));
  assertNull(ActivitySmokeTest.findText(a.root,"Bluetooth: сумісний · Test 4"));c.pause().stop().destroy();
 }
}
