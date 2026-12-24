package com.quizbuzzer.kolyademo;

import android.app.Application;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.view.View;
import android.view.WindowManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowUsbManager;

import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;
import java.util.HashMap;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk={35,37},qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class UsbOwnerManualTest {
 @Implements(UsbManager.class)
 public static class PolicyUsb extends ShadowUsbManager {
  static int prompts;
  static boolean blocked,detaching;
  static final HashMap<String,UsbDevice> devices=new HashMap<>();
  static PendingIntent prompt;
  @Override @Implementation protected HashMap<String,UsbDevice> getDeviceList(){
   if(blocked)throw new SecurityException("USB restricted by policy");
   return devices;
  }
  @Override @Implementation protected boolean hasPermission(UsbDevice d){return false;}
  @Implementation protected void requestPermission(UsbDevice d,PendingIntent intent){
   if(detaching)throw new IllegalArgumentException("device removed");
   prompts++;prompt=intent;
  }
  static void attach(String name,int vendor){
   UsbDevice d=Shadow.newInstanceOf(UsbDevice.class);
   ReflectionHelpers.setField(d,"mName",name);
   ReflectionHelpers.setField(d,"mVendorId",vendor);
   ReflectionHelpers.setField(d,"mProductId",0x1001);
   devices.put(name,d);
  }
 }
 private static UsbPinPanel open(MainActivity a){
  a.goTo(2,1);
  View v=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
  while(!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
  assertTrue(v.performClick());assertNotNull(a.pinPanel);return a.pinPanel;
 }
 private static void tap(UsbPinPanel panel,String label){
  assertTrue(ActivitySmokeTest.findText(panel.panel,label).performClick());
 }
 @Config(shadows=PolicyUsb.class)
 @Test public void permissionOnlyAfterDeliberateTapAndNeverRetriedByCallback()throws Exception{
  PolicyUsb.attach("lamp",0x303a);
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   UsbPinPanel panel=open(c.get());
   assertNotNull(panel);
   assertEquals(0,PolicyUsb.prompts);
   PolicyUsb.attach("other",0x303a);
   tap(panel,"Підключити через USB");
   assertTrue(panel.status.getText().toString().contains("Залиште"));
   assertEquals(0,PolicyUsb.prompts);
   PolicyUsb.devices.remove("other");
   PolicyUsb.detaching=true;
   tap(panel,"Підключити через USB");
   assertTrue(panel.status.getText().toString().contains("не знайдено"));
   PolicyUsb.detaching=false;
   tap(panel,"Підключити через USB");
   assertEquals(1,PolicyUsb.prompts);
   PolicyUsb.prompt.send();
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertTrue(panel.status.getText().toString().contains("Немає дозволу"));
   assertEquals("denying the OS dialog must not reopen it",1,PolicyUsb.prompts);
  }finally{
   PolicyUsb.devices.clear();PolicyUsb.prompts=0;PolicyUsb.detaching=false;PolicyUsb.prompt=null;
   c.pause().stop().destroy();
  }
 }
 @Config(shadows=PolicyUsb.class)
 @Test public void deniedUsbEnumerationKeepsThePageUsable()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   UsbPinPanel panel=open(c.get());
   PolicyUsb.blocked=true;
   tap(panel,"Підключити через USB");
   assertTrue(panel.status.getText().toString().contains("Немає дозволу"));
   PolicyUsb.blocked=false;
   tap(panel,"Підключити через USB");
   assertTrue(panel.status.getText().toString().contains("не знайдено"));
  }finally{PolicyUsb.blocked=false;c.pause().stop().destroy();}
 }
 @Test public void attachingAnEspIsNotAnInvitationToOpenTheApp()throws Exception{
  Application app=RuntimeEnvironment.getApplication();
  PackageManager pm=app.getPackageManager();
  String attach=UsbManager.ACTION_USB_DEVICE_ATTACHED;
  Intent event=new Intent(attach).setPackage(app.getPackageName());
  assertTrue("other ESP tools are not intercepted",pm.queryIntentActivities(event,0).isEmpty());
 }
 @Test public void settingsExpandInlineWithoutBluetooth(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   MainActivity a=c.get();a.mini.ready=false;a.goTo(2,1);
   View v=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
   assertNotNull(v);
   while(!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
   while(Shadows.shadowOf(a).getNextStartedActivity()!=null){}
   assertTrue(v.performClick());
   assertNull(Shadows.shadowOf(a).getNextStartedActivity());assertNotNull(a.pinPanel);assertTrue(a.pinPanel.panel.isShown());
  }finally{c.pause().stop().destroy();}
 }
 @Test public void firstPairingHelpExpandsInlineWithoutStartingAScan(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   MainActivity a=c.get();
   assertTrue(ActivitySmokeTest.findText(a.root,"Як підключити лампу").performClick());
   View link=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
   assertNotNull("a first-time owner shouldn't have to search device settings",link);
   while(Shadows.shadowOf(a).getNextStartedActivity()!=null){}
   assertTrue(link.isShown()&&link.performClick());
   assertNull(Shadows.shadowOf(a).getNextStartedActivity());assertNotNull(a.pinPanel);assertTrue(a.pinPanel.panel.isShown());
   assertFalse(a.mini.active());
  }finally{c.pause().stop().destroy();}
 }
 @Test public void panelIsSecureAndClearedWhenLeaving(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   MainActivity a=c.get();UsbPinPanel p=open(a);
   assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
   p.display("READY");tap(p,"Змінити PIN");
   android.widget.EditText one=(android.widget.EditText)p.buttons.getChildAt(1);
   android.widget.EditText two=(android.widget.EditText)p.buttons.getChildAt(3);
   one.setText("123456");two.setText("123456");tap(p,"Зберегти PIN");
   assertTrue(p.status.getText().toString().contains("6 цифр"));
   one.setText("719254");tap(p,"Зберегти PIN");assertEquals("Коди не збігаються.",p.status.getText().toString());
   p.hideSecrets();assertEquals(0,one.length());assertEquals(0,two.length());
   a.closePin();assertNull(a.pinPanel);assertNull(p.panel.getParent());
   assertEquals(0,a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE);
  }finally{c.pause().stop().destroy();}
 }
 @Test public void resetPolicyFollowsInstalledFirmware(){
  assertFalse(FactoryResetScreen.retainsPin(""));
  assertFalse(FactoryResetScreen.retainsPin("BrainRing_Arena_0.5.9_OTA2_LOCAL_2160070"));
  assertTrue(FactoryResetScreen.retainsPin("BrainRing_Arena_0.5.9_OTA2_LOCAL_2160071"));
 }
}
