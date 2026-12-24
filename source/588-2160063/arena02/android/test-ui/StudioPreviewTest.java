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
public class StudioPreviewTest {
  @Test public void ruleShortcutsAndRosterFilter(){
    ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    MainActivity a=c.get();
    try{
      a.otaNotice.stop();
      android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
      a.localMode=true;a.game.externalControl=false;a.game.newGame();
      a.page=2;a.settingsSection=0;a.build();
      a.root.measure(View.MeasureSpec.makeMeasureSpec(412,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(915,View.MeasureSpec.EXACTLY));
      a.root.layout(0,0,412,915);
      View sixty=ActivitySmokeTest.findText(a.body,"60 с");
      assertTrue(sixty.performClick());assertTrue(sixty.isSelected());assertEquals(60,a.dSeconds);
      a.ruleInputs[0].setText("25");assertFalse(sixty.isSelected());
      assertTrue(ActivitySmokeTest.findText(a.body,"Фініш").performClick());
      assertTrue(a.mainScroll.getScrollY()>0);
      a.game.resize(8);a.game.names[7]="Лимон";a.page=1;a.build();
      android.widget.EditText filter=null;
      for(int i=0;i<a.body.getChildCount();i++)if(a.body.getChildAt(i) instanceof android.widget.EditText)
        filter=(android.widget.EditText)a.body.getChildAt(i);
      assertNotNull(filter);filter.setText(" ЛИМОН ");
      assertFalse(a.liveTeamNames[0].isShown());assertTrue(a.liveTeamNames[7].isShown());
      filter.setText("");assertTrue(a.liveTeamNames[0].isShown());
    }finally{c.pause().stop().destroy();}
  }
  @Test public void scoreTimerUpdateAndResults() throws Exception {
    ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    MainActivity a=c.get();
    try {
      a.otaNotice.stop();
      android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
      DesignPreviewTest preview=new DesignPreviewTest();
      View root=(View)a.root.getParent();
      a.localMode=true;
      a.game.externalControl=false;
      a.game.sound=false;
      a.game.newGame();
      a.game.round=7;
      a.game.scores[0]=3;a.game.scores[1]=2;a.game.scores[2]=4;a.game.scores[3]=1;
      a.build();
      preview.capture(root,"round",412,915);
      a.game.open(a.now());a.tap(2);a.game.answerLeft=18000;a.build();
      preview.capture(root,"answer",412,915);
      assertTrue(a.decisionRow.isShown());
      assertTrue(a.tiles[2].isSelected());
      assertTrue(a.tiles[3].getBottom()>0);
      int[] xy=new int[2];a.tiles[3].getLocationInWindow(xy);
      int bottom=xy[1]+a.tiles[3].getHeight();
      a.decisionRow.getLocationInWindow(xy);
      assertTrue("All four teams above verdict controls",bottom<=xy[1]);
      a.game.phase=Game.GAME_OVER;a.game.winner=-1;a.build();
      preview.capture(root,"final",412,915);
      a.page=1;a.build();preview.capture(root,"roster",412,915);
      a.page=2;a.settingsSection=0;a.build();preview.capture(root,"rules",412,915);
      a.localMode=false;a.settingsSection=1;a.build();preview.capture(root,"hardware",412,915);
      SoftwareUpdateScreen updates=new SoftwareUpdateScreen(a);
      updates.open(false);
      try {
        preview.capture(updates.dialog.getWindow().getDecorView(),"updates",380,640);
      } finally { updates.close(); }
      assertEquals(0xffffffff,TeamScreen.swatchBackground(0xff123456));
      assertEquals(UiPalette.DARK,TeamScreen.swatchBackground(0xff008cff));
    } finally { c.pause().stop().destroy(); }
  }
}
