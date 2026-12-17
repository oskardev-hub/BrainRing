package com.quizbuzzer.kolyademo;

import android.app.Dialog;
import android.os.Looper;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.TextView;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class HostAccessibilityTest {
  private ActivityController<MainActivity> activity;
  private MainActivity app;

  @Before public void start() {
    activity=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=activity.get();app.otaNotice.stop();
  }

  @After public void close() {
    Dialog remote=getField(app.remote,"dialog");
    if(remote!=null)remote.dismiss();
    app.remote.backgrounded();
    activity.pause().stop().destroy();
  }

  private TextView queue() {
    app.localMode=true;app.game=new Game();app.game.useQueue=true;app.game.sound=false;
    app.build();app.primary.performClick();app.tap(0);app.tap(1);
    assertEquals(0,app.game.winner);
    assertTrue(app.yes.isShown());
    return app.yes;
  }

  private void keyboard(View view) {
    Object window=callInstanceMethod(view,"getViewRootImpl");
    assertNotNull("View must already be attached to the window",window);
    callInstanceMethod(window,"ensureTouchMode",from(boolean.class,false));
    assertFalse("Keyboard navigation implies non-touch focus",view.isInTouchMode());
  }

  @Test public void actualVerdictNodeHasButtonRoleCurrentTeamAndClickAction() {
    TextView yes=queue();
    AccessibilityNodeInfo node=yes.createAccessibilityNodeInfo();
    assertEquals(Button.class.getName(),String.valueOf(node.getClassName()));
    assertTrue(node.isClickable());assertTrue(node.isEnabled());
    assertTrue(node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK));
    assertTrue(String.valueOf(node.getContentDescription()).contains(app.game.names[0]));
  }

  @Test public void remoteKeepsKeyboardFocusOnAvailablePauseDuringAScoreRefresh() throws Exception {
    View root=StageJourneyTest.console(app);
    // Mount the same real dialog hierarchy on the Activity's attached root.
    // Robolectric does not attach floating test dialogs to a ViewRootImpl.
    ((android.view.ViewGroup)root.getParent()).removeView(root);
    app.setContentView(root);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    JSONObject wire=StageJourneyTest.renderConsole(app,"answer",false,0);
    root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));
    root.layout(0,0,360,800);
    TextView pause=getField(app.remote,"pause");
    assertTrue(pause.isEnabled()&&pause.isShown());
    keyboard(pause);
    assertTrue(pause.requestFocus());assertSame(pause,root.findFocus());
    JSONObject next=new JSONObject(wire.toString()).put("rev",2);
    next.getJSONArray("teams").getJSONObject(0).put("score",10);
    setField(app.remote,"state",next);
    callInstanceMethod(app.remote,"render");
    assertTrue(pause.isEnabled()&&pause.isShown());
    assertSame("unrelated snapshot must not steal Pause keyboard focus",pause,root.findFocus());
  }
}
