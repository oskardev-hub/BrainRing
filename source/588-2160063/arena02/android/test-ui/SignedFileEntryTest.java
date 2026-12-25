package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.view.View;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class SignedFileEntryTest {
  ActivityController<MainActivity> controller; MainActivity a; SoftwareUpdateScreen screen;
  @Before public void setup() {
    Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()); a=controller.get(); a.otaNotice.stop();
    OtaCommandJournalTest.connect(a); a.mini.commands.clear();
    screen=new SoftwareUpdateScreen(a); screen.open(false);
  }
  @After public void cleanup() {
    SignedFirmwareUploader uploader=SignedFirmwareUploader.get(a); if(uploader!=null)uploader.finish(null);
    LocalWifiUpdater local=LocalWifiUpdater.get(a);if(local!=null)local.finish(null);
    screen.close(); a.finish(); controller.pause().stop().destroy();
  }
  AlertDialog openLamp(){
    View window=screen.dialog.getWindow().getDecorView();
    assertNull(ActivitySmokeTest.findText(window,"З файлу .brota"));
    OperatorUi618Test.tapLabel(window,"Лампа");
    assertNotNull(screen.childDialog);assertTrue(screen.childDialog.isShowing());return screen.childDialog;
  }
  void openPicker() {
    AlertDialog lamp=openLamp();View entry=lamp.getButton(AlertDialog.BUTTON_NEUTRAL);
    assertNotNull(entry);assertTrue(entry.isShown());assertTrue(entry.performClick());
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertFalse(screen.dialog.isShowing());assertNull(a.mini.ota);assertNull(LocalWifiUpdater.get(a));
  }
  @Test public void reachableFileEntryOnlyStartsDocumentSelectionAndCancellationReleasesLane() {
    openPicker();
    org.robolectric.shadows.ShadowActivity.IntentForResult intent=Shadows.shadowOf(a).getNextStartedActivityForResult();
    assertNotNull(intent); assertEquals(SignedFirmwareUploader.PICK,intent.requestCode);
    assertEquals(Intent.ACTION_OPEN_DOCUMENT,intent.intent.getAction()); assertTrue(intent.intent.hasCategory(Intent.CATEGORY_OPENABLE));
    assertNotNull(SignedFirmwareUploader.get(a)); assertTrue(a.mini.commands.isEmpty()); assertNull(a.mini.ota);
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_CANCELED,null);
    assertNull(SignedFirmwareUploader.get(a)); assertFalse(UpdateCoordinator.busy(a)); assertNull(a.mini.ota);
  }
  @Test public void usbBuildAndUnknownChannelRemainExplicitlyUnavailable() {
    for(String version:new String[]{"BrainRing_Arena_0.4.0_ACCESS_USB_2160048","unknown"}) {
      a.mini.firmwareVersion=version;screen.connectionKey=screen.key();screen.render();
      AlertDialog lamp=openLamp();
      assertFalse(lamp.getButton(AlertDialog.BUTTON_NEUTRAL).isShown());
      assertNull(SignedFirmwareUploader.get(a));assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
      assertTrue(SignedFirmwareUploader.fileProblem(a).contains(version.equals("unknown")?"не підтверджено":"USB"));
      lamp.dismiss();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertTrue(screen.dialog.isShowing());
    }
  }
  @Test public void staleLampCardCannotOpenDocumentPicker(){
    AlertDialog lamp=openLamp();a.mini.connectionGeneration++;
    assertTrue(lamp.getButton(AlertDialog.BUTTON_NEUTRAL).performClick());Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertNull(SignedFirmwareUploader.get(a));assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
    assertTrue(screen.dialog.isShowing());assertTrue(ShadowToast.getTextOfLatestToast().contains("Лампа змінилася"));
  }
  @Test public void changedControllerRejectsPickerResultBeforeReading() {
    openPicker();SignedFirmwareUploader uploader=SignedFirmwareUploader.get(a);assertNotNull(uploader);
    a.mini.firmwareVersion="OTA2_LOCAL_2160040";
    Uri old=Uri.parse("content://previous-controller/package.brota");
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_OK,new Intent().setData(old));
    assertNull("do not open a document for a different lamp",uploader.loader);
    assertTrue(uploader.closed);assertNull(SignedFirmwareUploader.get(a));assertNull(a.mini.ota);
    assertTrue(a.otaNotice.preparationMessage.contains("Лампа змінилася"));
  }
  @Test public void answeringOrBusyControllerDoesNotBeginFileTransfer() {
    a.game.phase=Game.WON;a.game.winner=0;
    openLamp().getButton(AlertDialog.BUTTON_NEUTRAL).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertNull("the host is asked before an open question is closed",SignedFirmwareUploader.get(a));
    AlertDialog ask=ShadowAlertDialog.getLatestAlertDialog();assertEquals("Завершити гру?",Shadows.shadowOf(ask).getTitle().toString());ask.dismiss();
    a.game.phase=Game.READING;AlertDialog lamp=openLamp();
    SignedFirmwareUploader current=new SignedFirmwareUploader(a);assertTrue(current.register());
    lamp.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertSame(current,SignedFirmwareUploader.get(a));
    assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult()); current.finish(null);
  }
  @Test public void malformedFileNeverAcquiresBluetoothWriteLane() throws Exception {
    openPicker(); File file=new File(a.getCacheDir(),"invalid.brota");
    try(FileOutputStream out=new FileOutputStream(file)){out.write(new byte[300]);}
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_OK,new Intent().setData(Uri.fromFile(file)));
    RehearsalScreenTest.await(()->SignedFirmwareUploader.get(a)==null);
    assertTrue(a.mini.commands.isEmpty()); assertNull(a.mini.ota); assertFalse(UpdateCoordinator.busy(a));
  }
  @Test public void pickerResultAfterRetiredOperationAsksForReselection() {
    openPicker(); SignedFirmwareUploader.get(a).finish(null);
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_OK,new Intent().setData(Uri.parse("content://expired/package")));
    assertTrue(ShadowToast.getTextOfLatestToast().contains("Виберіть пакет знову"));
    assertNull(a.mini.ota); assertFalse(UpdateCoordinator.busy(a));
  }
  static final class SlowDocument extends java.io.InputStream {
    final java.util.concurrent.CountDownLatch entered=new java.util.concurrent.CountDownLatch(1),closed=new java.util.concurrent.CountDownLatch(1);
    @Override public int read()throws java.io.IOException {
      entered.countDown();try{closed.await();}catch(InterruptedException e){Thread.currentThread().interrupt();throw new java.io.InterruptedIOException();}return -1;
    }
    @Override public void close(){closed.countDown();}
  }
  SignedFirmwareUploader slowDocument(SlowDocument input)throws Exception {
    openPicker();SignedFirmwareUploader uploader=SignedFirmwareUploader.get(a);assertNotNull(uploader);
    Uri uri=Uri.parse("content://signed-package-provider/slow");
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerInputStream(uri,input);
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_OK,new Intent().setData(uri));
    assertTrue(input.entered.await(2,java.util.concurrent.TimeUnit.SECONDS));return uploader;
  }
  @Test public void slowDocumentCanBeCancelledWithoutBleOrLateCandidate()throws Exception {
    SlowDocument input=new SlowDocument();SignedFirmwareUploader uploader=slowDocument(input);
    AlertDialog progress=ShadowAlertDialog.getLatestAlertDialog();assertTrue(progress.isShowing());
    progress.getButton(-2).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue(uploader.closed);assertNull(SignedFirmwareUploader.get(a));assertFalse(UpdateCoordinator.busy(a));
    assertTrue(input.closed.await(2,java.util.concurrent.TimeUnit.SECONDS));uploader.loader.join(2000);
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertNull(uploader.file);assertNull(a.mini.ota);assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void slowDocumentDeadlineReleasesOperationWithoutBle()throws Exception {
    SlowDocument input=new SlowDocument();SignedFirmwareUploader uploader=slowDocument(input);
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(20,java.util.concurrent.TimeUnit.SECONDS);
    assertTrue(uploader.closed);assertFalse(UpdateCoordinator.busy(a));assertNull(a.mini.ota);
    assertTrue(a.otaNotice.preparationMessage.contains("Файл не відповів вчасно"));
    assertTrue(input.closed.await(2,java.util.concurrent.TimeUnit.SECONDS));
  }
  SignedFirmwareUploader verifiedDocument()throws Exception {
    openPicker();SignedFirmwareUploader uploader=SignedFirmwareUploader.get(a);assertNotNull(uploader);
    Uri uri=Uri.parse("content://signed-package-provider/official.brota");
    Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerInputStream(uri,new java.io.ByteArrayInputStream(PublicUpdateFixtures.signedPackage()));
    a.onActivityResult(SignedFirmwareUploader.PICK,Activity.RESULT_OK,new Intent().setData(uri));
    RehearsalScreenTest.await(()->uploader.file!=null||uploader.closed);assertNotNull(uploader.file);return uploader;
  }
  @Test public void verifiedFileUsesLocalWifiStagingInsteadOfRetiredBleImageCommands()throws Exception {
    SignedFirmwareUploader uploader=verifiedDocument();SignedFirmwareFile selected=uploader.file;
    uploader.dialog.getButton(-1).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue(uploader.closed);assertNull(SignedFirmwareUploader.get(a));
    LocalWifiUpdater local=LocalWifiUpdater.get(a);assertNotNull(local);assertTrue(local.importedFile);assertSame(selected,local.file);
    assertEquals(1,local.role);assertEquals(OtaCommandJournalTest.TARGET,local.recoveryRelease);
    OtaCommandJournalTest.respond(a,16,3,0,0);OtaCommandJournalTest.respond(a,17,3,0,0);
    assertTrue(local.confirmed);assertTrue(local.permissionPending);assertNull(a.mini.ota);
    assertNull(local.network);assertFalse(local.ownsMetadata);assertFalse(local.handingOffFirmware);
    // An imported file has not authorized either installation or activation.
    assertNull(ManagedUpdateScreen.get(a));assertFalse(a.otaNotice.prepared(OtaCommandJournalTest.TARGET));
  }
  @Test public void changedConnectionCannotStartVerifiedFileFromOldConfirmation()throws Exception {
    SignedFirmwareUploader uploader=verifiedDocument();a.mini.firmwareVersion="OTA2_LOCAL_2160040";
    uploader.dialog.getButton(-1).performClick();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertTrue(uploader.closed);assertNull(LocalWifiUpdater.get(a));assertNull(a.mini.ota);
    assertTrue(a.otaNotice.preparationMessage.contains("Лампа змінилася"));
  }
  @Test public void preparedImportedFileRemainsReachableWithoutFirmwareCatalogueOrAutomaticActivation()throws Exception {
    SignedFirmwareFile file=OtaCommandJournalTest.signedFixture();int release=SignedFirmwareFile.word(file.envelope,12);
    LocalWifiUpdater local=new LocalWifiUpdater(a,1,release);local.importedFile=true;local.file=file;assertTrue(local.register());
    local.handingOffFirmware=true;local.finish(null);
    assertTrue(a.otaNotice.prepared(release));assertNull(ManagedUpdateScreen.get(a));assertNull(a.mini.ota);
    screen.mode=SoftwareUpdateScreen.ERROR;screen.render();
    assertEquals("Прошивка готова до встановлення",screen.status.getText().toString());
    assertEquals("Перевірити застосунок",screen.primary.getText().toString());
    // Catalog verification remains required. The successful file transfer
    // itself neither weakens this gate nor sends an activation command.
    a.otaNotice.appCatalogueChecked=true;screen.render();
    assertEquals("Встановити та перезапустити",screen.primary.getText().toString());
    assertNull(ManagedUpdateScreen.get(a));assertNull(a.mini.ota);
  }
}
