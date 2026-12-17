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
import android.webkit.WebView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowUsbManager;
import org.robolectric.shadows.ShadowWebView;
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
 @Config(shadows=PolicyUsb.class)
 @Test public void permissionOnlyAfterDeliberateTapAndNeverRetriedByCallback()throws Exception{
  PolicyUsb.attach("lamp",0x303a);
  ActivityController<UsbOwnerActivity> c=Robolectric.buildActivity(UsbOwnerActivity.class).setup();
  try{
   android.view.ViewGroup content=c.get().findViewById(android.R.id.content);
   ShadowWebView page=Shadows.shadowOf((WebView)content.getChildAt(0));
   Object bridge=page.getJavascriptInterface("OwnerUSB");
   java.lang.reflect.Method send=bridge.getClass().getMethod("send",String.class);
   send.invoke(bridge,"BR-PIN?");
   assertEquals(0,PolicyUsb.prompts);
   PolicyUsb.attach("other",0x303a);
   send.invoke(bridge,"BR-OWNER?");
   assertTrue(page.getLastEvaluatedJavascript().contains("\"MANY\""));
   assertEquals(0,PolicyUsb.prompts);
   PolicyUsb.devices.remove("other");
   PolicyUsb.detaching=true;
   send.invoke(bridge,"BR-OWNER?");
   assertTrue(page.getLastEvaluatedJavascript().contains("\"DETACHED\""));
   PolicyUsb.detaching=false;
   send.invoke(bridge,"BR-OWNER?");
   assertEquals(1,PolicyUsb.prompts);
   PolicyUsb.prompt.send();
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertTrue(page.getLastEvaluatedJavascript().contains("\"DENIED\""));
   assertEquals("denying the OS dialog must not reopen it",1,PolicyUsb.prompts);
  }finally{
   PolicyUsb.devices.clear();PolicyUsb.prompts=0;PolicyUsb.detaching=false;PolicyUsb.prompt=null;
   c.pause().stop().destroy();
  }
 }
 @Config(shadows=PolicyUsb.class)
 @Test public void deniedUsbEnumerationKeepsThePageUsable()throws Exception{
  ActivityController<UsbOwnerActivity> c=Robolectric.buildActivity(UsbOwnerActivity.class).setup();
  try{
   android.view.ViewGroup content=c.get().findViewById(android.R.id.content);
   ShadowWebView page=Shadows.shadowOf((WebView)content.getChildAt(0));
   Object bridge=page.getJavascriptInterface("OwnerUSB");
   java.lang.reflect.Method send=bridge.getClass().getMethod("send",String.class);
   PolicyUsb.blocked=true;
   send.invoke(bridge,"BR-OWNER?");
   assertTrue(page.getLastEvaluatedJavascript().contains("\"DENIED\""));
   PolicyUsb.blocked=false;
   send.invoke(bridge,"BR-OWNER?");
   assertTrue(page.getLastEvaluatedJavascript().contains("\"DETACHED\""));
  }finally{PolicyUsb.blocked=false;c.pause().stop().destroy();}
 }
 @Test public void attachingAnEspIsNotAnInvitationToOpenTheApp()throws Exception{
  Application app=RuntimeEnvironment.getApplication();
  PackageManager pm=app.getPackageManager();
  ActivityInfo owner=pm.getActivityInfo(new ComponentName(app,UsbOwnerActivity.class),PackageManager.GET_META_DATA);
  assertFalse("USB settings are internal",owner.exported);
  String attach=UsbManager.ACTION_USB_DEVICE_ATTACHED;
  assertTrue(owner.metaData==null||!owner.metaData.containsKey(attach));
  Intent event=new Intent(attach).setPackage(app.getPackageName());
  assertTrue("other ESP tools are not intercepted",pm.queryIntentActivities(event,0).isEmpty());
 }
 @Test public void settingsOpenThePrivatePageEvenWithoutBluetooth(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   MainActivity a=c.get();a.mini.ready=false;a.goTo(2,1);
   View v=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
   assertNotNull(v);
   while(!v.isClickable()&&v.getParent() instanceof View)v=(View)v.getParent();
   assertTrue(v.performClick());
   Intent launch=Shadows.shadowOf(a).getNextStartedActivity();assertNotNull(launch);
   assertEquals(new ComponentName(a,UsbOwnerActivity.class),launch.getComponent());
  }finally{c.pause().stop().destroy();}
 }
 @Test public void firstPairingHelpOpensTheSamePageWithoutStartingAScan(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  try{
   MainActivity a=c.get();
   assertTrue(ActivitySmokeTest.findText(a.root,"Як підключити лампу").performClick());
   View link=ActivitySmokeTest.findText(a.root,"PIN лампи через USB");
   assertNotNull("a first-time owner shouldn't have to search device settings",link);
   assertTrue(link.isShown()&&link.performClick());
   Intent launch=Shadows.shadowOf(a).getNextStartedActivity();assertNotNull(launch);
   assertEquals(new ComponentName(a,UsbOwnerActivity.class),launch.getComponent());
   assertFalse(a.mini.active());
  }finally{c.pause().stop().destroy();}
 }
 @Test public void pinPageIsLocalAndProtectedFromScreenCapture(){
  ActivityController<UsbOwnerActivity> c=Robolectric.buildActivity(UsbOwnerActivity.class).setup();
  try{
   UsbOwnerActivity a=c.get();
   assertTrue((a.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
   android.view.ViewGroup content=a.findViewById(android.R.id.content);
   WebView page=(WebView)content.getChildAt(0);
   assertEquals("file:///android_asset/owner.html",page.getUrl());
   assertTrue(page.getSettings().getBlockNetworkLoads());
   assertFalse(page.getSettings().getAllowFileAccess());
   assertFalse(page.getSettings().getAllowContentAccess());
  }finally{c.pause().stop().destroy();}
 }
}
