package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import java.nio.file.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class Design467Test {
 ActivityController<MainActivity> c; MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void close(){a.otaNotice.stop();a.wirelessScreen.close();a.mini.ready=false;c.pause().stop().destroy();}
 void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
 void png(View v,String name,boolean dialog)throws Exception{
  idle();int mode=dialog?View.MeasureSpec.AT_MOST:View.MeasureSpec.EXACTLY;
  v.measure(View.MeasureSpec.makeMeasureSpec(360,mode),View.MeasureSpec.makeMeasureSpec(800,mode));v.layout(0,0,v.getMeasuredWidth(),v.getMeasuredHeight());v.getViewTreeObserver().dispatchOnPreDraw();
  Bitmap bitmap=Bitmap.createBitmap(v.getWidth(),v.getHeight(),Bitmap.Config.ARGB_8888);v.draw(new Canvas(bitmap));Path f=Path.of(System.getProperty("preview.dir"));Files.createDirectories(f);try(var out=Files.newOutputStream(f.resolve(name+".png"))){assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));}finally{bitmap.recycle();}
 }
 @Test public void allFourTeamsVisibleAndTimerTintFollowsWinner()throws Exception{
  a.mini.ready=true;a.mini.physicalConnected=true;a.remoteMode=true;a.game.externalControl=true;a.game.newGame();a.game.adoptController(Game.WON,2,1,18000,a.now());a.gameHub.chooseButtons();a.render();png(a.getWindow().getDecorView(),"game-360",false);
  for(int i=0;i<4;i++){Rect rect=new Rect();assertNotNull(a.tiles[i]);assertTrue("team "+i,a.tiles[i].getGlobalVisibleRect(rect));assertTrue("full team "+i,rect.height()>=a.tiles[i].getHeight()-2);}
  assertEquals(a.game.colors[1],a.meter.tint);
 }
 @Test public void reminderExplicitButtonsAndNoOutsideDismiss()throws Exception{
  a.otaNotice.firmware=2160032;a.otaNotice.checkedVersion="OTA2_LOCAL_2160031";a.otaNotice.show(false);
  AlertDialog d=a.otaNotice.notice;assertNotNull(d);assertTrue(d.isShowing());assertEquals(Gravity.CENTER,d.getWindow().getAttributes().gravity);
  png(d.getWindow().getDecorView(),"update-reminder",true);
  assertNotNull(ActivitySmokeTest.findText(d.getWindow().getDecorView(),"Пізніше"));
  MotionEvent e=MotionEvent.obtain(0,0,MotionEvent.ACTION_OUTSIDE,-20,-20,0);
  try{assertFalse(d.onTouchEvent(e));assertTrue(d.isShowing());}finally{e.recycle();d.dismiss();}
 }
 @Test public void supportedButtonStageEditorReadsAndSavesCorrectStage()throws Exception{
  a.mini.ready=true;a.mini.physicalConnected=true;a.mini.firmwareVersion="OTA2_LOCAL_2160032";
  WirelessScreen s=a.wirelessScreen;s.show();
  byte[] row=new byte[20];row[0]=0x6b;row[1]=4;row[6]=1;row[7]=1;row[8]=42;row[14]=(byte)(4020&255);row[15]=(byte)(4020>>8);row[18]=(byte)136;MiniPacket.checksum(row);s.receive(row);
  byte[] version=new byte[20];version[0]=0x72;version[1]=4;version[3]=42;FirmwareFile.word(version,9,2160032);MiniPacket.checksum(version);s.receive(version);
  s.options[0]=new byte[]{1,0,2,4,35,50,10,1,10,10,(byte)255,0,0};s.editOptions(0);idle();
  png(s.optionsDialog.getWindow().getDecorView(),"button-supported",true);
  TextView open=ActivitySmokeTest.findText(s.optionsDialog.getWindow().getDecorView(),"Вибрати етап гри");assertNotNull(open);assertTrue(open.performClick());idle();
  AlertDialog stages=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertEquals(16,stages.getListView().getCount());
  png(stages.getWindow().getDecorView(),"button-stages",true);
  ListView list=stages.getListView();a.mini.commands.clear();list.performItemClick(list.getAdapter().getView(12,null,list),12,12);
  assertEquals(12,a.mini.commands.peekLast()[2]&255);assertEquals(12,a.mini.commands.peekLast()[4]&255);
  byte[] p=new byte[20];p[0]=0x6e;p[1]=4;p[2]=0;p[3]=12;p[4]=1;p[5]=7;p[6]=100;p[7]=50;p[8]=10;p[9]=0;p[10]=(byte)255;p[11]=0;MiniPacket.checksum(p);s.receive(p);idle();
  assertNotNull(s.stageDialog);png(s.stageDialog.getWindow().getDecorView(),"button-stage-style",true);
  a.mini.commands.clear();s.stageDialog.getButton(-1).performClick();assertFalse(a.mini.commands.isEmpty());byte[] written=a.mini.commands.peekLast();assertEquals(11,written[2]&255);assertEquals(12,written[4]&255);
  s.stageDialog.dismiss();s.optionsDialog.dismiss();
 }
  private OtaNotice readyCatalogue() {
    OtaNotice reminder = a.otaNotice;
    reminder.stop();
    OtaCommandJournalTest.connect(a);
    a.remoteMode = true;
    a.game.externalControl = true;
    reminder.recovery.checked = a.mini.gatt;
    reminder.checkedGatt = a.mini.gatt;
    reminder.checkedVersion = a.mini.firmwareVersion;
    reminder.firmware = OtaCommandJournalTest.TARGET;
    reminder.firmwareCatalogueChecked = true;
    reminder.nextCheck = Long.MAX_VALUE;
    reminder.querying = false;
    a.mini.busy = true; // No transport writes.
    assertFalse(ProductDialog.hasOpen(a));
    return reminder;
  }

  private void tick(OtaNotice reminder) {
    a.handler.removeCallbacks(reminder.tick);
    reminder.tick.run();
  }

  @Test @Config(shadows=ReadableGattShadow.class)
  public void routineUpdateWaitsForTheHostToLeaveTheRound() {
    OtaNotice reminder = readyCatalogue();
    a.gameHub.chooseButtons();
    a.game.round = 12;
    for (int phase : new int[]{Game.WON, Game.EXPIRED, Game.PAUSED, Game.DONE,
        Game.READING, Game.ARMING, Game.OPEN}) {
      a.game.phase = phase;
      tick(reminder);
      assertNull("No modal over a live host screen, phase " + phase, reminder.notice);
      assertTrue("Not silently snoozed", reminder.canRemind());
    }
    a.game.phase = Game.GAME_OVER;
    a.gameHub.backToChooser();
    tick(reminder);
    assertNotNull("A queued update is still available outside play", reminder.notice);
    assertTrue(reminder.notice.isShowing());
  }

  @Test @Config(shadows=ReadableGattShadow.class)
  public void remoteConsoleDoesNotLoseFocusToAnUpdate() throws Exception {
    OtaNotice reminder = readyCatalogue();
    a.gameHub.backToChooser();
    ((java.util.concurrent.ThreadPoolExecutor)
        org.robolectric.util.ReflectionHelpers.getField(a.remote, "io")).shutdownNow();
    a.mini.observeLampWifi(new org.json.JSONObject().put("wifiSta", true)
        .put("wifiConfigured", true).put("ip", "192.168.0.40"));
    a.remote.show();
    android.app.Dialog panel = org.robolectric.util.ReflectionHelpers.getField(a.remote, "dialog");
    assertTrue(panel.isShowing());
    tick(reminder);
    assertNull("No automatic modal on a full-screen remote", reminder.notice);
    panel.dismiss();
    idle();
    tick(reminder);
    assertNotNull(reminder.notice);
    assertTrue(reminder.notice.isShowing());
  }

}
