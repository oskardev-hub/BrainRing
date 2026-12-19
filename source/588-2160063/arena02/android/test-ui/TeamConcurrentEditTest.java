package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Two hosts editing a real Android team row. The lamp pushes ordinary roster frames. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class TeamConcurrentEditTest {
  private ActivityController<MainActivity> controller;
  private MainActivity a;
  @Before public void open() {
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=controller.get();a.otaNotice.stop();OtaCommandJournalTest.connect(a);
    a.mini.busy=true;a.mini.suiteAvailable=a.mini.namesAvailable=true;
    a.selectPage(1);a.build();assertTrue(a.teamEditable());
  }
  @After public void close(){a.mini.detachByUser();controller.pause().stop().destroy();}
  private void row(boolean active,int rgb,int score) {
    byte[] p=TeamRosterStateTest.row(1,4,1,255,score);
    p[4]=(byte)(active?3:0);p[9]=(byte)(rgb>>16);p[10]=(byte)(rgb>>8);p[11]=(byte)rgb;
    MiniPacket.checksum(p);a.mini.notifyAck(p);
    assertEquals(active,a.game.active[1]);assertEquals(score,a.game.scores[1]);
  }
  private View teamRow(){return (View)a.liveTeamNames[1].getParent().getParent();}
  private AlertDialog editor(){teamRow().performClick();return ShadowAlertDialog.getLatestAlertDialog();}
  private static <T extends View>T child(View view,Class<T> type){
    if(type.isInstance(view))return type.cast(view);
    if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++){
      T found=child(group.getChildAt(i),type);if(found!=null)return found;
    }}return null;
  }
  private void save(AlertDialog d){org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();}
  @Test public void untouchedSaveCannotUndoTheOtherHostsParticipationChange(){
    AlertDialog d=editor();row(false,0x226644,36);save(d);
    assertTrue("An untouched editor must not reactivate this team",a.mini.commands.isEmpty());
    assertFalse(d.isShowing());
  }
  @Test public void renameOnlySendsNameEvenIfTheOtherHostChangesParticipation(){
    AlertDialog d=editor();child(d.getWindow().getDecorView(),EditText.class).setText("Оріон");
    row(false,0x226644,36);save(d);
    assertFalse(a.mini.commands.isEmpty());
    for(byte[] p:a.mini.commands)assertEquals("Rename must not enqueue a roster edit",0x4e,p[0]&255);
  }
  @Test public void intentionalParticipationChangeStillUsesTheCurrentColor(){
    AlertDialog d=editor();Switch toggle=child(d.getWindow().getDecorView(),Switch.class);toggle.setChecked(false);
    row(true,0x226644,36);save(d);
    assertEquals(1,a.mini.commands.size());byte[] edit=a.mini.commands.getFirst();
    assertEquals(0x6e,edit[0]&255);assertEquals(1,edit[2]);assertEquals(1,edit[3]);
    assertEquals(0,edit[7]);assertEquals(0x22,edit[4]&255);assertEquals(0x66,edit[5]&255);assertEquals(0x44,edit[6]&255);
  }
  @Test public void untouchedPaletteCannotResendAnOldColor(){
    TextView swatch=(TextView)((ViewGroup)teamRow()).getChildAt(0);swatch.performClick();
    AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();row(true,0x226644,36);save(d);
    assertTrue("Do not write an unedited colour over the current lamp colour",a.mini.commands.isEmpty());
    assertFalse(d.isShowing());
  }
  @Test public void regrownRosterDoesNotFlashTheRemovedTeamsOldScore(){
    a.mini.notifyAck(TeamRosterStateTest.row(4,5,1,255,84));
    assertEquals("84",a.liveScores[4].getText().toString());
    a.mini.notifyAck(TeamRosterStateTest.row(0,4,1,255,0));
    assertEquals(4,a.game.teamCount);
    // Count is seen first; the new fifth team's own details have not yet arrived.
    a.mini.notifyAck(TeamRosterStateTest.row(0,5,1,255,0));
    assertEquals("0",a.liveScores[4].getText().toString());
  }
  @Test public void realColorEditStillQueuesOnlyTheChosenTeamAndUsesCurrentParticipation(){
    TextView swatch=(TextView)((ViewGroup)teamRow()).getChildAt(0);swatch.performClick();
    AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();
    child(d.getWindow().getDecorView(),EditText.class).setText("123456");
    row(false,0x226644,36);save(d);
    assertEquals(1,a.mini.commands.size());byte[] edit=a.mini.commands.getFirst();
    assertEquals(0x6e,edit[0]&255);assertEquals(1,edit[2]);assertEquals(1,edit[3]);
    assertEquals(0,edit[7]);assertEquals(0x12,edit[4]&255);assertEquals(0x34,edit[5]&255);assertEquals(0x56,edit[6]&255);
  }
  @Test public void scoreAndColourChangesUpdateSameFocusedRowForTalkBack(){
    View row=teamRow();TextView swatch=(TextView)((ViewGroup)row).getChildAt(0);
    row.setFocusableInTouchMode(true);assertTrue(row.requestFocus());row(false,0x226644,36);
    assertSame(row,teamRow());assertTrue(row.isFocused());
    assertEquals("36",a.liveScores[1].getText().toString());
    assertTrue(row.getContentDescription().toString(),row.getContentDescription().toString().contains("рахунок 36"));
    assertEquals(0xff226644,swatch.getCurrentTextColor());
  }
}
