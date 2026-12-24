package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SoftwareUpdateUiTest {
 ActivityController<MainActivity> activity;MainActivity a;SoftwareUpdateScreen s;
 @Before public void setup(){activity=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=activity.get();a.mini.ready=false;s=new SoftwareUpdateScreen(a);s.open(false);}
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
 void connectLamp(int release){
  a.otaNotice.stop();OtaCommandJournalTest.connect(a);
  a.mini.firmwareVersion="OTA2_LOCAL_"+release;s.connectionKey=s.key();s.installed=release;
 }
 @Test public void disconnectedCatalogIsVisibleButCannotInstall(){
  s.mode=SoftwareUpdateScreen.DISCONNECTED;s.latest=2160075;s.render();
  assertTrue(s.version.getText().toString().contains("2160075"));
  assertEquals(0,s.plannedLamp());assertEquals(0,s.plannedButtons());
 }
 @Test public void disconnectedState(){assertEquals("Не підключено",s.version.getText().toString());assertEquals("Лампу не підключено",s.status.getText().toString());assertEquals("Перевірити оновлення",s.primary.getText().toString());}
 @Test public void emptyQueueDoesNotClaimButtonsHaveInstalledTheCachedImage(){connectLamp(2160036);s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonPending=0;s.buttonCachePresent=true;s.render();assertEquals("Лампа і застосунок актуальні",s.status.getText().toString());assertFalse(s.buttonVersion.getText().toString().contains("Актуальні"));assertEquals("Перевірити оновлення",s.primary.getText().toString());}
 @Test public void networkErrorNeverClaimsUpToDate(){s.mode=SoftwareUpdateScreen.ERROR;s.render();assertEquals("Не вдалося перевірити",s.status.getText().toString());}
 @Test public void availableStateShowsVersionAndOneAction(){connectLamp(2160009);s.latest=2160010;s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();assertEquals("Доступне оновлення лампи",s.status.getText().toString());assertTrue(s.version.getText().toString().contains("0.2.16 (10)"));assertEquals("Оновити лампу",s.primary.getText().toString());}
 @Test public void recoveryIsContextual(){s.mode=SoftwareUpdateScreen.RECOVER;s.render();assertEquals("Відновити роботу",s.primary.getText().toString());}
 @Test public void versionRowDoesNotInventButtonVersion(){assertEquals("Потрібна лампа",s.buttonVersion.getText().toString());assertEquals("Версія невідома",a.wirelessScreen.versionText(0));}
 @Test public void reportedVersionMustMatchButtonIdentity(){
  a.mini.ready=true;byte[] row=new byte[20];row[0]=0x6b;row[1]=4;row[2]=0;row[6]=0;row[8]=42;MiniPacket.checksum(row);a.wirelessScreen.receive(row);
  byte[] ver=new byte[20];ver[0]=0x72;ver[1]=4;ver[3]=43;FirmwareFile.word(ver,9,2160010);MiniPacket.checksum(ver);a.wirelessScreen.receive(ver);
  assertEquals("Версія невідома",a.wirelessScreen.versionText(0));ver[3]=42;MiniPacket.checksum(ver);a.wirelessScreen.receive(ver);
  assertEquals("0.2.16 (10)",a.wirelessScreen.versionText(0));
  a.wirelessScreen.reset();assertEquals("Версія невідома",a.wirelessScreen.versionText(0));
 }
 @Test public void openingAutomaticallyChecksApp(){s.close();s=new SoftwareUpdateScreen(a);s.open();assertTrue(s.appChecking);assertFalse(s.primary.isEnabled());}
 @Test public void updateDialogKeepsSettingsVisible(){assertTrue(s.dialog.isShowing());assertEquals(android.view.View.VISIBLE,a.root.getVisibility());assertTrue(s.dialog.getWindow().getAttributes().height>0);assertEquals(android.view.Gravity.CENTER,s.dialog.getWindow().getAttributes().gravity);}
 @Test public void backReturnsFromUpdateToTheHostScreen(){
  a.onBackPressed();assertNull(a.softwareUpdates);assertEquals(android.view.View.VISIBLE,a.root.getVisibility());
 }
 private AppUpdateCatalog newerApp()throws Exception{return newerApp(999);}
 private AppUpdateCatalog newerApp(int code)throws Exception{
  org.json.JSONObject item=new org.json.JSONObject();
  item.put("schema",1);item.put("package",a.getPackageName());
  item.put("versionCode",code);item.put("versionName","0.2.16");
  item.put("path","/bootstrap/BrainRing_0.2.16_Android"+code+".apk");
  item.put("sha256",new String(new char[64]).replace('\0','0'));
  return AppUpdateCatalog.parse(item.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
 }
 @Test public void bothUpdatesOfferAppFirst()throws Exception{
  connectLamp(2160036);s.latest=2160037;
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.appLatest=newerApp();a.otaNotice.observeApp(s.appLatest);s.render();
  assertEquals("Оновити все",s.primary.getText().toString());
  assertFalse(a.otaNotice.firmwareAllowed());
  a.otaNotice.startFirmware(s.appLatest);
  assertTrue(LocalWifiUpdater.get(a)==null);
  assertNull(a.otaNotice.afterFirmware);
  a.otaNotice.observeApp(null);assertFalse(a.otaNotice.firmwareAllowed());assertTrue(a.otaNotice.appRequired());
 }
 @Test public void firmwareAllowedOnlyAfterCurrentAppVerified()throws Exception{
  assertFalse(a.otaNotice.firmwareAllowed());
  a.otaNotice.observeApp(newerApp());assertFalse(a.otaNotice.firmwareAllowed());
  android.content.pm.PackageInfo p=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
  p.versionCode=999;org.robolectric.Shadows.shadowOf(a.getPackageManager()).installPackage(p);
  a.otaNotice.observeApp(newerApp());assertTrue(a.otaNotice.firmwareAllowed());
 }
 @Test public void laterDefersOnlyTheDisplayedFirmware(){
  connectLamp(2160012);s.close();
  a.otaNotice.firmwareCatalogueChecked=true;
  a.otaNotice.firmware=2160014;a.otaNotice.checkedVersion="OTA2_LOCAL_2160012";
  a.otaNotice.show(false);
  assertEquals(android.view.Gravity.CENTER,a.otaNotice.notice.getWindow().getAttributes().gravity);
  android.view.View decor=a.otaNotice.notice.getWindow().getDecorView();
  for(String text:new String[]{"Встановлено","Доступно","0.2.16 (12)","0.2.16 (14)","команда 40","Цю версію нагадаємо через 24 години"}){
   java.util.ArrayList<android.view.View> found=new java.util.ArrayList<>();
   decor.findViewsWithText(found,text,android.view.View.FIND_VIEWS_WITH_TEXT);
   assertFalse(text,found.isEmpty());
  }
  assertTrue(a.otaNotice.canRemind());
  assertTrue(ActivitySmokeTest.findText(decor,"Пізніше").performClick());
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertFalse(a.otaNotice.canRemind());
  assertTrue(LocalWifiUpdater.get(a)==null);
  a.otaNotice.stop();
  assertFalse(a.otaNotice.deferred);
  assertEquals(60_000L,OtaNotice.CHECK_INTERVAL_MS);
  assertFalse(a.otaNotice.canRemind());
  a.otaNotice.firmware=2160015;
  assertTrue(a.otaNotice.canRemind());
 }

 @Test public void laterUsesTheApkOnScreenEvenIfCatalogueAdvances()throws Exception{
  s.close();OtaNotice n=a.otaNotice;n.stop();
  n.observeApp(newerApp());assertTrue(n.canRemind());n.show(false);
  android.view.View decor=n.notice.getWindow().getDecorView();
  n.observeApp(newerApp(1000));
  assertTrue(ActivitySmokeTest.findText(decor,"Пізніше").performClick());
  assertTrue(n.canRemind());
  n.app=newerApp();assertFalse(n.canRemind());
 }

 @Test public void inputSelectorHasOnlyExplicitSources(){
  s.close();
  a.wirelessScreen.show();assertNull(a.wirelessScreen.inputsButton);
  connectLamp(2160036);
  a.wirelessScreen.show();
  a.wirelessScreen.inputsButton.performClick();
  android.app.AlertDialog modes=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  assertEquals(3,modes.getListView().getCount());
  assertEquals("Тільки проводові",modes.getListView().getItemAtPosition(0));
  assertEquals("Тільки безпроводові",modes.getListView().getItemAtPosition(1));
  assertEquals("Проводові й безпроводові разом",modes.getListView().getItemAtPosition(2));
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
 @Test public void buttonTransferOffersInstructionsWithoutRawProtocolData(){
  connectLamp(2160036);s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonPending=1;s.buttonState=6;
  s.buttonPhase=42;s.render();
  assertEquals("Оновлення кнопок триває",s.status.getText().toString());
  assertEquals("Передаємо прошивку. Не вимикайте живлення.",s.statusHint.getText().toString());
  assertFalse(s.primary.isEnabled());
  s.buttonState=5;s.buttonPhase=46;s.render();
  assertTrue(s.statusHint.getText().toString().contains("20 %"));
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
  connectLamp(2160016);
  android.content.pm.PackageInfo p=a.getPackageManager().getPackageInfo(a.getPackageName(),0);
  p.versionCode=999;org.robolectric.Shadows.shadowOf(a.getPackageManager()).installPackage(p);
  a.otaNotice.observeApp(newerApp());a.otaNotice.firmwareCatalogueChecked=true;
  a.otaNotice.firmware=0;
  assertTrue(a.otaNotice.firmwareAllowed());
  assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  LocalWifiUpdater.start(a,1,0,true);LocalWifiUpdater.startAutomaticButtonCache(a);
  assertTrue(LocalWifiUpdater.get(a)==null);
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.latest=2160017;s.render();
  assertEquals("Оновити лампу",s.primary.getText().toString());
  assertTrue(s.primary.isEnabled());
  assertTrue(LocalWifiUpdater.get(a)==null);
  s.close();assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  a.otaNotice.firmware=2160017;assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
  a.otaNotice.firmware=0;a.otaNotice.firmwareCatalogueChecked=false;
  assertFalse(a.otaNotice.automaticButtonPreparationAllowed());
 }
 @Test public void currentLampDoesNotHidePendingButtonUpdate(){
  connectLamp(2160036);
  s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonPending=1;s.buttonState=5;s.render();
  assertEquals("Оновлення кнопок не завершено",s.status.getText().toString());
  s.buttonState=6;s.render();assertEquals("Оновлення кнопок триває",s.status.getText().toString());
  s.buttonPending=-1;s.render();assertEquals("Лампа і застосунок актуальні",s.status.getText().toString());
 }
 @Test public void pendingButtonsOfferRetryInsteadOfCatalogueCheck(){
  connectLamp(2160036);s.cachedButtonRelease=2160037;
  s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonCachePresent=true;s.buttonPending=1;s.buttonState=5;s.render();
  assertEquals("Оновити кнопки",s.primary.getText().toString());
  assertFalse(s.buttonVersion.getText().toString().contains("Відомі версії"));
  s.buttonState=6;s.render();assertEquals("Перевірити оновлення",s.primary.getText().toString());
 }
 @Test public void independentButtonsHaveSeparateAction(){
  connectLamp(2160025);s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;s.buttonLatest=2160026;s.cachedButtonRelease=2160025;s.buttonCachePresent=true;s.buttonPending=0;s.render();
  assertEquals("Оновити кнопки",s.primary.getText().toString());
  assertEquals("Доступне оновлення кнопок",s.status.getText().toString());
  s.cachedButtonRelease=2160026;s.render();assertEquals("Перевірити оновлення",s.primary.getText().toString());
 }
 @Test public void oldLampDoesNotOfferAnUnsupportedButtonPlan(){
  connectLamp(2160024);s.mode=SoftwareUpdateScreen.CURRENT;s.appChecked=true;
  s.buttonLatest=2160025;s.cachedButtonRelease=2160024;s.buttonCachePresent=true;s.render();
  assertEquals("Перевірити оновлення",s.primary.getText().toString());
  assertTrue(s.status.getText().toString().contains("лампу"));
  assertFalse(a.otaNotice.manual.active());
 }
 void offerLamp(int latest,int buttons){
  a.otaNotice.appCatalogueChecked=false;s.mode=SoftwareUpdateScreen.AVAILABLE;
  s.latest=latest;s.nextLampButton=buttons;s.render();s.primary.performClick();
  assertFalse("no update before confirmation",a.otaNotice.manual.active());
  assertNotNull(s.childDialog);assertTrue(s.childDialog.isShowing());
 }
 @Test public void legacyLampOnlyPlanCanStartAfterExplicitConsent(){
  connectLamp(2160009);offerLamp(2160010,0);
  s.childDialog.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(2160010,a.otaNotice.manual.lampTarget);assertEquals(0,a.otaNotice.manual.buttonTarget);
  assertTrue(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));a.otaNotice.manual.finish("test");
 }
 @Test public void changedLampCannotStartPreviouslyDisplayedPlan(){
  connectLamp(2160036);offerLamp(2160037,2160037);
  a.mini.firmwareVersion="OTA2_LOCAL_2160038";
  s.childDialog.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 @Test public void changedButtonTargetCannotAlterTheApprovedScope(){
  connectLamp(2160036);offerLamp(2160037,2160037);s.nextLampButton=2160038;
  s.childDialog.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 void choose(int which){
  assertTrue(s.childDialog.getButton(which).performClick());
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
 }
 String consentBody(){
  android.widget.TextView body=s.childDialog.findViewById(android.R.id.message);
  assertNotNull(body);return body.getText().toString();
 }
 @Test public void combinedPlanShowsExactTargetsAndOnlyStartsOnApproval(){
  connectLamp(2160036);offerLamp(2160037,2160038);
  assertTrue(s.status.getText().toString().contains("лампи й кнопок"));
  assertTrue(s.buttonVersion.getText().toString().contains("2160038"));
  String body=consentBody();assertTrue(body.contains("0.2.16 (37)"));assertTrue(body.contains("2160038"));
  assertTrue(body.contains("перезапуститься"));choose(-2);
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
  offerLamp(2160037,2160038);choose(-1);
  assertEquals(2160037,a.otaNotice.manual.lampTarget);assertEquals(2160038,a.otaNotice.manual.buttonTarget);
  assertTrue(a.otaNotice.manual.active());a.otaNotice.manual.finish("test");
 }
 void lampPanel(){
  connectLamp(2160036);a.otaNotice.appCatalogueChecked=false;
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.latest=2160037;s.nextLampButton=2160038;s.render();
  s.componentPanel(1);assertTrue(s.childDialog.isShowing());
 }
 @Test public void lampPanelExplainsRestartAndDoesNotEnrolButtons(){
  lampPanel();assertTrue(consentBody().contains("перезапуститься"));choose(-1);
  assertEquals(2160037,a.otaNotice.manual.lampTarget);assertEquals(0,a.otaNotice.manual.buttonTarget);
  assertTrue(a.otaNotice.manual.active());a.otaNotice.manual.finish("test");
 }
 @Test public void lampPanelRejectsChangedCatalogue(){
  lampPanel();s.latest=2160038;choose(-1);
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 @Test public void lampPanelRejectsReconnectToSameAddress(){
  lampPanel();a.mini.connectionGeneration++;choose(-1);
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 @Test public void lampPanelCannotQueueAnUpdateDuringAQuestion(){
  lampPanel();a.controllerLampMode=false;a.game.phase=Game.OPEN;choose(-1);
  assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 android.view.View selectButton(){
  connectLamp(2160036);a.otaNotice.appCatalogueChecked=false;
  s.mode=SoftwareUpdateScreen.CURRENT;s.buttonLatest=2160037;
  WirelessScreen ws=a.wirelessScreen;ws.listed=true;
  byte[] row=new byte[20],version=new byte[20];row[8]=version[3]=2;
  row[14]=(byte)3700;row[15]=(byte)(3700>>8);FirmwareFile.word(version,9,2160036);
  ws.rows[0]=row;ws.versions[0]=version;ws.rowAt[0]=ws.versionAt[0]=android.os.SystemClock.elapsedRealtime();
  s.buttonPanel();
  android.view.View action=ActivitySmokeTest.findText(s.childDialog.getWindow().getDecorView(),"Оновити");
  assertNotNull(action);assertTrue(action.isEnabled());
  return action;
 }
 @Test public void changingRosterSlotCannotSendUpdateToReplacementButton(){
  android.view.View action=selectButton();WirelessScreen ws=a.wirelessScreen;
  ws.rows[0][8]=ws.versions[0][3]=4; // a new device has taken this slot since the last render
  assertTrue(action.performClick());assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 @Test public void buttonPanelCannotQueueAnUpdateDuringAQuestion(){
  android.view.View action=selectButton();a.controllerLampMode=false;a.game.phase=Game.OPEN;
  assertTrue(action.performClick());assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
 }
 @Test public void buttonPanelCannotStartWhenRecoveryIsRequired(){
  android.view.View action=selectButton();s.mode=SoftwareUpdateScreen.RECOVER;
  assertTrue(action.performClick());assertFalse(a.otaNotice.manual.active());assertNull(LocalWifiUpdater.get(a));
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
 @Test public void mainUpdateViewHasNoServiceSectionOrManualFile(){
  android.view.View window=s.dialog.getWindow().getDecorView();
  s.mode=SoftwareUpdateScreen.AVAILABLE;s.render();
  assertNotNull(ActivitySmokeTest.findText(window,"Компоненти"));
  assertNull(ActivitySmokeTest.findText(window,"Додаткові параметри"));
  assertNull(ActivitySmokeTest.findText(window,"З файлу .brota"));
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
