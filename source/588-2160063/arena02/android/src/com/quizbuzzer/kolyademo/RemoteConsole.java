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
  private static final long STATE_FRESH_MS = 3500;
  private final MainActivity host;
  private final ThreadPoolExecutor io = new ThreadPoolExecutor(2, 2, 5, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(8));

  // ---- finding the lamp
  private AlertDialog connectDialog;
  private HotspotPassword manualPassword;
  private LampWifiJoin hotspotRequest;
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
  private RemoteTimerCorrection.Receipt ownClockReceipt;

  // ---- views
  private TextView link, gameTitle, meta, questionText, answerText, phaseTitle, phaseNote, timer, primary, notice;
  private TextView phaseScore, phaseHall, pauseHint, endOnPause;
  private LinearLayout timeStrip;
  private TextView stripClock, stripHall, stripAdd;
  private LinearLayout phasePanel, secondaryRow, scores, picker, answerRow, projectorControls;
  private TextView answerLabel, reveal, showQuestion, nextClue, scoresTitle, tryAgain;
  private TextView pause, scene, returnScene, correction, recover, adjustTimer;
  private final RemoteEntryEditor editor;
  private RemoteEntryPlan entries;
  private LinearLayout entryRows;
  private android.widget.FrameLayout clockFace;
  private MainActivity.Meter signal;
  private boolean playIntros;
  private LinearLayout introTeams;
  private LinearLayout questionPanel;
  private ScrollView scroll;
  private String visibleQuestion = "";
  private VerdictBar verdictRow;

  RemoteConsole(MainActivity host) {
    this.host = host;
    io.allowCoreThreadTimeOut(true);
    editor = new RemoteEntryEditor(host, this::command, this::confirm);
  }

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
    if (connectionReady()) return;
    looking = true; lookupUntil = SystemClock.uptimeMillis() + 6000;
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Відкриваємо пульт")
        .setMessage("Шукаємо лампу в мережі Wi‑Fi. Телефон і лампа мають бути в одній мережі.")
        .setNegativeButton("Скасувати", null).setNeutralButton("Ввести адресу вручну", (d, w) -> { finishLookup(); addressPrompt(); }).create();
    connectDialog = wait;
    wait.setOnDismissListener(d -> { if (connectDialog == wait) { connectDialog = null; looking = false; host.handler.removeCallbacks(lookup); dropEnding(); } });
    wait.show();
    lookup.run();
  }

  private final Runnable lookup = new Runnable() { public void run() {
    if (host.destroyed || !host.foreground || !looking) return;
    if (connectionReady()) return;
    if (SystemClock.uptimeMillis() >= lookupUntil || host.mini == null || !host.mini.connected()) {
      finishLookup();
      showNetworkHelp();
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
    if (lan == null || !lan.fresh(SystemClock.elapsedRealtime()) || lan.configured) return false;
    finishLookup();
    showNetworkHelp();
    return true;
  }

  private void finishLookup() {
    looking = false; host.handler.removeCallbacks(lookup);
    AlertDialog current = connectDialog; connectDialog = null;
    if (current != null) current.dismiss();
  }

  private void showNetworkHelp() {
    final boolean ending = dropEnding();
    if (host.destroyed || !host.foreground) return;
    LampNetwork lan = network();
    boolean linked = host.mini != null && host.mini.connected();
    AlertDialog prompt = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(linked ? "Підключити лампу до Wi‑Fi?" : "Як підключити лампу?")
        .setMessage(linked && ending
            ? "Щоб завершити гру з телефону, ця версія лампи має бути в тій самій мережі Wi‑Fi. Або натисніть «Завершити гру» і «Закрити гру» на ноутбуці, а потім повторіть оновлення."
            : linked
            ? "Виберіть для лампи ту саму мережу, що й на телефоні та ноутбуці. Телефон залишиться у своїй мережі."
            : "Підключіть лампу по Bluetooth, і застосунок сам знайде її в мережі Wi‑Fi.")
        .setPositiveButton(linked ? "Налаштувати Wi‑Fi" : "Підключити лампу", (d, w) -> {
          if (linked) host.wifiScreen.showForArena();
          else host.withLamp(this::show);
        })
        .setNeutralButton("Ввести адресу вручну", (d, w) -> addressPrompt())
        .setNegativeButton("Закрити", null).create();
    connectDialog = prompt;
    prompt.setOnDismissListener(d -> { if (connectDialog == prompt) connectDialog = null; });
    prompt.show();
  }

  // ---- «Завершити гру й оновити» on lamps that end a game only over Wi‑Fi.
  // The wish lives exactly as long as this one connection: a cancelled search,
  // an address typed by hand or a closed remote drops it, so opening the remote
  // later can never end somebody's game by itself.
  private Runnable afterEnd;
  private long endSession;
  private int endTries;

  void endForUpdate(Runnable update) {
    if (visible()) { host.toast("Закрийте пульт і натисніть «Оновити» ще раз."); return; }
    afterEnd = update; endSession = 0; endTries = 0;
    show();
  }

  boolean ending() { return afterEnd != null; }

  private boolean dropEnding() {
    boolean had = afterEnd != null;
    afterEnd = null;
    return had;
  }

  private void continueEnding() {
    if (afterEnd == null || dialog == null || busy || viewer() || SystemClock.elapsedRealtime() - lastOk >= STATE_FRESH_MS) return;
    RemoteScope now = scopeNow();
    if (now == null) return;
    if (now.session == 0) { // the laptop closed it meanwhile
      Runnable next = afterEnd; dropEnding();
      dialog.dismiss(); next.run();
      return;
    }
    if (endSession == 0) endSession = now.session;
    String step = RemotePresentation.permitted(state, "session.close") ? "session.close"
        : RemotePresentation.permitted(state, "session.finish") ? "session.finish" : "";
    if (endSession != now.session || endTries >= 6) {
      dropEnding();
      host.toast("Лампа не завершила гру. Завершіть її тут і повторіть оновлення.");
    } else if (!step.isEmpty()) { endTries++; command(now, step, null, null); }
  }

  void joinSharedLamp() {
    if (!host.destroyed && host.foreground && !visible()) addressPrompt();
  }

  private void addressPrompt() {
    dropEnding();
    if (host.destroyed) return;
    EditText field = new EditText(host);
    field.setSingleLine(true); field.setInputType(InputType.TYPE_CLASS_PHONE);
    field.setHint("Наприклад, 192.168.1.40");
    String last = lastAddress();
    LinearLayout box = host.col(); box.setPadding(host.dp(16), host.dp(8), host.dp(16), 0); box.addView(field);
    if (remembered()) box.addView(host.button("Остання відома: " + last, host.SOFT, host.INK, v -> field.setText(last)));
    AlertDialog d = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Адреса лампи")
        .setMessage("Підключіться до того самого Wi‑Fi. На першому телефоні відкрийте «Ноутбук і проєктор», введіть тут IP лампи й підтвердьте доступ на першому телефоні.")
        .setView(box).setNegativeButton("Скасувати", null).setPositiveButton("Відкрити", null).create();
    connectDialog = d; d.setOnDismissListener(x -> { if (connectDialog == d) connectDialog = null; }); d.show();
    d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      String address = field.getText().toString().trim();
      if (!ArenaOperatorLan.privateAddress(address)) { field.setError("Введіть локальну адресу, наприклад 192.168.1.40"); return; }
      d.dismiss(); open(address, -1);
    });
  }

  void networkChanged() {
    if (manualPassword != null) manualPassword.refresh();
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

  void hideHotspotPassword() {
    if (manualPassword != null) manualPassword.hide();
  }

  void backgrounded() {
    hideHotspotPassword();
    host.handler.removeCallbacks(lookup);
    host.handler.removeCallbacks(pollTick);
    host.handler.removeCallbacks(clock);
  }

  // ---- the lamp's own Wi‑Fi network (GAME-PACKAGE.md §5)
  private boolean hotspotReady() { LampHotspot h = hotspot(); return h != null && host.mini.connected() && h.joinable(); }


  // Only the dedicated, explicitly labelled action in the projector settings may switch networks.
  void joinLampNetworkByRequest() {
    if (host.destroyed || !host.foreground || visible() || !hotspotReady()) return;
    LampNetwork lan = network();
    joinHotspot(lan == null ? -1 : lan.code);
  }

  private void joinHotspot(int lampCode) {
    final LampHotspot spot = hotspot(); if (spot == null) return;
    final String ssid = spot.ssid, password = spot.password;
    if (!LampWifiJoin.supported()) { manualHotspot(ssid, lampCode); return; }
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Підключаємо телефон до лампи")
        .setMessage("Мережа «" + ssid + "». Якщо Android запитає дозвіл, натисніть «Підключити».")
        .setNegativeButton("Скасувати", null).create();
    connectDialog = wait;
    final boolean[] answered = {false};
    // «Скасувати» before Android answers: withdraw the network request too, so a late
    // answer can neither keep the lamp network nor open the remote nobody waits for.
    wait.setOnDismissListener(x -> {
      if (connectDialog != wait) return;
      connectDialog = null;
      if (!answered[0]) releaseHotspot();
    });
    wait.show();
    hotspotRequest = LampWifiJoin.join(host, ssid, password, (joined, problem) -> {
      if (connectDialog != wait) return;
      if (!wait.isShowing() || host.destroyed || !host.ownsSession()) {
        releaseHotspot();
        wait.dismiss();
        return;
      }
      answered[0] = true;
      wait.dismiss();
      if (joined) {
        open(LampHotspot.ADDRESS, lampCode);
      } else {
        releaseHotspot();
        manualHotspot(ssid, lampCode);
      }
    });
  }

  private void releaseHotspot() {
    if (hotspotRequest != null) hotspotRequest.release();
    hotspotRequest = null;
  }

  /** Android 9 and older, or a refused request: the user joins in system settings once. */
  private void manualHotspot(String ssid, int lampCode) {
    if (host.destroyed || !host.foreground) return;
    LinearLayout body = host.col();
    body.setPadding(host.dp(18), host.dp(8), host.dp(18), host.dp(10));
    body.addView(host.text("Виберіть «" + ssid + "» у налаштуваннях Wi‑Fi телефона. Після підключення поверніться сюди й натисніть «Готово».", 15, host.INK));
    HotspotPassword password = new HotspotPassword(host, ssid);
    manualPassword = password;
    body.addView(password);
    // A dialog's neutral button would dismiss it before Android Settings returns.
    body.addView(host.button("Налаштування Wi‑Fi", host.SOFT, host.INK, v -> {
      password.hide();
      try { host.startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); }
      catch (RuntimeException e) { host.toast("Відкрийте налаштування Wi‑Fi вручну"); }
    }));
    ProductScrollView content = new ProductScrollView(host);
    content.addView(body);
    AlertDialog d = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Мережа лампи")
        .setView(content)
        .setPositiveButton("Готово", (x, w) -> open(LampHotspot.ADDRESS, lampCode))
        .setNegativeButton("Скасувати", null).create();
    connectDialog = d;
    d.setOnDismissListener(x -> {
      password.hide();
      if (manualPassword == password) manualPassword = null;
      if (connectDialog == d) connectDialog = null;
    });
    d.show();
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
      if (dropEnding()) host.toast("Гру не закрито, тому оновлення не почалося.");
      releaseHotspot();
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
    playIntros=false;
    state = null; stateSig = ""; lastOk = 0; stateAt = 0; question = null; questionKey = ""; problem = "";
    ownClockReceipt = null;
    openedAt = SystemClock.elapsedRealtime();
    closeConfirm(null);
    host.getSharedPreferences(PREF, 0).edit().putString("ip", address).apply();
  }

  private View buildScreen() {
    LinearLayout root = host.col();
    root.setBackgroundColor(host.BG);
    UiWidgets.fullScreenPadding(host, root, 12);

    LinearLayout bar = host.row(); bar.setGravity(Gravity.CENTER_VERTICAL);
    View back = host.iconButton(29, "Назад", v -> { if (dialog != null) dialog.dismiss(); });
    bar.addView(back, new LinearLayout.LayoutParams(host.dp(48), host.dp(48)));
    LinearLayout titles = host.col();
    gameTitle = host.text("Пульт ведучого", host.compact() ? 15 : 18, host.INK);
    gameTitle.setTypeface(UiType.display(host));
    gameTitle.setMaxLines(1);
    if (android.os.Build.VERSION.SDK_INT >= 28) gameTitle.setAccessibilityHeading(true);
    gameTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    titles.addView(gameTitle);
    link = host.text("", 13, host.MUTED);
    link.setMaxLines(1);
    link.setEllipsize(android.text.TextUtils.TruncateAt.END);
    link.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    titles.addView(link);
    LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
    tl.leftMargin = host.dp(host.compact() ? 6 : 12);
    bar.addView(titles, tl);
    // Pause is a safety action: reachable even when the host has scrolled.
    pause = host.button("Пауза", host.SOFT, host.INK, null);
    pause.setTextSize(14); pause.setMinHeight(host.dp(48));
    if (host.compact()) {
      pause.setText("Ⅱ");
      pause.setContentDescription("Пауза");
      pause.setMinWidth(host.dp(48));
    }
    pause.setPadding(host.dp(10),0,host.dp(10),0);
    VerdictBar.protect(host, pause, this::actionScope, () -> {
      final RemoteScope decided = scopeNow();
      command(decided, "session.pause", null, null);
    });
    LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2,-2);
    pl.leftMargin = pl.rightMargin = host.dp(6);
    bar.addView(pause, pl);
    View more = host.iconButton(19, "Інші дії", v -> moreActions());
    bar.addView(more, new LinearLayout.LayoutParams(host.dp(48), host.dp(48)));
    root.addView(bar);
    host.gap(root, 12);

    scroll = new ScrollView(host); scroll.setFillViewport(true); scroll.setVerticalScrollBarEnabled(false);
    visibleQuestion = "";
    LinearLayout body = host.col();
    scroll.addView(body);

    notice = host.text("", 14, host.INK);
    notice.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
    notice.setBackground(host.shape(UiPalette.DANGER_SOFT, 22, 0));
    notice.setVisibility(View.GONE);
    notice.setMinHeight(host.dp(52));
    notice.setFocusable(true);
    notice.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    notice.setOnClickListener(v -> retry());
    LinearLayout.LayoutParams noticeLayout = new LinearLayout.LayoutParams(-1,-2);
    noticeLayout.bottomMargin = host.dp(10);
    body.addView(notice, noticeLayout);

    boolean compact = host.compact();
    if (compact) scroll.setFadingEdgeLength(host.dp(16));
    phasePanel = host.col();
    phasePanel.setPadding(host.dp(16),host.dp(16),host.dp(16),host.dp(16));
    LinearLayout headline=host.row();
    phasePanel.addView(headline);
    LinearLayout cue = host.col();
    phaseTitle = host.text("", compact ? 17 : 19, host.INK);
    phaseTitle.setTypeface(UiType.display(host));
    if (android.os.Build.VERSION.SDK_INT >= 28) phaseTitle.setAccessibilityHeading(true);
    phaseTitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    cue.addView(phaseTitle);
    phaseNote = host.text("", 14, host.MUTED);
    phaseNote.setPadding(0,host.dp(3),0,0);
    cue.addView(phaseNote);
    phaseScore=host.text("",15,host.INK);
    host.bold(phaseScore);
    phaseScore.setPadding(0,host.dp(4),0,0);
    cue.addView(phaseScore);
    phaseHall=host.text("",14,UiPalette.INFO);
    host.bold(phaseHall);
    phaseHall.setPadding(0,host.dp(5),0,0);
    phaseHall.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    phasePanel.addView(phaseHall);
    pauseHint=host.text("",14,host.INK);
    pauseHint.setPadding(0,host.dp(8),0,0);
    phasePanel.addView(pauseHint);
    adjustTimer=host.button("Скоригувати залишок",host.SOFT,host.INK,null);
    adjustTimer.setMinHeight(host.dp(48));
    VerdictBar.protect(host,adjustTimer,this::actionScope,this::chooseFrozenClock);
    LinearLayout.LayoutParams timerAction=new LinearLayout.LayoutParams(-1,-2);
    timerAction.topMargin=host.dp(8);
    phasePanel.addView(adjustTimer,timerAction);
    headline.addView(cue,new LinearLayout.LayoutParams(0,-2,1));
    timer = host.text("", compact ? 30 : 40, host.INK);
    timer.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
    timer.setFontFeatureSettings("tnum");
    timer.setGravity(compact ? Gravity.START : Gravity.END);
    clockFace = new android.widget.FrameLayout(host);
    signal = host.new Meter();
    signal.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    clockFace.addView(signal,new android.widget.FrameLayout.LayoutParams(-1,-1));
    clockFace.addView(timer,new android.widget.FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
    LinearLayout.LayoutParams clockPosition = new LinearLayout.LayoutParams(-2,-2);
    clockPosition.leftMargin=host.dp(8);
    headline.addView(clockFace,clockPosition);
    LinearLayout.LayoutParams phaseLayout = new LinearLayout.LayoutParams(-1,-2);
    phaseLayout.bottomMargin = host.dp(10);
    if (!compact) body.addView(phasePanel,phaseLayout);

    questionPanel = host.card();
    questionPanel.setBackground(host.shape(UiPalette.VIOLET,28,0));
    meta = host.text("", 13, host.MUTED);
    meta.setPadding(0, 0, 0, host.dp(8));
    questionPanel.addView(meta);
    questionText = host.text("", compact ? 17 : 21, host.INK);
    questionText.setTypeface(UiType.medium());
    questionText.setLineSpacing(host.dp(2),1.05f);
    questionPanel.addView(questionText);
    answerRow = host.col();
    host.gap(answerRow, 12);
    answerLabel = host.text("", 14, host.MUTED); host.bold(answerLabel);
    answerLabel.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    answerRow.addView(answerLabel); host.gap(answerRow, 4);
    answerText = host.text("", 18, host.ACC); host.bold(answerText); answerRow.addView(answerText);
    questionPanel.addView(answerRow);

    // Put the private answer above the projector controls on every phone.
    LinearLayout tools = compact ? host.col() : host.row();
    projectorControls=tools;
    tools.setGravity(Gravity.TOP); // centring would push the buttons up by their lower margin
    tools.setBaselineAligned(false);
    tools.setPadding(0,0,0,0);
    showQuestion = host.button("", host.SOFT, host.INK, null);
    VerdictBar.protect(host, showQuestion, this::actionScope, this::changeQuestionVisibility);
    reveal = host.textAction("", null);
    VerdictBar.protect(host, reveal, this::actionScope, this::changeAnswerVisibility);
    for (TextView tool : new TextView[]{showQuestion,reveal}) {
      tool.setTextSize(14);
      tool.setPadding(host.dp(8),host.dp(8),host.dp(8),host.dp(8));
      tool.setMinHeight(host.dp(52));
      LinearLayout.LayoutParams lp = compact ? new LinearLayout.LayoutParams(-1,-2) : new LinearLayout.LayoutParams(0,-2,1);
      lp.bottomMargin = host.dp(8); // hidden buttons leave no gap
      tools.addView(tool,lp);
    }
    nextClue = host.textAction("Наступна підказка", null);
    VerdictBar.protect(host, nextClue, this::actionScope, this::advanceClue);
    questionPanel.addView(nextClue);
    correction = host.textAction("", null);
    VerdictBar.protect(host, correction, this::actionScope, () -> {
      if (arena()!=null) confirmCorrection(scopeNow(),RemotePresentation.latestCorrection(arena(),state.optJSONArray("teams")));
    });
    questionPanel.addView(correction);
    recover = host.button("Спробувати відновити гру",host.ACC,host.ON_ACC,null);
    VerdictBar.protect(host,recover,this::actionScope,() -> {
      final RemoteScope decided=scopeNow();
      command(decided,"session.recover",null,"Файл гри відновлено. Перевірте питання та рахунок.");
    });
    LinearLayout.LayoutParams retryLayout=new LinearLayout.LayoutParams(-1,-2);
    retryLayout.topMargin=host.dp(12);
    questionPanel.addView(recover,retryLayout);
    body.addView(questionPanel); host.gap(body,10);
    if (compact) body.addView(phasePanel,phaseLayout);

    // Keep the private reference separate from commands broadcast to players.
    body.addView(tools);
    entryRows = host.col(); body.addView(entryRows);
    scene = host.textAction("",null);
    scene.setTextSize(14);
    scene.setTextColor(host.INK);
    scene.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    scene.setBackground(new SelectBox(host.getResources().getDisplayMetrics().density));
    scene.setPadding(host.dp(16),host.dp(8),host.dp(40),host.dp(8));
    scene.setMinHeight(host.dp(52));
    VerdictBar.protect(host,scene,this::actionScope,this::stageMenu);
    returnScene = host.button("",host.SOFT,host.ACC,null);
    VerdictBar.protect(host,returnScene,this::actionScope,() -> sendView(scopeNow(),"auto",-1));
    for (TextView item : new TextView[]{scene,returnScene}) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
      lp.bottomMargin = host.dp(8);
      body.addView(item,lp);
    }
    introTeams = host.col(); body.addView(introTeams);
    picker = host.col(); body.addView(picker);

    scoresTitle = host.text("", 14, host.MUTED);
    host.bold(scoresTitle);scoresTitle.setPadding(0, host.dp(10), 0, 0);
    if (android.os.Build.VERSION.SDK_INT >= 28) scoresTitle.setAccessibilityHeading(true);
    body.addView(scoresTitle); host.gap(body, 6);
    scores = host.col();
    body.addView(scores);
    // Ending the game isn't the next step of a recovery. Keep the guarded
    // alternative with the standings, away from the one-tap resume target.
    endOnPause=host.textAction("Завершити гру",null);
    endOnPause.setTextColor(UiPalette.DANGER);
    VerdictBar.protect(host,endOnPause,this::actionScope,this::confirmFinish);
    body.addView(endOnPause);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

    // Thumb zone: the one action that matters now.
    host.gap(root, 10);
    secondaryRow = host.compact() ? host.col() : host.row();
    root.addView(secondaryRow, new LinearLayout.LayoutParams(-1, -2));
    // With narrow screens or large type, the private question comes first.
    // Keep the live cue in the existing +10 s row, not below a long question.
    timeStrip = host.row();
    timeStrip.setVisibility(View.GONE);
    LinearLayout context = host.col();
    stripClock = host.text("",15,UiPalette.SUCCESS);
    host.bold(stripClock);
    context.addView(stripClock);
    stripHall = host.text("",13,UiPalette.INFO);
    host.bold(stripHall);
    stripHall.setMaxLines(2);
    stripHall.setEllipsize(android.text.TextUtils.TruncateAt.END);
    stripHall.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    context.addView(stripHall);
    timeStrip.addView(context,new LinearLayout.LayoutParams(0,-2,1));
    stripAdd = host.button("+10 с",host.SOFT,host.INK,null);
    stripAdd.setMinWidth(host.dp(80));
    VerdictBar.protect(host,stripAdd,this::actionScope,this::extendClock);
    LinearLayout.LayoutParams addPosition = new LinearLayout.LayoutParams(-2,-2);
    addPosition.leftMargin=host.dp(8);
    timeStrip.addView(stripAdd,addPosition);
    root.addView(timeStrip,new LinearLayout.LayoutParams(-1,-2));
    host.gap(root, 8);
    verdictRow = new VerdictBar(host, this::actionScope, () -> judge(true), () -> judge(false));
    root.addView(verdictRow, new LinearLayout.LayoutParams(-1, -2));
    primary = host.button("", host.ACC, host.ON_ACC, null);
    VerdictBar.protect(host, primary, this::actionScope, this::primaryAction);
    primary.setTextSize(host.compact() ? 16 : 18); primary.setMinHeight(host.dp(60));
    root.addView(primary, new LinearLayout.LayoutParams(-1, -2));
    tryAgain = host.button("Спробувати ще раз", host.ACC, host.ON_ACC, v -> retry());
    tryAgain.setVisibility(View.GONE);
    root.addView(tryAgain, new LinearLayout.LayoutParams(-1, -2));
    return root;
  }

  // ---- polling (cheap: ?rev= answers {"same":true} on newer lamps)
  private final Runnable pollTick = new Runnable() { public void run() {
    if (dialog == null || host.destroyed) return;
    if (!host.foreground) return;
    poll();
    renderIfChanged();
    continueEnding();
    // A page on the laptop answers a choice at once; look for it more often.
    host.handler.postDelayed(this, choosing() ? 150 : RemotePresentation.pageGame(arena()) ? 350 : 700);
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
    if (polling || busy || l.address.isEmpty()) return;
    // A GET and POST may use different sockets. A pre-command response which
    // arrives after the POST must never re-enable the previous verdict. Fence
    // by local request generation, not the revision: a new boot/session may
    // legitimately restart numbering at 1.
    final int observedCommand = n;
    final long requestedAt = SystemClock.elapsedRealtime();
    polling = true;
    final String path = lastOk > 0 && requestedAt - lastOk >= STATE_FRESH_MS ? "state" : RemotePresentation.statePath(state);
    try {
      io.execute(() -> {
        JSONObject next = null; int status = 0; String why = "";
        try {
          ensureSignedIn(l);
          if (!l.token.isEmpty()) {
            ArenaOperatorLan.Reply r = call(l, "GET", path, null);
            status = r.status;
            if (r.status == 200) next = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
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
          if (observedCommand != n) {
            if (!busy && host.foreground && !host.destroyed) poll();
            return;
          }
          if (code == 401) { accessExpired(l); return; }
          final long deliveredAt = SystemClock.elapsedRealtime();
          // A delayed full state or "same" may describe what was true before a
          // disconnect. Count the entire request (including queues/approval)
          // towards the trust window. Do not make an old state authoritative.
          if (code == 200 && deliveredAt - requestedAt >= STATE_FRESH_MS) {
            renderIfChanged();
            return;
          }
          if (result == null && !reason.isEmpty()) problem = reason;
          if (result != null) {
            if (result.optBoolean("same") && scopeNow() == null) return;
            l.access = ""; l.selfCode = 0;
            problem = "";
            lastOk = requestedAt;
            String sig = result.optBoolean("same", false) ? stateSig : signature(result);
            // 588 lamps answer the full state on every poll; only a real change may redraw,
            // otherwise the screen rebuilt every 0.7 s (CPU, battery, TalkBack, UI tests never idle).
            if (!sig.equals(stateSig)) { state = result; stateAt = deliveredAt; stateSig = sig; }
            fetchQuestion();
            checkConfirm();
          }
          if (result == null && reason.isEmpty() && l.selfCode != 0) approveOwnRequest();
          renderIfChanged();
        });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { polling = false; }
  }

  /** A denied private request is not packet loss. Drop its contents and
   * scoped actions immediately. An old socket cannot revive them: a new
   * Link has to pass the normal approval flow and receive a full state. */
  private void accessExpired(Link denied) {
    if (dialog==null || denied!=lamp) return;
    lamp=new Link(denied.address,"",denied.code);
    lamp.access="Лампа не підтвердила доступ. Повторно запитуємо дозвіл.";
    state=null; stateSig=""; question=null; questionKey=""; lastOk=stateAt=0;
    openedAt=SystemClock.elapsedRealtime(); problem=""; playIntros=false;
    closeConfirm(null);
    render();
  }

  private boolean viewer() {
    return lamp.token.isEmpty() || !host.ownsSession() || RemotePresentation.readOnly(state);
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
          : r.status == 429 ? "У лампи вже 4 дозволені пристрої. Відкличте старий у «Пристрої → Гра на ноутбуці → Довірені браузери»."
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

  // ---- a game made by AI: its page on the laptop, its controls here
  private RemotePagePanel page;
  private String pageKey = "", pageFetch = "";
  private JSONObject sheet;
  private long chosenAt = 0, chosenRev = -1;

  private boolean choosing() { return chosenAt > 0; }

  /** The page's current controls. A new number in the state means they changed. */
  private void fetchPage(JSONObject a) {
    if (chosenAt > 0 && state.optLong("panel") != chosenRev) chosenAt = 0;
    else if (chosenAt > 0 && SystemClock.elapsedRealtime() - chosenAt > 5000) {
      chosenAt = 0;
      host.toast("Ноутбук не відповів. Перевірте, чи відкрита гра на ноутбуці.");
    }
    final String key = state.optLong("boot") + ":" + a.optLong("session") + ":" + state.optLong("panel");
    if (state.optLong("panel") <= 0 || key.equals(pageFetch)) return;
    pageFetch = key;
    final Link l = lamp;
    final long session = a.optLong("session");
    try {
      io.execute(() -> {
        JSONObject got = null;
        try {
          ArenaOperatorLan.Reply r = call(l, "GET", "panel", null);
          if (r.status == 200) got = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
        } catch (IOException | org.json.JSONException ignored) {}
        final JSONObject result = got;
        host.runOnUiThread(() -> {
          if (l != lamp || dialog == null || !key.equals(pageFetch)) return;
          if (result == null) { pageFetch = ""; return; }
          sheet = result.optLong("session") == session ? result : null;
          render();
        });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { pageFetch = ""; }
  }

  /** Presses one control of the page. The laptop answers by sending its panel again. */
  private void choose(JSONObject choice) {
    if (busy || choosing() || dialog == null || !host.foreground || viewer() || state == null
        || SystemClock.elapsedRealtime() - lastOk >= STATE_FRESH_MS) return;
    chosenAt = SystemClock.elapsedRealtime(); chosenRev = state.optLong("panel");
    final Link l = lamp;
    final byte[] bytes = choice.toString().getBytes(StandardCharsets.UTF_8);
    render();
    try {
      io.execute(() -> {
        int status = 0;
        try { status = call(l, "POST", "panel", bytes).status; } catch (IOException ignored) {}
        final int code = status;
        host.runOnUiThread(() -> {
          if (l != lamp || dialog == null) return;
          if (code == 401) { chosenAt = 0; accessExpired(l); return; }
          // Without a reply the choice may still have arrived: wait for the laptop, never repeat it.
          if (code != 0 && code != 200) { chosenAt = 0; host.toast("Лампа не прийняла дію. Повторіть."); render(); }
          host.handler.removeCallbacks(pollTick); host.handler.post(pollTick);
        });
      });
    } catch (java.util.concurrent.RejectedExecutionException e) { chosenAt = 0; render(); }
  }

  private static CharSequence headed(String name, String said) {
    android.text.SpannableString line = new android.text.SpannableString(name + "\n" + said);
    line.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, name.length(), 0);
    line.setSpan(new android.text.style.RelativeSizeSpan(.74f), name.length(), line.length(), 0);
    line.setSpan(new android.text.style.ForegroundColorSpan(UiPalette.MUTED), name.length(), line.length(), 0);
    return line;
  }

  private void renderPage(JSONObject a, boolean fresh, boolean ready, boolean reconnect) {
    boolean paused = a.optBoolean("paused"), old = !state.has("panel");
    showTimeStrip(false);
    clearQuestionTools();
    meta.setVisibility(View.GONE);
    adjustTimer.setVisibility(View.GONE);
    verdictRow.setVisibility(View.GONE);
    secondaryRow.removeAllViews();
    if (paused || reconnect) pause.setVisibility(View.GONE); else offer(pause, ready);
    boolean there = sheet != null && sheet.optLong("session") == a.optLong("session") && !old;
    String said = !there ? "" : sheet.optString("text"), name = !there ? "" : sheet.optString("title");
    questionText.setTextSize(host.compact() ? 17 : 21);
    questionText.setTextColor(host.INK);
    questionText.setTypeface(android.graphics.Typeface.DEFAULT);
    CharSequence shownText = old ? "Щоб керувати цією грою з телефона, оновіть прошивку лампи." :
        !there ? "Чекаємо пульт гри з ноутбука. Не закривайте там сторінку гри." :
        said.isEmpty() ? name : name.isEmpty() ? said : headed(name, said);
    if (!shownText.toString().contentEquals(questionText.getText())) questionText.setText(shownText);
    String answer = there ? sheet.optString("answer") : "";
    answerRow.setVisibility(answer.isEmpty() ? View.GONE : View.VISIBLE);
    host.put(answerLabel, "Лише для ведучого");
    host.put(answerText, answer);
    if (paused && !reconnect) setPhase("Пауза", "", "Гра на ноутбуці зупинена.", UiPalette.ACC_SOFT, host.ACC);
    else phasePanel.setVisibility(View.GONE);
    primary.setVisibility(paused && !reconnect ? View.VISIBLE : View.GONE);
    primary.setText("Продовжити гру");
    primary.setEnabled(ready); primary.setAlpha(ready ? 1f : .5f);
    if (!reconnect) secondary("Завершити гру", ready, this::confirmFinish);
    secondaryRow.setVisibility(reconnect ? View.GONE : View.VISIBLE);
    // Typed text and the keyboard survive scores and presses: rebuild only for a new panel.
    boolean live = there && ready && !paused && !reconnect && !choosing();
    String key = !there ? "" : sheet.optLong("v") + ":" + state.optLong("panel") + ":" + live;
    if (!key.isEmpty() && key.equals(pageKey) && picker.getChildCount() > 0) return;
    picker.removeAllViews();
    pageKey = key;
    if (!there) return;
    if (page == null) page = new RemotePagePanel(host, this::choose);
    page.show(picker, sheet, live, columns(96, 6));
  }

  private void fetchQuestion() {
    JSONObject a = arena(); if (a == null) return;
    if (RemotePresentation.pageGame(a) && RemotePresentation.running(a)) { question = null; questionKey = ""; fetchPage(a); return; }
    if (a.optBoolean("packageMissing") || "finished".equals(a.optString("state"))) {
      question = null;
      questionKey = "";
      return;
    }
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
          if (r.status==401) { host.runOnUiThread(()->accessExpired(l)); return; }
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
    if (busy || dialog == null || !host.foreground || viewer() || !RemotePresentation.permitted(state, op)) return;
    if ("session.resume".equals(op) && blocksClockResume()) return;
    if ("timer.correct".equals(op) &&
        (lamp.token.isEmpty() || clockSavePending() || !RemoteTimerCorrection.permits(state,args))) return;
    if (state == null || SystemClock.elapsedRealtime() - lastOk >= STATE_FRESH_MS) { host.toast("Немає свіжого стану лампи. Зачекайте відновлення зв’язку."); return; }
    RemoteScope now = scopeNow();
    if (decided == null || now == null) { host.toast("Оновлюємо стан гри. Повторіть дію за секунду."); return; }
    if (!decided.same(now)) { host.toast(explain("stale")); return; }
    final Link l = lamp;
    final int connection = host.mini.connectionGeneration;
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
          if (r.status==401) {
            host.runOnUiThread(()->{ busy=false; if (l==lamp) accessExpired(l); else render(); });
            return;
          }
          reply = new JSONObject(new String(r.body, StandardCharsets.UTF_8));
          if (r.status == 503 && "busy".equals(reply.optString("err"))) reply.put("err", "busy");
        } catch (IOException | org.json.JSONException e) { reply = null; }
        final JSONObject result = reply;
        host.runOnUiThread(() -> {
          busy = false;
          if (l != lamp) { render(); return; } // the phone moved to another lamp address meanwhile
          if (result == null) host.toast("Не вдалося підтвердити дію. Подивіться на стан гри перед повтором.");
          else if (!result.optBoolean("ok", false)) host.toast(explain(result.optString("err", "")));
          else if ("session.close".equals(op) || "session.classic".equals(op)) {
            // The server applies one scoped operation. Never chain a BLE
            // restart from here: it could belong to a different game.
            boolean fresh = "session.classic".equals(op);
            if (dialog != null && host.ownsSession()) {
              LampNetwork lan = network();
              boolean sameLamp = lan != null && l.address.equals(lan.address)
                  || LampHotspot.ADDRESS.equals(l.address) && hotspotReady();
              if (sameLamp && host.mini.connectionGeneration == connection && host.mini.connected() && !host.localMode) {
                if (host.gameHub.scenario()) host.gameHub.checkClassicRules(true);
                if (fresh) host.gameHub.chooseButtons();
              }
              final Runnable next = fresh ? null : afterEnd;
              dropEnding();
              if (next == null) host.toast(fresh ? "Розпочато гру «Лише кнопки» з нульовим рахунком." :
                  "Гру закрито. Рахунок залишився на лампі.");
              dialog.dismiss();
              if (next != null) next.run();
            }
            return;
          } else if ("timer.correct".equals(op)) {
            RemoteTimerCorrection.Receipt accepted=RemoteTimerCorrection.Receipt.accepted(decided,result);
            if (accepted!=null) ownClockReceipt=accepted;
          } else if (doneText != null) host.toast(doneText);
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
      case "storage": return "Лампа не підтвердила збереження. Звірте стан перед повтором.";
      case "timer_unsaved": return "Збереження часу не підтверджено. Гра залишається на паузі.";
      case "source_unavailable": return "Не вдалося прочитати гру. Рахунок залишається на лампі. Перевірте файл у «Іграх» і вільне місце.";
      case "stale": return "Стан змінився (ноутбук або кнопка вже діяли). Дія не виконана.";
      case "bad_phase": return "Зараз ця дія недоступна.";
      case "paused": return "Гра на паузі.";
      case "not_running": return "Гру не запущено.";
      case "busy": return "Лампа зайнята, повторіть.";
      case "waiting": return "Введіть відповіді команд і перевірте ставки.";
      case "tie": return "Однакові ставки. Оберіть команду з найвищою ставкою.";
      case "funds": return "У команди не вистачає балів. Перевірте ставку.";
      case "bad_arg": return "Перевірте введене значення й поточне питання.";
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

  private void confirmFinish() {
    final RemoteScope decided = scopeNow();
    JSONObject a = arena();
    if (decided == null || !RemotePresentation.permitted(state, "session.finish")) return;
    boolean rehearsal = a.optBoolean("rehearsal");
    String message = rehearsal || RemotePresentation.saved(state) ? RemoteScope.finishMessage(rehearsal) :
        "Збереження не підтверджено. Запишіть рахунок, перш ніж завершувати гру.";
    if (RemotePresentation.saved(state) && ("blank".equals(RemoteStage.view(a)) || "logo".equals(RemoteStage.view(a)) || "final".equals(RemoteStage.view(a)))) {
      message = "Залишиться обрана сцена: " + RemoteStage.scene(a) + ". "
          + (rehearsal ? "Репетиція не записується в історію." : "Гра збережеться в історії.");
    }
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(rehearsal ? "Завершити репетицію?" : "Завершити гру?")
        .setMessage(message)
        .setPositiveButton("Завершити", (d, w) -> command(decided, "session.finish", null, null))
        .setNegativeButton("Скасувати", null));
  }

  private void confirmClassic() {
    final RemoteScope decided = scopeNow();
    if (decided == null || !RemotePresentation.permitted(state, "session.classic")) return;
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Почати гру «Лише кнопки»?")
        .setMessage("Попередні підсумки збережено в історії. Рахунок на лампі обнулиться. Команди залишаться.")
        .setPositiveButton("Почати з нуля", (d, w) -> command(decided, "session.classic", null, null))
        .setNegativeButton("Скасувати", null));
  }

  /** Whether the buttons were already open for this question and clue: the lamp says "ready" either way. */
  private String triedAt = "";
  private boolean tried(JSONObject a) {
    String spot = state.optLong("boot") + ":" + a.optLong("session") + ":" + a.optInt("q") + ":" + a.optInt("clue");
    if ("open".equals(a.optString("phase")) || "answer".equals(a.optString("phase"))) triedAt = spot;
    return "ready".equals(a.optString("phase")) && !a.optBoolean("paused") && spot.equals(triedAt);
  }

  /** Leaves an unfinished question: an untouched card goes back unplayed, any other counts as played. */
  private void endQuestion() {
    JSONObject a = arena(); final RemoteScope decided = scopeNow();
    if (a == null || decided == null) return;
    JSONObject block = RemotePresentation.block(a);
    boolean board = block != null && "board".equals(block.optString("kind"));
    JSONArray status = a.optJSONArray("status");
    int q = a.optInt("q", -1), played = status == null ? 0 : status.optInt(q) & 3;
    if (board && "ready".equals(a.optString("phase")) && !tried(a) && played == 0 && a.optInt("clue") == 0 && a.optInt("circle", 1) <= 1) {
      command(decided, "unselect", null, null); return;
    }
    final JSONObject args = new JSONObject();
    try { args.put("q", q); if (board) args.put("board", a.optInt("block")); } catch (org.json.JSONException ignored) {}
    if (tried(a)) { command(decided, "question.close", args, null); return; }
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Завершити питання?")
        .setMessage("Питання буде позначено як зігране. Уже нараховані бали залишаться.")
        .setPositiveButton("Завершити", (d, w) -> command(decided, "question.close", args, null))
        .setNegativeButton("Скасувати", null));
  }

  private void primaryAction() {
    JSONObject a = arena(); if (a == null) return;
    if (tried(a) && RemotePresentation.nextClue(a)) { command("clue.next", null, null); return; }
    RemotePresentation.Action action = RemotePresentation.action(a);
    if (entries!=null) {
      editor.submit(scopeNow(),entries);
    } else if (RemotePresentation.permitted(state,"final.next")) {
      final RemoteScope decided=scopeNow();
      command(decided,"final.next",null,null);
    } else if (RemotePresentation.permitted(state, "session.close")) {
      confirmClose();
    } else if (action == RemotePresentation.Action.FINISH) {
      confirmFinish();
    } else if (action == RemotePresentation.Action.BOARD) {
      try { command("block", new JSONObject().put("block", a.optInt("block")), null); } catch (org.json.JSONException ignored) {}
    } else if (action == RemotePresentation.Action.RESUME) resumeGame(scopeNow());
    else if (action == RemotePresentation.Action.MANUAL) chooseRespondent();
    else if (action == RemotePresentation.Action.NEXT || action == RemotePresentation.Action.NEXT_ROUND)
      command("next", null, null);
  }

  private void confirmClose() {
      final RemoteScope decided = scopeNow();
      confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Закрити гру?")
          .setMessage("Екран підсумків закриється. Ви зможете грати в режимі «Лише кнопки». Рахунок на лампі залишиться.")
          .setPositiveButton("Закрити гру", (d, w) -> command(decided, "session.close", null, null))
          .setNegativeButton("Залишити підсумки", null));
  }

  private boolean pendingOwnClockReceipt() {
    if (ownClockReceipt==null) return false;
    RemoteScope now=scopeNow();
    if (now==null) return false;
    if (!RemoteTimerCorrection.technicalPause(state) || !ownClockReceipt.belongsTo(now) ||
        ownClockReceipt.committed(now,state)) {
      ownClockReceipt=null;
      return false;
    }
    return true;
  }

  private boolean blocksClockResume() {
    return RemoteTimerCorrection.blocksResume(state,pendingOwnClockReceipt());
  }

  private boolean clockSavePending() {
    return RemoteTimerCorrection.waitingForSave(state,pendingOwnClockReceipt());
  }

  private java.util.List<RemoteTimerCorrection.Lane> frozenClocks() {
    if (dialog==null || host.destroyed || !host.foreground || !host.ownsSession() ||
        lamp.token.isEmpty() || scopeNow()==null || SystemClock.elapsedRealtime()-lastOk>=STATE_FRESH_MS ||
        clockSavePending())
      return java.util.Collections.emptyList();
    return RemoteTimerCorrection.lanes(state);
  }

  private void chooseFrozenClock() {
    final RemoteScope decided=scopeNow();
    final java.util.List<RemoteTimerCorrection.Lane> lanes=frozenClocks();
    if (busy || decided==null || lanes.isEmpty()) return;
    if (lanes.size()==1) { editFrozenClock(decided,lanes.get(0));return; }
    String[] titles=new String[lanes.size()];
    for (int i=0;i<titles.length;i++) titles[i]=lanes.get(i).title;
    confirm(decided,new ProductDialog.Builder(host,R.style.ProductDialog)
        .setTitle("Який час скоригувати?")
        .setItems(titles,(d,i)->editFrozenClock(decided,lanes.get(i)))
        .setNegativeButton("Скасувати",null));
  }

  private void editFrozenClock(RemoteScope decided,RemoteTimerCorrection.Lane displayed) {
    if (!displayed.same(RemoteTimerCorrection.lane(frozenClocks(),displayed.key))) return;
    String max=RemoteTimerCorrection.seconds(displayed.maxMs);
    TimerCorrectionEditor editor=new TimerCorrectionEditor(host,displayed,max);
    EditText input=editor.input;
    AlertDialog d=confirm(decided,new ProductDialog.Builder(host,R.style.ProductDialog)
        .setView(editor.view));
    if (d==null) return;
    if (d.getWindow()!=null) d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE |
        WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    input.requestFocus();
    editor.cancel.setOnClickListener(v->d.dismiss());
    editor.save.setOnClickListener(v->{
      if (confirmDialog!=d || !d.isShowing()) return;
      if (busy || !decided.same(scopeNow()) ||
          !displayed.same(RemoteTimerCorrection.lane(frozenClocks(),displayed.key))) {
        closeConfirm("Стан гри змінився. Час не змінено.");return;
      }
      int ms=RemoteTimerCorrection.millis(input.getText().toString(),displayed.maxMs);
      if (ms<0) {
        editor.invalid("Введіть від 0 до "+max+" с, до трьох знаків після коми.");return;
      }
      try {
        JSONObject args=new JSONObject().put("q",decided.question).put("clock",displayed.key).put("remainingMs",ms);
        // No local timer change and no chained resume. The next private
        // lamp snapshot alone confirms the adjusted remaining time.
        command(decided,"timer.correct",args,null);
        d.dismiss();
      } catch (org.json.JSONException ignored) {}
    });
  }

  private void resumeGame(RemoteScope decided) {
    JSONObject a = arena();
    if (a == null || !a.optBoolean("paused")) return;
    if (blocksClockResume()) {
      host.toast(clockSavePending() ?
          "Лампа ще зберігає стан. Зачекайте перед продовженням." :
          "Збереження часу не підтверджено. Скоригуйте залишок ще раз.");
      return;
    }
    Runnable resume = () -> command(decided, "session.resume", null, null);
    if (RemoteStage.automatic(a)) returnToQuestion(decided, resume);
    else resume.run();
  }

  /** A question can retain its answer flag behind a cover or a technical pause.
   * Do not silently put that answer back on screen, even on a resumed round. */
  private void returnToQuestion(RemoteScope decided, Runnable apply) {
    JSONObject a = arena();
    if (a == null || decided == null || !decided.same(scopeNow())) return;
    if (RemotePresentation.running(a) && !RemotePresentation.questionSealed(a) && a.optInt("q",-1)>=0 && !Boolean.FALSE.equals(a.opt("answerShown"))) {
      boolean known = Boolean.TRUE.equals(a.opt("answerShown"));
      confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
          .setTitle(known ? "Повернути питання з відповіддю?" : "Показ відповіді не підтверджено")
          .setMessage(known ? "Зал побачить відповідь разом із питанням. Продовжити?" :
              "Відповідь може бути відкритою. Перш ніж продовжити, перевірте пульт на ноутбуці.")
          .setPositiveButton(known ? "Показати в залі" : "Продовжити", (d,w) -> apply.run())
          .setNegativeButton("Залишити", null));
    } else apply.run();
  }

  private void sendView(RemoteScope decided, String view, int team) {
    JSONObject a = arena();
    if (a == null || decided == null || !decided.same(scopeNow()) || !RemotePresentation.permitted(state, "view")) return;
    if (("card".equals(view) || "lineup".equals(view)) && !RemoteStage.supportsCards(a)) return;
    try {
      JSONObject args = new JSONObject().put("view", view);
      if (team>=0) args.put("team", team);
      Runnable apply = () -> command(decided, "view", args, null);
      if ("auto".equals(view)) {
        JSONObject finals = RemoteStage.ceremony(a);
        if ("finished".equals(a.optString("state")) && finals != null && !Boolean.FALSE.equals(finals.opt("staged"))) {
          args.put("publishFinal", true);
          if (finals.optInt("shown") < finals.optInt("total")) {
            confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
                .setTitle("Відкрити всі місця?")
                .setMessage("Зал одразу побачить повний рахунок, зокрема переможців.")
                .setPositiveButton("Показати всі", (d,w) -> apply.run()).setNegativeButton("Не зараз", null));
            return;
          }
        }
        returnToQuestion(decided, apply);
      } else apply.run();
    } catch (org.json.JSONException ignored) {}
  }

  private void stageMenu() {
    final RemoteScope decided = scopeNow();
    JSONObject a = arena();
    if (decided == null || !RemotePresentation.permitted(state,"view")) return;
    boolean finished = "finished".equals(a.optString("state"));
    String current = RemoteStage.view(a);
    java.util.List<String> names = new java.util.ArrayList<>();
    java.util.List<String> views = new java.util.ArrayList<>();
    if (!RemoteStage.automatic(a)) {
      names.add(finished ? "Показати всі місця" : a.optInt("q",-1)>=0 && a.optBoolean("answerShown") ?
          "Повернути з відповіддю" : "Повернути гру"); views.add("auto");
    }
    if (!finished && !"scores".equals(current)) { names.add("Рахунок команд"); views.add("scores"); }
    if (!"logo".equals(current)) { names.add("Заставка"); views.add("logo"); }
    if (!"blank".equals(current)) { names.add("Чорний екран"); views.add("blank"); }
    // "final" with zero revealed places is a curtain, not a command to
    // announce the winner. It survives session.finish, unlike team scenes.
    if (!"final".equals(current) && (finished && RemoteStage.ceremony(a)!=null ||
        !finished && (a.optInt("q",-1)<0 || "resolved".equals(a.optString("phase"))))) {
      names.add("Нагородження по черзі"); views.add("final");
    }
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Екран залу · "+RemoteStage.scene(a))
        .setItems(names.toArray(new String[0]), (d,w) -> sendView(decided, views.get(w), -1))
        .setNegativeButton("Назад", null));
  }

  private void confirmCorrection(RemoteScope decided, RemotePresentation.Correction item) {
    if (item == null) return;
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Скасувати запис №" + item.sequence + "?")
        .setMessage(item.description + ". У журналі з’явиться окремий запис про скасування.")
        .setNegativeButton("Залишити", null)
        .setPositiveButton("Скасувати зміну", (d,w) -> {
          try { command(decided, "undo", item.arguments(), "Зміну скасовано"); }
          catch (org.json.JSONException ignored) {}
        }));
  }

  // ---- confirmations bound to the game they were opened for
  private AlertDialog confirmDialog;
  private RemoteScope confirmScope;

  private AlertDialog confirm(RemoteScope decided, AlertDialog.Builder builder) {
    if (decided == null || dialog == null || !decided.same(scopeNow()) || busy ||
        SystemClock.elapsedRealtime()-lastOk>=STATE_FRESH_MS) return null;
    closeConfirm(null);
    AlertDialog d = builder.create();
    confirmDialog = d; confirmScope = decided;
    d.setOnDismissListener(x -> { if (confirmDialog == d) { confirmDialog = null; confirmScope = null; } });
    d.show();
    return d;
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

  /** In a no-buzzer round the host, not the phone, identifies the respondent. */
  private void chooseRespondent() {
    final RemoteScope decided = scopeNow();
    JSONArray teams = state == null ? null : state.optJSONArray("teams");
    if (decided == null || teams == null) return;
    java.util.List<String> names = new java.util.ArrayList<>();
    java.util.List<Integer> ids = new java.util.ArrayList<>();
    for (int i = 0; i < teams.length(); i++) {
      JSONObject team = teams.optJSONObject(i);
      if (team != null && team.optBoolean("active",true) && team.optBoolean("eligible",true)) {
        names.add(team.optString("name", "Команда " + (i + 1)));
        ids.add(i);
      }
    }
    if (names.isEmpty()) {
      host.toast("Немає команд, допущених до відповіді");
      return;
    }
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Хто відповідає?")
        .setItems(names.toArray(new String[0]), (dialog, item) -> {
          int team = ids.get(item);
          confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
              .setTitle(names.get(item))
              .setMessage("Питання " + (decided.question + 1) + ". Оцініть відповідь команди.")
              .setPositiveButton("Правильно", (d, w) -> judgeManual(decided, team, true))
              .setNegativeButton("Неправильно", (d, w) -> judgeManual(decided, team, false))
              .setNeutralButton("Скасувати", null));
        }).setNegativeButton("Скасувати", null));
  }

  private void judgeManual(RemoteScope decided, int team, boolean correct) {
    try { command(decided, "judge", new JSONObject().put("q", decided.question)
        .put("team", team).put("ok", correct), null); }
    catch (org.json.JSONException ignored) {}
  }

  private void changeQuestionVisibility() {
    JSONObject a = arena();
    if (!RemotePresentation.permitted(state,"reveal") || !RemoteStage.onStage(a) || !(a.opt("textShown") instanceof Boolean)) return;
    try { command("reveal", new JSONObject().put("text", !a.optBoolean("textShown")), null); }
    catch (org.json.JSONException ignored) {}
  }

  private void advanceClue() {
    JSONObject a = arena();
    RemoteScope decided = scopeNow();
    if (a == null || decided == null || !RemotePresentation.nextClue(a)) return;
    if ("answer".equals(a.optString("phase"))) {
      confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
          .setTitle("Перейти до наступної підказки?")
          .setMessage("Поточна відповідь і черга команд завершаться.")
          .setPositiveButton("Далі", (d,w) -> command(decided, "clue.next", null, null))
          .setNegativeButton("Залишити", null));
    } else command(decided, "clue.next", null, null);
  }

  /** Revealing an unfinished answer can spoil the round. Match the laptop's
   * confirmation, bound to the original lamp, question and revision. */
  private void changeAnswerVisibility() {
    JSONObject a = arena();
    RemoteScope decided = scopeNow();
    if (decided == null || !RemotePresentation.permitted(state,"reveal") || !(a.opt("answerShown") instanceof Boolean)) return;
    boolean publish = !a.optBoolean("answerShown");
    if (a.optBoolean("paused") || publish && !RemoteStage.onStage(a)) return;
    Runnable apply = () -> {
      try { command(decided, "reveal", new JSONObject().put("answer", publish), null); }
      catch (org.json.JSONException ignored) {}
    };
    if (publish && !"resolved".equals(a.optString("phase"))) {
      confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
          .setTitle("Показати відповідь у залі?")
          .setMessage("Питання ще триває. Відповідь побачать усі гравці.")
          .setPositiveButton("Показати в залі", (d, w) -> apply.run())
          .setNegativeButton("Не показувати", null));
    } else apply.run();
  }

  // ---- rendering
  private String shown = "";
  /** Rebuilding the screen on every poll steals TalkBack focus and keeps the UI from ever going idle; redraw only on change. */
  private String renderKey(long now) {
    boolean fresh = state != null && now - lastOk < STATE_FRESH_MS;
    boolean trouble = !fresh && now - (lastOk == 0 ? openedAt : lastOk) >= 8000;
    return System.identityHashCode(state) + ":" + System.identityHashCode(question) + ":" +
        busy + ":" + fresh + ":" + trouble + ":" + problem + ":" + chosenAt + ":" + System.identityHashCode(sheet) + ":" + lamp.access + ":" + lamp.token.isEmpty() + ":" + (lastOk == 0);
  }

  private void renderIfChanged() {
    if (!renderKey(SystemClock.elapsedRealtime()).equals(shown)) render();
  }

  private void render() {
    if (dialog == null || link == null) return;
    long now = SystemClock.elapsedRealtime();
    shown = renderKey(now);
    boolean fresh = state != null && now - lastOk < STATE_FRESH_MS;
    link.setText(
        fresh && viewer() ? "Лише перегляд" :
        fresh && busy ? "Надсилаємо…" :
        fresh ? (LampHotspot.ADDRESS.equals(lamp.address) ? "Мережа лампи" : host.compact() ? "На зв’язку" : "Лампа на зв’язку") :
        lastOk == 0 ? "Підключення…" : "Відновлюємо зв’язок…");
    link.setTextColor(fresh ? UiPalette.SUCCESS : lastOk == 0 ? host.MUTED : host.ACC);
    JSONObject a = arena();
    host.handler.removeCallbacks(clock);
    // Leave the safety controls attached and visible while they are still
    // available. A harmless score snapshot must not send focus to Back.
    for (View tool : new View[]{scene, returnScene, correction, recover, endOnPause, phaseScore, phaseHall, pauseHint})
      tool.setVisibility(View.GONE);
    introTeams.removeAllViews();
    entries=null;
    entryRows.removeAllViews();
    renderTrouble(now);
    boolean reconnect = notice.getVisibility() == View.VISIBLE;
    tryAgain.setVisibility(reconnect ? View.VISIBLE : View.GONE);
    questionPanel.setVisibility(reconnect && state == null ? View.GONE : View.VISIBLE);
    phasePanel.setVisibility(reconnect ? View.GONE : View.VISIBLE);
    if (state == null) {
      showTimeStrip(false);
      pause.setVisibility(View.GONE);adjustTimer.setVisibility(View.GONE);
      gameTitle.setText("Пульт ведучого");
      scoresTitle.setVisibility(View.GONE);
      visibleQuestion = "";
      String access = lamp.access;
      boolean said = !access.isEmpty() && !"waiting".equals(access);
      boolean asking = said && lamp.selfCode != 0 && (host.mini == null || !host.mini.connected());
      setPhase(asking ? "Потрібен дозвіл" : "Підключаємося…", "", said ? "Лампа знайдена в мережі" : "Чекаємо стан гри від лампи", host.SOFT, host.INK);
      clearQuestionTools();
      meta.setVisibility(View.GONE);
      meta.setText(""); questionText.setText(said ? access : "Телефон і лампа мають бути в одній мережі Wi‑Fi.");
      answerRow.setVisibility(View.GONE); verdictRow.setVisibility(View.GONE); primary.setVisibility(View.GONE);
      secondaryRow.removeAllViews(); scores.removeAllViews(); picker.removeAllViews();
      return;
    }
    JSONArray teams = state.optJSONArray("teams");
    boolean playing = a != null && "arena".equals(state.optString("mode"));
    JSONObject persist = state.optJSONObject("persist");
    boolean failed = persist != null && persist.optBoolean("recoveryFailed");
    boolean ready = !busy && fresh && !viewer() && scopeNow() != null && playing && RemotePresentation.running(a) && !failed;
    renderScores(teams, playing ? a : null, ready && !a.optBoolean("paused"));
    if (!playing || a.optBoolean("packageMissing") || failed) {
      showTimeStrip(false);
      pause.setVisibility(View.GONE);adjustTimer.setVisibility(View.GONE);
      visibleQuestion = "";
      gameTitle.setText("Пульт ведучого");
      clearQuestionTools();
      meta.setVisibility(View.GONE);
      meta.setText("");
      if (playing) {
        closeConfirm(null);
        boolean canRecover = fresh && !viewer() && scopeNow() != null && RemotePresentation.permitted(state,"session.recover");
        boolean finished = "finished".equals(a.optString("state"));
        questionText.setText(failed ? "Гру не вдалося відновити. Запишіть рахунок і перевірте збереження на ноутбуці." :
            canRecover ? "Лампа не змогла прочитати файл гри. Рахунок на місці. Після відновлення гра залишиться на паузі." :
            finished ? "Результати можна переглянути на ноутбуці." :
            "Питання гри недоступні. Перевірте відновлений рахунок і завершіть гру на ноутбуці.");
        if (canRecover) {
          recover.setText(busy ? "Відновлюємо…" : "Спробувати відновити гру");
          offer(recover, !busy);
        }
        setPhase(finished ? "Гру завершено" : "Технічна пауза", "", "", host.SOFT, host.ACC);
      } else {
        questionText.setText("Гру з питаннями ще не запущено. Відкрийте свою гру на ноутбуці й натисніть «Почати». Телефон підхопить її сам.");
        setPhase("Очікуємо гру", "", "", host.SOFT, host.INK);
      }
      verdictRow.setVisibility(View.GONE); primary.setVisibility(View.GONE); secondaryRow.removeAllViews(); picker.removeAllViews();
      return;
    }
    gameTitle.setText(a.optBoolean("rehearsal") ? "Репетиція" : a.optString("title", "Гра"));
    String phase = a.optString("phase"); int q = a.optInt("q", -1);
    boolean questionSealed=RemotePresentation.questionSealed(a);
    boolean paused = a.optBoolean("paused"), finished = "finished".equals(a.optString("state"));

    if (RemotePresentation.pageGame(a) && !finished) { renderPage(a, fresh, ready, reconnect); return; }

    // At large text sizes, put the private answer first during play, but
    // keep the frozen clock and the answering team in sight on recovery.
    if (host.compact()) {
      LinearLayout body = (LinearLayout)phasePanel.getParent();
      boolean stageFirst = body.indexOfChild(phasePanel) < body.indexOfChild(questionPanel);
      if (stageFirst != paused) {
        body.removeView(phasePanel);
        body.addView(phasePanel, body.indexOfChild(paused ? questionPanel : projectorControls));
      }
    }

    // The previous question may have left the view scrolled down to the scores.
    // A score or timer refresh, on the other hand, must not steal the host's place.
    String currentQuestion = state.optLong("boot") + ":" + a.optLong("session") + ":" + a.optInt("block") + ":" + q + ":" + finished + ":" + paused;
    if (!currentQuestion.equals(visibleQuestion)) {
      if (!RemoteStage.intro(a)) playIntros=false;
      visibleQuestion = currentQuestion;
      scroll.scrollTo(0, 0);
    }

    // Question card
    JSONObject block = RemotePresentation.block(a);
    String blockTitle = block == null ? "" : block.optString("title", "");
    boolean board = block != null && "board".equals(block.optString("kind"));
    int cells = board && q < 0 && !finished ? RemotePresentation.remaining(a, true) : -1;
    RemotePresentation.Board layout=cells>0 ? RemotePresentation.board(a,block) : null;
    if (cells>0 && layout==null) cells=-1;
    if (q >= 0 && !finished) {
      meta.setVisibility(View.VISIBLE);
      JSONArray qs = a.optJSONArray("questions");
      int total = qs == null ? 0 : qs.length();
      int price = a.optInt("price");
      meta.setText("Питання " + (q + 1) + (total > 0 ? " з " + total : "") + (blockTitle.isEmpty() ? "" : " · " + blockTitle) + (price != 0 ? " · " + price + " " + GameScreen.points(price) : ""));
      String answer = questionSealed ? "" : RemotePresentation.answer(question);
      host.put(questionText, questionSealed ? "Питання приховане до закриття ставок." :
          RemotePresentation.question(question, a.optInt("clue")));
      boolean inHall = RemoteStage.onStage(a);
      boolean showText = !questionSealed && inHall && !reconnect && a.opt("textShown") instanceof Boolean && RemotePresentation.canShowText(question);
      host.put(showQuestion, a.optBoolean("textShown") ? "Сховати питання від залу" : "Показати питання залу");
      showQuestion.setVisibility(showText ? View.VISIBLE : View.GONE);
      showQuestion.setEnabled(ready);
      showQuestion.setAlpha(ready ? 1f : .5f);
      nextClue.setVisibility(!questionSealed && !reconnect && RemotePresentation.nextClue(a) ? View.VISIBLE : View.GONE);
      nextClue.setEnabled(ready);
      nextClue.setAlpha(ready ? 1f : .5f);
      answerRow.setVisibility(answer.isEmpty() ? View.GONE : View.VISIBLE);
      answerText.setText(answer);
      boolean known = ready && a.opt("answerShown") instanceof Boolean;
      boolean published = a.optBoolean("answerShown");
      host.put(answerLabel, !known ? "Відповідь · показ у залі не підтверджено" :
          !published ? "Відповідь · лише для ведучого" : inHall ?
          (a.has("publicView") ? "Відповідь · відкрито для залу" : "Відповідь · обрано «відкрито для залу»") :
          "Відповідь з’явиться разом із питанням");
      answerLabel.setTextColor(!known || published ? host.ACC : host.MUTED);
      host.put(reveal, published ? (inHall ? "Сховати відповідь від залу" : "Сховати відповідь") : "Показати відповідь залу");
      reveal.setVisibility(questionSealed || paused || reconnect || answer.isEmpty() && !published || !inHall && !published ||
          !(a.opt("answerShown") instanceof Boolean) ? View.GONE : View.VISIBLE);
      reveal.setEnabled(ready && known);
      reveal.setAlpha(reveal.isEnabled() ? 1f : .5f);
    } else {
      clearQuestionTools();
      meta.setVisibility(blockTitle.isEmpty() || finished ? View.GONE : View.VISIBLE);
      meta.setText(blockTitle);
      String blockText = block == null ? "" : block.optString("text");
      if (finished) {
        boolean revealing = RemoteStage.mayAnnounce(a);
        String headline = revealing ? RemoteStage.nextAward(a,teams) : RemoteStage.leaders(teams);
        meta.setVisibility(headline.isEmpty() ? View.GONE : View.VISIBLE);
        meta.setText(revealing ? "Далі · лише для ведучого" : "Перше місце");
        questionText.setText(!headline.isEmpty() ? headline : revealing ? "Оголошуйте команди по черзі" : "Підсумки гри");
      }
      else if (!board) questionText.setText(blockText.isEmpty() ? "Питання ще не вибрано." : blockText);
      else if (cells < 0) questionText.setText("Дані неповні. Перевірте поле на ноутбуці.");
      else if (cells == 0) questionText.setText("Усі питання цього поля зіграно.");
      else {
        JSONObject chooser = teams == null ? null : teams.optJSONObject(a.optInt("chooser", -1));
        String who = chooser == null ? "ведучий" : chooser.optString("name", "ведучий");
        questionText.setText("Обирає: " + who);
      }
    }

    questionText.setTextSize(finished ? (host.compact() ? 20 : 26) : host.compact() ? 17 : 21);
    questionText.setTextColor(finished ? host.ACC : host.INK);
    questionText.setTypeface(finished ? UiType.display(host) : android.graphics.Typeface.DEFAULT);
    if (!reconnect) {
      stageTools(a, teams, fresh, ready, finished, paused);
      entries=RemoteEntryPlan.read(a,question,teams);
      if (entries!=null) editor.rows(entryRows,scopeNow(),entries,ready);
    } else pause.setVisibility(View.GONE);

    // Phase panel
    JSONObject t = RemotePresentation.timer(a);
    boolean running = t != null && t.optBoolean("running") && t.optLong("left") > 0 && !paused;
    boolean waiting = scopeNow() == null;
    boolean pendingClockSave = paused && clockSavePending();
    boolean unconfirmedClockSave = paused && blocksClockResume();
    boolean adjustable=paused && fresh && !waiting && !finished && !reconnect && !frozenClocks().isEmpty();
    if (adjustable) offer(adjustTimer,ready);
    else adjustTimer.setVisibility(View.GONE);
    if (!fresh || waiting) {
      verdictRow.clock("");
      verdictRow.bind("Стан не підтверджено", host.MUTED, false);
      if (!fresh) setPhase("Немає зв’язку", "", "Показано останні дані. Чекаємо на лампу.", host.SOFT, host.ACC);
    } else if (finished) {
      String note = RemotePresentation.saved(state)
          ? a.optBoolean("rehearsal") ? "Репетицію не записано в історію" : "Підсумки збережено в історії"
          : persist != null && persist.optBoolean("pending") ? "Зберігаємо підсумки…"
          : "Збереження не підтверджено. Запишіть рахунок і не вимикайте лампу.";
      setPhase("Гру завершено", "", note, host.SOFT, host.INK);
    }
    else if (paused) {
      long left = t == null ? 0 : t.optLong("left");
      boolean technical = Boolean.TRUE.equals(a.opt("technical"));
      boolean correctable=!RemoteTimerCorrection.lanes(state).isEmpty();
      boolean restoredTime = technical && left>0 && !unconfirmedClockSave;
      String note = RemoteStage.pausedContext(a, teams);
      String hint=pendingClockSave ? "Лампа зберігає стан. Зачекайте перед продовженням." :
          unconfirmedClockSave ? "Збереження часу не підтверджено. Скоригуйте залишок ще раз." :
          restoredTime ? "Час узято з останнього збереження. Звірте його перед продовженням." : "";
      pauseHint.setText(hint);
      pauseHint.setVisibility(hint.isEmpty()?View.GONE:View.VISIBLE);
      setPhase(technical ? "Технічна пауза" : "Пауза", left>0 || correctable ? RemoteStage.clock(left) : "",
          note, UiPalette.ACC_SOFT, host.ACC);
      showScore(RemotePresentation.resolvedScore(a,teams));
      timer.setContentDescription(left<=0 && !correctable ? null : (restoredTime
          ? "Час з останнього збереження. Секунд: " : "Час зупинено. Залишилося секунд: ") + (left+999)/1000);
      phaseNote.setTextColor(host.INK);phaseNote.setTextSize(16);phaseNote.setTypeface(UiType.medium());
    }
    else if ("answer".equals(phase)) {
      JSONObject team = teams == null ? null : teams.optJSONObject(a.optInt("player", -1));
      if (q < 0 || team != null && !team.optBoolean("active",true)) team = null;
      int color = teamColor(team);
      String score=RemoteStage.score(team);
      verdictRow.bind(team == null ? "Уточнюємо команду…" : team.optString("name")+
          (host.compact() && !score.isEmpty() ? " · "+score : ""), color, ready && team != null);
      if (!running) verdictRow.clock("");
      setPhase("Відповідає", "", team == null ? "" : team.optString("name"),
          team==null?host.SOFT:color,Color.WHITE,team==null?-1:a.optInt("player",-1));
      phaseNote.setTextColor(Color.WHITE); phaseNote.setTextSize(26); phaseNote.setTypeface(UiType.display(host));
      showScore(score);
    } else if ("open".equals(phase)) setPhase("Відповіді відкрито", "",
        RemotePresentation.action(a) == RemotePresentation.Action.MANUAL ?
            "Без кнопок · оберіть команду вручну" : "Команди тиснуть кнопки", UiPalette.SUCCESS_SOFT, UiPalette.SUCCESS);
    else if (tried(a)) setPhase("Правильної відповіді немає", "", RemotePresentation.nextClue(a) ? "Відкрийте наступну підказку або завершіть питання." : "Відкрийте кнопки ще раз або завершіть питання.", host.SOFT, host.INK);
    else if ("ready".equals(phase)) setPhase(questionSealed ? "Почніть ставки" : "Прочитайте питання", "",
        questionSealed ? "Спочатку зберіть ставки команд." : "Прийом відповідей ще закритий", host.SOFT, host.INK);
    else if (entries!=null) setPhase(entries.title(),"",questionSealed ?
        "Закрийте ставки, перш ніж показувати питання. " + entries.hint() : entries.hint(),host.SOFT,host.INK);
    else if ("writing".equals(phase)) setPhase("Команди пишуть відповіді", "",
        a.optJSONArray("entries")==null ? "Оцінювання — на ноутбуці" : "Після зупинки таймера внесіть відповіді тут.", host.SOFT, host.INK);
    else if ("entry".equals(phase)) setPhase("Оцінювання на ноутбуці", "", "Внесіть результати на пульті в браузері.", host.SOFT, host.INK);
    else if ("bidding".equals(phase)) setPhase("Ставки", "",
        questionSealed ? "Закрийте ставки на пульті в браузері." : "Ставки приймаються на ноутбуці", host.SOFT, host.INK);
    else if ("resolved".equals(phase)) {
      RemotePresentation.Correction recent = RemotePresentation.latestCorrection(a,teams);
      String detail = recent != null && q >= 0 && recent.question == q ? recent.description : "";
      setPhase("Питання завершено", "", detail, UiPalette.SUCCESS_SOFT, UiPalette.SUCCESS);
      phaseNote.setTextColor(host.INK);
      if (!detail.isEmpty()) showScore(recent.score);
    }
    else if (RemoteOpening.active(a) && !RemoteStage.view(a).isEmpty()) {
      String note=block.optString("text");
      String heading=blockTitle.isEmpty()?"Відкриття гри":blockTitle;
      if (heading.equals(note)) note="";
      int i=RemoteStage.teamOnScreen(a);
      JSONObject team=teams==null ? null : teams.optJSONObject(i);
      if (team!=null && team.optBoolean("active",true)) {
        heading=team.optString("name","Команда "+(i+1));
        int current=0,total=0;
        for (int k=0;k<teams.length();k++) {
          JSONObject t0=teams.optJSONObject(k);
          if (t0!=null && t0.optBoolean("active",true)) { total++; if (k==i) current=total; }
        }
        note="Команда "+current+" з "+total;
      } else if ("intro".equals(RemoteStage.view(a))) {
        heading="Інтро";note="Коли будете готові, представте команди або починайте гру.";
      } else if ("lineup".equals(RemoteStage.view(a))) {
        heading="Усі команди";note="Можна починати гру.";
      }
      setPhase(heading,"",note,team==null ? host.SOFT : blend(teamColor(team)),host.INK);
      phaseNote.setTextColor(host.INK);
      questionPanel.setVisibility(View.GONE);
    }
    else if (RemoteStage.intro(a) && !RemoteStage.view(a).isEmpty()) {
      setPhase(blockTitle.isEmpty() ? "Знайомство" : blockTitle, "",
          "Торкніться команди, щоб представити її залу.", host.SOFT, host.INK);
      // Keep any authored host notes, but never duplicate the heading.
      meta.setVisibility(View.GONE);
      questionPanel.setVisibility(block==null || block.optString("text").isEmpty() ? View.GONE : View.VISIBLE);
    }
    else if (board && q < 0) phasePanel.setVisibility(View.GONE);
    else setPhase("Готово", "", "", host.SOFT, host.INK);
    boolean hasScene=q>=0 && !finished && !RemoteStage.view(a).isEmpty();
    boolean inHand=hasScene && host.compact() && running && !reconnect &&
        ("open".equals(phase) || "answer".equals(phase));
    showTimeStrip(inHand);
    if (hasScene) {
      String audience="Зал · "+(fresh && !waiting ? RemoteStage.audience(a) : "стан невідомий");
      if (inHand) {
        boolean open="open".equals(phase);
        timeStrip.setPadding(0,open ? host.dp(8) : 0,0,0);
        host.put(stripHall,audience);
        stripClock.setVisibility(open && fresh && !waiting && host.foreground ? View.VISIBLE : View.GONE);
        offer(stripAdd,ready);
      } else {
        host.put(phaseHall,audience);
        phaseHall.setTextColor("answer".equals(phase)&&!paused ? Color.WHITE : UiPalette.INFO);
        phaseHall.setVisibility(View.VISIBLE);
      }
    }
    if (running && !finished && fresh && !waiting) clock.run();
    else if (paused && fresh && !waiting && t!=null &&
        (t.optLong("left")>0 || timer.getVisibility()==View.VISIBLE))
      dial(t,t.optLong("left"));

    // Board picker (only when a board waits for a choice)
    picker.removeAllViews();
    if (!paused && cells > 0) renderBoard(a, block, layout, cells, ready);

    // Actions
    boolean answering = "answer".equals(phase) && !paused && !finished && !reconnect;
    verdictRow.setVisibility(answering ? View.VISIBLE : View.GONE);
    if (finished) ready = fresh && !viewer() && !busy && scopeNow() != null && RemotePresentation.permitted(state, "session.close");
    String label = reconnect || finished && persist == null ? "" : finished ? "Закрити гру" : RemotePresentation.label(a);
    boolean ceremony = finished && RemoteStage.mayAnnounce(a);
    if (!reconnect && ceremony) label="Оголосити наступну команду";
    if (entries!=null) {
      label=entries.commitLabel()+" · "+entries.filled+" з "+entries.rows.size();
      ready=ready && entries.canCommit();
    }
    boolean again = !reconnect && !finished && tried(a), onward = again && RemotePresentation.nextClue(a);
    if (onward) { label = "Наступна підказка"; nextClue.setVisibility(View.GONE); }
    primary.setVisibility(!answering && !label.isEmpty() ? View.VISIBLE : View.GONE);
    primary.setText(label);
    primary.setEnabled(ready && !unconfirmedClockSave); primary.setAlpha(primary.isEnabled() ? 1f : .5f);

    secondaryRow.removeAllViews();
    if (ceremony && !reconnect) secondary("Закрити гру",ready,this::confirmClose);
    else if (finished && !reconnect && RemotePresentation.permitted(state, "session.classic"))
      secondary("Нова гра з нуля", ready, this::confirmClassic);
    if (!finished && paused && !reconnect) {
      if (q>=0) offer(endOnPause,ready);
      else secondary("Завершити гру",ready,this::confirmFinish);
    }
    if (!finished && !paused && !reconnect) {
      if (onward) secondary("Кнопки ще раз", ready, () -> command("next", null, null));
      if (board && q >= 0 && !answering && !"resolved".equals(phase)) secondary("Назад на поле", ready, this::endQuestion);
      else if (again) secondary("Завершити питання", ready, this::endQuestion);
      if ("open".equals(phase)) secondary("Ніхто не відповів", ready, () -> command("capture.close", null, null));
      if (running && !inHand) secondary("+10 с",ready,this::extendClock);
    }
    secondaryRow.setVisibility(secondaryRow.getChildCount() > 0 ? View.VISIBLE : View.GONE);
  }

  private void extendClock() {
    try { command("timer.add",new JSONObject().put("seconds",10),null); }
    catch (org.json.JSONException ignored) {}
  }

  private void showTimeStrip(boolean visible) {
    if (visible==(timeStrip.getVisibility()==View.VISIBLE)) return;
    timeStrip.setVisibility(visible ? View.VISIBLE : View.GONE);
    scroll.setVerticalFadingEdgeEnabled(visible);
  }

  private void showScore(String score) {
    if (!score.isEmpty()) {
      phaseScore.setText("Рахунок: "+score);
      phaseScore.setVisibility(View.VISIBLE);
    }
  }

  private static void offer(TextView item, boolean ready) {
    item.setVisibility(View.VISIBLE);
    item.setEnabled(ready);
    item.setAlpha(ready ? 1f : .5f);
  }

  private void stageTools(JSONObject a, JSONArray teams, boolean fresh, boolean ready, boolean finished, boolean paused) {
    if (!finished && !paused) offer(pause, ready);
    else pause.setVisibility(View.GONE);
    if (!finished && !paused && "resolved".equals(a.optString("phase"))) {
      RemotePresentation.Correction recent = RemotePresentation.latestCorrection(a,teams);
      if (recent != null && recent.question >= 0 && recent.question == a.optInt("q",-1)) {
        host.put(correction, "Скасувати зміну · " + recent.team);
        offer(correction, ready);
      }
    }
    if (!fresh || viewer() || scopeNow()==null || paused || !RemotePresentation.permitted(state,"view")) return;
    String current = RemoteStage.view(a);
    JSONObject finals = RemoteStage.ceremony(a);
    String selected = a.has("publicView") && a.optInt("q",-1)>=0 && !finished ? "Керувати екраном залу" :
        a.has("publicView") ? "Зал · "+RemoteStage.audience(a) : "Обрано · "+RemoteStage.scene(a);
    if ("final".equals(current) && finals != null)
      selected += " " + finals.optInt("shown") + " з " + finals.optInt("total");
    host.put(scene,selected);
    scene.setContentDescription(selected + ". Змінити екран залу");
    offer(scene,!busy);

    boolean intro = RemoteStage.intro(a);
    if (!RemoteStage.automatic(a) && !intro) {
      String back = finished ? "Показати всі місця" : RemotePresentation.questionSealed(a) ? "Повернути аукціон у зал" :
          a.optInt("q",-1)<0 ? "Повернути гру в зал" :
          a.optBoolean("answerShown") ? "Повернути з відповіддю" : "Повернути питання в зал";
      host.put(returnScene, back);
      offer(returnScene,!busy);
    }
    if (intro && teams!=null) showTeams(a,teams,ready);
  }

  /** The intro, private rules and team cues are independent of the
   * persistent Start button. Browsing choices never sends a show cue. */
  private void openingActions(JSONObject a,JSONObject data,boolean ready,RemoteScope decided) {
    if (data==null) return;
    LinearLayout actions=host.row();
    actions.setBaselineAligned(false);
    if (Boolean.TRUE.equals(data.opt("intro"))) {
      boolean selected="intro".equals(RemoteStage.view(a));
      boolean repeat=selected && RemoteOpening.replay(a) && Boolean.TRUE.equals(data.opt("introVideo"));
      TextView intro=host.button(repeat?"Повторити інтро":"Інтро",host.SOFT,host.INK,null);
      intro.setContentDescription(repeat?"Повторити інтро в залі":"Показати інтро залу");
      VerdictBar.protect(host,intro,this::actionScope,()->sendView(decided,"intro",-1));
      offer(intro,ready && (!selected || repeat));
      actions.addView(intro,new LinearLayout.LayoutParams(0,-2,1));
    }
    String rules=RemoteOpening.rules(data);
    if (!rules.isEmpty()) {
      TextView note=host.button("Правила",host.SOFT,host.INK,null);
      note.setContentDescription("Правила гри · лише на пульті");
      VerdictBar.protect(host,note,this::actionScope,()->confirm(decided,
          new ProductDialog.Builder(host,R.style.ProductDialog)
            .setTitle("Правила сценарію · лише на пульті").setMessage(rules).setPositiveButton("Закрити",null)));
      offer(note,ready);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
      if (actions.getChildCount()>0) lp.leftMargin=host.dp(8);
      actions.addView(note,lp);
    }
    if (actions.getChildCount()>0) {introTeams.addView(actions);host.gap(introTeams,12);}
  }

  private void showTeams(JSONObject a, JSONArray teams, boolean ready) {
    final RemoteScope decided=scopeNow();
    JSONObject data=RemoteOpening.data(a);
    openingActions(a,data,ready,decided);
    boolean cards=RemoteStage.supportsCards(a);
    int current=RemoteStage.teamOnScreen(a);
    LinearLayout row=null;
    boolean two=!host.compact();
    boolean videos=false;
    for (int i=0;i<teams.length();i++) {
      JSONObject t=teams.optJSONObject(i);
      if (t!=null && t.optBoolean("active",true) && RemoteOpening.video(data,i)) videos=true;
    }
    if (RemoteOpening.active(a)) {
      TextView heading=host.text("Представлення команд",15,host.INK);
      host.bold(heading);
      if (android.os.Build.VERSION.SDK_INT>=28) heading.setAccessibilityHeading(true);
      introTeams.addView(heading);host.gap(introTeams,8);
    }
    // Choose whether the next card may start a video before showing anyone.
    // The safer default is silent on newer lamps. Older lamps only have team.
    if (cards && videos) {
      LinearLayout modes=host.row();
      for (int i=0;i<2;i++) {
        boolean video=i==1;
        boolean selected=video==playIntros;
        TextView choice=host.button(video?"З відео":"Без відео", selected?host.SOFT:host.BG,
            selected?host.INK:host.MUTED,null);
        choice.setSelected(selected);
        choice.setContentDescription(video?"Картка з відео, якщо воно є":"Картка без відео");
        choice.setPadding(host.dp(6),host.dp(6),host.dp(6),host.dp(6));
        VerdictBar.protect(host,choice,this::actionScope,() -> {
          if (!decided.same(scopeNow()) || busy || playIntros==video) return;
          boolean focused=choice.hasFocus();
          playIntros=video;
          render();
          if (focused) {
            View target=introTeams.findViewWithTag(video?"with-video":"silent");
            if (target!=null) target.requestFocus();
          }
        });
        choice.setTag(video?"with-video":"silent");
        offer(choice,ready);
        modes.addView(choice,new LinearLayout.LayoutParams(0,-2,1));
      }
      introTeams.addView(modes);host.gap(introTeams,8);
    }
    int next=RemoteOpening.nextTeam(teams,current);
    if (next>=0) {
      String name=teams.optJSONObject(next).optString("name","Команда "+(next+1));
      String mode=cards && (!playIntros || !RemoteOpening.video(data,next)) ? "card" : "team";
      TextView advance=host.button("Далі: "+name,UiPalette.ACC_SOFT,host.ACC,null);
      advance.setContentDescription("Далі: "+name+("card".equals(mode)?" · без відео":" · представити команду"));
      VerdictBar.protect(host,advance,this::actionScope,()->sendView(decided,mode,next));
      offer(advance,ready);introTeams.addView(advance);host.gap(introTeams,8);
    }
    if (current>=0 && current<teams.length() && "team".equals(RemoteStage.view(a)) &&
        RemoteOpening.replay(a) && data!=null && RemoteOpening.video(data,current) &&
        teams.optJSONObject(current)!=null && teams.optJSONObject(current).optBoolean("active",true)) {
      TextView repeat=host.textAction("Повторити відео команди",null);
      VerdictBar.protect(host,repeat,this::actionScope,()->sendView(decided,"team",current));
      offer(repeat,ready);introTeams.addView(repeat);
    }
    for(int i=0; i<teams.length(); i++) {
      JSONObject team=teams.optJSONObject(i);
      if (team==null || !team.optBoolean("active",true)) continue;
      if (row==null || !two || row.getChildCount()==2) {
        row=host.row(); introTeams.addView(row); host.gap(introTeams,8);
      }
      final int id=i;
      boolean selected = id==current;
      String name = team.optString("name","Команда "+(i+1));
      String view = cards && (!playIntros || !RemoteOpening.video(data,id)) ? "card" : "team";
      TextView item=host.button(name,selected?blend(teamColor(team)):host.WHITE,host.INK,null);
      item.setSelected(selected);
      if (playIntros && "card".equals(view)) item.setText(name+" · без відео");
      item.setContentDescription(("card".equals(view) ? "Показати без відео: " : "Представити команду: ")+name);
      VerdictBar.protect(host,item,this::actionScope,() -> sendView(decided,view,id));
      offer(item,ready && (!selected || !view.equals(RemoteStage.view(a))));
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
      if (row.getChildCount()>0) lp.leftMargin=host.dp(8);
      row.addView(item,lp);
    }
    if (cards && row!=null) {
      TextView all=host.button("Показати всі команди",host.SOFT,host.INK,null);
      VerdictBar.protect(host,all,this::actionScope,() -> sendView(decided,"lineup",-1));
      offer(all, ready && !"lineup".equals(RemoteStage.view(a)));
      introTeams.addView(all);
      host.gap(introTeams,8);
    }
  }

  private void clearQuestionTools() {
    showQuestion.setVisibility(View.GONE);
    reveal.setVisibility(View.GONE);
    nextClue.setVisibility(View.GONE);
    answerRow.setVisibility(View.GONE);
    host.put(answerText, "");
    host.put(answerLabel, "");
  }

  private String problem = "";
  private long openedAt;
  /** After 8 s without the lamp say so, with the reason and one action; never fail silently. */
  private void renderTrouble(long now) {
    long since = lastOk == 0 ? now - openedAt : now - lastOk;
    if (state != null && now - lastOk < STATE_FRESH_MS || since < 8000 || (state == null && !lamp.access.isEmpty() && !"waiting".equals(lamp.access) && problem.isEmpty())) { hideNotice(); return; }
    String where = LampHotspot.ADDRESS.equals(lamp.address) ? "мережі лампи" : "тій самій мережі Wi‑Fi, що й лампа";
    if (notice.getVisibility() != View.VISIBLE) scroll.scrollTo(0, 0);
    showNotice("Немає зв’язку з лампою" + (problem.isEmpty() ? "" : ": " + problem) +
        ". Телефон має бути в " + where + "." + (state == null ? "" : " Нижче показано останні дані."));
  }

  private final Runnable clock = new Runnable() { public void run() {
    if (!host.foreground || host.destroyed) return;
    JSONObject a = arena(); if (a == null || dialog == null) return;
    JSONObject t = RemotePresentation.timer(a); if (t == null) return;
    long left = Math.max(0, t.optLong("left") - (SystemClock.elapsedRealtime() - stateAt));
    dial(t,left);
    long s = (left + 999) / 1000;
    timer.setText(RemoteStage.clock(left));
    timer.setContentDescription("Залишилося секунд: " + s);
    if ("answer".equals(a.optString("phase"))) verdictRow.clock(timer.getText().toString());
    if (timeStrip.getVisibility()==View.VISIBLE && stripClock.getVisibility()==View.VISIBLE) {
      host.put(stripClock,"Прийом · "+timer.getText()+(s<60 ? " с" : ""));
      stripClock.setContentDescription("Прийом відповідей. "+timer.getContentDescription());
    }
    // Wake once per shown second, not four times: fewer redraws, idle UI for accessibility.
    if (left > 0) host.handler.postDelayed(this, Math.max(50, left - (s - 1) * 1000));
  }};

  private void dial(JSONObject source,long left) {
    // Same physical-ring metaphor as the classic console. A long clock or
    // enlarged text gets full-width digits, never squeezed into the ring.
    // One countdown per compact screen: in the strip while open, by
    // the verdicts while answering, in the recovery panel when paused.
    clockFace.setVisibility(timeStrip.getVisibility()==View.VISIBLE ? View.GONE : View.VISIBLE);
    timer.setVisibility(View.VISIBLE);
    long total=source.optLong("total");
    boolean ring=!host.compact() && total>0 && left<=59_000;
    int size=ring ? host.dp(70) : ViewGroup.LayoutParams.WRAP_CONTENT;
    ViewGroup.LayoutParams lp=clockFace.getLayoutParams();
    if (lp.width!=size) { lp.width=lp.height=size; clockFace.setLayoutParams(lp); }
    timer.setTextSize(ring ? 26 : host.compact() ? 30 : 34);
    signal.setVisibility(ring ? View.VISIBLE : View.GONE);
    if (ring) {
      signal.tint=timer.getCurrentTextColor();
      signal.fraction=left/(float)total;
      signal.invalidate();
    }
  }

  private void setPhase(String title, String clockText, String note, int fill, int ink) {
    setPhase(title,clockText,note,fill,ink,-1);
  }

  private void setPhase(String title, String clockText, String note, int fill, int ink, int responder) {
    clockFace.setVisibility(clockText.isEmpty() ? View.GONE : View.VISIBLE);
    // Keep the same outline across score-only polls and timer redraws.
    ResponderCue.bind(host,phasePanel,24,responder,fill);
    if (responder<0) phasePanel.setBackground(host.shape(fill, 28, 0));
    phaseTitle.setText(title); phaseTitle.setTextColor(ink);
    timer.setContentDescription(null);
    timer.setText(clockText); timer.setTextColor(ink); timer.setVisibility(clockText.isEmpty() ? View.GONE : View.VISIBLE);
    phaseNote.setText(note); phaseNote.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
    phaseNote.setTextColor(host.MUTED); phaseNote.setTextSize(14); phaseNote.setTypeface(android.graphics.Typeface.DEFAULT);
  }

  private void secondary(String label, boolean ready, Runnable action) {
    TextView b = host.button(label, host.SOFT, host.INK, null);
    VerdictBar.protect(host, b, this::actionScope, action);
    b.setMinHeight(host.dp(52));
    b.setEnabled(ready);
    b.setAlpha(ready ? 1f : .5f);
    boolean stack = secondaryRow.getOrientation() == LinearLayout.VERTICAL;
    LinearLayout.LayoutParams lp = stack ? new LinearLayout.LayoutParams(-1, -2)
        : new LinearLayout.LayoutParams(0, -2, 1);
    if (secondaryRow.getChildCount() > 0) {
      if (stack) lp.topMargin = host.dp(8);
      else lp.leftMargin = host.dp(8);
    }
    secondaryRow.addView(b, lp);
  }

  private void renderScores(JSONArray teams, JSONObject a, boolean editable) {
    scoresTitle.setVisibility(View.GONE);
    scores.removeAllViews();
    if (teams == null) return;
    if (a != null && "finished".equals(a.optString("state"))) {
      java.util.ArrayList<FinalScores.Entry> entries = new java.util.ArrayList<>();
      for (int i = 0; i < teams.length(); i++) {
        JSONObject team = teams.optJSONObject(i);
        if (team != null && team.optBoolean("active", true))
          entries.add(new FinalScores.Entry(team.optString("name","Команда " + (i + 1)), team.optInt("score"), teamColor(team)));
      }
      host.put(scoresTitle, "Підсумковий рахунок");
      scoresTitle.setVisibility(View.VISIBLE);
      FinalScores.render(host, scores, entries);
      return;
    }
    final RemoteScope displayed = editable ? scopeNow() : null;
    int answering = a != null && "answer".equals(a.optString("phase")) ? a.optInt("player", -1) : -1;
    int shownTeams = 0;
    for (int i = 0; i < teams.length(); i++) { JSONObject t = teams.optJSONObject(i); if (t != null && t.optBoolean("active", true)) shownTeams++; }
    scoresTitle.setVisibility(shownTeams == 0 ? View.GONE : View.VISIBLE);
    host.put(scoresTitle, editable ? "Рахунок · торкніться команди, щоб змінити" : "Рахунок");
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
      chip.setBackground(new ArenaPanel(host,color,16,true,i==answering));
      LinearLayout teamLine=host.row();
      teamLine.setGravity(Gravity.CENTER_VERTICAL);
      View marker=new View(host);
      marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      marker.setBackground(host.shape(color,4,0));
      LinearLayout.LayoutParams markerSize=new LinearLayout.LayoutParams(host.dp(8),host.dp(8));
      markerSize.rightMargin=host.dp(7);
      teamLine.addView(marker,markerSize);
      TextView label = host.text(name, 14, host.INK); label.setMaxLines(2); label.setEllipsize(android.text.TextUtils.TruncateAt.END);
      teamLine.addView(label,new LinearLayout.LayoutParams(0,-2,1)); chip.addView(teamLine);
      // Plain bold digits: the display face draws 0 like the letter O.
      TextView score = host.text(String.valueOf(t.optInt("score")), 24, host.INK); score.setTypeface(android.graphics.Typeface.DEFAULT_BOLD); score.setFontFeatureSettings("tnum"); chip.addView(score);
      chip.setContentDescription(name + ", " + t.optInt("score") + " " + GameScreen.points(t.optInt("score"))
          + (editable ? ". Змінити рахунок" : ""));
      if (editable) chip.setOnClickListener(v -> adjustScore(displayed, index, name));
      chip.setFocusable(true);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1); if (inLine > 0) lp.leftMargin = host.dp(8);
      line.addView(chip, lp); inLine++;
    }
    if (line != null) while (inLine < perRow) { line.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1)); inLine++; }
  }

  private void adjustScore(RemoteScope decided, int team, String name) {
    JSONObject a = arena();
    if (decided == null || !decided.same(scopeNow()) || !RemotePresentation.running(a)
        || a.optBoolean("paused") || busy || SystemClock.elapsedRealtime() - lastOk >= STATE_FRESH_MS
        || !"arena".equals(state.optString("mode"))) return;
    // A page keeps its own prices, so offer the usual steps.
    boolean page = RemotePresentation.pageGame(a);
    int step = page ? 1 : Math.max(1, Math.abs(a.optInt("price", 1)));
    String[] items = step == 1 ? new String[]{"+1 бал", "−1 бал"} : new String[]{"+" + step + " " + GameScreen.points(step), "−" + step + " " + GameScreen.points(step), "+1 бал", "−1 бал"};
    int[] deltas = step == 1 ? new int[]{1, -1} : new int[]{step, -step, 1, -1};
    if (page) {
      deltas = new int[]{1, -1, 10, -10, 50, -50, 100, -100};
      items = new String[deltas.length];
      for (int i = 0; i < items.length; i++) items[i] = (deltas[i] > 0 ? "+" : "−") + Math.abs(deltas[i]) + " " + GameScreen.points(deltas[i]);
    }
    final int[] steps = deltas;
    final int q = a.optInt("q", -1);
    confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(name)
        .setItems(items, (d, w) -> {
          try { command(decided, "score.adjust", new JSONObject().put("team", team).put("delta", steps[w]).put("q", q), "Рахунок змінено"); }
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

  private void renderBoard(JSONObject a, JSONObject block, RemotePresentation.Board board, int remaining, boolean ready) {
    JSONArray qs = a.optJSONArray("questions"), status = a.optJSONArray("status");
    if (qs == null || status == null || board==null) return;
    TextView title = host.text("Оберіть питання · залишилося "+remaining, 15, host.MUTED);
    host.bold(title);
    if (android.os.Build.VERSION.SDK_INT >= 28) title.setAccessibilityHeading(true);
    picker.addView(title); host.gap(picker, 6);
    JSONArray columns = block.optJSONArray("columns");
    int perRow = Math.min(board.prices,columns(64,6));
    final RemoteScope displayed = scopeNow();
    for (int col=0; col<board.categories; col++) {
      String name = columns != null && col < columns.length() ? columns.optString(col) : "Категорія " + (col + 1);
      TextView label = host.text(name, 15, host.INK);
      host.bold(label);
      picker.addView(label);
      LinearLayout line = null;
      int used = 0;
      for (int price=0;price<board.prices;price++) {
        if (line == null || used == perRow) {
          line = host.row();
          host.gap(picker, 6);
          picker.addView(line);
          used = 0;
        }
        int index=board.cells[col][price]-1;
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (used++ > 0) lp.leftMargin = host.dp(8);
        if (index<0) {
          lp.height=host.dp(48);
          line.addView(new View(host),lp);
          continue;
        }
        String caption = RemotePresentation.cellLabel(qs.optJSONArray(index));
        int mark=status.optInt(index,-1);
        boolean free=mark==0;
        TextView cell=host.button(caption,free?host.SOFT:host.DARK,free?host.ACC:host.MUTED,null);
        if (free) {
          VerdictBar.protect(host,cell,this::actionScope,()->{
            try { command(displayed, "select", new JSONObject().put("q", index), null); }
            catch (org.json.JSONException ignored) {}
          });
        } else {
          // Preserve even a wrapped caption's height; no hidden price, click
          // handler or alternate replay action survives on a spent cell.
          cell.setPaintFlags(cell.getPaintFlags() | android.graphics.Paint.STRIKE_THRU_TEXT_FLAG);
          cell.setClickable(false);cell.setFocusable(false);cell.setAccessibilityDelegate(null);
        }
        cell.setEnabled(free && ready);
        cell.setAlpha(!free || ready ? 1f : .5f);
        cell.setContentDescription(name+" · "+caption+" · питання "+(index+1)+
            (free?"":mark==1?" · зіграно":" · скасовано"));
        cell.setPadding(host.dp(4),host.dp(10),host.dp(4),host.dp(10));
        cell.setMinHeight(host.dp(48));
        line.addView(cell, lp);
      }
      while (used++ < perRow) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
        lp.leftMargin = host.dp(8);
        line.addView(new View(host), lp);
      }
      host.gap(picker, 12);
    }
    host.gap(picker, 12);
  }

  private void moreActions() {
    JSONObject a = arena();
    boolean running = RemotePresentation.permitted(state, "session.pause");
    final RemoteScope decided = scopeNow();
    java.util.List<String> labels = new java.util.ArrayList<>(); java.util.List<Runnable> actions = new java.util.ArrayList<>();
    running = running && !viewer() && decided != null && !busy && SystemClock.elapsedRealtime() - lastOk < STATE_FRESH_MS;
    if (running) {
      boolean paused = a.optBoolean("paused");
      if (paused) {
        if (RemotePresentation.permitted(state,"session.resume") && !blocksClockResume()) {
          labels.add("Продовжити гру");
          actions.add(() -> resumeGame(decided));
        }
      } else {
        labels.add("Пауза");
        actions.add(() -> command(decided, "session.pause", null, null));
        RemotePresentation.Correction correction =
            RemotePresentation.latestCorrection(a, state.optJSONArray("teams"));
        if (correction != null) {
          labels.add("Скасувати зміну · " + correction.team);
          actions.add(() -> confirmCorrection(decided, correction));
        }
        if (decided.question >= 0 && !RemotePresentation.pageGame(a) && !"resolved".equals(a.optString("phase"))) {
          labels.add("Закрити питання");
          actions.add(() -> confirm(decided, new ProductDialog.Builder(host, R.style.ProductDialog)
              .setTitle("Закрити питання " + (decided.question + 1) + "?")
              .setMessage("Уже нараховані бали залишаться. Незбережені відповіді буде втрачено.")
              .setNegativeButton("Залишити", null)
              .setPositiveButton("Закрити питання", (d,w) -> {
                try { command(decided, "question.close", new JSONObject().put("q", decided.question), null); }
                catch (org.json.JSONException ignored) {}
              })));
        }
      }
    }
    labels.add("Змінити адресу лампи"); actions.add(() -> { if (dialog != null) dialog.dismiss(); addressPrompt(); });
    AlertDialog.Builder menu = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Дії")
        .setItems(labels.toArray(new String[0]), (d, w) -> actions.get(w).run())
        .setNegativeButton("Закрити", null);
    // Game actions belong to the game shown when the menu opened; without one only the address item is there.
    if (running && decided != null) confirm(decided, menu); else menu.show();
  }

  /** Wait for Dialog's asynchronous onDismiss to retire the previous session.
   * Otherwise show() sees a visible console and silently ignores the retry. */
  private void retry() {
    if (dialog == null || !dialog.isShowing()) return;
    dialog.dismiss();
    host.handler.post(() -> {
      if (!host.destroyed && host.foreground && host.ownsSession() && !visible()) show();
    });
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
  void destroy() {
    releaseHotspot();
    hideHotspotPassword();
    closeConfirm(null);
    looking = false; host.handler.removeCallbacks(lookup); host.handler.removeCallbacks(pollTick); host.handler.removeCallbacks(clock);
    if (connectDialog != null) connectDialog.dismiss();
    if (dialog != null) dialog.dismiss();
    io.shutdownNow();
  }
}
