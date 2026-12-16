package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.view.*;
import android.os.SystemClock;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class CheckpointRecovery497Test {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void init(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();}
 @After public void close(){ManagedUpdateScreen s=ManagedUpdateScreen.get(a);if(s!=null)s.dialog.dismiss();c.pause().stop().destroy();}
 byte[] status(int state,int flags){byte[] p=new byte[20];p[0]=(byte)0xb8;p[1]=1;p[5]=(byte)(16+state);p[6]=(byte)flags;return p;}
 @Test public void recognizesOnlyValidHeldStatus(){
  for(int st=0;st<=13;st++)for(int flags=0;flags<256;flags++)assertEquals(st==8||st==10,CheckpointRecovery.held(status(st,flags)));
  byte[] b=status(8,2);b[4]=12;assertFalse(CheckpointRecovery.held(b));b[4]=0;b[0]=0;assertFalse(CheckpointRecovery.held(b));assertFalse(CheckpointRecovery.held(null));
 }
 @Test public void interruptedInstallOffersRecoveryNotActivation(){
  a.game.scores[0]=123;ManagedUpdateScreen.showRecoveryStatus(a,status(10,2));ManagedUpdateScreen s=ManagedUpdateScreen.get(a);assertNotNull(s);
  s.display(status(10,2));
  assertEquals("Повернутися до гри",s.dialog.getButton(-1).getText().toString());assertEquals("Закрити",s.dialog.getButton(-2).getText().toString());assertFalse(s.installing);assertFalse(s.commitSent);assertEquals(123,a.game.scores[0]);s.dialog.dismiss();
 }
 @Test public void healthyStatusDoesNotOpenRecovery(){ManagedUpdateScreen.showRecoveryStatus(a,status(4,2));assertFalse((ManagedUpdateScreen.get(a)!=null));}
 @Test public void matchingRejectionRequestsProbeWithoutBreakingLink(){
  MiniBle m=a.mini;m.ready=true;m.physicalConnected=true;m.awaitingAck=true;m.lastSent=42;m.inFlightKind=4;m.inFlight=MiniPacket.command(0,255);m.commands.add(m.inFlight);
  m.notifyAck(new byte[]{0x45,4,41,0,1});assertFalse(m.checkpointProbeRequested);
  m.notifyAck(new byte[]{0x45,4,42,0,1});assertTrue(m.checkpointProbeRequested);assertFalse(m.awaitingAck);assertTrue(m.physicalConnected);
 }
 @Test public void modalFreezesOnlyDecorativeWeatherAndResumes(){
  WeatherBackdrop b=a.weather.backdrop;b.layout(0,0,360,800);b.running(true);b.motionAllowed=true;b.lastMotionCheck=SystemClock.uptimeMillis();
  Bitmap bmp=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);Canvas canvas=new Canvas(bmp);b.draw(canvas);
  android.app.AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Test").setMessage("Pause").show();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertTrue(b.obscured);float time=b.time;b.draw(canvas);assertEquals(time,b.time,0);d.dismiss();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertFalse(b.obscured);b.motionAllowed=true;b.lastMotionCheck=SystemClock.uptimeMillis();b.last=SystemClock.uptimeMillis()-17;b.draw(canvas);assertTrue(b.time>time);bmp.recycle();
 }
}
