package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.net.Uri;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class SoundUi532Test {
  ActivityController<MainActivity> controller;MainActivity a;SoundUi sound;
  @Before public void start(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.mini.ready=true;a.mini.audioAvailable=true;sound=new SoundUi(a,a.mini);}
  @After public void finish(){sound.close();a.mini.ready=false;controller.pause().stop().destroy();}
  static byte[] status(boolean enabled,int volume){byte[]p=MiniPacket.packet(0x61,0);p[2]=(byte)(enabled?1:0);p[3]=5;p[4]=(byte)volume;for(int i=5;i<=8;i++)p[i]=0x55;MiniPacket.checksum(p);return p;}
  static <T extends View>T first(View root,Class<T> type){if(type.isInstance(root))return type.cast(root);if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){T v=first(((ViewGroup)root).getChildAt(i),type);if(v!=null)return v;}return null;}
  static TextView text(View root,String value){if(root instanceof TextView&&((TextView)root).getText().toString().contains(value))return(TextView)root;if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){TextView v=text(((ViewGroup)root).getChildAt(i),value);if(v!=null)return v;}return null;}
  void tick(){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));}
  AlertDialog open(){sound.show();Shadows.shadowOf(Looper.getMainLooper()).idle();return ShadowAlertDialog.getLatestAlertDialog();}
  void hydrate(){sound.settings(status(true,37));a.mini.commands.clear();tick();}
  @Test public void openingRequiresFreshReadBeforeAnyWrite(){
    sound.settings(status(true,37));AlertDialog d=open();
    assertFalse(d.getButton(-1).isEnabled());assertEquals(5,a.mini.commands.peekLast()[2]);
    d.getButton(-1).performClick();assertEquals(1,a.mini.commands.size());
    hydrate();assertTrue(d.getButton(-1).isEnabled());assertEquals(37,first(d.getWindow().getDecorView(),SeekBar.class).getProgress());
  }
  @Test public void unsolicitedStatusPreservesGlobalDraft(){
    AlertDialog d=open();hydrate();View root=d.getWindow().getDecorView();
    Switch enabled=first(root,Switch.class);enabled.setChecked(false);SeekBar volume=first(root,SeekBar.class);volume.setProgress(63);
    sound.settings(status(true,37));assertFalse(enabled.isChecked());assertEquals(63,volume.getProgress());
    d.getButton(-1).performClick();byte[] sent=a.mini.commands.peekLast();assertEquals(0,sent[3]);assertEquals(63,sent[5]);
  }
  @Test public void saveWaitsForAckAndMatchingReadback(){
    AlertDialog d=open();hydrate();first(d.getWindow().getDecorView(),Switch.class).setChecked(false);
    d.getButton(-1).performClick();sound.settings(status(false,37));tick();assertFalse(d.getButton(-1).isEnabled());
    a.mini.commands.clear();tick();assertTrue(d.getButton(-1).isEnabled());assertNotNull(text(d.getWindow().getDecorView(),"Збережено на контролері"));
  }
  @Test public void storageNackCannotBecomeSavedFromMatchingReadback(){
    a.soundUi=sound;AlertDialog d=open();hydrate();first(d.getWindow().getDecorView(),Switch.class).setChecked(false);
    d.getButton(-1).performClick();a.mini.inFlight=a.mini.commands.peekLast().clone();
    a.mini.inFlightKind=4;a.mini.lastSent=83;a.mini.awaitingAck=true;
    a.mini.notifyAck(new byte[]{0x45,4,83,0,2});
    sound.settings(status(false,37));tick();a.mini.commands.clear();tick();
    assertNotNull(text(d.getWindow().getDecorView(),"Збереження не підтверджено"));
    assertNull(text(d.getWindow().getDecorView(),"Збережено на контролері"));
    assertFalse(first(d.getWindow().getDecorView(),Switch.class).isChecked());
  }
  @Test public void stalePickerCannotUploadToReplacementSession(){
    AtomicInteger decoded=new AtomicInteger();sound.close();sound=new SoundUi(a,a.mini,(activity,uri)->{decoded.incrementAndGet();return new byte[8000];});
    sound.restorePending(0,1000,a.mini.connectionGeneration);a.mini.connectionGeneration++;
    sound.file(Uri.parse("content://test/clip"));assertEquals(0,decoded.get());assertFalse(a.mini.audioBusy());assertEquals(-1,sound.pending());
  }
  @Test public void cancellingPickerClearsPendingRequest(){sound.restorePending(0,1000,a.mini.connectionGeneration);sound.file(null);assertEquals(-1,sound.pending());assertEquals(-1,sound.pendingGeneration());}
  @Test public void cancelDuringDecodeCannotStartLateUpload()throws Exception{
    CountDownLatch entered=new CountDownLatch(1),release=new CountDownLatch(1),finished=new CountDownLatch(1);
    sound.close();sound=new SoundUi(a,a.mini,(activity,uri)->{
      entered.countDown();boolean done=false;while(!done)try{done=release.await(2,TimeUnit.SECONDS);}catch(InterruptedException ignored){}
      finished.countDown();return new byte[8000];
    });
    try{sound.restorePending(0,1000,a.mini.connectionGeneration);sound.file(Uri.parse("content://test/clip"));assertTrue(entered.await(2,TimeUnit.SECONDS));java.lang.reflect.Field workerField=SoundUi.class.getDeclaredField("importWorker");workerField.setAccessible(true);Thread worker=(Thread)workerField.get(sound);sound.cancelImport();release.countDown();assertTrue(finished.await(2,TimeUnit.SECONDS));worker.join(2000);assertFalse(worker.isAlive());Shadows.shadowOf(Looper.getMainLooper()).idle();assertFalse(a.mini.audioBusy());assertTrue(a.mini.commands.isEmpty());}
    finally{release.countDown();}
  }
}
