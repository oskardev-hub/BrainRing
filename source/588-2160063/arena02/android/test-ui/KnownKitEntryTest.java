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

@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35,37})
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

  private void noPractice(android.view.View view) {
    String text=(view instanceof TextView?((TextView)view).getText().toString():"")
        + " " + String.valueOf(view.getContentDescription());
    String key=text.toLowerCase(java.util.Locale.ROOT);
    assertFalse(text,key.contains("тренува") || key.contains("спробувати без лампи"));
    if(view instanceof android.view.ViewGroup) {
      android.view.ViewGroup group=(android.view.ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++)noPractice(group.getChildAt(i));
    }
  }

  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void connectionAndSearchStayFocusedOnTheKitEvenWithSavedPhoneData() throws Exception {
    Game previous=new Game();
    previous.round=13;previous.scores[0]=53;
    assertTrue(a.persistence.saveRules(previous,true,a.now()));
    SharedPreferences saved=a.getSharedPreferences("rehearsal",0);
    java.util.Map<String,?> before=saved.getAll();
    a.build();noPractice(a.root);
    assertNotNull(find("Знайти іншу лампу"));
    allow();
    find("Відновити зв’язок").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    noPractice(a.root);
    find("Скасувати пошук").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    noPractice(a.root);
    assertEquals(KIT,SessionRepository.savedController(a));
    assertEquals(before,saved.getAll());
    assertEquals(53,a.persistence.restore(true,a.now()).scores[0]);
  }

  @Test public void onlyRealGameModesAreOfferedAndNoCommandSent() {
    observeKit(Game.READING);
    Game original=a.game;
    int initial=a.mini.connectionGeneration;
    noPractice(a.root);
    assertNotNull(find("Лише кнопки"));
    assertNotNull(find("Гра з питаннями"));
    find("Продовжити").performClick();
    assertTrue(a.dashboardReady);
    noPractice(a.root);
    a.miniOptions();
    AlertDialog menu=ShadowAlertDialog.getLatestAlertDialog();
    noPractice(menu.getWindow().getDecorView());
    assertNotNull(ActivitySmokeTest.findText(menu.getWindow().getDecorView(),"Знайти іншу лампу"));
    assertNotNull(ActivitySmokeTest.findText(menu.getWindow().getDecorView(),"Від’єднати й забути лампу"));
    menu.dismiss();
    assertTrue(a.mini.connected());
    assertEquals(initial,a.mini.connectionGeneration);
    assertSame(original,a.game);
    assertEquals(38,a.game.round);
    assertEquals(19,a.game.scores[0]);
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void activeRoundDoesNotOfferAnOfflineSwitchOrLoseTheLamp() {
    observeKit(Game.OPEN);
    noPractice(a.root);
    find("Продовжити").performClick();
    noPractice(a.root);
    a.gameActions.performClick();
    AlertDialog actions=ShadowAlertDialog.getLatestAlertDialog();
    android.widget.ListView items=actions.getListView();
    for(int i=0;i<items.getCount();i++)
      assertFalse(items.getItemAtPosition(i).toString().toLowerCase(java.util.Locale.ROOT).contains("тренува"));
    actions.dismiss();
    assertTrue(a.mini.connected());
    assertFalse(a.localMode);
    assertEquals(Game.OPEN,a.game.phase);
    assertEquals(19,a.game.scores[0]);
    assertEquals(38,a.game.round);
    assertTrue(a.mini.commands.isEmpty());
  }

  @Test public void manualSearchForSavedLampRemainsCancellableAfterFortySeconds() {
    allow();
    find("Відновити зв’язок").performClick();
    a.recoverKnownController();
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(40,TimeUnit.SECONDS);
    assertTrue(a.mini.active());
    assertEquals(KIT,a.mini.reconnectAddress());
    find("Скасувати пошук").performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(a.mini.active());
    assertEquals(KIT,prefs.getString("controllerAddress",""));
    assertTrue(find("Знайти іншу лампу").isEnabled());
    assertTrue(find("Відновити зв’язок").isEnabled());
  }

  private AlertDialog detachFromGame() {
    observeKit(Game.READING);
    // Include the normal ready status, which drives the connection screen rebuild.
    a.mini.status("Лампа на зв’язку");
    find("Продовжити").performClick();
    assertTrue(a.dashboardReady);
    a.gameActions.performClick();
    AlertDialog actions=ShadowAlertDialog.getLatestAlertDialog();
    assertTrue(actions.isShowing());
    android.widget.ListView list=actions.getListView();
    int index=-1;
    for(int i=0;i<list.getCount();i++) if("Від’єднати лампу".contentEquals((CharSequence)list.getItemAtPosition(i))) index=i;
    assertTrue(index>=0);
    list.performItemClick(null,index,index);
    AlertDialog confirmation=ShadowAlertDialog.getLatestAlertDialog();
    assertNotSame(actions,confirmation);
    assertTrue(confirmation.isShowing());
    return confirmation;
  }
  @Test public void gameMenuDisconnectKeepsTheKitAndNeverResetsTheRound() {
    AlertDialog confirmation=detachFromGame();
    confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertFalse(a.mini.connected());
    assertTrue(a.mini.userDetached);
    assertEquals(KIT, SessionRepository.savedController(a));
    assertEquals(19, a.game.scores[0]);
    assertEquals(38, a.game.round);
    assertTrue(a.mini.commands.isEmpty());
    find("Відновити зв’язок").performClick();
    assertEquals(KIT, a.mini.reconnectAddress());
    assertFalse(a.mini.userDetached);
    observeKit(Game.READING, false);
    // The chosen buttons mode resumes directly; there is no second chooser.
    assertFalse(a.gameHub.showing());
    assertTrue(a.dashboardReady);
    assertEquals(38,a.game.round);
    assertEquals(19,a.game.scores[0]);
    assertTrue(a.mini.commands.isEmpty());
  }
  @Test public void gameMenuDisconnectCannotAffectAReplacementKit() {
    AlertDialog confirmation=detachFromGame();
    a.mini.connectionGeneration++;
    a.mini.retryDevice=adapter.getRemoteDevice(OTHER);
    assertTrue(prefs.edit().putString("controllerAddress",OTHER).commit());
    confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertTrue(a.mini.connected());
    assertEquals(OTHER,SessionRepository.savedController(a));
  }

  @Test public void gameMenuCannotDropAnUnacknowledgedAction() {
    AlertDialog confirmation=detachFromGame();
    a.mini.awaitingAck=true;
    confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertTrue(a.mini.connected());
    assertTrue(a.mini.awaitingAck);
    assertEquals(KIT,SessionRepository.savedController(a));
  }
}
