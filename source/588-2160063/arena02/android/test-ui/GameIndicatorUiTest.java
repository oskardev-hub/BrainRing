package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class GameIndicatorUiTest {
  private TextView find(View view,String text){
    if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return (TextView)view;
    if(view instanceof ViewGroup){
      ViewGroup group=(ViewGroup)view;
      for(int i=0;i<group.getChildCount();i++){
        TextView found=find(group.getChildAt(i),text);
        if(found!=null)return found;
      }
    }
    return null;
  }

  @Test public void selectedButtonReadsAndSavesItsGameStage(){
    try(org.robolectric.android.controller.ActivityController<MainActivity> ctl=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup())){
      MainActivity app=ctl.get();app.mini.physicalConnected=app.mini.ready=true;app.mini.firmwareVersion="OTA2_LOCAL_2160030";
      WirelessScreen screen=app.wirelessScreen;screen.show();
      int slot=5;
      screen.rows[slot]=new byte[20];screen.versions[slot]=new byte[20];
      int version=2160030;
      for(int i=0;i<4;i++)screen.versions[slot][9+i]=(byte)(version>>(i*8));
      screen.options[slot]=new byte[]{1,0,2,4,35,50,10,1,10,60,(byte)255,0,0};
      screen.editOptions(slot);
      TextView open=find(screen.optionsDialog.getWindow().getDecorView(),"Вибрати етап гри");
      assertNotNull(open);
      open.performClick();
      AlertDialog stages=ShadowAlertDialog.getLatestAlertDialog();
      stages.getListView().performItemClick(null,1,1);
      byte[] read=app.mini.commands.peekLast();
      assertNotNull(read);assertEquals(12,read[2]);assertEquals(slot,read[3]);assertEquals(1,read[4]);
      byte[] reply=new byte[20];reply[0]=0x6e;reply[1]=4;reply[2]=(byte)slot;reply[3]=1;
      MiniPacket.checksum(reply);screen.receive(reply);
      AlertDialog style=ShadowAlertDialog.getLatestAlertDialog();
      assertNotSame(stages,style);
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      style.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      byte[] save=app.mini.commands.peekLast();
      assertNotNull(save);assertEquals(11,save[2]);assertEquals(slot,save[3]);assertEquals(1,save[4]);
      assertTrue(style.isShowing());screen.receive(reply);assertTrue(style.isShowing());app.mini.commands.clear();screen.transportStatus("Підключено");assertFalse(style.isShowing());
      screen.close();
    }
  }
}
