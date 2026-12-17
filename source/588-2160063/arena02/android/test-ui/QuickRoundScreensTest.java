package com.quizbuzzer.kolyademo;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.content.res.Configuration;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.util.ReflectionHelpers;
import static org.robolectric.Shadows.shadowOf;
import static org.junit.Assert.*;

/** Real phone layout over Android, native lamp and two radio senders in the local lab.
 * No physical Bluetooth, RF or hardware timing is implied by these screenshots. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w390dp-h844dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class QuickRoundScreensTest extends VirtualArenaUiTest {
  private void screenshot(String name) throws Exception {
    Configuration q=a.getResources().getConfiguration();
    int w=q.screenWidthDp, h=q.screenHeightDp;
    View page=(View)a.root.getParent();
    page.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    page.layout(0,0,w,h);
    page.getViewTreeObserver().dispatchOnPreDraw();
    String dest=System.getProperty("preview.dir");
    if(dest==null||dest.isEmpty())return;
    File dir=new File(dest,"quick/"+w+"x"+h);
    assertTrue(dir.mkdirs()||dir.isDirectory());
    Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    page.draw(new Canvas(image));
    try(FileOutputStream save=new FileOutputStream(new File(dir,name+".png"))){
      assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,save));
    } finally { image.recycle(); }
  }

  @Test @Override public void actualViewsControlNativeLampAndReflectPhysicalButton() throws Exception {
    runQuestion(1);
  }
  @Test @Config(qualifiers="w320dp-h640dp-mdpi")
  public void largeTextShortPhone() throws Exception {
    runQuestion(1.8f);
  }
  private static int y(View v) {
    int[] loc=new int[2];v.getLocationOnScreen(loc);return loc[1];
  }
  private void clearOfDock(View text,View dock) {
    assertTrue("Critical context is shown",text.isShown()&&dock.isShown());
    assertTrue("Not behind fixed controls",y(text)+text.getHeight()<=y(dock)-a.dp(8));
  }
  private void idle() { shadowOf(Looper.getMainLooper()).idle(); }
  private void positive() {
    idle();AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    assertNotNull(dialog);assertTrue(dialog.isShowing());
    assertTrue(dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick());idle();
  }
  private void noCommand() {
    for(byte[] cmd:a.mini.commands) assertNotEquals("Unexpected lamp control",0x55,cmd[0]&255);
  }
  @Test public void changeOperatorWhileAnsweringNeverStartsASecondGame() throws Exception {
    b0=new ButtonPeer(0);assertTrue(a.primary.performClick());submit(0);b0.press();
    assertEquals(Game.WON,a.game.phase);
    android.widget.TextView change=ActivitySmokeTest.findText(a.root,"Змінити гру");
    if(change!=null)assertTrue(change.performClick());
    else ActivitySmokeTest.chooseGameAction(a,"Змінити гру");
    idle();
    assertTrue(a.gameHub.showing());
    screenshot("07-handoff");
    android.widget.TextView live=ReflectionHelpers.getField(a.gameHub,"liveHint");
    assertTrue(live.getText().toString().contains(a.game.names[0]));
    assertTrue(ActivitySmokeTest.findText(a.root,"Продовжити").performClick());
    sync();assertEquals(Game.WON,a.game.phase);assertEquals(0,a.game.winner);
    assertEquals(a.game.names[0],a.title.getText().toString());
    noCommand();
    assertTrue(a.yes.performClick());submit(0);
    assertEquals(1,a.game.scores[0]);assertEquals(2,a.game.round);
  }
  @Test public void openWithoutPressCanBeSkippedOnce() throws Exception {
    assertTrue(a.primary.performClick());submit(0);
    assertTrue(a.finish.performClick());positive();submit(6);
    assertEquals(Game.READING,a.game.phase);assertEquals(2,a.game.round);
    assertEquals(0,a.game.scores[0]);noCommand();
  }
  @Test public void firstPressCancelsPendingNoAnswerConfirmation() throws Exception {
    b0=new ButtonPeer(0);assertTrue(a.primary.performClick());submit(0);
    assertTrue(a.finish.performClick());b0.press();positive();
    noCommand();assertEquals(Game.WON,a.game.phase);assertEquals(0,a.game.winner);
  }
  @Test public void firstPressInvalidatesAnOpenSkipMenu() throws Exception {
    b0=new ButtonPeer(0);assertTrue(a.primary.performClick());submit(0);
    assertTrue(a.gameActions.performClick());idle();
    AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
    android.widget.ListView choices=dialog.getListView();
    b0.press();
    int index=0;while(index<choices.getCount()&&
        !"Пропустити питання".equals(choices.getAdapter().getItem(index)))index++;
    assertTrue(index<choices.getCount());assertTrue(choices.performItemClick(null,index,index));idle();
    assertFalse(ShadowAlertDialog.getLatestAlertDialog().isShowing());
    noCommand();assertEquals(Game.WON,a.game.phase);
  }
  @Test public void cueEasesOnlyOnceAndLosingTheSessionInvalidatesDisplayedScore() throws Exception {
    Settings.Global.putFloat(a.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f);
    b0=new ButtonPeer(0);b1=new ButtonPeer(1);assertTrue(a.primary.performClick());submit(0);
    Drawable idle=a.hero.getBackground();b0.press();
    Drawable first=a.hero.getBackground();
    assertTrue(first instanceof ResponderCue);
    ValueAnimator transition=ReflectionHelpers.getField(first,"motion");
    assertNotNull(transition);assertEquals(180,transition.getDuration());
    for (int i=0;i<12;i++)sync();
    assertSame(first,a.hero.getBackground());assertSame(transition,ReflectionHelpers.getField(first,"motion"));
    b1.press();assertSame("A queue update is not a handoff",first,a.hero.getBackground());
    assertTrue(a.no.performClick());submit(1);
    assertNotSame(first,a.hero.getBackground());
    assertTrue(a.status.getText().toString().contains("0 балів"));
    a.mini.connectionGeneration++;a.mini.listener.sessionReset();a.render();
    assertFalse(a.status.getText().toString().contains("0 балів"));
    sync();assertTrue(a.status.getText().toString().contains("0 балів"));
    assertTrue(a.yes.performClick());submit(0);
    assertSame(idle,a.hero.getBackground());
  }

  private void runQuestion(float scale) throws Exception {
    android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
    Configuration q=new Configuration(a.getResources().getConfiguration());q.fontScale=scale;
    a.getResources().updateConfiguration(q,a.getResources().getDisplayMetrics());
    a.onConfigurationChanged(q);
    b0=new ButtonPeer(0);b1=new ButtonPeer(1);
    a.gameHub.backToChooser();
    screenshot("00-choose");
    assertTrue(ActivitySmokeTest.findText(a.root,"Почати").performClick());
    assertEquals(Game.READING,a.game.phase);
    screenshot("01-read");
    clearOfDock(a.hint,a.finish);
    assertTrue(a.primary.performClick());submit(0);
    assertEquals(Game.OPEN,a.game.phase);
    screenshot("02-open");
    assertTrue("The host can stop waiting without hunting through a menu",a.finish.isShown());
    assertEquals("Ніхто не відповів",a.finish.getText().toString());
    b0.press();assertEquals(Game.WON,a.game.phase);assertEquals(0,a.game.winner);
    b0.repeatDown();assertEquals(java.util.Collections.singletonList(0),a.game.order);
    screenshot("03-first");
    Drawable cue=a.hero.getBackground();
    assertTrue(cue instanceof ResponderCue);assertNull(ReflectionHelpers.getField(cue,"motion"));
    int actionTop=y(a.yes),clockTop=y(a.clock);
    int[] writes={0};
    a.status.addTextChangedListener(new android.text.TextWatcher() {
      public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      public void onTextChanged(CharSequence s,int start,int before,int count){writes[0]++;}
      public void afterTextChanged(android.text.Editable s){}
    });
    for(int i=0;i<12;i++)sync();
    assertSame(cue,a.hero.getBackground());
    assertEquals("Do not rewrite the status on each poll",0,writes[0]);
    b1.press();assertTrue(a.game.order.contains(1));
    screenshot("04-queue");
    clearOfDock(a.hint,a.decisionRow);
    if(!a.compact())clearOfDock(a.tiles[3],a.decisionRow);
    assertSame(cue,a.hero.getBackground());assertEquals(actionTop,y(a.yes));
    assertTrue(a.hint.isShown());
    assertTrue(a.hint.getText().toString().contains(a.game.names[1]));
    assertTrue(a.status.getText().toString().contains("0 балів"));
    assertTrue(a.no.performClick());submit(1);
    assertEquals(1,a.game.winner);
    screenshot("05-transfer");
    assertNotSame(cue,a.hero.getBackground());
    assertEquals(actionTop,y(a.yes));if(a.clock.isShown())assertEquals(clockTop,y(a.clock));
    clearOfDock(a.hint,a.decisionRow);
    assertFalse("A previous verdict cannot label a new responder",a.status.getText().toString().contains("помилка"));
    assertEquals(a.game.names[1],a.title.getText().toString());
    assertEquals(a.game.colors[1],a.signal.getTag());
    assertFalse(a.hint.getText().toString().contains(a.game.names[0]));
    assertTrue(a.yes.performClick());submit(0);
    assertEquals(Game.READING,a.game.phase);
    assertEquals(1,a.game.scores[1]);assertEquals(2,a.game.round);
    screenshot("06-award");
  }
}
