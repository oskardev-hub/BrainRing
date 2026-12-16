package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * The phone as the host's remote for the game that runs on the laptop.
 *
 * The laptop shows the full console and the hall screen; the lamp is the only
 * judge and score keeper. This native screen shows the host what matters in
 * their hand (the question, its answer, who is answering, the timer, the
 * scores) and sends the same commands as the laptop console through the lamp's
 * game API over Wi‑Fi. Every command carries the state revision it was made
 * from, so a stale phone can never score twice (the lamp refuses it).
 *
 * Finding the lamp: its address comes over Bluetooth (router Wi‑Fi), or the
 * phone joins the lamp's own network. Access uses the lamp's browser-approval
 * flow (BrowserAccess.h): the phone asks with its own secret, and when it is
 * also the lamp's Bluetooth owner it approves its own request (matched by the
 * comparison code) without asking the host. No code to type.
 */
final class RemoteConsole {
  private static final String PREF = "arena-local";
  private static final String API = ArenaOperatorLan.SCENARIOS;
  private final MainActivity host;
  private final ThreadPoolExecutor io = new ThreadPoolExecutor(2, 2, 5, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(8));

  // ---- finding the lamp
  private AlertDialog connectDialog;
  private boolean looking;
  private long lookupUntil;

  // ---- session with the lamp
  private Dialog dialog;
  /**
   * Everything that belongs to one lamp address: the access token, the pairing
   * code and the sign-in progress. A new address gets a new Link, and work that
   * finishes in the background for an older Link is dropped (it can never write
   * a token, a state or an access message into the new connection).
   */
  private static final class Link {
    final String address;
    volatile String token;
    volatile int code;
    /** What stops the phone from entering, in plain words; empty when signed in or still trying. */
    volatile String access = "";
    /** Comparison code of this phone's own waiting request (0 = none). */
    volatile int selfCode;
    volatile long signInAt;
    Link(String address, String token, int code) { this.address = address; this.token = token; this.code = code; }
  }
  private volatile Link lamp = new Link("", "", -1);
  private JSONObject state;
  private long lastOk, stateAt;
  private boolean polling, busy;
  private final String cid = Long.toHexString(new java.security.SecureRandom().nextLong());
  private int n;
  private String questionKey = "";
  private JSONObject question;

  // ---- views
  private TextView link, gameTitle, meta, questionText, answerText, phaseTitle, phaseNote, timer, primary, notice;
  private LinearLayout phasePanel, secondaryRow, scores, picker, answerRow;
  private VerdictBar verdictRow;

  RemoteConsole(MainActivity host) { this.host = host; io.allowCoreThreadTimeOut(true); }

  boolean visible() { return looking || connectDialog != null || dialog != null; }
  boolean remembered() { return ArenaOperatorLan.privateAddress(lastAddress()); }
  private String lastAddress() { return host.getSharedPreferences(PREF, 0).getString("ip", ""); }
  private LampNetwork network() { return host.mini == null ? null : host.mini.lampNetwork; }
  private LampHotspot hotspot() { return host.mini == null ? null : host.mini.hotspot; }

  /** CI screenshot tour only: open against a simulated lamp without Bluetooth. */
  void openForTour(String address, int code) { if (BuildInfo.TOUR) open(address, code); }

  // =====================================================================
  // Finding the lamp on Wi‑Fi
  // =====================================================================

  void show() {
    if (visible()) return;
    if (host.mini == null || !host.mini.connected()) {
      if (remembered()) open(lastAddress(), -1);
      else showNetworkHelp();
      return;
    }
    LampNetwork current = network();
    if (current != null && current.fresh(SystemClock.elapsedRealtime()) && !current.configured && current.address.isEmpty() && !hotspotReady()) {
      if (hotspotCapable()) offerHotspot(); else host.wifiScreen.showForArena();
      return;
    }
    if (connectionReady()) return;
    looking = true; lookupUntil = SystemClock.uptimeMillis() + 6000;
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Відкриваємо пульт")
        .setMessage("Шукаємо лампу в мережі Wi‑Fi. Телефон і лампа мають бути в одній мережі.")
        .setNegativeButton("Скасувати", null).setNeutralButton("Ввести адресу вручну", (d, w) -> { finishLookup(); addressPrompt(); }).create();
    connectDialog = wait;
    wait.setOnDismissListener(d -> { if (connectDialog == wait) { connectDialog = null; looking = false; host.handler.removeCallbacks(lookup); } });
    wait.show();
    lookup.run();
  }

  private final Runnable lookup = new Runnable() { public void run() {
    if (host.destroyed || !host.foreground || !looking) return;
    if (connectionReady()) return;
    if (SystemClock.uptimeMillis() >= lookupUntil || host.mini == null || !host.mini.connected()) {
      finishLookup();
      if (hotspotCapable()) offerHotspot(); else showNetworkHelp();
      return;
    }
    host.mini.readWifiStatus();
    host.handler.postDelayed(this, 550);
  }};

  private boolean connectionReady() {
    LampNetwork lan = network();
    if (lan != null && lan.fresh(SystemClock.elapsedRealtime()) && !lan.address.isEmpty()) {
      finishLookup(); open(lan.address, lan.code); return true;
    }
    if (!hotspotReady()) return false;
    finishLookup(); joinHotspot(lan == null ? -1 : lan.code);
    return true;
  }

  private void finishLookup() {
    looking = false; host.handler.removeCallbacks(lookup);
    AlertDialog current = connectDialog; connectDialog = null;
    if (current != null) current.dismiss();
  }

  private void showNetworkHelp() {
    if (host.destroyed || !host.foreground) return;
    LampNetwork lan = network();
    boolean linked = host.mini != null && host.mini.connected();
    AlertDialog prompt = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Лампа поза мережею Wi‑Fi")
        .setMessage(linked && lan != null && lan.known
            ? "Пульт працює через Wi‑Fi. Підключіть лампу до тієї ж мережі, що й ноутбук і телефон. Гра «Лише кнопки» працює і без Wi‑Fi."
            : "Підключіть лампу по Bluetooth, і застосунок сам знайде її в мережі Wi‑Fi.")
        .setPositiveButton("Налаштувати Wi‑Fi", (d, w) -> host.wifiScreen.showForArena())
        .setNeutralButton("Ввести адресу вручну", (d, w) -> addressPrompt())
        .setNegativeButton("Закрити", null).create();
    connectDialog = prompt;
    prompt.setOnDismissListener(d -> { if (connectDialog == prompt) connectDialog = null; });
    prompt.show();
  }

  private void addressPrompt() {
    if (host.destroyed) return;
    EditText field = new EditText(host);
    field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_PHONE);
    field.setHint("Наприклад, 192.168.1.40");
    String last = lastAddress();
    LinearLayout box = host.col(); box.setPadding(host.dp(16), host.dp(8), host.dp(16), 0); box.addView(field);
    if (remembered()) box.addView(host.button("Остання відома: " + last, host.SOFT, host.INK, v -> field.setText(last)));
    AlertDialog d = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Адреса лампи")
        .setMessage("Адресу лампи показано в розділі «Пристрої → Wi‑Fi лампи». Телефон і лампа мають бути в одній мережі.")
        .setView(box).setNegativeButton("Скасувати", null).setPositiveButton("Відкрити", null).create();
    connectDialog = d; d.setOnDismissListener(x -> { if (connectDialog == d) connectDialog = null; }); d.show();
    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String address = field.getText().toString().trim();
      if (!ArenaOperatorLan.privateAddress(address)) { field.setError("Введіть локальну адресу, наприклад 192.168.1.40"); return; }
      d.dismiss(); open(address, -1);
    });
  }

  void networkChanged() {
    if (looking && host.foreground) { connectionReady(); return; }
    LampNetwork lan = network();
    if (dialog != null && lan != null && lan.known && !lan.address.isEmpty() && !lan.address.equals(lamp.address) && !LampHotspot.ADDRESS.equals(lamp.address)) {
      // The lamp moved to another address on the router: follow it with a clean
      // connection. The old picture must not look fresh on the new address.
      connectTo(lan.address, lan.code);
      render();
    }
  }

  void foregrounded() {
    host.handler.removeCallbacks(lookup);
    if (looking) { lookupUntil = SystemClock.uptimeMillis() + 6000; lookup.run(); }
    if (dialog != null) { render(); host.handler.removeCallbacks(pollTick); host.handler.post(pollTick); }
  }

  void backgrounded() {
    host.handler.removeCallbacks(lookup);
    host.handler.removeCallbacks(pollTick);
    host.handler.removeCallbacks(clock);
  }

  // ---- the lamp's own Wi‑Fi network (GAME-PACKAGE.md §5)
  private boolean hotspotReady() { LampHotspot h = hotspot(); return h != null && host.mini.connected() && h.joinable(); }
  private boolean hotspotCapable() { LampHotspot h = hotspot(); return h != null && host.mini.connected() && h.known && !h.unsupported; }

  private void offerHotspot() {
    if (host.destroyed || !host.foreground || visible()) return;
    AlertDialog d = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Мережа для гри")
        .setMessage("Лампа може створити власну мережу Wi‑Fi, і роутер не знадобиться. Ноутбук і телефон підключаються до неї. Мобільний інтернет на телефоні залишиться. Налаштовується один раз.")
        .setPositiveButton("Увімкнути мережу лампи", (x, w) -> {
          if (!host.mini.setHotspotMode(LampHotspot.AUTO)) { host.toast("Зачекайте завершення поточної дії й повторіть"); return; }
          waitForHotspot();
        })
        .setNeutralButton("Підключити до роутера", (x, w) -> host.wifiScreen.showForArena())
        .setNegativeButton("Скасувати", null).create();
    connectDialog = d; d.setOnDismissListener(x -> { if (connectDialog == d) connectDialog = null; }); d.show();
  }

  private void waitForHotspot() {
    final long until = SystemClock.uptimeMillis() + 20000;
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Вмикаємо мережу лампи")
        .setMessage("Це займає кілька секунд. Якщо зараз триває питання, мережа ввімкнеться після нього.")
        .setNegativeButton("Скасувати", null).create();
    connectDialog = wait;
    final Runnable poll = new Runnable() { public void run() {
      if (connectDialog != wait || host.destroyed) return;
      if (hotspotReady()) { wait.dismiss(); joinHotspot(network() == null ? -1 : network().code); return; }
      if (SystemClock.uptimeMillis() > until) { wait.dismiss(); host.toast("Мережа лампи ще не ввімкнулася. Спробуйте за хвилину."); return; }
      host.mini.readHotspot(); host.handler.postDelayed(this, 1500);
    }};
    wait.setOnDismissListener(x -> { if (connectDialog == wait) connectDialog = null; host.handler.removeCallbacks(poll); });
    wait.show(); host.handler.postDelayed(poll, 1500);
  }

  private void joinHotspot(int lampCode) {
    final LampHotspot spot = hotspot(); if (spot == null) return;
    final String ssid = spot.ssid, password = spot.password;
    if (!LampWifiJoin.supported()) { manualHotspot(ssid, password, lampCode); return; }
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Підключаємо телефон до лампи")
        .setMessage("Мережа «" + ssid + "». Якщо Android запитає дозвіл, натисніть «Підключити».")
        .setNegativeButton("Скасувати", null).create();
    connectDialog = wait;
    final boolean[] answered = {false};
    // «Скасувати» before Android answers: withdraw the network request too, so a late
    // answer can neither keep the lamp network nor open the remote nobody waits for.
    wait.setOnDismissListener(x -> { if (connectDialog == wait) connectDialog = null; if (!answered[0]) LampWifiJoin.cancel(host); });
    wait.show();
    LampWifiJoin.join(host, ssid, password, (joined, problem) -> {
      if (connectDialog != wait) return;
      answered[0] = true;
      wait.dismiss();
      if (host.destroyed) return;
      if (joined) open(LampHotspot.ADDRESS, lampCode); else manualHotspot(ssid, password, lampCode);
    });
  }

  /** Android 9 and older, or a refused request: the user joins in system settings once. */
  private void manualHotspot(String ssid, String password, int lampCode) {
    if (host.destroyed || !host.foreground) return;
    AlertDialog d = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Підключіться до мережі лампи")
        .setMessage("У налаштуваннях Wi‑Fi телефона виберіть мережу «" + ssid + "» і введіть пароль " + password + ". Потім поверніться сюди й натисніть «Готово».")
        .setPositiveButton("Готово", (x, w) -> open(LampHotspot.ADDRESS, lampCode))
        .setNeutralButton("Налаштування Wi‑Fi", (x, w) -> { try { host.startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); } catch (RuntimeException e) { host.toast("Відкрийте налаштування Wi‑Fi вручну"); } })
        .setNegativeButton("Скасувати", null).create();
    connectDialog = d; d.setOnDismissListener(x -> { if (connectDialog == d) connectDialog = null; }); d.show();
  }

  // =====================================================================
  // The remote screen
  // =====================================================================

  private void open(String address, int lampCode) {
    if (host.destroyed || dialog != null || !ArenaOperatorLan.privateAddress(address)) return;
    connectTo(address, lampCode);
    Dialog d = new Dialog(host, android.R.style.Theme_Material_NoActionBar);
    dialog = d;
    if (d.getWindow() != null) {
      d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
      d.getWindow().setStatusBarColor(host.BG); d.getWindow().setNavigationBarColor(host.BG);
      d.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(host.BG));
    }
    d.setContentView(buildScreen(), new ViewGroup.LayoutParams(-1, -1));
    d.setOnDismissListener(x -> {
      if (dialog != d) return;
      dialog = null; host.handler.removeCallbacks(pollTick); host.handler.removeCallbacks(clock);
      closeConfirm(null); lamp = new Link("", "", -1);
    });
    d.show();
    openedAt = SystemClock.elapsedRealtime();
    render();
    host.handler.post(pollTick);
  }

  /** One reset for a new lamp address: new Link, no state, no question, no pending confirmation. */
  private void connectTo(String address, int lampCode) {
    // Access survives the app being closed by Android: reuse the last token for this lamp address.
    lamp = new Link(address, host.getSharedPreferences(PREF, 0).getString("token:" + address, ""), lampCode);
    state = null; stateSig = ""; lastOk = 0; stateAt = 0; question = null; questionKey = ""; problem = "";
    openedAt = SystemClock.elapsedRealtime();
    closeConfirm(null);
    host.getSharedPreferences(PREF, 0).edit().putString("ip", address).apply();
  }

  private View buildScreen() {
    LinearLayout root = host.col();
    root.setBackgroundColor(host.BG);
    root.setPadding(host.dp(16), host.dp(10), host.dp(16), host.dp(12));

    LinearLayout bar = host.row(); bar.setGravity(Gravity.CENTER_VERTICAL);
    TextView back = host.button("‹", host.SOFT, host.INK, v -> { if (dialog != null) dialog.dismiss(); });
    back.setTextSize(22); back.setContentDescription("Назад"); back.setPadding(0, 0, 0, host.dp(2));
    bar.addView(back, new LinearLayout.LayoutParams(host.dp(48), host.dp(48)));
    LinearLayout titles = host.col();
    gameTitle = host.text("Пульт ведучого", 18, host.INK); gameTitle.setTypeface(UiType.display(host)); gameTitle.setSingleLine(true);
    gameTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    titles.addView(gameTitle);
    link = host.text("", 12, host.MUTED); link.setSingleLine(true); link.setEllipsize(android.text.TextUtils.TruncateAt.END);
    link.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    titles.addView(link);
    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1); tl.leftMargin = host.dp(12);
    bar.addView(titles, tl);
    TextView more = host.button("⋯", host.SOFT, host.INK, v -> moreActions());
    more.setTextSize(20); more.setContentDescription("Інші дії");
    bar.addView(more, new LinearLayout.LayoutParams(host.dp(48), host.dp(48)));
    root.addView(bar);
    host.gap(root, 12);

    ScrollView scroll = new ScrollView(host); scroll.setFillViewport(true); scroll.setVerticalScrollBarEnabled(false);
    LinearLayout body = host.col();
    scroll.addView(body);

    notice = host.text("", 14, host.INK);
    notice.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
    notice.setBackground(host.shape(UiPalette.DANGER_SOFT, 16, 0));
    notice.setVisibility(View.GONE);
    notice.setOnClickListener(v -> retry());
    body.addView(notice); host.gap(body, 10);

    LinearLayout card = host.card();
    meta = host.text("", 13, host.MUTED); card.addView(meta); host.gap(card, 8);
    questionText = host.text("", 20, host.INK); card.addView(questionText);
    answerRow = host.col();
    host.gap(answerRow, 12);
    TextView answerLabel = host.text("ВІДПОВІДЬ · бачите лише ви", 11, host.MUTED); host.bold(answerLabel); answerLabel.setLetterSpacing(.06f);
    answerRow.addView(answerLabel); host.gap(answerRow, 4);
    answerText = host.text("", 18, host.ACC); host.bold(answerText); answerRow.addView(answerText);
    card.addView(answerRow);
    body.addView(card); host.gap(body, 12);

    phasePanel = host.col(); phasePanel.setGravity(Gravity.CENTER_HORIZONTAL);
    phasePanel.setPadding(host.dp(16), host.dp(18), host.dp(16), host.dp(18));
    phaseTitle = host.text("", 24, host.INK); phaseTitle.setTypeface(UiType.display(host)); phaseTitle.setGravity(Gravity.CENTER);
    phasePanel.addView(phaseTitle);
    timer = host.text("", 44, host.INK); timer.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); timer.setFontFeatureSettings("tnum"); timer.setGravity(Gravity.CENTER);
    phasePanel.addView(timer);
    phaseNote = host.text("", 14, host.MUTED); phaseNote.setGravity(Gravity.CENTER); phasePanel.addView(phaseNote);
    body.addView(phasePanel); host.gap(body, 12);

    picker = host.col(); body.addView(picker);

    TextView scoresTitle = host.text("РАХУНОК · торкніться команди, щоб змінити", 11, host.MUTED); host.bold(scoresTitle); scoresTitle.setLetterSpacing(.06f);
    body.addView(scoresTitle); host.gap(body, 6);
    scores = host.col();
    body.addView(scores);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

    // Thumb zone: the one action that matters now.
    host.gap(root, 10);
    secondaryRow = host.row();
    root.addView(secondaryRow, new LinearLayout.LayoutParams(-1, -2));
    host.gap(root, 8);
    verdictRow = new VerdictBar(host, this::actionScope, () -> judge(true), () -> judge(false));
    root.addView(verdictRow, new LinearLayout.LayoutParams(-1, -2));
    primary = host.button("", host.ACC, host.ON_ACC, null);
    VerdictBar.protect(host, primary, this::actionScope, this::primaryAction);
    primary.setTextSize(19); primary.setMinHeight(host.dp(68));
    root.addView(primary, new LinearLayout.LayoutParams(-1, -2));
    return root;
  }

  // ---- polling (cheap: ?rev= answers {"same":true} on newer lamps)
  private final Runnable pollTick = new Runnable() { public void run() {
    if (dialog == null || host.destroyed) return;
    if (!host.foreground) return;
    poll();
    renderIfChanged();
    host.handler.postDelayed(this, 700);
  }};

  private String stateSig = "";
  /** The state without running countdowns ("left"): the clock extrapolates those locally from stateAt. */
  static String signature(Object v) {
    StringBuilder b = new StringBuilder(); sign(v, b); return b.toString();
  }
  private static void sign(Object v, StringBuilder b) {
    if (v instanceof JSONObject) {
      JSONObject o = (JSONObject) v; java.util.TreeSet<String> keys = new java.util.TreeSet<>();
      for (java.util.Iterator<String> it = o.keys(); it.hasNext();) keys.add(it.next());
      b.append('{');
      for (String k : keys) { if ("left".equals(k)) continue; b.append(k).append(':'); sign(o.opt(k), b); b.append(','); }
      b.append('}');
    } else if (v instanceof JSONArray) {
      JSONArray a = (JSONArray) v; b.append('[');
      for (int i = 0; i < a.length(); i++) { sign(a.opt(i), b); b.append(','); }
      b.append(']');
    } else b.append(v);
  }

  private void poll() {
    final Link l = lamp;
    if (polling || l.address.isEmpty()) return;
    polling = true;
    final int rev = state == null ? -1 : state.optInt("rev", -1);
    final long boot = state == null ? 0 : state.optLong("boot", 0);
    try {
      io.execute(() -> {
        JSONObject next = null; int status = 0; String why = "";
        try {
          ensureSignedIn(l);
          if (!l.token.isEmpty()) {
            ArenaOperatorLan.Reply r = call(l, "GET", "state" + (rev >= 0 ? "?rev=" + rev + "&boot=" + boot : ""), null);
            status = r.status;
            if (r.status == 200) { next = new JSONObject(new String(r.body, StandardCharsets.UTF_8)); l.access = ""; l.selfCode = 0; }
            if (r.status == 401) l.token = "";
          }
        } catch (java.net.SocketTimeoutException e) { why = "лампа не відповідає";
        } catch (java.net.ConnectException e) { why = "лампа відхилила з’єднання";
        } catch (java.net.NoRouteToHostException e) { why = "телефон не бачить мережу лампи";
        } catch (IOException e) { why = "мережа недоступна";
        } catch (org.json.JSONException e) { why = "незрозуміла відповідь лампи"; }
        final JSONObject result = next; final int code = status; final String reason = why;
        host.runOnUiThread(() -> {
          polling = false;
          if (dialog == null || l != lamp) return;
          if (result == null && !reason.isEmpty()) problem = reason;
          if (result != null) {
            problem = "";
            lastOk = SystemClock.elapsedRealtime();
            String sig = result.optBoolean("same", false) ? stateSig : signature(result);
            // 588 lamps answer the full state on every poll; only a real change may redraw,
            // otherwise the screen rebuilt every 0.7 s (CPU, battery, TalkBack, UI tests never idle).
            if (!sig.equals(stateSig)) { state = result; stateAt = lastOk; stateSig = sig; }
            fetchQuestion();
            checkConfirm();
          } else if (code == 401) l.token = "";
          if (result == null && reason.isEmpty() && l.selfCode != 0) approveOwnRequest();
          renderIfChanged();
        });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { polling = false; }
  }

  private long ownAskedAt;
  private int ownAskedCode;

  /** This phone's lasting secret for the lamp's approval list (never leaves the phone except to the lamp). */
  private String proof() {
    android.content.SharedPreferences prefs = host.getSharedPreferences(PREF, 0);
    String v = prefs.getString("proof", "");
    if (!v.matches("[0-9a-f]{32}")) {
      byte[] b = new byte[16]; new java.security.SecureRandom().nextBytes(b);
      StringBuilder hex = new StringBuilder();
      for (byte x : b) hex.append(String.format(java.util.Locale.ROOT, "%02x", x & 255));
      v = hex.toString(); prefs.edit().putString("proof", v).commit();
    }
    return v;
  }

  /**
   * Gets a LAN token. Runs on the io thread. Real lamps (588+) only know the
   * approval flow: claim with our secret (works once approved, also after a
   * lamp restart), otherwise file a request and let the Bluetooth owner approve
   * it. The 4-digit code form exists only in the CI simulator.
   */
  private void ensureSignedIn(Link l) throws IOException {
    if (!l.token.isEmpty()) return;
    long now = SystemClock.elapsedRealtime();
    if (now - l.signInAt < 1400) return;
    l.signInAt = now;
    if (l.code >= 1000 && l.code <= 9999) {
      ArenaOperatorLan.Reply r = pair(l.address, "code=" + l.code);
      if (r.status != 200) l.code = -1; else keepToken(l, r);
      if (!l.token.isEmpty()) return;
    }
    String secret = proof();
    ArenaOperatorLan.Reply r = pair(l.address, "mode=claim&proof=" + secret);
    if (keepToken(l, r)) return;
    String res = field(r, "res");
    if (!"waiting".equals(res) && !"denied".equals(res)) {
      r = pair(l.address, "mode=request&proof=" + secret);
      if (keepToken(l, r)) return;
      res = field(r, "res");
    }
    if ("waiting".equals(res)) {
      int c = 0; try { c = Integer.parseInt(field(r, "code")); } catch (NumberFormatException ignored) {}
      l.selfCode = c >= 1000 && c <= 9999 ? c : 0;
      l.access = "waiting";
    } else {
      l.selfCode = 0;
      l.access = "denied".equals(res) ? "Доступ для цього телефона відхилено. Через 3 хвилини пульт попросить дозвіл знову."
          : r.status == 429 ? "У лампи вже 4 дозволені пристрої. Відкличте старий у «Пристрої → Комп’ютер і екран залу»."
          : r.status == 503 ? "" : "Лампа не дала доступ. Пробуємо ще раз…";
    }
  }

  private ArenaOperatorLan.Reply pair(String address, String body) throws IOException {
    return ArenaOperatorLan.call(address, false, "POST", ArenaOperatorLan.API + "pair", "", body, "");
  }

  private static String field(ArenaOperatorLan.Reply r, String name) {
    try { return new JSONObject(new String(r.body, StandardCharsets.UTF_8)).optString(name, ""); }
    catch (org.json.JSONException e) { return ""; }
  }

  private boolean keepToken(Link l, ArenaOperatorLan.Reply r) {
    if (r.status != 200) return false;
    String t = field(r, "token");
    if (t.matches("[0-9a-f]{32}")) l.token = t;
    else if (r.cookie != null && r.cookie.matches("[0-9a-f]{32}") && l.code >= 1000) l.token = r.cookie;
    if (l.token.isEmpty()) return false;
    l.access = ""; l.selfCode = 0;
    host.getSharedPreferences(PREF, 0).edit().putString("token:" + l.address, l.token).apply();
    return true;
  }

  /** Our own request waits on the lamp: approve it over Bluetooth when this phone is the owner. */
  private void approveOwnRequest() {
    final Link l = lamp;
    int selfCode = l.selfCode;
    boolean linked = host.mini != null && host.mini.connected();
    if (linked) {
      long now = SystemClock.elapsedRealtime();
      if (ownAskedCode != selfCode || now - ownAskedAt > 8000) {
        ownAskedCode = selfCode; ownAskedAt = now;
        host.arenaScreen.approveOwn(selfCode);
      }
      l.access = "Дозволяємо пульт через Bluetooth…";
    } else {
      l.access = "Підключіть лампу по Bluetooth на головному екрані BrainRing, і пульт увійде сам. "
          + "Або на телефоні, що підключений до лампи, натисніть «Дозволити» для коду " + selfCode + ".";
    }
  }

  private ArenaOperatorLan.Reply call(Link l, String method, String path, byte[] body) throws IOException {
    return ArenaOperatorLan.callScenario(l.address, false, method, API + path, l.token,
        body == null ? "application/octet-stream" : "application/json", body == null ? new byte[0] : body, "");
  }

  private void fetchQuestion() {
    JSONObject a = arena(); if (a == null) return;
    int q = a.optInt("q", -1);
    String key = state.optLong("boot") + ":" + a.optLong("session") + ":" + q;
    if (q < 0) { question = null; questionKey = key; return; }
    if (key.equals(questionKey)) return;
    questionKey = key; question = null;
    final Link l = lamp;
    final String path = "question?q=" + q + "&session=" + a.optLong("session") + "&boot=" + state.optLong("boot");
    try {
      io.execute(() -> {
        JSONObject data = null;
        try {
          ArenaOperatorLan.Reply r = call(l, "GET", path, null);
          if (r.status == 200) data = new JSONObject(new String(r.body, StandardCharsets.UTF_8)).optJSONObject("data");
        } catch (IOException | org.json.JSONException ignored) {}
        final JSONObject result = data;
        host.runOnUiThread(() -> { if (l == lamp && key.equals(questionKey) && dialog != null) { question = result; if (result == null) questionKey = ""; render(); } });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { questionKey = ""; }
  }

  // ---- commands
  /** The scope of what the screen shows right now (null while a fresh state is awaited). */
  private RemoteScope scopeNow() { return RemoteScope.of(lamp.address, state); }

  private String actionScope() {
    RemoteScope scope = scopeNow();
    return scope == null ? "" : scope.toString();
  }

  /** An immediate action decided on the current screen. */
  private void command(String op, JSONObject args, String doneText) { command(scopeNow(), op, args, doneText); }

  /**
   * Sends one command in the scope the host decided on. If the game, the lamp
   * boot, the address or the revision moved on since, nothing is sent: a late
   * confirmation must never act on a newer game (the lamp would refuse it too).
   */
  private void command(RemoteScope decided, String op, JSONObject args, String doneText) {
    if (busy || dialog == null) return;
    if (state == null || SystemClock.elapsedRealtime() - lastOk >= 3500) { host.toast("Немає свіжого стану лампи. Зачекайте відновлення зв’язку."); return; }
    RemoteScope now = scopeNow();
    if (decided == null || now == null) { host.toast("Оновлюємо стан гри. Повторіть дію за секунду."); return; }
    if (!decided.same(now)) { host.toast(explain("stale")); return; }
    final Link l = lamp;
    if (!decided.address.equals(l.address)) { host.toast(explain("stale")); return; }
    JSONObject body;
    try {
      body = args == null ? new JSONObject() : new JSONObject(args.toString());
      decided.stamp(body.put("cid", cid).put("n", ++n).put("op", op));
    } catch (org.json.JSONException e) { return; }
    busy = true; render();
    final byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
    try {
      io.execute(() -> {
        JSONObject reply = null;
        try {
          ArenaOperatorLan.Reply r = call(l, "POST", "cmd", bytes);
          reply = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
          if (r.status == 503 && "busy".equals(reply.optString("err"))) reply.put("err", "busy");
        } catch (IOException | org.json.JSONException e) { reply = null; }
        final JSONObject result = reply;
        host.runOnUiThread(() -> {
          busy = false;
          if (l != lamp) { render(); return; } // the phone moved to another lamp address meanwhile
          if (result == null) host.toast("Не вдалося підтвердити дію. Подивіться на стан гри перед повтором.");
          else if (!result.optBoolean("ok", false)) host.toast(explain(result.optString("err", "")));
          else if (doneText != null) host.toast(doneText);
          stateSig = ""; // take the next poll whole, whatever it says
          if (state != null) try { state.put("rev", -1); } catch (org.json.JSONException ignored) {}
          host.handler.removeCallbacks(pollTick); host.handler.post(pollTick);
          render();
        });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { busy = false; render(); }
  }

  static String explain(String err) {
    switch (err) {
      case "stale": return "Стан змінився (ноутбук або кнопка вже діяли). Дія не виконана.";
      case "bad_phase": return "Зараз ця дія недоступна.";
      case "paused": return "Гра на паузі.";
      case "not_running": return "Гру не запущено.";
      case "busy": return "Лампа зайнята, повторіть.";
      case "waiting": return "Очікуємо дії гравців.";
      case "unauthorized": return "Телефон не має доступу до лампи.";
      case "locked": return "Це питання зараз недоступне.";
      default: return err.isEmpty() ? "Помилка" : "Лампа не виконала дію (" + err + ")";
    }
  }

  private JSONObject arena() { return state == null ? null : state.optJSONObject("arena"); }

  private void judge(boolean right) {
    JSONObject a = arena(); if (a == null) return;
    try { command("judge", new JSONObject().put("q", a.optInt("q")).put("team", a.optInt("player")).put("ok", right), null); }
    catch (org.json.JSONException ignored) {}
  }

  private void primaryAction() {
    JSONObject a = arena(); if (a == null) return;
    String kind = primaryKind(a);
    if ("finish".equals(kind)) {
      final RemoteScope decided = scopeNow();
      if (decided == null) return;
      boolean rehearsal = a.optBoolean("rehearsal");
      confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(rehearsal ? "Завершити репетицію?" : "Завершити гру?")
          .setMessage(RemoteScope.finishMessage(rehearsal))
          .setPositiveButton("Завершити", (d, w) -> command(decided, "session.finish", null, null))
          .setNegativeButton("Скасувати", null));
    } else if ("board".equals(kind)) {
      try { command("block", new JSONObject().put("block", a.optInt("block")), null); } catch (org.json.JSONException ignored) {}
    } else if ("resume".equals(kind)) command("session.resume", null, null);
    else if ("next".equals(kind)) command("next", null, null);
  }

  // ---- confirmations bound to the game they were opened for
  private AlertDialog confirmDialog;
  private RemoteScope confirmScope;

  private void confirm(RemoteScope decided, AlertDialog.Builder builder) {
    if (decided == null || dialog == null) return;
    closeConfirm(null);
    AlertDialog d = builder.create();
    confirmDialog = d; confirmScope = decided;
    d.setOnDismissListener(x -> { if (confirmDialog == d) { confirmDialog = null; confirmScope = null; } });
    d.show();
  }

  /** Closes an open confirmation whose game, lamp boot, address or revision has moved on. */
  private void checkConfirm() {
    if (confirmDialog == null) return;
    RemoteScope now = scopeNow();
    if (now == null) return; // a full state follows within a poll; judge it then
    if (!confirmScope.same(now)) closeConfirm("Стан гри змінився, тому підтвердження скасовано. Перевірте пульт і повторіть дію.");
  }

  private void closeConfirm(String why) {
    AlertDialog d = confirmDialog; confirmDialog = null; confirmScope = null;
    if (d == null) return;
    d.dismiss();
    if (why != null) host.toast(why);
  }

  /** Mirrors the laptop console's main button so both screens always agree. */
  private static String primaryKind(JSONObject a) {
    if (a.optBoolean("paused")) return "resume";
    JSONArray blocks = a.optJSONObject("header") == null ? null : a.optJSONObject("header").optJSONArray("blocks");
    JSONObject block = blocks == null ? null : blocks.optJSONObject(a.optInt("block"));
    boolean board = block != null && "board".equals(block.optString("kind"));
    int q = a.optInt("q", -1); String phase = a.optString("phase");
    if (board && q >= 0 && "resolved".equals(phase)) return "board";
    boolean lastBlock = blocks == null || a.optInt("block") + 1 >= blocks.length();
    if (!a.optBoolean("paused") && lastBlock && !hasNextQuestion(a, board) && ("idle".equals(phase) || "resolved".equals(phase))) return "finish";
    if (board && q < 0) return "";
    if ("answer".equals(phase) || "open".equals(phase) || "bidding".equals(phase)) return "";
    return "next";
  }

  private static boolean hasNextQuestion(JSONObject a, boolean board) {
    JSONArray qs = a.optJSONArray("questions"), status = a.optJSONArray("status");
    if (qs == null || status == null) return false;
    int q = a.optInt("q", -1), block = a.optInt("block");
    for (int i = 0; i < qs.length(); i++) {
      JSONArray row = qs.optJSONArray(i);
      if (row != null && row.optInt(1) == block && status.optInt(i) == 0 && (board || q < 0 || i > q)) return true;
    }
    return false;
  }

  private static String primaryLabel(JSONObject a) {
    String kind = primaryKind(a);
    switch (kind) {
      case "resume": return "Продовжити гру";
      case "board": return "Назад на поле";
      case "finish": return "Завершити гру";
      case "next": break;
      default: return "";
    }
    String phase = a.optString("phase"), type = a.optString("type");
    if ("ready".equals(phase)) {
      switch (type) {
        case "written": case "numeric": return "Почати час на запис";
        case "auction": return "Почати ставки";
        case "info": return "Далі";
        case "manual": return "Перейти до оцінювання";
        default: return "Відкрити прийом відповідей";
      }
    }
    if ("writing".equals(phase)) return "Зупинити час";
    return "Наступне питання";
  }

  // ---- rendering
  private String shown = "";
  /** Rebuilding the screen on every poll steals TalkBack focus and keeps the UI from ever going idle; redraw only on change. */
  private String renderKey(long now) {
    boolean fresh = state != null && now - lastOk < 3500;
    boolean trouble = !fresh && now - (lastOk == 0 ? openedAt : lastOk) >= 8000;
    return System.identityHashCode(state) + ":" + System.identityHashCode(question) + ":" +
        busy + ":" + fresh + ":" + trouble + ":" + problem + ":" + lamp.access + ":" + (lastOk == 0);
  }

  private void renderIfChanged() {
    if (!renderKey(SystemClock.elapsedRealtime()).equals(shown)) render();
  }

  private void render() {
    if (dialog == null || link == null) return;
    long now = SystemClock.elapsedRealtime();
    shown = renderKey(now);
    boolean fresh = state != null && now - lastOk < 3500;
    link.setText(fresh ? "● Лампа на зв’язку" + (LampHotspot.ADDRESS.equals(lamp.address) ? " · мережа лампи" : " · Wi‑Fi") :
        lastOk == 0 ? "Підключаємося до лампи…" : "● Зв’язок втрачено · відновлюємо…");
    link.setTextColor(fresh ? UiPalette.SUCCESS : lastOk == 0 ? host.MUTED : host.ACC);
    JSONObject a = arena();
    host.handler.removeCallbacks(clock);
    if (state == null) {
      String access = lamp.access;
      boolean said = !access.isEmpty() && !"waiting".equals(access);
      boolean asking = said && lamp.selfCode != 0 && (host.mini == null || !host.mini.connected());
      setPhase(asking ? "Потрібен дозвіл" : "Підключаємося…", "", said ? "Лампа знайдена в мережі" : "Чекаємо стан гри від лампи", host.SOFT, host.INK);
      meta.setText(""); questionText.setText(said ? access : "Телефон і лампа мають бути в одній мережі Wi‑Fi.");
      answerRow.setVisibility(View.GONE); verdictRow.setVisibility(View.GONE); primary.setVisibility(View.GONE);
      secondaryRow.removeAllViews(); scores.removeAllViews(); picker.removeAllViews();
      return;
    }
    JSONArray teams = state.optJSONArray("teams");
    renderScores(teams, a);
    if (a == null || !"arena".equals(state.optString("mode"))) {
      gameTitle.setText("Пульт ведучого");
      meta.setText("");
      questionText.setText("Гру з питаннями ще не запущено. Відкрийте свою гру на ноутбуці й натисніть «Почати». Телефон підхопить її сам.");
      answerRow.setVisibility(View.GONE);
      setPhase("Очікуємо гру", "", "", host.SOFT, host.INK);
      verdictRow.setVisibility(View.GONE); primary.setVisibility(View.GONE); secondaryRow.removeAllViews(); picker.removeAllViews();
      return;
    }
    gameTitle.setText(a.optString("title", "Гра"));
    String phase = a.optString("phase"); int q = a.optInt("q", -1);
    boolean paused = a.optBoolean("paused"), finished = "finished".equals(a.optString("state"));

    // Question card
    JSONArray blocks = a.optJSONObject("header") == null ? null : a.optJSONObject("header").optJSONArray("blocks");
    JSONObject block = blocks == null ? null : blocks.optJSONObject(a.optInt("block"));
    String blockTitle = block == null ? "" : block.optString("title", "");
    if (q >= 0) {
      JSONArray qs = a.optJSONArray("questions");
      int total = qs == null ? 0 : qs.length();
      int price = a.optInt("price");
      meta.setText("Питання " + (q + 1) + (total > 0 ? " з " + total : "") + (blockTitle.isEmpty() ? "" : " · " + blockTitle) + (price != 0 ? " · " + price + " " + points(price) : ""));
      String text = question == null ? "" : question.optString("text", question.optString("title", ""));
      String answer = question == null ? "" : question.optString("answer", "");
      questionText.setText(question == null ? "Завантажуємо текст питання…" : text.isEmpty() ? "Без тексту" : text);
      answerRow.setVisibility(answer.isEmpty() ? View.GONE : View.VISIBLE);
      answerText.setText(answer);
    } else {
      meta.setText(blockTitle);
      questionText.setText(finished ? "Гру завершено. Підсумки на екрані залу." : block != null && "board".equals(block.optString("kind")) ? "Оберіть питання на полі." : "Питання ще не вибрано.");
      answerRow.setVisibility(View.GONE);
    }

    // Phase panel
    JSONObject t = a.optJSONObject("timer");
    boolean running = t != null && t.optBoolean("running") && !paused;
    boolean ready = !busy && fresh && scopeNow() != null;
    if (finished) setPhase("Гру завершено", "", "", host.SOFT, host.INK);
    else if (paused) setPhase(a.optBoolean("technical") ? "Технічна пауза" : "Пауза", "", "Таймер зупинено", host.SOFT, host.ACC);
    else if ("answer".equals(phase)) {
      JSONObject team = teams == null ? null : teams.optJSONObject(a.optInt("player", -1));
      int color = teamColor(team);
      verdictRow.bind(team == null ? "Уточнюємо команду…" : team.optString("name"), color, ready && team != null);
      if (!running) verdictRow.clock("");
      setPhase("Відповідає", "", team == null ? "" : team.optString("name"), blend(color), Color.WHITE);
      phaseNote.setTextColor(Color.WHITE); phaseNote.setTextSize(26); phaseNote.setTypeface(UiType.display(host));
    } else if ("open".equals(phase)) setPhase("Прийом відповідей", "", "Команди тиснуть кнопки", 0xff1d2a20, UiPalette.SUCCESS);
    else if ("ready".equals(phase)) setPhase("Прочитайте питання", "", "Прийом відповідей ще закритий", host.SOFT, host.INK);
    else if ("writing".equals(phase)) setPhase("Команди пишуть відповіді", "", "Оцінювання — на ноутбуці", host.SOFT, host.INK);
    else if ("bidding".equals(phase)) setPhase("Ставки", "", "Ставки приймаються на ноутбуці", host.SOFT, host.INK);
    else if ("resolved".equals(phase)) setPhase("Питання завершено", "", "", host.SOFT, host.INK);
    else setPhase("Готово", "", "", host.SOFT, host.INK);
    if (running && !finished) { clock.run(); } else timer.setVisibility(View.GONE);

    // Board picker (only when a board waits for a choice)
    picker.removeAllViews();
    if (!finished && !paused && q < 0 && block != null && "board".equals(block.optString("kind"))) renderBoard(a, block);

    // Actions
    boolean answering = "answer".equals(phase) && !paused && !finished;
    verdictRow.setVisibility(answering ? View.VISIBLE : View.GONE);
    String label = finished ? "" : primaryLabel(a);
    primary.setVisibility(!answering && !label.isEmpty() ? View.VISIBLE : View.GONE);
    primary.setText(busy ? "Надсилаємо…" : fresh && !ready ? "Оновлюємо стан…" : label);
    primary.setEnabled(ready); primary.setAlpha(ready ? 1f : .5f);

    secondaryRow.removeAllViews();
    if (!finished && !paused) {
      if ("open".equals(phase)) secondary("Ніхто не відповів", () -> command("capture.close", null, null));
      if (running) secondary("+10 с", () -> { try { command("timer.add", new JSONObject().put("seconds", 10), null); } catch (org.json.JSONException ignored) {} });
      if (q >= 0 && question != null && !question.optString("answer", "").isEmpty())
        secondary(a.optBoolean("answerShown") ? "Сховати відповідь" : "Відповідь на екран", () -> {
          try { command("reveal", new JSONObject().put("answer", !a.optBoolean("answerShown")), null); } catch (org.json.JSONException ignored) {}
        });
    }
    secondaryRow.setVisibility(secondaryRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    renderTrouble(now);
  }

  private String problem = "";
  private long openedAt;
  /** After 8 s without the lamp say so, with the reason and one action; never fail silently. */
  private void renderTrouble(long now) {
    long since = lastOk == 0 ? now - openedAt : now - lastOk;
    if (state != null && now - lastOk < 3500 || since < 8000 || (state == null && !lamp.access.isEmpty())) { hideNotice(); return; }
    String where = LampHotspot.ADDRESS.equals(lamp.address) ? "мережі лампи" : "тій самій мережі Wi‑Fi, що й лампа";
    showNotice("Немає зв’язку з лампою" + (problem.isEmpty() ? "" : ": " + problem) + ". Телефон має бути в " + where + ". Торкніться, щоб спробувати ще раз.");
  }

  private final Runnable clock = new Runnable() { public void run() {
    if (!host.foreground || host.destroyed) return;
    JSONObject a = arena(); if (a == null || dialog == null) return;
    JSONObject t = a.optJSONObject("timer"); if (t == null) return;
    long left = Math.max(0, t.optLong("left") - (SystemClock.elapsedRealtime() - stateAt));
    timer.setVisibility(View.VISIBLE);
    long s = (left + 999) / 1000;
    timer.setText(s >= 60 ? (s / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", s % 60) : String.valueOf(s));
    if ("answer".equals(a.optString("phase"))) verdictRow.clock(timer.getText().toString());
    // Wake once per shown second, not four times: fewer redraws, idle UI for accessibility.
    if (left > 0) host.handler.postDelayed(this, Math.max(50, left - (s - 1) * 1000));
  }};

  private void setPhase(String title, String clockText, String note, int fill, int ink) {
    phasePanel.setBackground(host.shape(fill, 24, 0));
    phaseTitle.setText(title); phaseTitle.setTextColor(ink);
    timer.setText(clockText); timer.setTextColor(ink); timer.setVisibility(clockText.isEmpty() ? View.GONE : View.VISIBLE);
    phaseNote.setText(note); phaseNote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
    phaseNote.setTextColor(host.MUTED); phaseNote.setTextSize(14); phaseNote.setTypeface(android.graphics.Typeface.DEFAULT);
  }

  private void secondary(String label, Runnable action) {
    TextView b = host.button(label, host.SOFT, host.INK, v -> action.run());
    b.setMinHeight(host.dp(52)); b.setEnabled(!busy);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
    if (secondaryRow.getChildCount() > 0) lp.leftMargin = host.dp(8);
    secondaryRow.addView(b, lp);
  }

  private void renderScores(JSONArray teams, JSONObject a) {
    scores.removeAllViews();
    if (teams == null) return;
    int answering = a != null && "answer".equals(a.optString("phase")) ? a.optInt("player", -1) : -1;
    int shownTeams = 0;
    for (int i = 0; i < teams.length(); i++) { JSONObject t = teams.optJSONObject(i); if (t != null && t.optBoolean("active", true)) shownTeams++; }
    int perRow = Math.min(Math.max(1, shownTeams), columns(144, 4));
    LinearLayout line = null; int inLine = 0;
    for (int i = 0; i < teams.length(); i++) {
      JSONObject t = teams.optJSONObject(i); if (t == null || !t.optBoolean("active", true)) continue;
      if (line == null || inLine == perRow) {
        line = host.row(); inLine = 0;
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(-1, -2);
        if (scores.getChildCount() > 0) rl.topMargin = host.dp(8);
        scores.addView(line, rl);
      }
      final int index = i; final String name = t.optString("name");
      LinearLayout chip = host.col(); chip.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(10));
      int color = teamColor(t);
      chip.setBackground(host.shape(i == answering ? blend(color) : host.WHITE, 18, color));
      TextView label = host.text(name, 14, host.INK); label.setMaxLines(2); label.setEllipsize(android.text.TextUtils.TruncateAt.END); chip.addView(label);
      // Plain bold digits: the display face draws 0 like the letter O.
      TextView score = host.text(String.valueOf(t.optInt("score")), 24, host.INK); score.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); score.setFontFeatureSettings("tnum"); chip.addView(score);
      chip.setContentDescription(name + ", " + t.optInt("score") + " " + points(t.optInt("score")) + ". Змінити рахунок");
      chip.setOnClickListener(v -> adjustScore(index, name));
      chip.setFocusable(true);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); if (inLine > 0) lp.leftMargin = host.dp(8);
      line.addView(chip, lp); inLine++;
    }
    if (line != null) while (inLine < perRow) { line.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1)); inLine++; }
  }

  private void adjustScore(int team, String name) {
    JSONObject a = arena();
    if (a == null || !"arena".equals(state.optString("mode"))) return;
    int step = Math.max(1, Math.abs(a.optInt("price", 1)));
    String[] items = step == 1 ? new String[]{"+1 бал", "−1 бал"} : new String[]{"+" + step + " " + points(step), "−" + step + " " + points(step), "+1 бал", "−1 бал"};
    int[] deltas = step == 1 ? new int[]{1, -1} : new int[]{step, -step, 1, -1};
    final RemoteScope decided = scopeNow();
    final int q = a.optInt("q", -1);
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(name)
        .setItems(items, (d, w) -> {
          try { command(decided, "score.adjust", new JSONObject().put("team", team).put("delta", deltas[w]).put("q", q), "Рахунок змінено"); }
          catch (org.json.JSONException ignored) {}
        }).setNegativeButton("Закрити", null));
  }

  /** The console has 16 dp gutters and an 8 dp gap. Reflow instead of
   * compressing an arbitrary number of teams or prices into one row. */
  private int columns(int minDp, int cap) {
    android.content.res.Configuration config = host.getResources().getConfiguration();
    return gridColumns(config.screenWidthDp, config.fontScale, minDp, cap);
  }

  static int gridColumns(int widthDp, float fontScale, int minDp, int cap) {
    int required = Math.round(minDp * Math.max(1f, fontScale));
    return Math.max(1, Math.min(cap, (widthDp - 32 + 8) / (required + 8)));
  }

  private void renderBoard(JSONObject a, JSONObject block) {
    JSONArray qs = a.optJSONArray("questions"), status = a.optJSONArray("status");
    if (qs == null || status == null) return;
    TextView title = host.text("ОБЕРІТЬ ПИТАННЯ", 11, host.MUTED);
    host.bold(title); title.setLetterSpacing(.06f);
    picker.addView(title); host.gap(picker, 6);
    JSONArray columns = block.optJSONArray("columns");
    int blockIndex = a.optInt("block");
    java.util.Map<Integer, java.util.List<Integer>> groups = new java.util.TreeMap<>();
    for (int i = 0; i < qs.length(); i++) {
      JSONArray row = qs.optJSONArray(i);
      if (row == null || row.optInt(1) != blockIndex || status.optInt(i) != 0) continue;
      int col = Math.max(0, row.optInt(2, 0));
      if (!groups.containsKey(col)) groups.put(col, new java.util.ArrayList<>());
      groups.get(col).add(i);
    }
    int perRow = columns(80, 6);
    final RemoteScope displayed = scopeNow();
    for (int col : groups.keySet()) {
      String name = columns != null && col < columns.length() ? columns.optString(col) : "Категорія " + (col + 1);
      TextView label = host.text(name, 15, host.INK);
      host.bold(label);
      picker.addView(label);
      LinearLayout line = null;
      int used = 0;
      for (int index : groups.get(col)) {
        if (line == null || used == perRow) {
          line = host.row();
          host.gap(picker, 6);
          picker.addView(line);
          used = 0;
        }
        String price = String.valueOf(qs.optJSONArray(index).optInt(4));
        TextView cell = host.button(price, host.SOFT, host.ACC, v -> {
          try { command(displayed, "select", new JSONObject().put("q", index), null); }
          catch (org.json.JSONException ignored) {}
        });
        cell.setContentDescription(name + " · " + price + " · питання " + (index + 1));
        cell.setPadding(host.dp(4),host.dp(10),host.dp(4),host.dp(10));
        cell.setMinHeight(host.dp(48));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (used++ > 0) lp.leftMargin = host.dp(8);
        line.addView(cell, lp);
      }
      while (used++ < perRow) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
        lp.leftMargin = host.dp(8);
        line.addView(new View(host), lp);
      }
      host.gap(picker, 12);
    }
    if (groups.isEmpty()) picker.addView(host.text("Усі питання цього поля зіграно.", 14, host.MUTED));
    host.gap(picker, 12);
  }

  private void moreActions() {
    JSONObject a = arena();
    boolean running = a != null && "arena".equals(state == null ? "" : state.optString("mode")) && "running".equals(a.optString("state"));
    final RemoteScope decided = scopeNow();
    java.util.List<String> labels = new java.util.ArrayList<>(); java.util.List<Runnable> actions = new java.util.ArrayList<>();
    if (running) {
      labels.add("Скасувати останню дію"); actions.add(() -> command(decided, "undo", null, "Останню дію скасовано"));
      if (a.optBoolean("paused")) { labels.add("Продовжити гру"); actions.add(() -> command(decided, "session.resume", null, null)); }
      else { labels.add("Пауза"); actions.add(() -> command(decided, "session.pause", null, null)); }
      if (a.optInt("q", -1) >= 0 && !"resolved".equals(a.optString("phase"))) {
        labels.add("Закрити питання"); actions.add(() -> { try { command(decided, "question.close", new JSONObject().put("q", a.optInt("q")), null); } catch (org.json.JSONException ignored) {} });
      }
    }
    labels.add("Змінити адресу лампи"); actions.add(() -> { if (dialog != null) dialog.dismiss(); addressPrompt(); });
    AlertDialog.Builder menu = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Дії")
        .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
        .setNegativeButton("Закрити", null);
    // Game actions belong to the game shown when the menu opened; without one only the address item is there.
    if (running && decided != null) confirm(decided, menu); else menu.show();
  }

  /** «Ще раз»: forget the address and find the lamp again (it may have moved). */
  private void retry() {
    if (dialog != null) dialog.dismiss();
    if (host.mini != null && host.mini.connected()) show(); else if (remembered()) open(lastAddress(), -1); else show();
  }

  private void showNotice(String text) { if (notice != null) { notice.setText(text); notice.setVisibility(View.VISIBLE); } }
  private void hideNotice() { if (notice != null) notice.setVisibility(View.GONE); }

  private static int teamColor(JSONObject team) {
    try { return team == null ? 0xff888888 : Color.parseColor(team.optString("color", "#888888")); } catch (IllegalArgumentException e) { return 0xff888888; }
  }
  /** Team colour darkened into the stage background so white text stays readable. */
  private static int blend(int color) {
    int r = (Color.red(color) * 34 + 0x0c * 66) / 100, g = (Color.green(color) * 34 + 0x0d * 66) / 100, b = (Color.blue(color) * 34 + 0x10 * 66) / 100;
    return Color.rgb(r, g, b);
  }
  private static String points(int value) {
    int v = Math.abs(value) % 100, d = v % 10;
    if (v >= 11 && v <= 14) return "балів";
    return d == 1 ? "бал" : d >= 2 && d <= 4 ? "бали" : "балів";
  }

  void destroy() {
    closeConfirm(null);
    looking = false; host.handler.removeCallbacks(lookup); host.handler.removeCallbacks(pollTick); host.handler.removeCallbacks(clock);
    if (connectDialog != null) connectDialog.dismiss();
    if (dialog != null) dialog.dismiss();
    io.shutdownNow();
  }
}
