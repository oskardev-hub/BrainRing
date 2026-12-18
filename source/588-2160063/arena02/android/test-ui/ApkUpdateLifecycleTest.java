package com.quizbuzzer.kolyademo;
import android.app.*;
import android.content.*;
import android.os.*;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import java.io.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class ApkUpdateLifecycleTest {
 static String catalog(int code,String hash){return "{\"schema\":1,\"package\":\""+LegacyBrainRing.CURRENT_PACKAGE+"\",\"versionCode\":"+code+",\"versionName\":\"0.2.16\",\"path\":\"/bootstrap/BrainRing_0.2.16_Android"+code+".apk\",\"sha256\":\""+hash+"\"}";}
 static String zeros(){return String.format(java.util.Locale.ROOT,"%064d",0);}
 static AppUpdateCatalog target(int code)throws Exception{return AppUpdateCatalog.parse(catalog(code,zeros()).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 static void drainUntil(ApkUpdateJob.Phase phase)throws Exception{
  long end=System.nanoTime()+5_000_000_000L;
  do{Shadows.shadowOf(Looper.getMainLooper()).idle();if(AppInstaller.state().phase==phase)return;Thread.sleep(10);}while(System.nanoTime()<end);
  assertEquals(phase,AppInstaller.state().phase);
 }
 @Test public void transactionRejectsStaleWorkerAndInvalidTransitions()throws Exception{
  ApkUpdateJob job=new ApkUpdateJob();assertTrue(job.begin(target(500),false));long old=job.state().id;
  assertFalse(job.begin(target(501),false));assertFalse(job.move(old,ApkUpdateJob.Phase.DOWNLOAD,ApkUpdateJob.Phase.HANDED_OFF,"bad"));
  assertTrue(job.progress(old,"30%"));assertTrue(job.move(old,ApkUpdateJob.Phase.DOWNLOAD,ApkUpdateJob.Phase.READY,"ready"));
  assertFalse(job.progress(old,"late"));assertTrue(job.move(old,ApkUpdateJob.Phase.READY,ApkUpdateJob.Phase.PERMISSION,"permission"));
  assertTrue(job.move(old,ApkUpdateJob.Phase.PERMISSION,ApkUpdateJob.Phase.READY,"ready"));assertTrue(job.move(old,ApkUpdateJob.Phase.READY,ApkUpdateJob.Phase.VERIFY,"verify"));
  assertTrue(job.move(old,ApkUpdateJob.Phase.VERIFY,ApkUpdateJob.Phase.VERIFIED,"valid"));assertTrue(job.move(old,ApkUpdateJob.Phase.VERIFIED,ApkUpdateJob.Phase.HANDED_OFF,"confirm"));
  assertFalse(job.state().busy());assertTrue(job.begin(target(501),true));assertFalse(job.move(old,ApkUpdateJob.Phase.READY,ApkUpdateJob.Phase.FAILED,"stale"));
 }
 @Test public void actualWorkerFailureSurvivesActivityReplacement()throws Exception{
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=first.get();a.otaNotice.stop();
  android.content.pm.PackageInfo p=Shadows.shadowOf(a.getPackageManager()).getInternalMutablePackageInfo(a.getPackageName());p.versionCode=498;
  assertTrue(AppInstaller.start(a,target(498)));assertTrue(AppInstaller.needsService());
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=second.get();b.otaNotice.stop();
  try{
   drainUntil(ApkUpdateJob.Phase.FAILED);assertFalse(AppInstaller.busy());assertEquals(498,AppInstaller.state().target.code);assertTrue(a.destroyed);
   assertFalse(AppInstaller.start(a,target(498)));assertFalse(b.getSharedPreferences("demo",0).contains("pendingAppUpdate"));
  }finally{b.finish();second.pause().stop().destroy();}
 }
 @Test public void restoredCorruptFileNeverLaunchesInstaller()throws Exception{
  Context app=RuntimeEnvironment.getApplication();
  app.getSharedPreferences("demo",0).edit().putString("pendingAppUpdate",catalog(99999,zeros())).commit();
  try(FileOutputStream out=new FileOutputStream(AppUpdateProvider.file(app))){out.write(new byte[]{1,2,3});}
  Shadows.shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(true);
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();
  try{
   drainUntil(ApkUpdateJob.Phase.FAILED);assertTrue(AppInstaller.state().message.contains("Контрольна сума"));
   assertFalse(app.getSharedPreferences("demo",0).contains("pendingAppUpdate"));
   Intent prompt=Shadows.shadowOf(a).getNextStartedActivity();
   assertNotNull(prompt);
   assertEquals("android.content.pm.action.REQUEST_PERMISSIONS",prompt.getAction());
   assertArrayEquals(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
       prompt.getStringArrayExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES"));
   c.pause().resume();
   assertNull(Shadows.shadowOf(a).getNextStartedActivity());
  }finally{AppUpdateProvider.file(app).delete();a.finish();c.pause().stop().destroy();}
 }
 @Test public void deniedPermissionEndsOnlyCurrentTransaction()throws Exception{
  Context app=RuntimeEnvironment.getApplication();
  app.getSharedPreferences("demo",0).edit().putString("pendingAppUpdate",catalog(99998,zeros())).commit();
  Shadows.shadowOf(app.getPackageManager()).setCanRequestPackageInstalls(false);
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();
  try{
   assertEquals(ApkUpdateJob.Phase.PERMISSION,AppInstaller.state().phase);
   assertEquals(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Shadows.shadowOf(a).getNextStartedActivity().getAction());
   AppInstaller.permissionResult(a);assertEquals(ApkUpdateJob.Phase.FAILED,AppInstaller.state().phase);assertFalse(AppInstaller.busy());
   assertFalse(app.getSharedPreferences("demo",0).contains("pendingAppUpdate"));
  }finally{a.finish();c.pause().stop().destroy();}
 }
}
