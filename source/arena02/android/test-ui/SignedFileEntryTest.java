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

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class SignedFileEntryTest {
  ActivityController<MainActivity> controller; MainActivity a; SoftwareUpdateScreen screen;
  @Before public void setup() {
    controller=Robolectric.buildActivity(MainActivity.class).setup(); a=controller.get(); a.otaNotice.stop();
    OtaCommandJournalTest.connect(a); a.mini.commands.clear();
    screen=new SoftwareUpdateScreen(a); screen.open(false);
  }
  @After public void cleanup() {
    SignedFirmwareUploader uploader=SignedFirmwareUploader.get(a); if(uploader!=null)uploader.finish(null);
    screen.close(); a.finish(); controller.pause().stop().destroy();
  }
  void openPicker() {
    screen.advanced.performClick();
    View entry=ActivitySmokeTest.findText(screen.dialog.getWindow().getDecorView(),"Передати підписаний файл .brota");
    assertNotNull(entry); assertTrue(entry.performClick());
    AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog(); assertTrue(confirm.isShowing());
    confirm.getButton(-1).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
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
      a.mini.firmwareVersion=version; screen.signedFile();
      assertNull(SignedFirmwareUploader.get(a)); assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
      assertTrue(ShadowToast.getTextOfLatestToast().contains(version.equals("unknown")?"не підтверджено":"USB"));
      assertTrue(screen.dialog.isShowing());
    }
  }
  @Test public void changedControllerCannotUseAnOldFileConfirmation() {
    screen.signedFile(); AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
    a.mini.firmwareVersion="OTA2_LOCAL_2160040"; confirm.getButton(-1).performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    assertNull(SignedFirmwareUploader.get(a)); assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
    assertTrue(ShadowToast.getTextOfLatestToast().contains("Контролер змінився"));
  }
  @Test public void answeringOrBusyControllerDoesNotBeginFileTransfer() {
    a.game.phase=Game.WON; a.game.winner=0; screen.signedFile();
    assertNull(SignedFirmwareUploader.get(a)); assertTrue(ShadowToast.getTextOfLatestToast().contains("Завершіть питання"));
    a.game.phase=Game.READING; SignedFirmwareUploader current=new SignedFirmwareUploader(a); assertTrue(current.register());
    screen.signedFile(); assertSame(current,SignedFirmwareUploader.get(a));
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
}
