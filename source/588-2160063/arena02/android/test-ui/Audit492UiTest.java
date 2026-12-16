package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Audit492UiTest {
 static CheckBox checkbox(View v,String text){
  if(v instanceof CheckBox && text.contentEquals(((CheckBox)v).getText()))return (CheckBox)v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){CheckBox c=checkbox(g.getChildAt(i),text);if(c!=null)return c;}}
  return null;
 }
 @Test public void falseStartFieldAllControlsEnabledTogether(){
  try(org.robolectric.android.controller.ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())){
   MainActivity a=c.get();a.localMode=true;a.game.externalControl=false;a.game.falseStartPoint=false;a.draftLoaded=false;a.page=2;a.settingsSection=0;a.build();
   CheckBox check=checkbox(a.root,"Знімати бали за фальстарт");assertNotNull(check);assertFalse(check.isChecked());
   ViewGroup row=(ViewGroup)a.ruleInputs[7].getParent();
   check.setChecked(true);for(int i=0;i<row.getChildCount();i++){assertTrue(row.getChildAt(i).isEnabled());assertEquals(1f,row.getChildAt(i).getAlpha(),0f);}
   int old=a.dFalsePenalty;row.getChildAt(2).performClick();assertEquals(old+1,a.dFalsePenalty);
   check.setChecked(false);for(int i=0;i<row.getChildCount();i++)assertFalse(row.getChildAt(i).isEnabled());
  }
 }
 @Test public void localNewGameWorksDuringTraining(){
  try(org.robolectric.android.controller.ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())){
   MainActivity a=c.get();a.localMode=true;a.game.externalControl=false;a.game.scores[0]=7;a.game.open(a.now());a.build();a.loadDraft();
   a.confirmNewGame();AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(0,a.game.scores[0]);assertEquals(Game.READING,a.game.phase);
  }
 }
 @Test public void navigationDoesNotReleaseControllerOwnedButtons(){
  try(org.robolectric.android.controller.ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())){
   MainActivity a=c.get();a.game.externalControl=true;a.game.phase=Game.ARMING;a.game.held[0]=true;a.goPage(2);
   assertEquals(Game.ARMING,a.game.phase);assertTrue(a.game.held[0]);a.onWindowFocusChanged(false);assertTrue(a.game.held[0]);
  }
 }
}
