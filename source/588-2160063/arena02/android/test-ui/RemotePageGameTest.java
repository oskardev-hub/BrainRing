package com.quizbuzzer.kolyademo;

import android.app.Dialog;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;

/** A game made by AI: the phone shows the page's own controls and presses them.
 *  The lamp here is a memory socket with its real routes and reply shapes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class RemotePageGameTest {
  private ActivityController<MainActivity> controller;
  private MainActivity app;
  private View screen;
  private ArenaOperatorLan.Route previous;
  private final BlockingQueue<String> sent = new LinkedBlockingQueue<>();
  private volatile int revision = 1;
  private volatile String panel;
  private volatile boolean old, paused;

  @Before public void start() throws Exception {
    controller = StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app = controller.get(); app.otaNotice.stop();
    previous = ArenaOperatorLan.route;
    ArenaOperatorLan.route = address -> new Lamp();
    panel = sheet(100, "Обирає: Сині").toString();
    screen = StageJourneyTest.console(app);
    app.handler.post((Runnable) getField(app.remote, "pollTick"));
  }

  @After public void close() throws Exception {
    ((Dialog) getField(app.remote, "dialog")).dismiss();
    setField(app.remote, "dialog", null);
    ThreadPoolExecutor pool = getField(app.remote, "io");
    pool.shutdownNow();
    assertTrue(pool.awaitTermination(3, TimeUnit.SECONDS));
    ArenaOperatorLan.route = previous;
    controller.pause().stop().destroy();
  }

  private static JSONObject sheet(long v, String title) throws Exception {
    JSONArray cells = new JSONArray().put(new JSONObject().put("id","0").put("label","100").put("off",true))
        .put(new JSONObject().put("id","1").put("label","200"));
    return new JSONObject().put("v",v).put("session",7).put("title",title).put("text","Натисніть питання.").put("answer","Відповідь: Сатурн")
        .put("fields",new JSONArray().put(new JSONObject().put("id","bet").put("label","Ставка").put("type","number").put("value","10"))
            .put(new JSONObject().put("id","who").put("label","Хто").put("type","select-one").put("value",0).put("options",new JSONArray().put("Сині").put("Червоні"))))
        .put("board",new JSONArray().put(new JSONObject().put("title","Космос").put("cells",cells)))
        .put("actions",new JSONArray().put(new JSONObject().put("id","skip").put("label","Пропустити")).put(new JSONObject().put("id","go").put("label","Далі").put("style","primary")))
        .put("season","summer").put("seasons",new JSONArray().put(new JSONObject().put("id","snow").put("label","Сніжна")).put(new JSONObject().put("id","summer").put("label","Літня")));
  }

  private String state() throws Exception {
    JSONObject arena = new JSONObject().put("scenario","hra-vid-shi").put("q",0).put("session",7).put("player",-1).put("title","Космічна гра")
        .put("state","running").put("phase","ready").put("paused",paused).put("view","auto").put("answerShown",false).put("textShown",false).put("price",1);
    JSONArray teams = new JSONArray().put(new JSONObject().put("name","Сині").put("color","#0077dd").put("score",4))
        .put(new JSONObject().put("name","Червоні").put("color","#dd2222").put("score",3));
    JSONObject state = new JSONObject().put("rev",1).put("boot",1).put("mode","arena").put("arena",arena).put("teams",teams);
    if (!old) state.put("panel",revision).put("taps",new JSONArray().put(0));
    return state.toString();
  }

  private interface Check { boolean ok() throws Exception; }
  private void until(String why, Check check) throws Exception {
    for (int i = 0; i < 400; i++) {
      if (check.ok()) return;
      Thread.sleep(5);
      org.robolectric.shadows.ShadowLooper.idleMainLooper(60, TimeUnit.MILLISECONDS);
    }
    fail(why);
  }

  private static TextView find(View v, String text) {
    if (v.getVisibility() != View.VISIBLE) return null;
    if (v instanceof TextView && (((TextView) v).getText().toString().equals(text) || text.contentEquals(v.getContentDescription() == null ? "" : v.getContentDescription()))) return (TextView) v;
    if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) {
      TextView hit = find(((ViewGroup) v).getChildAt(i), text);
      if (hit != null) return hit;
    }
    return null;
  }
  private static boolean mentions(View v, String text) {
    if (v.getVisibility() != View.VISIBLE) return false;
    if (v instanceof TextView && ((TextView) v).getText().toString().contains(text)) return true;
    if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (mentions(((ViewGroup) v).getChildAt(i), text)) return true;
    return false;
  }
  private boolean on(String text) { TextView v = find(screen, text); return v != null && v.isEnabled(); }
  private void answer(String title) throws Exception { panel = sheet(100 + revision, title).toString(); revision++; }

  @Test public void theHostPlaysThePageFromThePhone() throws Exception {
    until("the page's own controls", () -> on("Далі") && on("Космос · 200"));
    assertTrue(mentions(screen, "Обирає: Сині")); assertTrue(mentions(screen, "Сатурн"));
    assertFalse("a played cell stays closed", on("Космос · 100"));
    for (String fake : new String[]{"Прочитайте питання", "Відкрити прийом відповідей"}) assertFalse(fake, mentions(screen, fake));
    shot("page-game");
    EditText bet = (EditText) find(screen, "10"); bet.setText("35");
    assertTrue(find(screen, "Космос · 200").performClick());
    JSONObject choice = new JSONObject(sent.poll(3, TimeUnit.SECONDS));
    assertEquals(100, choice.getLong("v")); assertEquals("1", choice.getString("id")); assertEquals("35", choice.getJSONObject("values").getString("bet"));
    assertFalse("one tap, one action", on("Далі"));
    answer("Космос за 200");
    until("the page's answer", () -> on("Далі") && mentions(screen, "Космос за 200"));
    assertTrue("typed text stays", find(screen, "35") instanceof EditText);
    assertTrue(find(screen, "Далі").performClick());
    assertEquals("go", new JSONObject(sent.poll(3, TimeUnit.SECONDS)).getString("id"));
    answer("Далі"); until("ready again", () -> on("Сезон · Літня"));
    assertTrue(sent.isEmpty());
  }

  @Test public void pauseSilenceAndAnOlderLampAreExplained() throws Exception {
    until("controls", () -> on("Далі"));
    assertTrue(find(screen, "Далі").performClick());
    until("a closed laptop is named", () -> { org.robolectric.shadows.ShadowSystemClock.advanceBy(java.time.Duration.ofMillis(40)); String t = org.robolectric.shadows.ShadowToast.getTextOfLatestToast(); return t != null && t.contains("Ноутбук не відповів"); });
    paused = true; until("paused", () -> on("Продовжити гру") && !on("Далі"));
    paused = false; old = true; until("old lamp", () -> mentions(screen, "оновіть прошивку"));
  }

  private void shot(String name) throws Exception {
    String dir = System.getProperty("preview.dir"); if (dir == null) return;
    View root = screen.getRootView();
    root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1100, View.MeasureSpec.EXACTLY));
    root.layout(0, 0, 360, 1100);
    Bitmap b = Bitmap.createBitmap(360, 1100, Bitmap.Config.ARGB_8888); root.draw(new Canvas(b));
    new File(dir).mkdirs();
    try (FileOutputStream out = new FileOutputStream(new File(dir, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, out); }
  }

  private final class Lamp extends Socket {
    final ByteArrayOutputStream output = new ByteArrayOutputStream();
    @Override public void connect(SocketAddress to, int timeout) {}
    @Override public void setSoTimeout(int timeout) {}
    @Override public OutputStream getOutputStream() { return output; }
    @Override public InputStream getInputStream() throws IOException {
      String request = output.toString("UTF-8"), body;
      try {
        if (request.startsWith("POST ") && request.contains("/panel ")) { sent.add(request.substring(request.indexOf("\r\n\r\n") + 4)); body = "{\"ok\":true,\"rev\":1}"; }
        else if (request.contains("/panel ")) body = panel;
        else if (request.contains("/state")) body = state();
        else throw new IOException("unexpected " + request);
      } catch (IOException e) { throw e; } catch (Exception e) { throw new IOException(e); }
      byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
      return new SequenceInputStream(new ByteArrayInputStream(("HTTP/1.1 200 OK\r\nContent-Length: " + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.UTF_8)), new ByteArrayInputStream(bytes));
    }
  }
}
