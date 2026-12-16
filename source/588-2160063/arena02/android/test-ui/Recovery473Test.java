package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.View;import android.os.Looper;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class Recovery473Test {
 ActivityController<MainActivity> c;MainActivity a;ManagedUpdateScreen s;
 @Before public void setup(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();a.otaNotice.stop();s=new ManagedUpdateScreen(a);s.open();}
 @After public void cleanup(){s.dialog.dismiss();c.pause().stop().destroy();}
 byte[] status(int state,int flags,int role){byte[] p=new byte[20];p[5]=(byte)(16+state);p[6]=(byte)flags;p[13]=(byte)role;return p;}
 @Test public void screenshotRegression(){s.recoveryOnly=true;s.display(status(8,0,0));assertTrue(s.dialog.isShowing());assertTrue(s.dialog.getButton(-2).isEnabled());assertEquals(View.VISIBLE,s.dialog.getButton(-2).getVisibility());assertEquals(View.VISIBLE,s.dialog.getButton(-1).getVisibility());assertFalse(s.dialog.getButton(-1).isEnabled());assertTrue(s.label.getText().toString().contains("Очікуємо"));s.display(status(8,2,0));assertTrue(s.dialog.getButton(-1).isEnabled());assertTrue(s.dialog.getButton(-2).isEnabled());}
 @Test public void allProtocolStatesHaveVisibleControls(){for(int state=0;state<=13;state++)for(int flags:new int[]{0,1,2,3,32,64,128,130})for(int role=0;role<=2;role++){s.display(status(state,flags,role));assertEquals("state "+state,View.VISIBLE,s.dialog.getButton(-1).getVisibility());assertEquals("state "+state,View.VISIBLE,s.dialog.getButton(-2).getVisibility());if(state==8&&(flags&2)==0){assertFalse(s.dialog.getButton(-1).isEnabled());assertTrue(s.dialog.getButton(-2).isEnabled());}if(state==8&&(flags&2)!=0)assertTrue(s.dialog.getButton(-1).isEnabled());}System.out.println("PASS 336 OTA state/flag/role UI combinations");}
 @Test public void closingPausedRecoveryDoesNotResetGame(){a.game.scores[0]=42;s.display(status(8,0,0));s.dialog.getButton(-2).performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(s.closed);assertEquals(42,a.game.scores[0]);}
}
