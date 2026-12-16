package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import android.app.AlertDialog;import android.os.Looper;import android.widget.Spinner;import android.view.View;import android.view.ViewGroup;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WiredPullScreenTest {
 ActivityController<MainActivity> controller;MainActivity a;
 @Before public void before(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.mini.ready=true;a.mini.physicalConnected=true;a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";}
 @After public void after(){a.wirelessScreen.close();a.mini.ready=false;a.mini.physicalConnected=false;controller.pause().stop().destroy();}
 void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 byte[] reply(int mode){return reply(mode,1);}
 byte[] reply(int mode,int result){byte[] cmd=a.mini.commands.peekLast();byte[] p=new byte[20];p[3]=(byte)result;p[4]=cmd[4];p[5]=cmd[5];p[0]=0x6b;p[1]=4;p[2]=(byte)255;p[14]=(byte)0xa7;p[15]=(byte)mode;MiniPacket.checksum(p);return p;}
 Spinner find(View v){if(v instanceof Spinner)return (Spinner)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){Spinner x=find(g.getChildAt(i));if(x!=null)return x;}}return null;}
 @Test public void readSaveAndConfirmedState(){WirelessScreen s=a.wirelessScreen;s.showWiredPull();idle();AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());assertFalse(d.getButton(-1).isEnabled());assertEquals(14,a.mini.commands.peekLast()[2]);byte[] stale=reply(0);stale[4]^=1;MiniPacket.checksum(stale);s.receive(stale);assertFalse(d.getButton(-1).isEnabled());s.receive(reply(0));Spinner choice=find(d.getWindow().getDecorView());assertNotNull(choice);assertTrue(d.getButton(-1).isEnabled());assertEquals(0,choice.getSelectedItemPosition());choice.setSelection(1);d.getButton(-1).performClick();idle();assertFalse(d.getButton(-1).isEnabled());assertEquals(13,a.mini.commands.peekLast()[2]);assertEquals(1,a.mini.commands.peekLast()[3]);s.receive(reply(1));assertTrue(d.getButton(-1).isEnabled());assertEquals(1,choice.getSelectedItemPosition());choice.setSelection(0);d.getButton(-1).performClick();idle();s.receive(reply(1,2));assertEquals(1,choice.getSelectedItemPosition());assertTrue(d.getButton(-1).isEnabled());}
}
