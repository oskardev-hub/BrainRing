package com.quizbuzzer.kolyademo;
import android.app.*;import android.bluetooth.*;import android.bluetooth.le.*;
import android.content.Context;import android.os.Build;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowBluetoothLeScanner.ScanParams;
@RunWith(RobolectricTestRunner.class) @Config(sdk=37)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class PassiveLampWatchAndroid17Test {
 final String A="AA:BB:CC:DD:EE:F1",B="AA:BB:CC:DD:EE:F2"; MainActivity a;BluetoothAdapter ad;BluetoothLeScanner scanner;ActivityController<MainActivity> ctr;
 @Before public void setup(){assertEquals(37,Build.VERSION.SDK_INT);ctr=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=ctr.get();a.otaNotice.stop();ad=((BluetoothManager)a.getSystemService(Context.BLUETOOTH_SERVICE)).getAdapter();Shadows.shadowOf(ad).setEnabled(true);Shadows.shadowOf(a.getApplication()).grantPermissions(android.Manifest.permission.BLUETOOTH_SCAN,android.Manifest.permission.BLUETOOTH_CONNECT);a.getSharedPreferences("demo",0).edit().clear().commit();LampWatch.stop(a);scanner=ad.getBluetoothLeScanner();assertNotNull(scanner);}
 @After public void close(){LampWatch.stop(a);a.mini.ready=false;a.mini.physicalConnected=false;a.mini.detachByUser();ctr.pause().stop().destroy();}
 int ct(String addr){int n=0;for(ScanParams p:Shadows.shadowOf(scanner).getActiveScans()) if(p.pendingIntent()!=null)for(ScanFilter f:p.scanFilters())if(addr.equals(f.getDeviceAddress()))n++;return n;}
 void remember(String addr){a.mini.ready=true;a.mini.physicalConnected=true;a.mini.retryDevice=ad.getRemoteDevice(addr);SessionRepository.Lease lease=a.updateSessionLease();lease.repository.rememberConnected(lease);assertEquals(addr,SessionRepository.savedController(a));}
 @Test public void firstAssociationArmsWatchBeforeNextResume(){assertEquals(0,ct(A));remember(A);int actual=ct(A);if(actual==0){LampWatch.ensure(a);assertEquals("control: explicit registration works",1,ct(A));}assertEquals("watch missing after first association; next onResume would hide it",1,actual);}
 @Test public void choosingAnotherLampReplacesOldPassiveFilter(){a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",A).commit();LampWatch.ensure(a);assertEquals(1,ct(A));remember(B);assertEquals("old kit remains armed after replacement",0,ct(A));assertEquals("new kit missing after replacement",1,ct(B));}
 @Test public void repeatedRememberDoesNotRearmAnUnchangedKit(){a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",A).commit();LampWatch.ensure(a);remember(A);remember(A);assertEquals(1,ct(A));}

 @Test public void deniedScanNeverRegistersOrPromptsOnAdoption(){
  Shadows.shadowOf(a.getApplication()).denyPermissions(android.Manifest.permission.BLUETOOTH_SCAN);
  // At entry BrainRing separately requests notifications. Passive association
  // must not replace that request with a Bluetooth permission prompt.
  org.robolectric.shadows.ShadowActivity.PermissionsRequest startup=Shadows.shadowOf(a).getLastRequestedPermission();
  assertNotNull(startup);assertEquals(84,startup.requestCode);
  assertArrayEquals(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},startup.requestedPermissions);
  remember(A);assertEquals(0,ct(A));assertSame("No extra permission request on adoption",startup,Shadows.shadowOf(a).getLastRequestedPermission());
 }
 @Test public void clearingKitRemovesTheRegisteredWatch(){
  a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",A).commit();
  LampWatch.ensure(a);assertEquals(1,ct(A));SessionRepository.Lease lease=a.updateSessionLease();
  assertTrue(lease.repository.disconnectByUser(lease));assertEquals(0,ct(A));
 }
}
