package com.quizbuzzer.kolyademo;
import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowActivity.PermissionsRequest;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=37)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class PermissionDiscoveryAndroid17Test {
 static final String S=Manifest.permission.BLUETOOTH_SCAN,C=Manifest.permission.BLUETOOTH_CONNECT,F=Manifest.permission.ACCESS_FINE_LOCATION, KIT="AA:BB:CC:DD:EE:F1";
 MainActivity a; ActivityController<MainActivity> ctr; BluetoothAdapter ad;
 @Before public void setUp(){assertEquals(37,Build.VERSION.SDK_INT);ctr=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=ctr.get();a.otaNotice.stop();ad=BluetoothAdapter.getDefaultAdapter();Shadows.shadowOf(ad).setEnabled(true);a.getSharedPreferences("demo",0).edit().clear().commit();}
 @After public void end(){a.mini.detachByUser();ctr.pause().stop().destroy();}
 void deny(String...k){Shadows.shadowOf(a.getApplication()).denyPermissions(k);}
 void allow(String...k){Shadows.shadowOf(a.getApplication()).grantPermissions(k);}
 void expect(String...k){PermissionsRequest p=Shadows.shadowOf(a).getLastRequestedPermission();assertNotNull(p);assertEquals(81,p.requestCode);assertArrayEquals(k,p.requestedPermissions);assertFalse(a.mini.active());}
 @Test public void deniedBothRequestsOnlyNearbyAndNeverStarts(){deny(S,C,F);a.startMiniScan();expect(S,C);a.onRequestPermissionsResult(81,new String[]{S,C},new int[]{-1,-1});assertFalse(a.mini.active());AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());d.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();assertFalse(a.pendingMiniScan);}
 @Test public void partialGrantRequestsOnlyConnect(){allow(S);deny(C,F);a.startMiniScan();expect(C);}
 @Test public void partialGrantRequestsOnlyScan(){allow(C);deny(S,F);a.startMiniScan();expect(S);}
 @Test public void adapterOffCancelDoesNotForgetOrDial(){allow(S,C);deny(F);a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",KIT).commit();Shadows.shadowOf(ad).setEnabled(false);a.startMiniScan();assertFalse(a.mini.active());assertEquals(BluetoothAdapter.ACTION_REQUEST_ENABLE,Shadows.shadowOf(a).getNextStartedActivityForResult().intent.getAction());a.onActivityResult(82,Activity.RESULT_CANCELED,null);assertFalse(a.pendingMiniScan);assertFalse(a.mini.active());assertEquals(KIT,SessionRepository.savedController(a));}
 @Test public void allowAdapterRestoresIntentWithoutLocationGrant(){allow(S,C);deny(F);a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",KIT).commit();Shadows.shadowOf(ad).setEnabled(false);a.startMiniScan();assertFalse(a.mini.active());Shadows.shadowOf(ad).setEnabled(true);a.onActivityResult(82,Activity.RESULT_OK,null);assertEquals(KIT,a.mini.reconnectAddress());assertTrue(a.mini.active());}
 @Test public void permissionResultDoesNotChangeExplicitPeer(){a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",KIT).commit();deny(S,C,F);a.startMiniScan();expect(S,C);a.getSharedPreferences("demo",0).edit().putString("controllerAddress","AA:BB:CC:DD:EE:F2").commit();allow(S,C);a.onRequestPermissionsResult(81,new String[]{S,C},new int[]{0,0});assertFalse(a.mini.active());assertNull(a.mini.reconnectAddress());}
}
