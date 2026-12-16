package com.quizbuzzer.kolyademo;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.Signature;
import android.view.View;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class LegacyMigrationUiTest {
 ActivityController<MainActivity> controller; MainActivity app; int runningVersion;
 @Before public void start(){
  controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()); app=controller.get();
  assertEquals(LegacyBrainRing.CURRENT_PACKAGE,app.getPackageName());
  runningVersion=AppUpdateCatalog.installed(app); assertTrue("current identity starts at Android528",runningVersion>=528);
 }
 @After public void close(){controller.pause().stop().destroy();}
 void addOld(boolean valid,int version)throws Exception{
  PackageInfo p=new PackageInfo();p.packageName=LegacyBrainRing.LEGACY_PACKAGE;p.versionCode=version;
  byte[] cert=valid?PublicUpdateFixtures.transitionCertificate():new byte[]{1,2,3};
  p.signatures=new Signature[]{new Signature(cert)};
  Shadows.shadowOf(app.getPackageManager()).installPackage(p);
  app.refreshLegacyBanner();
 }
 @Test public void hidesWhenLegacyNotInstalledOrUnrecognized()throws Exception{
  assertEquals(View.GONE,app.legacyBanner.getVisibility());
  addOld(false,526);
  assertEquals(View.GONE,app.legacyBanner.getVisibility());
  assertFalse(LegacyBrainRing.requestRemoval(app));
 }
 @Test public void verifiedLegacyShowsBannerAndOnlyButtonStartsAndroidRemoval()throws Exception{
  addOld(true,527);
  assertEquals(View.VISIBLE,app.legacyBanner.getVisibility());
  assertNull(Shadows.shadowOf(app).getNextStartedActivity());
  app.legacyBanner.getChildAt(1).performClick();
  Intent uninstall=Shadows.shadowOf(app).getNextStartedActivity();
  assertNotNull(uninstall);assertEquals(Intent.ACTION_DELETE,uninstall.getAction());
  assertEquals("package:"+LegacyBrainRing.LEGACY_PACKAGE,uninstall.getDataString());
  // Pressing this button does not itself remove either package.
  assertEquals(527,app.getPackageManager().getPackageInfo(LegacyBrainRing.LEGACY_PACKAGE,0).versionCode);
  app.refreshLegacyBanner();assertEquals(View.VISIBLE,app.legacyBanner.getVisibility());
  Shadows.shadowOf(app.getPackageManager()).removePackage(LegacyBrainRing.LEGACY_PACKAGE);
  app.refreshLegacyBanner();assertEquals(View.GONE,app.legacyBanner.getVisibility());
  assertEquals(runningVersion,AppUpdateCatalog.installed(app));
 }
 @Test public void trustIsRestrictedToOldIdentityAndLowerVersion()throws Exception{
  assertTrue(LegacyBrainRing.eligible(LegacyBrainRing.CURRENT_PACKAGE,528,LegacyBrainRing.LEGACY_PACKAGE,526,LegacyBrainRing.LEGACY_CERT));
  assertFalse(LegacyBrainRing.eligible(LegacyBrainRing.CURRENT_PACKAGE,528,"not.brainring",526,LegacyBrainRing.LEGACY_CERT));
  addOld(true,runningVersion);assertEquals(View.GONE,app.legacyBanner.getVisibility());
 }
 @Test public void newUpdateCatalogueRejectsOldPackage()throws Exception{
  String json="{\"schema\":1,\"package\":\"%s\",\"versionCode\":529,\"versionName\":\"0.4.0\",\"path\":\"/bootstrap/BrainRing_0.4.0_Android529.apk\",\"sha256\":\"0000000000000000000000000000000000000000000000000000000000000000\"}";
  assertEquals(529,AppUpdateCatalog.parse(String.format(json,LegacyBrainRing.CURRENT_PACKAGE).getBytes(java.nio.charset.StandardCharsets.UTF_8)).code);
  try{AppUpdateCatalog.parse(String.format(json,LegacyBrainRing.LEGACY_PACKAGE).getBytes(java.nio.charset.StandardCharsets.UTF_8));fail("legacy package accepted");}
  catch(java.io.IOException expected){}
 }
}
