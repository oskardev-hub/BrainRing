package com.quizbuzzer.kolyademo;
import android.app.*;import android.os.*;import android.view.*;import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
import java.time.Duration;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class MenuLifecycle476Test{
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void setup(){c=Robolectric.buildActivity(MainActivity.class).setup().visible();a=c.get();a.otaNotice.stop();a.mini.ready=true;a.mini.physicalConnected=true;a.mini.audioAvailable=true;a.mini.profilesAvailable=true;a.mini.firmwareVersion="BrainRing_Arena_0.2.16_OTA2_LOCAL_2160029";a.remoteMode=true;a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();a.goTo(2,1);idle(0);}
 @After public void close(){a.otaNotice.stop();a.mini.ready=false;c.pause().stop().destroy();}
 void idle(int ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
 View click(View root,String text){View v=ActivitySmokeTest.findText(root,text);assertNotNull(text,v);while(!v.isClickable())v=(View)v.getParent();assertTrue(v.performClick());return v;}
 AlertDialog latest(){AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();assertNotNull(d);assertTrue(d.isShowing());return d;}
 @Test public void everyDeviceMenuOpenCloseReopen(){
  for(String name:new String[]{"Кнопки команд і ведучого","Wi‑Fi лампи","Світло гри","Індикатори команд","Звуки","MagicQ / Art‑Net","Оновлення"}){
   for(int i=0;i<3;i++){long t=System.nanoTime();click(a.body,name);AlertDialog d=latest();System.out.println("OPEN "+name+" cycle="+i+" cpu_ms="+(System.nanoTime()-t)/1000000);idle(16);assertTrue(d.isShowing());idle(240);assertTrue(d.isShowing());d.dismiss();idle(0);assertFalse(d.isShowing());}
  }
  click(a.body,"Історія гри");assertEquals(3,a.page);
 }
 @Test public void rapidArtNetReopenKeepsCurrentDialog()throws Exception{a.artNetScreen.show();AlertDialog first=latest();a.artNetScreen.show();AlertDialog second=latest();idle(0);java.lang.reflect.Field f=ArtNetScreen.class.getDeclaredField("dialog");f.setAccessible(true);assertSame(second,f.get(a.artNetScreen));assertFalse(first.isShowing());second.dismiss();idle(0);}
 @Test public void rapidSoundReopenDoesNotStackWindows(){a.soundUi.show();AlertDialog first=latest();a.soundUi.show();AlertDialog second=latest();idle(0);assertTrue(first==second||!first.isShowing());second.dismiss();idle(0);}
 @Test public void closingOtaParentClosesComponentChild(){SoftwareUpdateScreen s=new SoftwareUpdateScreen(a);s.open(false);s.componentPanel(2);AlertDialog child=latest();assertNotSame(s.dialog,child);s.close();idle(0);assertFalse(child.isShowing());}
 @Test public void wirelessReopenKeepsOneDialog(){a.wirelessScreen.show();AlertDialog first=latest();a.wirelessScreen.show();AlertDialog second=latest();idle(0);assertFalse(first.isShowing());assertSame(second,a.wirelessScreen.dialog);second.dismiss();idle(0);}
 @Test public void wifiReopenKeepsOneDialog(){a.wifiScreen.show();AlertDialog first=latest();a.wifiScreen.show();AlertDialog second=latest();idle(0);assertFalse(first.isShowing());assertSame(second,a.wifiScreen.dialog);second.dismiss();idle(0);}
}
