package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import android.app.AlertDialog;import android.os.Looper;import android.content.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class DebugJournalTest {
 @Test public void boundedJournalAndCopy(){ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();try{for(int i=0;i<300;i++)a.mini.otaDebug("TEST_DIAG="+i+";");
   assertEquals(256,a.mini.otaDebugTrace.size());
   assertFalse(a.mini.diagnostics().contains("TEST_DIAG=0;"));
   assertTrue(a.mini.diagnostics().contains("TEST_DIAG=299;"));
   a.mini.bindDiagnosticPeer(12345,67);
   a.mini.diag(DiagnosticJournal.SEND,8,85,6,0);
   assertTrue(a.mini.diagnostics().contains("STRUCTURED EVENTS BRD1"));
   assertTrue(a.mini.diagnostics().contains(" 12345 15 100 67 0"));
   assertTrue(a.mini.diagnostics().contains(" 8 2 85 6 0"));HostUiPath.openDevices(a);
   assertNotNull(ActivitySmokeTest.findText(a.root,"Діагностика"));
   android.view.View row=ActivitySmokeTest.findText(a.root,"Діагностика");while(!row.isClickable()&&row.getParent() instanceof android.view.View)row=(android.view.View)row.getParent();
   assertTrue(row.performClick());
   Shadows.shadowOf(Looper.getMainLooper()).idle();AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
   assertTrue(d.isShowing());d.getButton(-1).performClick();
   Shadows.shadowOf(Looper.getMainLooper()).idle();ClipboardManager clip=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
   assertTrue(clip.getPrimaryClip().getItemAt(0).getText().toString().contains("TEST_DIAG=299;"));}finally{c.pause().stop().destroy();}}
}
