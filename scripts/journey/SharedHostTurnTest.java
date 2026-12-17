package com.quizbuzzer.kolyademo;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** Native Android, Chromium operator and Chromium hall share one real lamp simulator. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SharedHostTurnTest {
  private Process lab;
  private BufferedReader replies;
  private PrintStream requests;
  private ActivityController<MainActivity> controller;
  private MainActivity app;
  private View screen;
  private ArenaOperatorLan.Route previous;
  private final AtomicReference<String> verdict=new AtomicReference<>();
  private int port;
  private final boolean baseline="1".equals(System.getenv("BR_HOST_BASELINE"));
  private int question=0;
  private void cue(String text) {
    if(baseline)return;
    TextView display=visible(text); Rect shown=new Rect();
    assertTrue("offscreen: "+text, display.getGlobalVisibleRect(shown) && shown.height()>0 &&
        shown.width()>0 && shown.top>=0 && shown.bottom<=800);
  }

  private JSONObject rpc(String operation) throws Exception {return rpc(new JSONObject().put("action",operation));}
  private JSONObject rpc(JSONObject request) throws Exception {
    requests.println(request);
    String reply=replies.readLine();
    assertNotNull("Chromium/real simulator process did not reply",reply);
    JSONObject response=new JSONObject(reply);
    assertTrue(request.getString("action")+": "+response.optString("error"),response.getBoolean("ok"));
    return response.getJSONObject("result");
  }

  /** The app still creates real HTTP bytes and reads the real HTTP reply.
   * Redirect only the destination of its fixture's Wi-Fi-bound socket. */
  private final class LocalSocket extends Socket {
    @Override public void connect(SocketAddress expected,int timeout) throws IOException {
      if (!(expected instanceof InetSocketAddress) ||
          !((InetSocketAddress)expected).getHostString().equals("192.168.0.40") ||
          ((InetSocketAddress)expected).getPort()!=80) throw new IOException("unexpected simulated lamp target");
      super.connect(new InetSocketAddress(InetAddress.getByAddress(new byte[]{127,0,0,1}),port),timeout);
    }
    @Override public OutputStream getOutputStream() throws IOException {
      OutputStream actual=super.getOutputStream();
      return new FilterOutputStream(actual){
        final ByteArrayOutputStream request=new ByteArrayOutputStream();
        @Override public void write(int value) throws IOException {out.write(value);request.write(value);}
        @Override public void write(byte[] value,int at,int n) throws IOException {out.write(value,at,n);request.write(value,at,n);}
        @Override public void flush() throws IOException {
          out.flush();
          String sent=new String(request.toByteArray(),StandardCharsets.UTF_8);
          int end=sent.indexOf("\r\n\r\n");
          if(end<0||!sent.startsWith("POST "+ArenaOperatorLan.SCENARIOS+"cmd "))return;
          String body=sent.substring(end+4);
          try {if("judge".equals(new JSONObject(body).optString("op")))verdict.compareAndSet(null,body);}
          catch(org.json.JSONException invalid){throw new IOException("unexpected Android body",invalid);}
        }
      };
    }
  }

  @Before public void open() throws Exception {
    previous=ArenaOperatorLan.route;
    lab=new ProcessBuilder("node",System.getenv("BR_SHARED_JS"),System.getenv("BR_SHARED_LAMP"),
        System.getenv("BR_SHARED_WEB"),System.getenv("BR_SHARED_HELPER"),System.getenv("BR_SHARED_SHOTS"))
        .redirectError(ProcessBuilder.Redirect.INHERIT).start();
    replies=new BufferedReader(new InputStreamReader(lab.getInputStream(),StandardCharsets.UTF_8));
    requests=new PrintStream(lab.getOutputStream(),true,"UTF-8");
  }
  @After public void close() throws Exception {
    if(app!=null){
      Dialog d=getField(app.remote,"dialog");if(d!=null)d.dismiss();
      ThreadPoolExecutor pool=getField(app.remote,"io");
      pool.shutdownNow();pool.awaitTermination(3,TimeUnit.SECONDS);
      controller.pause().stop().destroy();
    }
    ArenaOperatorLan.route=previous;
    if(requests!=null){requests.println("{\"action\":\"stop\"}");requests.close();}
    if(lab!=null&&!lab.waitFor(6,TimeUnit.SECONDS))lab.destroyForcibly();
  }

  private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
  private void settle() throws Exception {
    ThreadPoolExecutor pool=getField(app.remote,"io");
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(9);
    int stable=0;
    while(stable<3&&System.nanoTime()<until) {
      idle();
      if(pool.getTaskCount()==pool.getCompletedTaskCount() &&
          !(boolean)getField(app.remote,"busy")&&!(boolean)getField(app.remote,"polling"))stable++;
      else {stable=0;Thread.sleep(5);}
    }
    assertEquals("Android UI/network did not settle",3,stable);
  }
  private JSONObject awaitState(long boot,long session,String phase,boolean technical,int score) throws Exception {
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
    do {
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
      callInstanceMethod(app.remote,"poll");settle();
      JSONObject s=getField(app.remote,"state");
      if(s==null||s.optLong("boot")!=boot)continue;
      JSONObject a=s.optJSONObject("arena");
      if(a!=null&&a.optLong("session")==session&&a.optInt("q")==question&&phase.equals(a.optString("phase"))&&
          a.optBoolean("paused")==technical&&a.optBoolean("technical")==technical&&
          s.getJSONArray("teams").getJSONObject(0).getInt("score")==score)return s;
    } while(System.nanoTime()<until);
    JSONObject s=getField(app.remote,"state");
    if(s!=null){
      JSONObject a=s.optJSONObject("arena");
      fail("Expected exact Android boot/session/question/phase/score: "+boot+"/"+session+"/"+question+"/"+phase+"/"+score+
          ", observed boot="+s.optLong("boot")+", arena phase="+(a==null?"null":a.optString("phase")));
    }
    fail("Android could not complete approved operator reconnection");
    return null;
  }
  private TextView find(View root,String text) {
    if(root.getVisibility()!=View.VISIBLE)return null;
    if(root instanceof TextView&&((TextView)root).getText().toString().contains(text))return (TextView)root;
    if(root instanceof ViewGroup) {
      ViewGroup group=(ViewGroup)root;
      for(int i=0;i<group.getChildCount();i++){
        TextView hit=find(group.getChildAt(i),text);if(hit!=null)return hit;
      }
    }
    return null;
  }
  private TextView visible(String text) {
    TextView v=find(screen,text);assertNotNull("missing Android control: "+text,v);return v;
  }
  private void tap(String text) throws Exception {
    TextView v=visible(text);assertTrue(text+" disabled",v.isEnabled());
    assertTrue(text+" not wired",v.performClick());settle();
  }
  private void shot(String name) throws Exception {
    int w=360,h=800;
    screen.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
    screen.layout(0,0,w,h);
    screen.getViewTreeObserver().dispatchOnPreDraw();
    Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    File dest=new File(System.getenv("BR_SHARED_SHOTS"),name+"-android.png");
    try(FileOutputStream out=new FileOutputStream(dest)){
      screen.draw(new Canvas(image));assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
    }finally{image.recycle();}
  }

  @Test public void theSameQuestionSurvivesTwoRebootsAcrossAllThreeSurfaces() throws Exception {
    JSONObject start=rpc("begin");port=start.getInt("port");
    long session=start.getLong("session"),boot0=start.getLong("boot");
    controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=controller.get();app.otaNotice.stop();
    app.getSharedPreferences("arena-local",0).edit().putString("proof",start.getString("proof")).commit();
    ArenaOperatorLan.route=address->new LocalSocket();
    screen=StageJourneyTest.console(app);
    JSONObject before=awaitState(boot0,session,"answer",false,300);
    assertFalse(before.getJSONObject("arena").getBoolean("answerShown"));
    assertEquals(0,before.getJSONObject("arena").getInt("player"));
    assertEquals(1,before.getJSONObject("arena").getInt("clue"));
    shot("01-before-reveal");
    cue("Сині");cue("Рахунок: 300");cue("Зал · питання");cue("Правильно");
    JSONObject first=rpc("rebootBefore");long boot1=first.getLong("boot");
    assertNotEquals(boot0,boot1);
    JSONObject frozen=awaitState(boot1,session,"answer",true,300);
    assertEquals(first.getInt("left"),frozen.getJSONObject("arena").getJSONObject("timer").getInt("left"));
    assertFalse(frozen.getJSONObject("arena").getBoolean("answerShown"));
    visible("Технічна пауза");visible("Відповідає: Сині");
    assertNull(find(screen,"Правильно"));assertTrue(visible("Продовжити гру").isEnabled());
    shot("02-before-reveal-technical");

    cue("Сині · 300");cue("Зал · пауза");cue("Скоригувати залишок");cue("Продовжити гру");
    tap("Продовжити гру");
    awaitState(boot1,session,"answer",false,300);
    assertEquals(300,rpc("resumeVerified").getInt("score"));
    shot("02-resumed");cue("Зал · питання");cue("Правильно");
    tap("Правильно");
    awaitState(boot1,session,"resolved",false,400);
    assertNotNull("real outgoing Android judge frame",verdict.get());
    assertEquals(0,new JSONObject(verdict.get()).getInt("q"));
    assertEquals(400,rpc("afterJudge").getInt("score"));
    shot("03-after-android-verdict");cue("Зал · питання");cue("Питання завершено");
    JSONObject second=rpc("rebootAfter");long boot2=second.getLong("boot");
    assertNotEquals(boot1,boot2);
    assertNotEquals(boot0,boot2);
    awaitState(boot2,session,"resolved",true,400);
    visible("Технічна пауза");visible("Питання завершено");
    assertTrue(visible("Продовжити гру").isEnabled());
    shot("04-after-verdict-technical");
    JSONObject repeated=rpc(new JSONObject().put("action","replay").put("receipt",verdict.get()));
    assertTrue(repeated.getBoolean("duplicate"));
    assertEquals(400,repeated.getInt("score"));
    awaitState(boot2,session,"resolved",true,400);
    JSONObject finish=rpc("reveal");
    assertEquals(session,finish.getLong("session"));
    assertEquals(0,finish.getInt("q"));assertEquals(400,finish.getInt("score"));
    assertTrue(finish.getBoolean("answerShown"));
    assertTrue(awaitState(boot2,session,"resolved",false,400).getJSONObject("arena").getBoolean("answerShown"));
    shot("06-deliberate-reveal");cue("Зал · відповідь");
    assertEquals(1,rpc("next").getInt("q"));question=1;
    assertFalse(awaitState(boot2,session,"ready",false,400).getJSONObject("arena").getBoolean("answerShown"));
    shot("07-next");cue("Зал · питання");
    System.out.println("SHARED SESSION "+session+" q=0; boots "+boot0+"→"+boot1+"→"+boot2+
        "; actual Android Resume and judge; duplicate received; score=300→400; Web/Chromium hall revealed only after explicit action");
  }
}
