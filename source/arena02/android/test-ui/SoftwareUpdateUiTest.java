package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SoftwareUpdateUiTest {
 ActivityController<MainActivity> activity;MainActivity a;SoftwareUpdateScreen s;
 @Before public void setup(){activity=Robolectric.buildActivity(MainActivity.class).setup();a=activity.get();a.mini.ready=false;s=new SoftwareUpdateScreen(a);s.open(false);}
 @After public void close(){s.close();activity.pause().stop().destroy();}
 @Test public void currentVersionDisplayDoesNotExposeBuildLabels(){assertEquals("0.2.16 (4)",SoftwareUpdateScreen.installedVersion("BrainRing_Arena_0.2.16_OTA2_LOCAL_2160004"));assertEquals("Невідома",SoftwareUpdateScreen.installedVersion(""));}
 @Test public void actualUsbReleaseHasCapabilitiesButDoesNotOfferAnOtaChannel(){
  a.mini.ready=true;a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";
  assertEquals("0.4.0 (2160047)",SoftwareUpdateScreen.installedVersion(a.mini.firmwareVersion));
  assertEquals(0,PhoneOtaCatalog.installed(a.mini.firmwareVersion));
  assertFalse(LocalWifiUpdater.supported(a));
  s.check();assertEquals(SoftwareUpdateScreen.USB,s.mode);assertEquals(0,s.latest);
  assertTrue(s.status.getText().toString().contains("через USB"));
  assertEquals("Перевірити застосунок",s.primary.getText().toString());
 }
 @Test public void newerSignedReleaseOnly(){assertEquals(SoftwareUpdateScreen.AVAILABLE,SoftwareUpdateScreen.result(2160004,2160005,true));assertEquals(SoftwareUpdateScreen.CURRENT,SoftwareUpdateScreen.result(2160004,2160004,true));assertEquals(SoftwareUpdateScreen.CURRENT,SoftwareUpdateScreen.result(2160004,2160002,true));assertEquals(SoftwareUpdateScreen.UNKNOWN,SoftwareUpdateScreen.result(0,2160002,true));assertEquals(SoftwareUpdateScreen.ERROR,SoftwareUpdateScreen.result(2160004,0,false));}
 @Test public void disconnectedState(){assertEquals("Не підключено",s.version.getText().toString());assertEquals("Контролер не підключено",s.status.getText().toString());assertEquals("Перевірити оновлення",s.primary.getText().toString());assertEquals(android.view.View.GONE,s.extra.getVisibility());}
 @Test public void emptyQueueDoesNotClaimButtonsHaveInstalledTheCachedImage(){s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonPending=0;s.buttonCachePresent=true;s.render();assertEquals("Контролер і застосунок актуальні",s.status.getText().toString());assertFalse(s.buttonVersion.getText().toString().contains("Актуальні"));assertEquals("Перевірити оновлення",s.primary.getText().toString());}
 @Test public void networkErrorNeverClaimsUpToDate(){s.mode=SoftwareUpdateScreen.ERROR;s.render();assertEquals("Не вдалося перевірити",s.status.getText().toString());}
 @Test public void availableStateShowsVersionAndOneAction(){s.installed=2160009;s.latest=2160010;s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();assertEquals("Доступне оновлення лампи",s.status.getText().toString());assertTrue(s.version.getText().toString().contains("0.2.16 (10)"));assertEquals("Підготувати оновлення",s.primary.getText().toString());}
 @Test public void recoveryIsContextual(){s.mode=SoftwareUpdateScreen.RECOVER;s.render();assertEquals("Відновити роботу",s.primary.getText().toString());assertEquals(android.view.View.GONE,s.extra.getVisibility());}
 @Test public void failedConnectionStatusIsNotHiddenByIdleScreen(){
  assertEquals("Не вдалося підключитися",DeviceScreen.connectionLabel("Не вдалося підключитися",false));
  assertEquals("",DeviceScreen.connectionLabel("Контролер не підключено",false));
  assertEquals("Шукаємо контролер…",DeviceScreen.connectionLabel("Контролер не підключено",true));
 }
 @Test public void versionRowDoesNotInventButtonVersion(){assertEquals("Не підключено",s.buttonVersion.getText().toString());assertEquals("Версія невідома",a.wirelessScreen.versionText(0));}
 @Test public void reportedVersionMustMatchButtonIdentity(){
  a.mini.ready=true;byte[] row=new byte[20];row[0]=0x6b;row[1]=4;row[2]=0;row[6]=0;row[8]=42;MiniPacket.checksum(row);a.wirelessScreen.receive(row);
  byte[] ver=new byte[20];ver[0]=0x72;ver[1]=4;ver[3]=43;FirmwareFile.word(ver,9,2160010);MiniPacket.checksum(ver);a.wirelessScreen.receive(ver);
  assertEquals("Версія невідома",a.wirelessScreen.versionText(0));ver[3]=42;MiniPacket.checksum(ver);a.wirelessScreen.receive(ver);
  assertEquals("0.2.16 (10)",a.wirelessScreen.versionText(0));
  a.wirelessScreen.reset();assertEquals("Версія невідома",a.wirelessScreen.versionText(0));
 }
 @Test public void openingAutomaticallyChecksApp(){s.close();s=new SoftwareUpdateScreen(a);s.open();assertTrue(s.appChecking);assertFalse(s.primary.isEnabled());}
 @Test public void updateDialogKeepsSettingsVisible(){assertTrue(s.dialog.isShowing());assertEquals(android.view.View.VISIBLE,a.root.getVisibility());assertTrue(s.dialog.getWindow().getAttributes().height>0);assertEquals(android.view.Gravity.CENTER,s.dialog.getWindow().getAttributes().gravity);}
 @Test public void extraAndBack(){s.advanced.performClick();assertEquals(android.view.View.VISIBLE,s.extra.getVisibility());s.advanced.performClick();assertEquals(android.view.View.GONE,s.extra.getVisibility());a.onBackPressed();assertNull(a.softwareUpdates);assertEquals(android.view.View.VISIBLE,a.root.getVisibility());}
 private AppUpdateCatalog newerApp()throws Exception{
  org.json.JSONObject item=new org.json.JSONObject();
  item.put("schema",1);item.put("package",a.getPackageName());
  item.put("versionCode",999);item.put("versionName","0.2.16");
  item.put("path","/bootstrap/BrainRing_0.2.16_Android999.apk");
  item.put("sha256",new String(new char[64]).replace('\0','0'));
  return AppUpdateCatalog.parse(item.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 @Test public void bothUpdatesOfferAppFirst()throws Exception{
  a.mini.ready=true;s.mode=SoftwareUpdateScreen.AVAILABLE;s.appLatest=newerApp();a.otaNotice.observeApp(s.appLatest);s.render();
  assertEquals("Оновити все",s.primary.getText().toString());
  assertFalse(a.otaNotice.firmwareAllowed());
  a.otaNotice.startFirmware(s.appLatest);
  assertTrue(LocalWifiUpdater.get(a)==null);
  assertNull(a.otaNotice.afterFirmware);
  a.otaNotice.observeApp(null);assertFalse(a.otaNotice.firmwareAllowed());assertTrue(a.otaNotice.appRequired());
 }
 @Test public void updateAppWithoutLampExplainsSeparation()throws Exception{
  s.appLatest=newerApp();a.otaNotice.observeApp(s.appLatest);s.render();
  assertEquals("Оновити застосунок",s.primary.getText().toString());
  assertTrue(s.statusHint.getText().toString().contains("без лампи"));
 }
 @Test public void currentManualImageIsNotShownAsAnUnknownOtaBuild(){
  a.mini.ready=true;a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_2160051";
  s.check();
  assertEquals(SoftwareUpdateScreen.USB,s.mode);
  assertTrue(s.version.getText().toString().contains("2160051"));
  assertEquals(0,PhoneOtaCatalog.installed(a.mini.firmwareVersion));
 }
 @Test public void firmwareAllowedOnlyAfterCurrentAppVerified()throws Exception{
  assertFalse(a.otaNotice.firmwareAllowed());
  a.otaNotice.observeApp(newerApp());assertFalse(a.otaNotice.firmwareAllowed());
  android.content.pm.PackageInfo p=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
  p.versionCode=999;org.robolectric.Shadows.shadowOf(a.getPackageManager()).installPackage(p);
  a.otaNotice.observeApp(newerApp());assertTrue(a.otaNotice.firmwareAllowed());
 }
 @Test public void laterDefersUntilNextEntry(){
  s.close();
  a.otaNotice.firmware=2160014;a.otaNotice.checkedVersion="OTA2_LOCAL_2160012";
  a.otaNotice.show(false);
  assertEquals(android.view.Gravity.CENTER,a.otaNotice.notice.getWindow().getAttributes().gravity);
  android.view.View decor=a.otaNotice.notice.getWindow().getDecorView();
  for(String text:new String[]{"Встановлено","Доступно","0.2.16 (12)","0.2.16 (14)","команда 40","Через 24 години"}){
   java.util.ArrayList<android.view.View> found=new java.util.ArrayList<>();
   decor.findViewsWithText(found,text,android.view.View.FIND_VIEWS_WITH_TEXT);
   assertFalse(text,found.isEmpty());
  }
  a.otaNotice.later(false);
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertFalse(a.otaNotice.canRemind());
  assertTrue(LocalWifiUpdater.get(a)==null);
  a.otaNotice.stop();
  assertFalse(a.otaNotice.deferred);
  assertEquals(86400000,OtaNotice.CHECK_INTERVAL_MS);
  assertFalse(a.otaNotice.canRemind());
 }

 @Test public void inputSelectorHasOnlyExplicitSources(){
  s.close();
  a.wirelessScreen.show();
  a.wirelessScreen.inputsButton.performClick();
  android.app.AlertDialog modes=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  assertEquals(2,modes.getListView().getCount());
  assertEquals("Тільки проводові",modes.getListView().getItemAtPosition(0));
  assertEquals("Тільки безпроводові",modes.getListView().getItemAtPosition(1));
  modes.dismiss();a.wirelessScreen.close();
 }

 @Test public void outsideTapKeepsUpdateMenuOpen(){
  android.view.MotionEvent outside=android.view.MotionEvent.obtain(0,0,android.view.MotionEvent.ACTION_OUTSIDE,-20,-20,0);
  try{
   assertFalse(s.dialog.onTouchEvent(outside));
   assertTrue(s.dialog.isShowing());
   s.dialog.getButton(-2).performClick();
   org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertFalse(s.dialog.isShowing());
  }finally{outside.recycle();}
 }

 @Test public void appLabelUsesInstalledPackageMetadata() throws Exception {
  android.content.pm.PackageInfo p=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
  p.versionCode=777;p.versionName="0.2.16";
  org.robolectric.Shadows.shadowOf(a.getPackageManager()).installPackage(p);
  s.render();
  assertTrue(s.appVersion.getText().toString().startsWith("0.2.16 (777)"));
 }
 @Test public void backgroundPreparationIsVisibleInManualMenu(){
  LocalWifiUpdater u=new LocalWifiUpdater(a,1);
  assertTrue(u.register());
  s.mode=SoftwareUpdateScreen.AVAILABLE;
  u.stage(28,"Передавання");
  assertTrue(s.dialog.isShowing());assertTrue(s.status.getText().toString().contains("28%"));assertFalse(s.primary.isEnabled());
  UpdateCoordinator.release(LocalWifiUpdater.get(a).ticket);a.otaNotice.preparationProblem("Помилка передачі");
  assertTrue(s.dialog.isShowing());assertEquals("Помилка передачі",s.status.getText().toString());assertTrue(s.primary.isEnabled());
 }
 @Test public void buttonPreparationDoesNotSilentlyCloseManualMenu(){
  LocalWifiUpdater u=new LocalWifiUpdater(a,2);assertTrue(u.register());
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();s.action();
  assertTrue(s.dialog.isShowing());assertFalse(s.primary.isEnabled());assertTrue(s.status.getText().toString().contains("Кнопки"));
  UpdateCoordinator.release(LocalWifiUpdater.get(a).ticket);
 }
 @Test public void actualButtonTransferStatusShowsBytesAndMissingCache(){
  byte[] b=new byte[20];b[5]=22;b[6]=64;b[8]=1;FirmwareFile.word(b,9,12345);
  assertTrue(SoftwareUpdateScreen.activityText(b).contains("12345"));b[19]=42;assertTrue(SoftwareUpdateScreen.activityText(b).contains("Wi-Fi"));
  b[5]=20;b[6]=0;assertTrue(SoftwareUpdateScreen.activityText(b).contains("ще не збережено"));
 }
 @Test public void preparationHasNoStopButton(){
  LocalWifiUpdater u=new LocalWifiUpdater(a,1);assertTrue(u.register());
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();
  java.util.ArrayList<android.view.View> found=new java.util.ArrayList<>();
  s.dialog.getWindow().getDecorView().findViewsWithText(found,"Зупинити підготовку",android.view.View.FIND_VIEWS_WITH_TEXT);
  assertTrue(found.isEmpty());assertFalse(s.primary.isEnabled());
  UpdateCoordinator.release(LocalWifiUpdater.get(a).ticket);s.render();assertTrue(s.primary.isEnabled());
 }
 @Test public void reuseImageRequiresSameSignedHashAndSize(){
  byte[] before=new byte[266],after=new byte[266];
  FirmwareFile.word(before,40,780144);FirmwareFile.word(after,40,780144);
  before[76]=after[76]=42;FirmwareFile.word(before,12,2160021);FirmwareFile.word(after,12,2160022);
  assertTrue(PhoneOtaCatalog.reusableImage(before,after,true));
  after[76]=43;assertFalse(PhoneOtaCatalog.reusableImage(before,after,true));
  after[76]=42;FirmwareFile.word(after,40,780145);assertFalse(PhoneOtaCatalog.reusableImage(before,after,true));
 }
 @Test public void viewingUpdateMenuNeverPermitsAutomaticTransfer()throws Exception{
  android.content.pm.PackageInfo p=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
  p.versionCode=999;org.robolectric.Shadows.shadowOf(a.getPackageManager()).installPackage(p);
  a.otaNotice.observeApp(newerApp());a.otaNotice.firmwareCatalogueChecked=true;
  a.otaNotice.firmware=0;
  assertTrue(a.otaNotice.firmwareAllowed());
  assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  LocalWifiUpdater.start(a,1,0,true);LocalWifiUpdater.startAutomaticButtonCache(a);
  assertTrue(LocalWifiUpdater.get(a)==null);
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.latest=2160017;s.render();
  assertEquals("Підготувати оновлення",s.primary.getText().toString());
  assertTrue(s.primary.isEnabled());
  assertTrue(LocalWifiUpdater.get(a)==null);
  s.close();assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  a.otaNotice.firmware=2160017;assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  a.otaNotice.firmware=0;a.otaNotice.firmwareCatalogueChecked=false;
  assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
 }
 @Test public void currentLampDoesNotHidePendingButtonUpdate(){
  s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonPending=1;s.buttonState=5;s.render();
  assertEquals("Оновлення кнопок не завершено",s.status.getText().toString());
  s.buttonState=6;s.render();assertEquals("Оновлення кнопок триває",s.status.getText().toString());
  s.buttonPending=-1;s.render();assertEquals("Контролер і застосунок актуальні",s.status.getText().toString());
 }
 @Test public void pendingButtonsOfferRetryInsteadOfCatalogueCheck(){
  s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonCachePresent=true;s.buttonPending=1;s.buttonState=5;s.render();
  assertEquals("Оновити кнопки",s.primary.getText().toString());
  assertFalse(s.buttonVersion.getText().toString().contains("Відомі версії"));
  s.buttonState=6;s.render();assertEquals("Перевірити оновлення",s.primary.getText().toString());
 }
 @Test public void independentButtonsHaveSeparateAction(){
  s.installed=2160024;s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonLatest=2160025;s.cachedButtonRelease=2160024;s.buttonCachePresent=true;s.buttonPending=0;s.render();
  assertEquals("Оновити кнопки",s.primary.getText().toString());
  assertEquals("Доступне оновлення кнопок",s.status.getText().toString());
  s.cachedButtonRelease=2160025;s.render();assertEquals("Перевірити оновлення",s.primary.getText().toString());
 }
 @Test public void componentRowsAreIndependentlyClickable(){
  assertTrue(((android.view.View)s.version.getParent().getParent()).isClickable());
  assertTrue(((android.view.View)s.appVersion.getParent().getParent()).isClickable());
  assertTrue(((android.view.View)s.buttonVersion.getParent().getParent()).isClickable());
 }
 @Test public void selectedButtonRequiresFreshIdentityAndTwentyPercent(){
  byte[] row=new byte[20],ver=new byte[20];row[8]=ver[3]=2;row[14]=(byte)(3600&255);row[15]=(byte)(3600>>8);FirmwareFile.word(ver,9,2160024);
  assertEquals(2160024,SoftwareUpdateScreen.readyVersion(row,ver,0,0));
  row[14]--;assertEquals(0,SoftwareUpdateScreen.readyVersion(row,ver,0,0));row[14]++;
  assertEquals(0,SoftwareUpdateScreen.readyVersion(row,ver,18000,0));
  ver[3]=4;assertEquals(0,SoftwareUpdateScreen.readyVersion(row,ver,0,0));
 }
 @Test public void persistedPlanOnlyResumesExplicitRebootOrAppInstall()throws Exception{
  org.json.JSONObject j=new org.json.JSONObject();j.put("phase",ManualUpdatePlan.BUTTON_DOWNLOAD);j.put("expires",System.currentTimeMillis()+60000);j.put("address","test");j.put("app",0);j.put("lamp",0);j.put("button",2160025);j.put("controller",2160025);
  a.getSharedPreferences("demo",0).edit().putString(ManualUpdatePlan.KEY,j.toString()).commit();a.otaNotice.manual.restore();
  assertFalse(a.otaNotice.manual.active());assertFalse(a.getSharedPreferences("demo",0).contains(ManualUpdatePlan.KEY));
  assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
 }
 @Test public void spatialEffectsRequireCompatibleControllerAndButton(){
  byte[] row=new byte[20],ver=new byte[20];row[8]=ver[3]=2;FirmwareFile.word(ver,9,2160028);
  assertTrue(WirelessScreen.spatialSupported(2160028,row,ver));
  assertFalse(WirelessScreen.spatialSupported(2160027,row,ver));
  ver[3]=3;assertFalse(WirelessScreen.spatialSupported(2160028,row,ver));ver[3]=2;
  FirmwareFile.word(ver,9,2160027);assertFalse(WirelessScreen.spatialSupported(2160028,row,ver));
  assertEquals(8,WirelessScreen.effectNames(false).length);
  String[] fx=WirelessScreen.effectNames(true);assertEquals(13,fx.length);assertEquals("Веселка (бігуча)",fx[8]);assertEquals("Колір команди (сканер)",fx[9]);
 }
 @Test public void manualStartHasBoundedWaitAndSpecificReplies(){
  assertFalse(ManualUpdatePlan.startTimedOut(14999,15000));assertTrue(ManualUpdatePlan.startTimedOut(15000,15000));
  assertTrue(ManualUpdatePlan.startReply(3).contains("чергу"));assertTrue(ManualUpdatePlan.startReply(13).contains("20%"));
  assertTrue(ManualUpdatePlan.startReply(0).contains("прийнято"));
  a.otaNotice.manual.phase=ManualUpdatePlan.BUTTON_SEND;
  assertTrue(a.otaNotice.manual.startingButtons());
  a.otaNotice.manual.finish("Тест");
  assertFalse(a.otaNotice.manual.startingButtons());
 }
 @Test public void compactMenuKeepsDiagnosticsInExpandableDetails(){
  assertNotSame(s.extra,s.controllerActivity.getParent());
  assertEquals(android.view.View.GONE,s.extra.getVisibility());
  s.advanced.performClick();assertEquals(android.view.View.VISIBLE,s.extra.getVisibility());
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();assertEquals(android.view.View.VISIBLE,s.status.getVisibility());
  s.mode=SoftwareUpdateScreen.ERROR;s.render();assertEquals(android.view.View.VISIBLE,s.status.getVisibility());
 }
 @Test public void restoredLampPlanRecognizesChangedVersionAndHasBoundedWait(){
  assertEquals(1,ManualUpdatePlan.resumedLampDecision(2160029,2160029));
  assertEquals(-1,ManualUpdatePlan.resumedLampDecision(2160029,2160028));
  assertEquals(0,ManualUpdatePlan.resumedLampDecision(0,2160029));
  ManualUpdatePlan m=a.otaNotice.manual;
  m.phase=ManualUpdatePlan.LAMP_WAIT;m.expires=System.currentTimeMillis()+60000;m.phaseUntil=a.now()-1;
  assertTrue(m.canCancelWaiting());m.tick();assertFalse(m.active());
 }
 @Test public void waitingPlanCanBeClearedWithoutCancellingActiveTransfer(){
  ManualUpdatePlan m=a.otaNotice.manual;m.phase=ManualUpdatePlan.LAMP_WAIT;
  s.render();assertEquals(android.view.View.VISIBLE,s.cancelWaiting.getVisibility());
  m.sending=true;s.render();assertEquals(android.view.View.GONE,s.cancelWaiting.getVisibility());
  m.sending=false;s.render();s.cancelWaiting.performClick();assertFalse(m.active());assertEquals(android.view.View.GONE,s.cancelWaiting.getVisibility());
 }
}
