package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.os.Bundle;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class UpdateCoordinatorTest {
 @Test public void dismissedUpdateDialogDoesNotRunItsDelayedShowCallback(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity h=c.get();h.otaNotice.stop();
  try{
   ManagedUpdateScreen screen=new ManagedUpdateScreen(h);
   screen.openDialog();
   android.app.AlertDialog old=screen.dialog;
   screen.detachUi(); // recreation can happen before Android delivers onShow
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertFalse(old.isShowing());assertNull(screen.dialog);
   screen.host=h;screen.openDialog();
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertTrue(screen.dialog.isShowing());
   screen.dialog.getButton(-2).performClick();
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertFalse(screen.dialog.isShowing());
  }finally{h.finish();c.pause().stop().destroy();}
 }
 @Test public void allKindsExclusiveAndStaleReleaseCannotRetireSuccessor(){
  Context app=RuntimeEnvironment.getApplication();
  for(UpdateCoordinator.Kind first:UpdateCoordinator.Kind.values()){
   for(UpdateCoordinator.Kind second:UpdateCoordinator.Kind.values()){
    UpdateCoordinator.Ticket a=UpdateCoordinator.claim(app,first,new Object(),null,null,1);
    assertNotNull(a);assertTrue(UpdateCoordinator.busy(app));
    assertNull(UpdateCoordinator.claim(app,second,new Object(),null,null,2));
    assertTrue(UpdateCoordinator.release(a));
    UpdateCoordinator.Ticket b=UpdateCoordinator.claim(app,second,new Object(),null,null,2);
    assertNotNull(b);assertTrue(b.id>a.id);assertFalse(UpdateCoordinator.release(a));assertTrue(UpdateCoordinator.owns(b));
    assertTrue(UpdateCoordinator.release(b));assertFalse(UpdateCoordinator.busy(app));
   }
  }
 }
 @Test public void firmwareStageBlocksApkAndActivationUntilExplicitCleanup()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity h=c.get();h.otaNotice.stop();
  try{
   LocalWifiUpdater stage=new LocalWifiUpdater(h,1,2160099);assertTrue(stage.register());
   assertEquals(UpdateCoordinator.Kind.LAMP_STAGE,stage.ticket.kind);assertEquals(2160099,stage.ticket.target);
   assertFalse(AppInstaller.start(h,ApkUpdateLifecycleTest.target(99999)));
   ManagedUpdateScreen other=new ManagedUpdateScreen(h);other.open();assertNull(other.dialog);
   assertNull(ManagedUpdateScreen.get(h));assertTrue(stage.current());stage.finish("cancel");
   assertFalse(UpdateCoordinator.busy(h));assertFalse(stage.current());other.open();assertNotNull(other.dialog);
   assertFalse(new LocalWifiUpdater(h,2).register());
   other.closeOperation();other.dialog.dismiss();assertFalse(UpdateCoordinator.busy(h));
  }finally{h.finish();c.pause().stop().destroy();}
 }
 @Test public void oldScreenCannotAdmitOrReleaseNewOperation(){
  ActivityController<MainActivity> one=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=one.get();a.otaNotice.stop();
  LocalWifiUpdater stage=new LocalWifiUpdater(a,2);assertTrue(stage.register());
  Bundle saved=new Bundle();one.saveInstanceState(saved).pause().stop().destroy();
  assertFalse(UpdateCoordinator.owns(stage.ticket));assertFalse(stage.current());
  ActivityController<MainActivity> two=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=two.get();b.otaNotice.stop();
  try{
   LocalWifiUpdater next=new LocalWifiUpdater(b,1);assertTrue(next.register());
   assertFalse(new LocalWifiUpdater(a,2).register());assertFalse(UpdateCoordinator.release(stage.ticket));
   stage.finish("late");assertSame(next,LocalWifiUpdater.get(b));assertTrue(next.current());
  }finally{b.finish();two.pause().stop().destroy();}
  assertFalse(UpdateCoordinator.busy(b));
 }

 @Test public void confirmedStageRetainsTransportAcrossActivityRecreationEvenWithGattBusy() throws Exception{
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=first.get();a.otaNotice.stop();
  org.robolectric.Shadows.shadowOf((android.app.Application)a.getApplicationContext()).grantPermissions(android.Manifest.permission.NEARBY_WIFI_DEVICES);
  MiniBle transport=a.mini;
  LocalWifiUpdater u=new LocalWifiUpdater(a,2);
  assertTrue(u.register());u.confirmed=true;assertTrue(u.promote());assertTrue(u.retained());
  transport.busy=true;u.stage(48,"test active transfer");
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  assertTrue(u.current());assertTrue(u.retained());assertNull(u.ui());assertNull(u.dialog);
  assertTrue(UpdateCoordinator.busy(a));assertFalse(u.closed);
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();
  MainActivity b=second.get();b.otaNotice.stop();
  try{
   assertSame(transport,b.mini);assertSame(u,LocalWifiUpdater.get(b));assertSame(b,u.ui());
   assertTrue(u.current());assertEquals(48,u.percent);assertFalse(AppInstaller.start(b,ApkUpdateLifecycleTest.target(99999)));
   u.finish("cancel");assertFalse(u.current());assertFalse(u.retained());assertFalse(UpdateCoordinator.busy(b));
  }finally{transport.busy=false;b.finish();second.pause().stop().destroy();}
 }
 @Test public void detachedStageRetainsOnlyDiagnosticResultAndDoesNotReplayActivation(){
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=first.get();a.otaNotice.stop();
  org.robolectric.Shadows.shadowOf((android.app.Application)a.getApplicationContext()).grantPermissions(android.Manifest.permission.NEARBY_WIFI_DEVICES);
  LocalWifiUpdater u=new LocalWifiUpdater(a,1);assertTrue(u.register());u.confirmed=true;assertTrue(u.promote());
  a.finish();first.pause().stop().destroy();assertTrue(u.current());
  u.finish("test uncertain result");assertFalse(u.current());assertFalse(UpdateCoordinator.busy(a));
  assertEquals("test uncertain result",a.getSharedPreferences("demo",0).getString("otaStageReceipt:"+u.connectionKey,""));
  assertNull(ManagedUpdateScreen.get(a));assertFalse(u.retained());
 }
 @Test public void unconfirmedPermissionFlowCannotPinSession(){
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=first.get();a.otaNotice.stop();
  LocalWifiUpdater u=new LocalWifiUpdater(a,1);assertTrue(u.register());u.confirmed=true;u.permissionPending=true;
  assertFalse(u.promote());a.finish();first.pause().stop().destroy();assertFalse(u.current());assertFalse(UpdateCoordinator.busy(a));
 }
}
