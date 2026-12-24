package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class LampChoice625Test {
 @Test public void saved() throws Exception {check(412,915);}
 @Test @Config(qualifiers="w320dp-h640dp-mdpi") public void narrow()throws Exception {check(320,640);}
 void check(int width,int height)throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=c.get();a.otaNotice.stop();
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
  String kit="AA:BB:CC:DD:EE:FA";
  a.getSharedPreferences("demo",0).edit().putString("controllerAddress",kit).putBoolean("rememberController",true).commit();
  a.build();HelpPreviewTest.shadowIdle();
  new HelpPreviewTest().capture((View)a.root.getParent(),"lamp-"+width,width,height);
  TextView swap=ActivitySmokeTest.findText(a.root,"Змінити лампу");
  assertNotNull(swap);assertTrue(swap.getHeight()>=48);assertTrue(swap.isShown());
  assertNotNull(swap.getCompoundDrawablesRelative()[0]);
  if(width>400){
   View updates=HelpPreviewTest.byDescription(a.root,"Оновлення");
   assertNotNull(updates);assertTrue(updates.performClick());assertNotNull(a.softwareUpdates);
  }else{
   Shadows.shadowOf(a.getApplication()).grantPermissions("android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT");
   Shadows.shadowOf(android.bluetooth.BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
   assertTrue(swap.performClick());HelpPreviewTest.shadowIdle();
   assertTrue(a.mini.active());assertEquals(kit,SessionRepository.savedController(a));
   assertTrue(ActivitySmokeTest.findText(a.root,"Скасувати пошук").performClick());
   HelpPreviewTest.shadowIdle();assertEquals(kit,SessionRepository.savedController(a));
  }
  a.mini.detachByUser();c.pause().stop().destroy();
 }
}
