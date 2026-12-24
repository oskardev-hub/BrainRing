package com.quizbuzzer.kolyademo;

import android.view.View;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Interaction623Test {
  private MainActivity a;
  private ActivityController<MainActivity> c;
  private final DesignPreviewTest camera=new DesignPreviewTest();
  @org.junit.Before public void open(){
    c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=c.get();a.otaNotice.stop();
    android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
  }
  @org.junit.After public void close(){c.pause().stop().destroy();}
  private void local(){
    a.localMode=true;a.game=new Game();a.game.sound=false;a.game.externalControl=false;
    a.game.newGame();a.game.round=7;a.game.useQueue=true;a.build();
  }
  private void shot(String name) throws Exception{
    camera.capture((View)a.root.getParent(),name,412,915);
  }
  private android.app.AlertDialog last(){
    return org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  }
  private void modal(String name)throws Exception{
    android.app.AlertDialog dialog=last();
    assertTrue(dialog.isShowing());
    camera.capture(dialog.getWindow().getDecorView(),name,388,ProductDialog.contentHeight(dialog));
  }
  private void tap(String title){
    View v=ActivitySmokeTest.findText(a.root,title);
    assertNotNull(title,v);
    while(!v.isClickable())v=(View)v.getParent();
    assertTrue(v.performClick());
  }
  /** The lamp drops while its tools are still on screen; without a lamp they are not offered at all. */
  private void lampLostOnTools(){
    a.mini.ready=true;a.selectTab(3);idle();a.mini.ready=false;
  }
  @Test public void automaticToolIsOptional()throws Exception{
    org.robolectric.Shadows.shadowOf(a.getApplication()).grantPermissions("android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT");
    org.robolectric.Shadows.shadowOf(android.bluetooth.BluetoothAdapter.getDefaultAdapter()).setEnabled(true);
    lampLostOnTools();shot("tools");
    tap("Світло гри");
    android.app.AlertDialog first=last();
    tap("Світло гри");assertSame(first,last());
    modal("connect-tool");
    assertEquals(2,a.page);
    assertFalse(a.mini.active());
    first.getButton(-2).performClick();idle();
    assertFalse(first.isShowing());assertEquals("",a.linkTarget);
    tap("Кнопки команд і ведучого");
    View connect=ActivitySmokeTest.findText(last().getWindow().getDecorView(),"Підключити лампу");
    assertTrue(connect.performClick());idle();
    assertEquals(0,a.page);
    assertEquals("Кнопки команд і ведучого",a.linkTarget);
    a.selectTab(1);assertEquals("",a.linkTarget);
  }
  // Model a device that waits for user input. The default framework fixture
  // can return an empty response synchronously when a prompt is already open.
  @Implements(android.app.Activity.class)
  public static class DeferredPermission extends org.robolectric.shadows.ShadowActivity {
    int requested;
    @Implementation public void requestPermissions(String[] permissions,int code){requested=code;}
  }
  @Test @Config(shadows=DeferredPermission.class)
  public void permissionRefusalClearsDestinationAndCaption()throws Exception{
    org.robolectric.Shadows.shadowOf(a.getApplication()).denyPermissions(
        "android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT");
    lampLostOnTools();tap("Світло гри");
    ActivitySmokeTest.findText(last().getWindow().getDecorView(),"Підключити лампу").performClick();
    DeferredPermission prompt=org.robolectric.shadow.api.Shadow.extract(a);
    assertEquals(81,prompt.requested);
    assertEquals("Світло гри",a.linkTarget);
    View intent=ActivitySmokeTest.findText(a.root,"Після підключення · Світло гри");
    assertNotNull(intent);
    a.onRequestPermissionsResult(81,new String[]{"android.permission.BLUETOOTH_SCAN"},new int[]{-1});
    assertEquals("",a.linkTarget);assertFalse(intent.isShown());assertFalse(a.mini.active());
  }
  private void idle(){
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  }
  @Test public void singleSelectionAndStaleQuestion()throws Exception{
    local();shot("before-menu");a.gameActions.performClick();
    android.app.AlertDialog first=last();
    modal("game-menu");
    a.gameActions.performClick();assertSame(first,last());
    android.widget.ListView list=first.getListView();
    int index=-1;
    for(int i=0;i<list.getCount();i++)if("Завершити гру".equals(list.getItemAtPosition(i)))index=i;
    assertTrue(index>=0);
    list.performItemClick(null,index,index);
    android.app.AlertDialog confirm=last();assertNotSame(first,confirm);
    list.performItemClick(null,index,index);assertSame(confirm,last());
    a.game.open(a.now());a.render();
    confirm.getButton(-1).performClick();idle();assertEquals(Game.OPEN,a.game.phase);
  }
  @Test public void staleTimeGestureCannotRewardNextPlayer()throws Exception{
    local();a.primary.performClick();a.tap(0);a.tap(1);
    long now=a.now();
    android.view.MotionEvent down=android.view.MotionEvent.obtain(now,now,0,4,4,0);
    try{a.addTime.dispatchTouchEvent(down);}finally{down.recycle();}
    a.game.wrong(a.now());a.render();assertEquals(1,a.game.winner);
    long before=a.game.answerLeft;
    a.addTime.performClick();assertEquals(before,a.game.answerLeft);
    a.addTime.performClick();assertTrue(a.game.answerLeft>before);
  }
  @Test public void resultAndFixedTargets()throws Exception{
    local();a.primary.performClick();a.tap(0);shot("live");
    int y=position(a.yes);
    a.messages.info("Перевірте команду");shot("action-note");
    assertEquals(y,position(a.yes));
    a.yes.performClick();assertEquals(1,a.game.scores[0]);
    shot("score-action");
    assertNotNull(ActivitySmokeTest.findText(a.root,a.game.names[0]+" · Правильно · +1"));
    a.selectTab(1);
    assertNull(ActivitySmokeTest.findText(a.root,a.game.names[0]+" · Правильно · +1"));
  }
  private int position(View view){int[] xy=new int[2];view.getLocationInWindow(xy);return xy[1];}
  @Test public void invalidFirstFieldThenSave()throws Exception{
    local();a.selectTab(2);shot("rules-default");
    a.ruleInputs[0].setText("1");a.ruleInputs[2].setText("99");
    a.rulesSave.performClick();idle();
    assertNotNull(a.ruleInputs[0].getError());assertTrue(a.ruleInputs[0].hasFocus());
    assertNotEquals(1,a.game.seconds);assertNotEquals(99,a.game.points);
    a.ruleInputs[0].setText("45");a.ruleInputs[2].setText("3");
    a.rulesSave.performClick();idle();
    assertEquals(45,a.game.seconds);assertEquals(3,a.game.points);shot("rules-saved");
    assertNotNull(ActivitySmokeTest.findText(a.root,"Правила збережено на телефоні"));
  }
}
