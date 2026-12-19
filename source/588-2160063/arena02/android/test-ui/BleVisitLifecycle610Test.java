package com.quizbuzzer.kolyademo;

import android.bluetooth.BluetoothAdapter;
import android.os.Bundle;
import android.os.Looper;
import android.widget.TextView;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import java.util.concurrent.TimeUnit;

@RunWith(RobolectricTestRunner.class) @Config(sdk={35,37})
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class BleVisitLifecycle610Test {
  static final String KIT="AA:BB:CC:DD:EE:FA";
  ActivityController<MainActivity> c;
  MainActivity a;
  @Before public void open() {
    c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=c.get();a.otaNotice.stop();
    Shadows.shadowOf(a.getApplication()).grantPermissions("android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT");
    Shadows.shadowOf(BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
    assertTrue(a.getSharedPreferences("demo",0).edit().putBoolean("rememberController",true).putString("controllerAddress",KIT).commit());
    a.build();
  }
  @After public void close() {
    if(c!=null) {a.mini.detachByUser();c.pause().stop().destroy();}
  }
  void tap(String title) {
    TextView v=ActivitySmokeTest.findText(a.root,title);
    assertNotNull(title,v);assertTrue("tap: "+title,v.performClick());
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }
  void advance(int seconds) {Shadows.shadowOf(Looper.getMainLooper()).idleFor(seconds,TimeUnit.SECONDS);}
  void recreateFrom(Bundle state) {
    c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(state).start());
    a=c.get();c.resume().visible();a.otaNotice.stop();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }
  @Test public void cancelledSearchStaysCancelledWhenTheSameTaskIsRecreated() {
    tap("Відновити зв’язок");assertTrue(a.mini.active());
    tap("Скасувати пошук");assertTrue(a.mini.userDetached);assertFalse(a.mini.active());
    Bundle sameTask=new Bundle();c.pause().saveInstanceState(sameTask).stop().destroy();
    recreateFrom(sameTask);advance(12);
    assertEquals(KIT,SessionRepository.savedController(a));
    assertFalse("The user just cancelled; restoring this Activity must not silently scan the remembered lamp",a.mini.active());
    tap("Відновити зв’язок");assertTrue("Only the user's tap resumes discovery",a.mini.active());
  }
  @Test public void temporaryDisconnectSurvivesRecreationWithoutForgettingKit() {
    a.mini.retryDevice=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(KIT);
    a.mini.physicalConnected=a.mini.ready=true;
    SessionRepository.Lease l=a.updateSessionLease();
    assertTrue(l.repository.stopSearch(l,SessionRepository.SearchStop.TEMPORARY));assertTrue(a.mini.userDetached);
    Bundle sameTask=new Bundle();c.pause().saveInstanceState(sameTask).stop().destroy();
    recreateFrom(sameTask);advance(12);
    assertEquals(KIT,SessionRepository.savedController(a));
    assertFalse("Voluntary disconnect does not grant reconnection after recreation",a.mini.active());
    tap("Відновити зв’язок");assertTrue(a.mini.active());
  }
  @Test public void oldSavedStateCannotSuppressANewlyRememberedKit() {
    tap("Відновити зв’язок");tap("Скасувати пошук");
    Bundle sameTask=new Bundle();c.pause().saveInstanceState(sameTask).stop().destroy();
    String replacement="AA:BB:CC:DD:EE:FB";
    assertTrue(a.getSharedPreferences("demo",0).edit().putString("controllerAddress",replacement).commit());
    recreateFrom(sameTask);advance(12);
    assertFalse(a.mini.userDetached);assertTrue(a.mini.active());
    assertEquals(replacement,a.mini.reconnectAddress());
  }
  @Test public void coldNewVisitStillRecoversTheRememberedKit() {
    tap("Відновити зв’язок");tap("Скасувати пошук");
    c.pause().stop().destroy();recreateFrom(null);advance(1);
    assertEquals("Fresh launches still honour saved kit",KIT,a.mini.reconnectAddress());
    assertTrue(a.mini.active());
  }
  @Test public void initialTimeoutDoesNotSpendSearchBudgetWhileActivityIsHidden() {
    // The 30-second limit belongs to automatic initial lookup of a saved kit,
    // not the explicit foreground-service search introduced in build 614.
    // setUp records the identity after launching the first Activity. The saved
    // identity must exist before launch, as it would on an actual return visit.
    c.pause().stop().destroy();recreateFrom(null);advance(2);
    assertTrue("Startup automatically recovers the remembered lamp",a.mini.active());assertFalse(a.mini.manualLookup);assertFalse(a.mini.userDetached);
    c.pause().stop();advance(40);assertFalse("No scans should run in the background",a.mini.active());
    c.restart().start().resume().visible();a.otaNotice.stop();advance(1);
    assertTrue("Returning host still has foreground search time left; no cancel immediately after unlocking",a.mini.active());
    assertFalse(a.mini.userDetached);
    // Total foreground time still expires: the original cap does not become a fresh 30s.
    advance(26);assertTrue(a.mini.active());
    advance(5);assertFalse(a.mini.active());
  }
  @Test public void manualSavedKitSearchContinuesInServiceUntilHostCancels() {
    tap("Відновити зв’язок");a.recoverKnownController();advance(2);
    assertTrue(a.mini.manualLookup);assertTrue(a.mini.active());
    c.pause().stop();advance(40);
    assertTrue("Explicit discovery has its foreground-service lease",a.mini.serviceBackground);
    assertTrue("The automatic 30-second budget does not cancel the manual search",a.mini.active());
    c.restart().start().resume().visible();a.otaNotice.stop();advance(1);
    tap("Скасувати пошук");assertFalse(a.mini.active());assertTrue(a.mini.userDetached);
    assertEquals(KIT,SessionRepository.savedController(a));
  }

}
