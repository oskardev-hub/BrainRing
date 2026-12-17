package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowLooper;
import static org.junit.Assert.*;

/** The actual Activity and dialog views with simulated lamp observations.
 * The resulting frames are local evidence, not photographs from real devices. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class HostEntryScreensTest {
  private MainActivity app;
  private int width, height;

  private TextView find(String text) {
    TextView view = ActivitySmokeTest.findText(app.root,text);
    assertNotNull(text,view);
    return view;
  }
  private void frame(String name) throws Exception {
    frame((View)app.root.getParent(),name,width,height);
  }
  private void frame(View view,String name,int w,int h) throws Exception {
    view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
    view.layout(0,0,w,h);
    view.getViewTreeObserver().dispatchOnPreDraw();
    String out=System.getProperty("preview.dir");
    if (out==null || out.isEmpty()) return;
    File folder = new File(out, "host/"+width+"x"+height);
    assertTrue(folder.mkdirs()||folder.isDirectory());
    Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    view.draw(new Canvas(image));
    try (FileOutputStream save=new FileOutputStream(new File(folder,name+".png"))) {
      assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,save));
    } finally { image.recycle(); }
  }

  @Test public void phone() throws Exception { capture(1); }
  @Test @Config(qualifiers="w320dp-h640dp-mdpi") public void largeText() throws Exception { capture(1.8f); }
  @Test @Config(qualifiers="w412dp-h915dp-mdpi") public void tall() throws Exception { capture(1); }
  @Test @Config(qualifiers="w840dp-h600dp-mdpi") public void wide() throws Exception { capture(1); }

  @Test public void practice() throws Exception { practice(1); }
  @Test @Config(qualifiers="w320dp-h640dp-mdpi") public void practiceLarge() throws Exception { practice(1.8f); }
  private void practice(float scale) throws Exception {
    ActivityController<MainActivity> controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app = controller.get();
    try {
      app.otaNotice.stop();
      android.provider.Settings.Global.putFloat(app.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
      Configuration q = new Configuration(app.getResources().getConfiguration());
      width=q.screenWidthDp; height=q.screenHeightDp;
      q.fontScale=scale;
      app.getResources().updateConfiguration(q,app.getResources().getDisplayMetrics());
      app.onConfigurationChanged(q);
      find("Спробувати без лампи").performClick();
      // Baseline 603 asks the host to choose and confirm a separate game.
      AlertDialog menu=ShadowAlertDialog.getLatestAlertDialog();
      if(menu!=null&&menu.isShowing()&&menu.getListView()!=null){
        menu.getListView().performItemClick(null,0,0);
        AlertDialog confirm=ShadowAlertDialog.getLatestAlertDialog();
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      }
      RehearsalScreenTest.await(()->app.localMode);
      frame("10-practice-read");
      app.primary.performClick();
      assertEquals(Game.OPEN,app.game.phase);
      frame("11-practice-open");
      app.tiles[0].performClick();
      assertEquals(Game.WON,app.game.phase);
      frame("12-practice-answer");
      app.yes.performClick();
      frame("13-practice-done");
    } finally {
      controller.pause().stop().destroy();
    }
  }
  private void capture(float scale) throws Exception {
    ActivityController<MainActivity> controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app = controller.get();
    try {
      app.otaNotice.stop();
      android.provider.Settings.Global.putFloat(app.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
      Configuration q = new Configuration(app.getResources().getConfiguration());
      width=q.screenWidthDp; height=q.screenHeightDp;
      q.fontScale=scale;
      app.getResources().updateConfiguration(q,app.getResources().getDisplayMetrics());
      app.onConfigurationChanged(q);
      frame("01-connect");
      find("Як підключити лампу").performClick();
      frame("02-help");
      app.mainScroll.scrollTo(0,10_000);
      frame("23-end-help");
      app.mainScroll.scrollTo(0,0);
      app.mini.scanning=true;
      app.mini.status("Пошук лампи…");
      app.build();
      frame("03-search");
      app.mini.scanning=false;
      app.mini.physicalConnected=app.mini.ready=app.mini.busy=true;
      app.remoteMode=app.game.externalControl=true;
      app.gameHub.backToChooser();
      frame("04-hub");
      app.mini.observeLampWifi(new JSONObject().put("wifiSta",true).put("wifiConfigured",true).put("ip","192.168.0.40"));
      frame("05-hub-ready");
      app.arenaScreen.show();
      AlertDialog dialog=ShadowAlertDialog.getLatestAlertDialog();
      ShadowLooper.idleMainLooper();
      frame(dialog.getWindow().getDecorView(),"06-projector",dialog.getWindow().getAttributes().width,ProductDialog.contentHeight(dialog));
      dialog.dismiss();
      app.mini.observeLampWifi(new JSONObject().put("wifiSta",false).put("wifiConfigured",true));
      frame("07-lost");
      int[] board={Game.OPEN,0,9,10,0,0,12,1,100,255,255,255,255,1,15,0,0,824,38};
      app.mini.boardSnapshot=board;
      app.mini.listener.snapshot(board);
      app.render();
      frame("08-in-progress");
      app.mini.ready=app.mini.physicalConnected=app.mini.busy=false;
      app.mini.lampNetwork.reset();
      app.mini.boardSnapshot=null;
      app.mini.status("Лампу не підключено");
      app.getSharedPreferences("demo",0).edit().putString("controllerAddress","AA:BB:CC:DD:EE:FA").putBoolean("rememberController",true).commit();
      Game practice=new Game(); practice.round=6; practice.scores[0]=8;
      assertTrue(app.persistence.saveRules(practice,true,app.now()));
      app.build();
      frame("09-return");
    } finally {
      app.mini.ready=app.mini.physicalConnected=false;
      controller.pause().stop().destroy();
    }
  }
}
