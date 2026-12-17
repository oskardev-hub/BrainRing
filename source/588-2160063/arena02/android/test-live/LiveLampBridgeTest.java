package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.os.Looper;
import android.view.*;
import android.widget.EditText;
import android.widget.TextView;
import java.io.*;
import java.net.Socket;
import java.net.SocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Real native ScenarioService; the HTTP socket, time, radio, flash and identity are simulated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class LiveLampBridgeTest {
  private Process lamp;
  private BufferedReader replies;
  private PrintStream requests;
  private ActivityController<MainActivity> controller;
  private MainActivity app;
  private ArenaOperatorLan.Route previous;
  private View screen;
  private volatile String issue;
  private LiveHostPictures pictures;
  private final List<String> commands=Collections.synchronizedList(new ArrayList<>());

  private synchronized String rpc(String value) throws IOException {
    requests.println(value);
    String response=replies.readLine();
    if (response==null) throw new IOException("native bridge exited");
    if (!response.startsWith("200 ")) issue="native request rejected: "+response.substring(0,3);
    return response.substring(4);
  }

  private final class Local extends Socket {
    ByteArrayOutputStream out=new ByteArrayOutputStream();
    @Override public void connect(SocketAddress addr,int timeout) {}
    @Override public void setSoTimeout(int timeout) {}
    @Override public OutputStream getOutputStream(){return out;}
    @Override public InputStream getInputStream() throws IOException {
      String request=out.toString("UTF-8"), body;
      if (request.startsWith("POST ")) {
        String json=request.substring(request.indexOf("\r\n\r\n")+4);
        commands.add(json);body=rpc("POST "+json);
      } else {
        String path=request.split(" ")[1];
        body=rpc("GET "+path.substring(ArenaOperatorLan.SCENARIOS.length()));
      }
      String response="HTTP/1.1 200 OK\r\nContent-Length: "+body.getBytes(StandardCharsets.UTF_8).length+"\r\n\r\n"+body;
      return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));
    }
  }

  @Before public void setup() throws Exception{
    lamp=new ProcessBuilder(System.getenv("BR_LIVE_BRIDGE")).redirectError(ProcessBuilder.Redirect.INHERIT).start();
    replies=new BufferedReader(new InputStreamReader(lamp.getInputStream(),StandardCharsets.UTF_8));
    requests=new PrintStream(lamp.getOutputStream(),true,"UTF-8");
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=controller.get(); app.otaNotice.stop();
    previous=ArenaOperatorLan.route; ArenaOperatorLan.route=a -> new Local();
    screen=StageJourneyTest.console(app);
    pictures=new LiveHostPictures();
    pictures.app=app; pictures.screen=screen; pictures.w=360; pictures.h=800;
    setField(getField(app.remote,"lamp"),"token","00000000000000000000000000000000");
    poll();
  }

  @After public void close() throws Exception{
    if (app!=null) {
      ((Dialog)getField(app.remote,"dialog")).dismiss();setField(app.remote,"dialog",null);
      ThreadPoolExecutor pool=getField(app.remote,"io");
      pool.shutdownNow();pool.awaitTermination(3,TimeUnit.SECONDS);
      ArenaOperatorLan.route=previous;
      controller.pause().stop().destroy();
    }
    if (requests!=null) {requests.println("QUIT");requests.close();}
    if (lamp!=null && !lamp.waitFor(3,TimeUnit.SECONDS)) lamp.destroyForcibly();
  }

  private void settle() throws Exception{
    ThreadPoolExecutor pool=getField(app.remote,"io");
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(6);
    int stable=0;
    while (stable<3 && System.nanoTime()<until) {
      Shadows.shadowOf(Looper.getMainLooper()).idle();
      if (pool.getCompletedTaskCount()==pool.getTaskCount() && !(boolean)getField(app.remote,"polling")
          && !(boolean)getField(app.remote,"busy")) stable++;
      else {stable=0; Thread.yield();}
    }
    assertNull(issue,issue);
    assertEquals("console did not settle",3,stable);
  }
  private JSONObject state(){return getField(app.remote,"state");}
  private JSONObject arena() throws Exception {return state().getJSONObject("arena");}
  private int score() throws Exception {return state().getJSONArray("teams").getJSONObject(0).getInt("score");}
  private void poll() throws Exception {callInstanceMethod(app.remote,"poll");settle();}
  private void check(String phase,int q,int score) throws Exception{
    assertEquals(phase,arena().getString("phase")); assertEquals(q,arena().getInt("q")); assertEquals(score,score());
    System.out.println("LIVE phase="+phase+" q="+q+" score="+score+" rev="+state().getLong("rev")+" boot="+state().getLong("boot")+" paused="+arena().getBoolean("paused"));
  }
  private TextView find(View root,String word){
    if (root.getVisibility()!=View.VISIBLE) return null;
    if(root instanceof TextView && (word==null ? root instanceof EditText : ((TextView)root).getText().toString().contains(word)))return (TextView)root;
    if(root instanceof ViewGroup) for(int i=0;i<((ViewGroup)root).getChildCount();i++){
      TextView v=find(((ViewGroup)root).getChildAt(i),word); if(v!=null)return v;
    }
    return null;
  }
  private void tap(String word)throws Exception{
    TextView v=find(screen,word);assertNotNull("Missing control in "+arena().optString("phase"),v);
    assertTrue(v.isEnabled());assertTrue(v.performClick());settle();
  }
  private AlertDialog sheet(){
    AlertDialog d=getField(app.remote,"confirmDialog");assertNotNull(d);assertTrue(d.isShowing());return d;
  }
  private void accept()throws Exception{sheet().getButton(AlertDialog.BUTTON_POSITIVE).performClick();settle();}
  private void mark()throws Exception{sheet().getListView().performItemClick(null,0,0);settle();}
  private void bid(int value)throws Exception{
    tap("Команда 1 · додати ставку");
    find(sheet().getWindow().getDecorView(),null).setText(Integer.toString(value));
    accept();
    assertEquals(value,arena().getJSONArray("entries").getJSONObject(0).getInt("bid"));
  }

  @Test public void remoteOwnsAFullRoundTripIncludingPowerLossAndTwoAuctions() throws Exception{
    check("answer",0,0);
    assertTrue(new JSONObject(rpc("GET public")).toString().indexOf("Секрет")<0);
    rpc("REBOOT");poll();check("answer",0,0);
    assertTrue(arena().getBoolean("technical"));
    assertEquals("7",((TextView)getField(app.remote,"timer")).getText().toString());
    assertEquals(7000,arena().getJSONObject("timer").getInt("left"),25);
    System.out.println("LIVE recovered technical pause, question=1 score=0 left_ms="+arena().getJSONObject("timer").getInt("left"));
    pictures.shot("native-01-resume");
    tap("Продовжити гру");check("answer",0,0);
    tap("Правильно");check("resolved",0,100);
    assertTrue(new JSONObject(rpc("DUPLICATE")).getBoolean("duplicate"));poll();check("resolved",0,100);
    tap("Наступне питання");check("ready",1,100);
    tap("Почати час на запис");check("writing",1,100);
    tap("Зупинити час");check("entry",1,100);
    tap("Команда 1 · оцінити");mark();check("entry",1,100);
    pictures.shot("native-02-written");
    tap("Зафіксувати результати");accept();check("resolved",1,300);
    tap("Наступне питання");tap("Почати ставки");check("bidding",2,300);
    bid(75);tap("Закрити ставки");accept();check("entry",2,300);
    tap("Команда 1 · 75 · оцінити");mark();
    tap("Зафіксувати результати");accept();check("resolved",2,375);
    tap("Наступне питання");tap("Почати ставки");check("bidding",3,375);
    bid(100);tap("Закрити ставки");accept();check("answer",3,375);
    tap("Правильно");check("resolved",3,475);
    pictures.shot("native-03-resolved");
    tap("Завершити гру");accept();
    assertEquals("finished",arena().getString("state"));assertEquals(475,score());
    assertTrue(RemotePresentation.saved(state()));
    pictures.shot("native-04-final");
    System.out.println("LIVE finished; score="+score()+" posts="+commands.size());
  }
  private View cell(View root, int index){
    if (root.isClickable() && root.getContentDescription()!=null &&
        root.getContentDescription().toString().endsWith("питання "+(index+1))) return root;
    if(root instanceof ViewGroup) for(int i=0;i<((ViewGroup)root).getChildCount();i++) {
      View result=cell(((ViewGroup)root).getChildAt(i),index);if(result!=null)return result;
    }
    return null;
  }
  private void primary()throws Exception {
    TextView button=getField(app.remote,"primary");
    assertTrue("Missing primary: "+button.getText()+" / "+arena().optString("phase"),button.isShown()&&button.isEnabled());
    button.performClick();settle();
  }

  protected void misha(String version)throws Exception{
    rpc(version);poll();
    assertEquals(40,arena().getJSONArray("questions").length());
    String first=state().getJSONArray("teams").getJSONObject(0).getString("name");
    int count=commands.size(),written=0,auctions=0,normal=0;
    int expected=0;
    tap(first);
    assertTrue(Arrays.asList("team","card").contains(arena().getString("view")));
    primary();
    for (int i=0;i<40;i++){
      if (i==20 || i==36) primary();
      if(i<36){
        View choice=cell(getField(app.remote,"picker"),i);
        assertNotNull("Missing board cell "+i,choice);choice.performClick();settle();
      }else primary();
      check("ready",i,expected);
      assertNotNull(getField(app.remote,"question"));
      assertFalse(new JSONObject(rpc("GET public")).optJSONObject("question").has("answer"));
      String type=arena().getString("type");
      int price=arena().getInt("price");
      primary();
      if("written".equals(type)) {
        written++;
        check("writing",i,expected);
        primary();check("entry",i,expected);
        tap(first+" · оцінити");mark();primary();accept();
        expected+=price;
      } else if("auction".equals(type)){
        auctions++;
        check("bidding",i,expected);
        tap(first+" · додати ставку");
        find(sheet().getWindow().getDecorView(),null).setText("50");accept();
        primary();accept();
        if("MISHA1".equals(version)) {
          check("entry",i,expected);
          tap(first+" · 50 · оцінити");mark();primary();accept();
        } else {
          check("answer",i,expected);tap("Правильно");
        }
        expected+=50;
      } else {
        normal++;
        check("open",i,expected);rpc("PRESS");poll();check("answer",i,expected);
        if (i==24) {
          int oldSession=arena().getInt("session");
          rpc("REBOOT");poll();check("answer",i,expected);
          assertEquals(oldSession,arena().getInt("session"));
          assertTrue(arena().getBoolean("technical"));
          assertNotNull(getField(app.remote,"question"));
          primary();check("answer",i,expected);
        }
        tap("Правильно");
        expected+=price;
      }
      check("resolved",i,expected);
      if(i<36) primary(); // return to the board, never auto-select another cell
    }
    int played=0;
    for (int i=0;i<40;i++) if(arena().getJSONArray("status").getInt(i)==1)played++;
    assertEquals(40,played);
    primary();accept();
    assertEquals("finished",arena().getString("state"));assertEquals(expected,score());
    assertTrue(RemotePresentation.saved(state()));
    assertEquals(10400,score()); assertEquals(4,auctions);
    assertEquals("MISHA1".equals(version) ? 0 : 8,written); assertEquals(36-written,normal);
    System.out.println("FULL "+version+" saved=1 q=40 normal="+normal+" written="+written+" auctions="+auctions+" score="+score()+" posts="+(commands.size()-count));
  }

}
