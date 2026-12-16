package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ButtonPullUiTest {
 ActivityController<MainActivity> c;MainActivity a;WirelessScreen s;
 @Before public void init(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();a.mini.ready=true;a.mini.physicalConnected=true;a.mini.firmwareVersion="OTA2_LOCAL_2160035";s=a.wirelessScreen;s.rows[0]=new byte[20];s.rows[0][8]=2;s.versions[0]=new byte[20];s.versions[0][3]=2;int r=2160035;for(int j=0;j<4;j++)s.versions[0][9+j]=(byte)(r>>(8*j));s.options[0]=new byte[]{1,0,2,4,35,50,10,1,10,10,(byte)255,0,0};}
 @After public void close(){s.close();c.pause().stop().destroy();}
 Spinner pull(View v){if(v instanceof Spinner&&((Spinner)v).getCount()==3&&((Spinner)v).getItemAtPosition(0).toString().contains("3,3"))return (Spinner)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){Spinner found=pull(g.getChildAt(i));if(found!=null)return found;}}return null;}
 void idle(){Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}
 @Test public void allThreeModesEncodeIntoExistingOptionPacket(){
  for(int mode=1;mode<=3;mode++){s.options[0][7]=(byte)mode;s.editOptions(0);idle();android.app.AlertDialog d=s.optionsDialog;Spinner sp=pull(d.getWindow().getDecorView());assertNotNull(sp);assertTrue(sp.isEnabled());assertEquals(mode-1,sp.getSelectedItemPosition());int next=mode%3+1;sp.setSelection(next-1);a.mini.commands.clear();d.getButton(-1).performClick();idle();byte[] sent=a.mini.commands.peekLast();assertNotNull(sent);assertEquals(4,sent[2]);assertEquals(next,sent[11]);d.dismiss();}
 }
 @Test public void oldFirmwareAndReplacementAreNotWritable(){
  a.mini.firmwareVersion="OTA2_LOCAL_2160034";s.editOptions(0);idle();android.app.AlertDialog d=s.optionsDialog;assertFalse(pull(d.getWindow().getDecorView()).isEnabled());d.dismiss();
  a.mini.firmwareVersion="OTA2_LOCAL_2160035";s.editOptions(0);idle();d=s.optionsDialog;s.rows[0][8]=3;a.mini.commands.clear();d.getButton(-1).performClick();idle();assertTrue(a.mini.commands.isEmpty());assertTrue(d.isShowing());
 }
}
