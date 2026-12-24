package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class ManagedUpdateUiTest {
 ActivityController<MainActivity> activity;ManagedUpdateScreen screen;
 @Before public void setup(){activity=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());screen=new ManagedUpdateScreen(activity.get());screen.open();}
 @After public void close(){screen.dialog.dismiss();activity.pause().stop().destroy();}
 byte[] status(int state,int role){byte[]b=new byte[20];b[5]=(byte)(16+state);b[13]=(byte)role;return b;}
 @Test public void localVersionIdentification(){assertEquals(2160004,PhoneOtaCatalog.installed("BrainRing_Arena_0.2.16_OTA2_LOCAL_2160004"));assertEquals(0,PhoneOtaCatalog.installed("BrainRing_Arena_0.2.16_OTA2_CANDIDATE"));}
 @Test public void localConfigEncoding(){byte[] token=new byte[16];java.util.Arrays.fill(token,(byte)42);byte[] cfg=LocalWifiUpdater.encodeConfig("Test","password",token);assertEquals(113,cfg.length);assertEquals(4,cfg[0]);assertEquals(8,cfg[1]);assertEquals(42,cfg[97]);assertEquals(42,cfg[112]);assertEquals(0,cfg[96]);}
 @Test public void rejectsOpenOrOversizedHotspot(){for(String password:new String[]{"","short",null}){try{LocalWifiUpdater.encodeConfig("Test",password,new byte[16]);fail("Open hotspot accepted");}catch(IllegalArgumentException expected){}}}
 @Test public void confirmedUpdateOnlyWhenVerified(){assertFalse(ManagedUpdateScreen.confirmedUpdate(status(4,0)));byte[] s=status(4,0);s[6]=32;assertTrue(ManagedUpdateScreen.confirmedUpdate(s));assertTrue(ManagedUpdateScreen.confirmedUpdate(status(3,1)));assertFalse(ManagedUpdateScreen.confirmedUpdate(status(3,2)));assertFalse(ManagedUpdateScreen.confirmedUpdate(status(9,0)));}
 @Test public void emptyCatalogueCanRetry(){screen.display(status(11,0));assertTrue(screen.dialog.getButton(-1).isEnabled());assertEquals("Перевірити знову",screen.dialog.getButton(-1).getText().toString());}
 @Test public void specificFailure(){byte[] s=status(5,0);s[7]=23;screen.display(s);assertTrue(screen.label.getText().toString().contains("перервалося"));assertTrue(screen.dialog.getButton(-1).isEnabled());}
 @Test public void noServerMeansNoInstall(){screen.display(status(0,0));assertFalse(screen.dialog.getButton(-1).isEnabled());assertTrue(screen.label.getText().toString().contains("вимкнена"));}
 @Test public void lampReadyRequiresExplicitRestartAction(){screen.display(status(3,1));assertTrue(screen.dialog.getButton(-1).isEnabled());assertEquals("Встановити",screen.dialog.getButton(-1).getText().toString());assertTrue(screen.label.getText().toString().contains("перезапустити"));assertFalse(screen.installing);}
 @Test public void buttonCacheIsNotLampReady(){screen.display(status(3,2));assertEquals("Перевірити",screen.dialog.getButton(-1).getText().toString());assertTrue(screen.label.getText().toString().contains("кнопок"));assertFalse(screen.installing);}
 @Test public void bootMustBeVerifiedBeforeContinue(){byte[]b=status(8,0);screen.display(b);assertFalse(screen.dialog.getButton(-1).isEnabled());assertTrue(screen.dialog.getButton(-2).isEnabled());assertEquals(android.view.View.VISIBLE,screen.dialog.getButton(-2).getVisibility());b[6]=2;screen.display(b);assertTrue(screen.dialog.getButton(-1).isEnabled());assertEquals("Продовжити",screen.dialog.getButton(-1).getText().toString());}
 @Test public void transferDoesNotInventAnEstimate(){byte[]b=status(2,0);FirmwareFile.word(b,9,123456);screen.display(b);String text=screen.label.getText().toString();assertTrue(text.contains("123456"));assertFalse(text.contains("хв"));assertFalse(screen.dialog.getButton(-1).isEnabled());}
 @Test public void closingDoesNotInstallOrResetGame(){MainActivity a=activity.get();a.game.winner=2;a.game.scores[2]=500;screen.dialog.dismiss();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertTrue(screen.closed);assertEquals(2,a.game.winner);assertEquals(500,a.game.scores[2]);assertFalse(screen.installing);}
 @Test public void acceptedRestartDoesNotWaitForBle(){
  screen.expectedRelease=2160015;screen.installing=true;screen.restartAccepted();
  assertTrue(screen.committed);assertFalse(screen.installing);
  assertTrue(screen.dialog.getButton(-2).isEnabled());
  assertEquals("Зрозуміло",screen.dialog.getButton(-2).getText().toString());
  // A command acknowledgement does not prove the new firmware booted.
  assertEquals("Лампа перезапускається.\nКоли зв’язок відновиться, покажемо встановлену версію.",
      screen.label.getText().toString());
  screen.refresh();assertTrue(screen.dialog.getButton(-2).isEnabled());
 }
 @Test public void lostRestartAckIsClosableAndNotSuccess(){
  screen.commitSent=true;screen.showUnconfirmedRestart();
  assertFalse(screen.committed);assertTrue(screen.dialog.getButton(-2).isEnabled());
  assertTrue(screen.label.getText().toString().contains("не підтверджено"));
 }
 @Test public void hiddenPreparationCanReportProgressWithoutDialog(){
  LocalWifiUpdater u=new LocalWifiUpdater(activity.get(),2);
  u.quiet=true;u.stage(28,"Тест");u.stage(90,"Тест");
  assertEquals(90,u.percent);assertNull(u.dialog);assertNull(u.label);
 }
 @Test public void appOfferDoesNotRequireControllerConnection()throws Exception{
  MainActivity h=activity.get();
  org.json.JSONObject item=new org.json.JSONObject();
  item.put("schema",1);item.put("package",LegacyBrainRing.CURRENT_PACKAGE);item.put("versionCode",999);item.put("versionName","0.2.16");item.put("path","/bootstrap/BrainRing_0.2.16_Android999.apk");item.put("sha256",new String(new char[64]).replace((char)0,'0'));
  h.otaNotice.afterFirmware=AppUpdateCatalog.parse(item.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
  h.mini.ready=false;screen.restartAccepted();
  assertNotNull(h.otaNotice.readyApp);assertTrue(screen.committed);
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertNotNull(h.otaNotice.notice);assertTrue(h.otaNotice.notice.isShowing());
  h.otaNotice.notice.dismiss();
 }
 @Test public void localFlowWaitsOnlyForFlashReadiness() throws Exception {
  LocalWifiUpdater u=new LocalWifiUpdater(activity.get(),1);
  java.util.concurrent.FutureTask<Boolean> f=new java.util.concurrent.FutureTask<>(()->u.awaitFlashReady());
  new Thread(f).start();assertFalse(f.isDone());
  u.flashProgress(0);assertTrue(f.get(2,java.util.concurrent.TimeUnit.SECONDS));
  assertTrue(u.awaitFlashReady());
  u.flashProgress(4096);u.flashProgress(0);assertEquals(4096,u.acknowledgedBytes);
  u.closed=true;assertFalse(u.awaitFlashReady());
 }

 @Test public void tcpReadyAndResultAreSeparate()throws Exception{
  assertEquals(0,LocalWifiUpdater.tcpResponse(new java.io.ByteArrayInputStream(new byte[]{(byte)0xa5,0}),0xa5));
  assertEquals(0,LocalWifiUpdater.tcpResponse(new java.io.ByteArrayInputStream(new byte[]{(byte)0xa6,0}),0xa6));
  assertEquals(26,LocalWifiUpdater.tcpResponse(new java.io.ByteArrayInputStream(new byte[]{(byte)0xa6,26}),0xa5));
  try{LocalWifiUpdater.tcpResponse(new java.io.ByteArrayInputStream(new byte[]{(byte)0xa5,0}),0xa6);fail("ready is not verified");}catch(java.io.IOException expected){}
 }
 @Test public void lostBluetoothDoesNotCloseStartedTransfer(){
  screen.closeOperation();screen.dialog.dismiss();
  MainActivity h=activity.get();LocalWifiUpdater u=new LocalWifiUpdater(h,2);
  assertTrue(u.register());u.started=true;h.mini.userDetached=false;
  u.recoverBle("test disconnect");
  assertFalse(u.closed);assertSame(u,LocalWifiUpdater.get(h));assertTrue(u.stageText.contains("Wi-Fi"));
  u.tcpFinished();assertTrue(u.closed);assertFalse((LocalWifiUpdater.get(h)!=null));
 }
 @Test public void affectedLampsUseTheirSlotSwitch(){
  assertFalse(ManagedUpdateScreen.dropsActivation(2160062));assertTrue(ManagedUpdateScreen.dropsActivation(2160063));
  assertTrue(ManagedUpdateScreen.dropsActivation(2160070));assertFalse(ManagedUpdateScreen.dropsActivation(2160072));
  assertFalse(ManagedUpdateScreen.dropsActivation(0));
 }
 @Test public void restartReportsTheVersionThatCameBack(){
  MainActivity h=activity.get();
  android.bluetooth.BluetoothDevice device=android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice("02:00:00:00:00:01");
  android.bluetooth.BluetoothGatt before=org.robolectric.shadows.ShadowBluetoothGatt.newInstance(device),after=org.robolectric.shadows.ShadowBluetoothGatt.newInstance(device);
  h.mini.retryDevice=device;h.mini.firmwareVersion="BrainRing_Arena_0.7.20_OTA2_LOCAL_2160070";h.mini.gatt=before;
  h.otaNotice.firmwareRestartIssued(2160072);
  h.otaNotice.reportRestart(before);assertTrue("the old link proves nothing",h.otaNotice.restartIssued);
  h.otaNotice.reportRestart(after);
  assertFalse(h.otaNotice.restartIssued);assertTrue(h.otaNotice.preparationMessage.contains("2160070"));
  h.otaNotice.preparationMessage="";h.mini.gatt=before;h.otaNotice.firmwareRestartIssued(2160072);
  h.mini.firmwareVersion="BrainRing_Arena_0.7.30_OTA2_LOCAL_2160072";h.otaNotice.reportRestart(after);
  assertFalse(h.otaNotice.restartIssued);assertEquals("",h.otaNotice.preparationMessage);
  h.mini.gatt=null;h.mini.retryDevice=null;
 }
}
