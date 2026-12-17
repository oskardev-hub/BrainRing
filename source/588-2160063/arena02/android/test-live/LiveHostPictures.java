package com.quizbuzzer.kolyademo;

import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import java.io.*;
import org.json.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Native Views, deterministic operator observations. No radio, projector or physical phone. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class LiveHostPictures {
  MainActivity app;
  View screen;
  int w, h;
  void shot(String name) throws Exception {
    callInstanceMethod(app.remote, "render");
    screen.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    screen.layout(0,0,w,h);
    screen.getViewTreeObserver().dispatchOnPreDraw();
    Bitmap b=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    screen.draw(new Canvas(b));
    File dir=new File(System.getProperty("preview.dir"),w+"x"+h);dir.mkdirs();
    try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))){
      b.compress(Bitmap.CompressFormat.PNG,100,out);
    }
    b.recycle();
  }
  @Test public void phone() throws Exception { capture(1f); }
  @Test @Config(qualifiers="w320dp-h640dp-mdpi") public void narrow() throws Exception { capture(1.8f); }
  @Test @Config(qualifiers="w412dp-h915dp-mdpi") public void pixel() throws Exception { capture(1f); }
  void capture(float scale) throws Exception {
    ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=c.get(); app.otaNotice.stop();
    Configuration config=new Configuration(app.getResources().getConfiguration());
    w=config.screenWidthDp; h=config.screenHeightDp;
    if(scale>1){ config.fontScale=scale; app.getResources().updateConfiguration(config,app.getResources().getDisplayMetrics()); app.onConfigurationChanged(config); }
    screen=StageJourneyTest.console(app);
    JSONObject s=StageJourneyTest.renderConsole(app,"ready",false,0);
    s.put("persist",new JSONObject().put("ok",true).put("pending",false));
    JSONObject a=s.getJSONObject("arena");
    JSONObject intro=new JSONObject().put("title","Знайомство з командами").put("kind","info").put("text","Представте команди.");
    JSONObject block=new JSONObject().put("title","Поле 1").put("kind","board")
        .put("columns",new JSONArray("['Історія','Події','Міста','Герої','Постаті']"))
        .put("rows",new JSONArray("[100,200,300,400]"));
    a.put("header",new JSONObject().put("blocks",new JSONArray().put(intro).put(block)));
    JSONArray qs=new JSONArray(),status=new JSONArray();
    for(int i=0;i<40;i++){
      qs.put(new JSONArray().put("q"+i).put(i<20?1:2).put(i/4).put(i%4).put(100+100*(i%4)));
      status.put(i<6?1:0);
    }
    a.put("title","Bible Arena").put("questions",qs).put("status",status).put("type","buzzer").put("price",300);
    a.put("view","auto").put("stage",new JSONObject().put("view","auto").put("lineupSupported",true));
    JSONArray teams=new JSONArray();
    String[] names={"Соколи","Вогонь","Леви","Хвиля"},colors={"#48b2ff","#ff6657","#ffc339","#5ce7af"};
    int[] scores={400,300,100,100};
    for(int i=0;i<4;i++) teams.put(new JSONObject().put("name",names[i]).put("color",colors[i]).put("score",scores[i]).put("active",true));
    s.put("teams",teams);
    a.put("block",0).put("q",-1).put("phase","idle").put("publicView","intro");
    JSONObject opening=new JSONObject().put("intro",true).put("introVideo",true).put("teamVideos",15).put("auction","each")
      .put("rules",new JSONObject().put("buzzer",true).put("answerSeconds",5).put("captureSeconds",30).put("correct","price").put("wrong","none"));
    a.getJSONObject("stage").put("opening",opening).put("cueSupported",true);
    shot("01-intro");
    a.put("view","card").put("publicView","logo").getJSONObject("stage").put("view","card").put("team",new JSONObject().put("name","Вогонь").put("index",1));
    shot("01b-team");
    a.put("view","auto").put("publicView","board").put("block",1).put("chooser",1)
      .put("stage",new JSONObject().put("view","auto").put("cueSupported",true).put("lineupSupported",true));
    shot("01c-board");
    status.put(6,1);shot("01d-board");status.put(6,0);
    a.put("block",1).put("q",6).put("phase","ready").put("publicView","question");
    shot("02-read");
    a.put("phase","open").put("textShown",true).getJSONObject("timer").put("running",true).put("left",23000).put("total",30000);
    shot("03-open");
    a.put("phase","answer").put("player",1).getJSONObject("timer").put("left",8000).put("total",10000);
    shot("04-answer");
    a.put("paused",true).put("technical",true).put("publicView","pause").getJSONObject("timer").put("running",false);
    shot("05-pause");
    a.getJSONObject("timer").put("left",0);
    a.put("phase","resolved").put("player",-1).put("journal",new JSONArray().put(new JSONObject().put("seq",29).put("team",1).put("q",6).put("kind","award").put("delta",300)));
    teams.getJSONObject(1).put("score",600);status.put(6,1);
    shot("05b-second-pause");
    a.put("paused",false).put("technical",false).put("publicView","question");
    shot("05c-scored");
    a.put("paused",false).put("technical",false).put("phase","resolved").put("answerShown",true).put("publicView","question");
    a.put("journal",new JSONArray().put(new JSONObject().put("seq",29).put("team",1).put("q",6).put("kind","award").put("delta",300)));
    teams.getJSONObject(1).put("score",600);
    status.put(6,1);
    shot("06-verdict");
    a.put("view","blank").put("publicView","blank").getJSONObject("stage").put("view","blank");
    shot("07-hidden");
    a.put("view","auto").put("publicView","results").put("q",-1).put("phase","idle").put("state","finished").put("canStartClassic",true).getJSONObject("stage").put("view","auto");
    JSONArray rank=new JSONArray();
    for(int i : new int[]{1,0,2,3}) rank.put(new JSONObject().put("team",i).put("place",i==1 ? 1 : i==0 ? 2 : 3));
    a.getJSONObject("stage").put("final",new JSONObject().put("shown",0).put("total",4).put("ranking",rank));
    shot("08-results");
    a.put("view","final").put("publicView","final").getJSONObject("stage").put("view","final");
    shot("09-finals");
    JSONObject seq=new JSONObject().put("kind","sequence").put("title","АУКЦІОН");
    a.getJSONObject("header").getJSONArray("blocks").put(seq);
    a.put("state","running").put("q",36).put("type","auction").put("phase","bidding").put("block",2)
        .put("answerShown",false).put("textShown",false).put("view","auto").put("price",0).put("publicView","question");
    a.put("stage",new JSONObject().put("view","auto"));
    JSONArray e=new JSONArray();
    for(int i=0;i<4;i++)e.put(new JSONObject().put("team",i).put("mark","none"));
    e.getJSONObject(0).put("bid",250);
    e.getJSONObject(2).put("bid",100);
    a.put("entries",e);
    JSONObject data=new JSONObject().put("text","Скільки було апостолів?").put("answer","Дванадцять")
        .put("auction",new JSONObject().put("judge","each").put("step",1).put("stake","points"));
    setField(app.remote,"question",data);
    shot("10-bids");
    a.put("phase","entry");
    e.getJSONObject(0).put("mark","correct");
    shot("11-auction");
    a.put("type","written").put("q",15).put("block",1).put("price",400);
    e.getJSONObject(1).put("mark","wrong");
    e.getJSONObject(0).remove("bid");e.getJSONObject(2).remove("bid");
    shot("12-written");
    a.put("type","buzzer").put("q",6).put("phase","answer").put("paused",true).put("technical",true)
        .put("packageMissing",true).put("canRecoverSource",true);
    shot("13-restore");
    ((Dialog)getField(app.remote,"dialog")).dismiss();
    c.pause().stop().destroy();
  }
}
