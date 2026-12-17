package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.SharedPreferences;
import android.os.Looper;
import android.widget.TextView;
import java.util.Collections;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35})
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class KnownKitEntryTest {
  private static final String KIT="AA:BB:CC:DD:EE:FA", OTHER="AA:BB:CC:DD:EE:FB";
  private ActivityController<MainActivity> controller;
  private MainActivity a;
  private SharedPreferences prefs;
  private BluetoothAdapter adapter;

  @Before public void setup() {
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=controller.get();a.otaNotice.stop();
    prefs=a.getSharedPreferences("demo",0);
    assertTrue(prefs.edit().putString("controllerAddress",KIT).putBoolean("rememberController",true).commit());
    adapter=BluetoothAdapter.getDefaultAdapter();
    Shadows.shadowOf(adapter).setEnabled(true);
    a.build();
  }
  @After public void stop() {
    a.mini.detachByUser();
    controller.pause().stop().destroy();
  }
  private void allow() {
    Shadows.shadowOf(a.getApplication()).grantPermissions("android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT","android.permission.ACCESS_FINE_LOCATION");
  }
  private TextView find(String label) {
    TextView button=ActivitySmokeTest.findText(a.root,label);
    assertNotNull(label,button);
    return button;
  }
  @Test public void coldEntryTargetsTheSavedKitOnlyAndCanRetryAfterCancelling() {
    allow();
    find("Відновити зв’язок").performClick();
    assertEquals(KIT,a.mini.reconnectAddress());
    assertFalse(a.mini.userDetached);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    find("Скасувати пошук").performClick();
    assertFalse(a.mini.active());
    assertEquals(KIT,prefs.getString("controllerAddress",""));
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    find("Відновити зв’язок").performClick();
    assertEquals(KIT,a.mini.reconnectAddress());
    assertFalse(a.mini.userDetached);
  }
  @Test public void staleShortcutCannotChangeItsTarget() {
    allow();
    TextView old=find("Відновити зв’язок");
    assertTrue(prefs.edit().putString("controllerAddress",OTHER).commit());
    old.performClick();
    assertFalse(a.mini.active());
    assertNull(a.mini.reconnectAddress());
    assertEquals(OTHER,prefs.getString("controllerAddress",""));
  }
  @Test public void evenASingleUnknownLampRequiresAnExplicitChoice() {
    allow();
    BluetoothDevice replacement=adapter.getRemoteDevice(OTHER);
    a.mini.listener.devices(Collections.singletonList(replacement));
    assertFalse("Never auto-join a sole nearby lamp with a different identity",a.mini.active());
    AlertDialog picker=ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(picker);
    assertTrue(picker.isShowing());
    assertEquals(1,picker.getListView().getCount());
    picker.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(a.mini.active());
    assertEquals(KIT,prefs.getString("controllerAddress",""));
  }
  @Test public void cannotReplaceAnApprovedKitWhenReturningFromPermissionPrompt() {
    Shadows.shadowOf(a.getApplication()).denyPermissions("android.permission.BLUETOOTH_SCAN",
        "android.permission.BLUETOOTH_CONNECT","android.permission.ACCESS_FINE_LOCATION");
    find("Відновити зв’язок").performClick();
    assertFalse(a.mini.active());
    assertTrue(prefs.edit().putString("controllerAddress",OTHER).commit());
    allow();
    a.onRequestPermissionsResult(81,new String[]{"android.permission.BLUETOOTH_SCAN"},new int[]{0});
    assertFalse(a.mini.active());
    assertEquals(OTHER,prefs.getString("controllerAddress",""));
  }
  @Test public void returningFromTheSystemPromptRetriesOnlyTheDisplayedKit() {
    allow();
    Shadows.shadowOf(adapter).setEnabled(false);
    find("Відновити зв’язок").performClick();
    assertFalse(a.mini.active());
    Shadows.shadowOf(adapter).setEnabled(true);
    a.onActivityResult(82,android.app.Activity.RESULT_OK,null);
    assertEquals(KIT,a.mini.reconnectAddress());
    assertTrue(a.mini.active());
  }

  @Test public void anOldOptionsDialogCannotForgetANewController() {
    allow();
    a.mini.physicalConnected=a.mini.ready=true;
    a.mini.retryDevice=adapter.getRemoteDevice(KIT);
    a.miniOptions();
    AlertDialog old=ShadowAlertDialog.getLatestAlertDialog();
    TextView forget=ActivitySmokeTest.findText(old.getWindow().getDecorView(),"Від’єднати й забути лампу");
    assertNotNull(forget);
    a.mini.connectionGeneration++;
    a.mini.retryDevice=adapter.getRemoteDevice(OTHER);
    assertTrue(prefs.edit().putString("controllerAddress",OTHER).commit());
    forget.performClick();
    assertTrue(a.mini.connected());
    assertTrue(prefs.getBoolean("rememberController",false));
    assertEquals(OTHER,prefs.getString("controllerAddress",""));
  }

  @Test public void theHostCanExplicitlyForgetTheDisplayedController() {
    allow();
    a.mini.physicalConnected=a.mini.ready=true;
    a.mini.retryDevice=adapter.getRemoteDevice(KIT);
    a.miniOptions();
    AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    TextView forget=ActivitySmokeTest.findText(dialog.getWindow().getDecorView(),"Від’єднати й забути лампу");
    assertNotNull(forget);
    forget.performClick();
    assertFalse(a.mini.connected());
    assertFalse(prefs.getBoolean("rememberController",false));
    assertFalse(prefs.contains("controllerAddress"));
  }

  private void observeKit(int phase) { observeKit(phase,true); }
  private void observeKit(int phase,boolean seedGame) {
    allow();
    a.mini.retryDevice=adapter.getRemoteDevice(KIT);
    a.mini.ready=a.mini.physicalConnected=true;
    a.remoteMode=a.game.externalControl=true;
    int[] board={phase,0,9,10,0,0,12,1,100,255,255,255,255,1,15,0,0,824,38};
    a.mini.boardSnapshot=board;
    a.mini.listener.snapshot(board);
    if (seedGame) {
      a.game.scores[0]=19;
      a.gameHub.backToChooser();
      a.mini.commands.clear();
    } else {
      a.build();
    }
  }
  private AlertDialog practicePrompt() {
    find("Тренування без лампи").performClick();
    AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(dialog);
    assertTrue(dialog.isShowing());
    return dialog;
  }
  @Test public void connectedHostCanDeclineOrPracticeThenReturnToTheSameKit() throws Exception {
    observeKit(Game.READING);
    Game real=a.game;
    int initial=a.mini.connectionGeneration;
    AlertDialog consent=practicePrompt();
    assertEquals("Залишитися в грі",consent.getButton(AlertDialog.BUTTON_NEGATIVE).getText().toString());
    consent.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
    assertTrue(a.mini.connected());
    assertEquals(initial,a.mini.connectionGeneration);
    assertSame(real,a.game);
    assertEquals(19,real.scores[0]);
    assertTrue(a.mini.commands.isEmpty());
    practicePrompt().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    RehearsalScreenTest.await(()->a.localMode);
    assertFalse(a.mini.connected());
    assertSame(real,a.localBackup);
    assertNotSame(real,a.game);
    assertEquals(0,a.game.scores[0]);
    assertEquals(19,real.scores[0]);
    assertEquals(38,real.round);
    a.game.adjustScore(0,2,a.now());
    a.headerBadge.performClick();
    assertFalse(a.localMode);
    assertSame(real,a.game);
    assertEquals(38,a.game.round);
    assertEquals(19,a.game.scores[0]);
    assertTrue(a.mini.commands.isEmpty());
    assertEquals(KIT,prefs.getString("controllerAddress",""));
    assertTrue(prefs.getBoolean("rememberController",false));
    assertNotNull(find("Продовжити тренування"));
    find("Відновити зв’язок").performClick();
    assertEquals(KIT,a.mini.reconnectAddress());
    assertFalse(a.mini.userDetached);
    // Return only the lamp's frame: do not reseed scores or force the chooser.
    assertEquals(19,a.game.scores[0]);
    observeKit(Game.READING,false);
    find("Продовжити").performClick();
    assertTrue(a.dashboardReady);
    assertEquals(38,a.game.round);
    assertEquals(19,a.game.scores[0]);
    assertTrue(a.mini.commands.isEmpty());
    assertEquals(2,a.persistence.restore(true,a.now()).scores[0]);
  }
  @Test public void activeRoundAndLatePhaseChangeNeverDisconnectForPractice() {
    observeKit(Game.READING);
    AlertDialog stale=practicePrompt();
    int generation=a.mini.connectionGeneration;
    int[] board=a.mini.boardSnapshot.clone();
    board[0]=Game.OPEN;
    a.mini.boardSnapshot=board;
    a.mini.listener.snapshot(board);
    stale.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    assertTrue(a.mini.connected());
    assertFalse(a.localMode);
    assertEquals(generation,a.mini.connectionGeneration);
    assertEquals(Game.OPEN,a.game.phase);
    AlertDialog active=practicePrompt();
    assertNull(ActivitySmokeTest.findText(active.getWindow().getDecorView(),"Почати тренування"));
    assertNotNull(ActivitySmokeTest.findText(active.getWindow().getDecorView(),"Залишитися в грі"));
    active.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
    assertTrue(a.mini.connected());
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void successfulPracticeConsentCannotOutliveAGeneration() {
    observeKit(Game.READING);
    AlertDialog stale=practicePrompt();
    a.mini.connectionGeneration++;
    stale.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    assertTrue(a.mini.connected());
    assertFalse(a.localMode);
    assertEquals(19,a.game.scores[0]);
  }

  @Test public void aMissingSavedLampOffersRecoveryInsteadOfAnEndlessInitialSearch() {
    allow();
    find("Відновити зв’язок").performClick();
    a.recoverKnownController();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(40,TimeUnit.SECONDS);
    assertFalse(a.mini.active());
    assertEquals(KIT,prefs.getString("controllerAddress",""));
    assertTrue(find("Знайти іншу лампу").isEnabled());
    assertTrue(find("Відновити зв’язок").isEnabled());
  }
}
