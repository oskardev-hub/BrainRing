package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import static org.junit.Assert.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35,shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public final class FactoryResetReceiptLifecycleTest {
  private static CheckBox checkbox(View root) {
    if (root instanceof CheckBox) return (CheckBox) root;
    if (root instanceof ViewGroup) {
      ViewGroup children = (ViewGroup)root;
      for (int i=0;i<children.getChildCount();i++) {
        CheckBox box = checkbox(children.getChildAt(i));
        if (box != null) return box;
      }
    }
    return null;
  }

  @Test public void confirmedResetKeepsExclusiveAckLaneWhenActivityIsRecreated() {
    runResetRecreation(false);
  }

  @Test public void refusedResetRehydratesRecreatedActivity() {
    runResetRecreation(true);
  }

  private static void runResetRecreation(boolean refused) {
    ActivityController<MainActivity> first = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    MainActivity a = first.get();
    a.otaNotice.stop();
    OtaCommandJournalTest.connect(a); // simulated BluetoothGatt only, no physical device
    a.mini.newest=a.mini.newColors=a.mini.newEffects=a.mini.newRules=a.mini.newLamp=null;
    a.mini.busy=false;a.mini.awaitingAck=false;a.mini.commands.clear();
    assertFalse("fixture begins with an idle firmware lane",a.mini.pendingChanges());
    FactoryResetScreen.show(a);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(prompt);
    CheckBox consent=checkbox(prompt.getWindow().getDecorView());
    assertNotNull(consent);consent.setChecked(true);
    assertTrue("consent enables the reset button",prompt.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
    prompt.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    assertNotNull("reset probe starts: "+org.robolectric.shadows.ShadowToast.getTextOfLatestToast(),a.mini.ota);
    OtaCommandJournalTest.respond(a,16,0,0,0);
    FirmwareBleLink lane=a.mini.ota;
    assertNotNull(lane);
    assertEquals(FirmwareAck.FACTORY_RESET,lane.sent[1]&255);
    SharedPreferences receipt=a.getSharedPreferences("lamp-reset",0);
    String operation=receipt.getString("id","");
    assertFalse("pending receipt is saved before the fake reset write",operation.isEmpty());
    Bundle saved=new Bundle();
    first.saveInstanceState(saved).pause().stop().destroy();
    assertTrue("destroying the old prompt must not cancel a submitted reset ACK",lane.active);
    ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume());
    MainActivity b=second.get();
    try{
      b.otaNotice.stop();
      assertSame("new screen retains the original process lane",lane,b.mini.ota);
      assertTrue("fixture connected before the reset result", b.mini.ready);
      if (refused) {
        byte[] reply=OtaCommandJournalTest.status(0,0,0);
        reply[4]=12;
        OtaCommandJournalTest.respondFrame(b,FirmwareAck.FACTORY_RESET,reply);
        assertTrue(receipt.getString("message","").contains("зайнята"));
        assertSame(lane.session,b.mini.gatt);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse("refusal must request full rehydration after retained resume",b.mini.ready);
      } else {
        OtaCommandJournalTest.respond(b,FirmwareAck.FACTORY_RESET,0,0,0xfa);
        assertTrue(receipt.getString("message","").contains("прийняла команду"));
      }
      assertEquals(operation,receipt.getString("id",""));
    }finally{second.pause().stop().destroy();}
  }
}
