package com.quizbuzzer.kolyademo;

import android.app.Dialog;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.TextView;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

/** Uses true Android key dispatch on focused production Views. The lamp
 * snapshots are controlled here; no transport can leave the test process. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class VerdictKeyScopeTest {
  private ActivityController<MainActivity> activity;
  private MainActivity app;
  private ArenaOperatorLan.Route route;
  private final AtomicInteger transport=new AtomicInteger();

  @Before public void start() {
    activity=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=activity.get();app.otaNotice.stop();
    route=ArenaOperatorLan.route;
    ArenaOperatorLan.route=address->{transport.incrementAndGet();throw new IOException("unexpected test transport");};
  }
  @After public void close() {
    Dialog remote=getField(app.remote,"dialog");
    if(remote!=null)remote.dismiss();
    app.remote.backgrounded();
    ArenaOperatorLan.route=route;
    activity.pause().stop().destroy();
  }
  private static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}

  private void queue() {
    app.localMode=true;app.game=new Game();app.game.useQueue=true;app.game.sound=false;
    app.build();app.primary.performClick();app.tap(0);app.tap(1);
    assertEquals(0,app.game.winner);
    assertTrue(app.yes.isShown()&&app.no.isShown());
  }

  private void focus(View view) {
    Object window=callInstanceMethod(view,"getViewRootImpl");
    assertNotNull("View must already be attached",window);
    callInstanceMethod(window,"ensureTouchMode",from(boolean.class,false));
    assertFalse("Keyboard navigation implies non-touch focus",view.isInTouchMode());
    assertTrue("Keyboard can focus the control",view.requestFocus());
  }

  private boolean key(View target,long down,int action,int code,int repeat,int flags) {
    KeyEvent event=new KeyEvent(down,SystemClock.uptimeMillis(),action,code,repeat,0,0,0,flags);
    boolean result=target.dispatchKeyEvent(event);idle();return result;
  }
  private long down(View v,int code) {
    long at=SystemClock.uptimeMillis();
    assertTrue(key(v,at,KeyEvent.ACTION_DOWN,code,0,0));
    assertTrue(v.isPressed());return at;
  }
  private boolean up(View v,long at,int code) {return key(v,at,KeyEvent.ACTION_UP,code,0,0);}

  private void staleQueue(boolean correct) {
    queue();
    TextView button=correct?app.yes:app.no;
    int code=correct?KeyEvent.KEYCODE_DPAD_CENTER:KeyEvent.KEYCODE_ENTER;
    focus(button);long at=down(button,code);
    app.game.wrong(app.now());app.render();
    assertSame(button,correct?app.yes:app.no);
    assertEquals(1,app.game.winner);assertTrue(button.hasFocus());
    up(button,at,code);
    assertFalse(button.isPressed());
    assertEquals("A held verdict cannot score the next team",0,app.game.scores[1]);
    assertEquals("A held verdict cannot dismiss the next answering team",Game.WON,app.game.phase);
    assertFalse(app.game.resolved);assertEquals(1,app.game.winner);
    at=down(button,code);up(button,at,code);
    if(correct)assertEquals(1,app.game.scores[1]);
    else assertEquals(0,app.game.scores[1]);
    assertFalse("A fresh activation still completes the verdict",app.game.phase==Game.WON&&app.game.winner==1);
  }
  @Test public void heldCorrectDoesNotScoreTheNextTeam() {staleQueue(true);}
  @Test public void heldWrongDoesNotRejectTheNextTeam() {staleQueue(false);}

  @Test public void keyRepeatSecondReleaseAndCanceledKeyAreNotSeparateVerdicts() {
    queue();TextView yes=app.yes;focus(yes);
    int code=KeyEvent.KEYCODE_DPAD_CENTER;
    long at=down(yes,code);
    key(yes,at,KeyEvent.ACTION_UP,code,0,KeyEvent.FLAG_CANCELED);
    assertEquals(0,app.game.scores[0]);
    assertEquals(Game.WON,app.game.phase);
    assertFalse(yes.isPressed());
    at=down(yes,code);
    key(yes,at,KeyEvent.ACTION_DOWN,code,1,0);
    key(yes,at,KeyEvent.ACTION_DOWN,code,2,0);
    assertEquals(0,app.game.scores[0]);
    up(yes,at,code);
    up(yes,at,code);
    assertEquals(1,app.game.scores[0]);
  }

  @Test public void releaseDoesNotActivateNewlyFocusedVerdictOrRetireTouchAndAccessibility() {
    queue();TextView yes=app.yes,no=app.no;focus(yes);
    int code=KeyEvent.KEYCODE_DPAD_CENTER;
    long at=down(yes,code);
    assertTrue(no.requestFocus());assertTrue(no.isFocused());assertFalse(yes.isPressed());
    up(no,at,code);
    assertEquals(0,app.game.winner);assertEquals(Game.WON,app.game.phase);
    assertTrue(yes.performAccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,null));
    assertEquals("Independent accessibility action still works",1,app.game.scores[0]);
  }

  @Test public void sameLookingRoundCannotInheritTheKeyFromAnotherLampOrBoot() throws Exception {
    View content=StageJourneyTest.console(app);
    ((ViewGroup)content.getParent()).removeView(content);app.setContentView(content);idle();
    setField(getField(app.remote,"lamp"),"token","00000000000000000000000000000000");
    JSONObject state=StageJourneyTest.renderConsole(app,"answer",false,0);
    VerdictBar verdict=getField(app.remote,"verdictRow");
    focus(verdict.yes);int code=KeyEvent.KEYCODE_ENTER;long at=down(verdict.yes,code);
    setField(app.remote,"state",new JSONObject(state.toString()).put("boot",2));
    callInstanceMethod(app.remote,"render");assertTrue(verdict.yes.isEnabled());
    up(verdict.yes,at,code);assertFalse((boolean)getField(app.remote,"busy"));
    assertEquals(0,transport.get());

    focus(verdict.no);at=down(verdict.no,code);
    callInstanceMethod(app.remote,"connectTo",from(String.class,"192.168.0.41"),from(int.class,-1));
    setField(getField(app.remote,"lamp"),"token","00000000000000000000000000000000");
    setField(app.remote,"state",new JSONObject(state.toString()).put("boot",2));
    setField(app.remote,"lastOk",SystemClock.elapsedRealtime());
    callInstanceMethod(app.remote,"render");assertTrue(verdict.no.isEnabled());
    up(verdict.no,at,code);assertFalse((boolean)getField(app.remote,"busy"));
    assertEquals(0,transport.get());
  }

  @Test public void aRetiredActivityOwnerCannotCommitAKeyAlreadyHeld() {
    queue();TextView yes=app.yes;focus(yes);
    int code=KeyEvent.KEYCODE_DPAD_CENTER;long at=down(yes,code);
    SessionRepository.Lease other=SessionRepository.acquire(app,app.mini.listener);
    assertTrue(other.repository.owns(other));assertFalse(app.ownsSession());
    up(yes,at,code);
    assertEquals(0,app.game.scores[0]);assertEquals(Game.WON,app.game.phase);
  }
}
