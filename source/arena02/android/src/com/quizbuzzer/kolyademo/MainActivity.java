package com.quizbuzzer.kolyademo;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

public class MainActivity extends Activity {

  final int BG=UiPalette.BG, WHITE=UiPalette.SURFACE, INK=UiPalette.INK, MUTED=UiPalette.MUTED, LINE=UiPalette.LINE, ACC=UiPalette.ACC, SOFT=UiPalette.SOFT, DARK=UiPalette.DARK, TEXT=UiPalette.INK, ON_ACC=UiPalette.ON_ACC;



  GamePersistence.Lease persistence;
  long earlyNoticeGeneration;
  final ControllerEvents controllerEvents = new ControllerEvents(this);
  String resumeAddress;
  int pendingFirmwareInstall;

  boolean lampDragging = false;

  final LampScreen lampScreen = new LampScreen(this);
  final WifiScreen wifiScreen = new WifiScreen(this);
  final ArenaScreen arenaScreen = new ArenaScreen(this);
  final ArenaConsole arenaConsole = new ArenaConsole(this);
  final ArenaModernConsole arenaModernConsole = new ArenaModernConsole(this);
  final ArtNetScreen artNetScreen = new ArtNetScreen(this);
  LightSettings lamp = new LightSettings();

  boolean controllerLampMode = false;

  Game game = new Game(), localBackup;

  int lastBoardScene = -1;

  boolean startupUnlocked = false, startupRequested = false;

  SoundUi soundUi;

  MiniBle mini;
  private SessionRepository.Lease sessionLease;
  private boolean sessionResumed;

  LedSettings led = new LedSettings();

  TextView miniStatus,teamCountSummary;

  final Handler handler = new Handler(Looper.getMainLooper());
  final OtaNotice otaNotice = new OtaNotice(this);
  final WeatherTheme weatherTheme=new WeatherTheme();
  final SceneFocus sceneFocus=new SceneFocus(this);
  final WeatherFeed weather=new WeatherFeed(this);

  LinearLayout root, body, hero, decisionRow, earlyBox, utilityRow;

  ScrollView mainScroll;
  LinearLayout legacyBanner;
  ExpressiveProgress connectionProgress;
  boolean animateNextPage=false;
  float navigationFrom=0;
  NavCapsuleDrawable navigationBackground;
  int motionPhase=-1,motionWinner=-1,motionRound=-1;

  int builtPage = -1, builtSection = -1;

  final TeamExtension teamExtension=new TeamExtension(this);
  final int[] pageScroll = new int[4];

  TextView gameActions;
  LinearLayout teamGrid;
  TextView headerBadge, questionTitle, questionLimit, caption, status, title, hint, clock, primary, yes, no, addTime, pause, undo, finish, earlyText, queueText, rulesSave, teamHeading, teamInstruction, endMatch;

  View signal;

  Meter meter;
  FrameLayout timerDial;

  final TeamTile[] tiles = new TeamTile[Game.MAX_TEAMS];

  ToneGenerator tone;

  String journalStamp = "";

  int settingsSection = 0, journalFilter = 0;
  final int[] settingsScroll = new int[3];

  TextView saveHint;

  boolean remoteMode = false;

  boolean rulesEditable = true;

  boolean localMode = false, dashboardReady = false, shownConnection = false, shownActivity = false;

  final TextView[] liveScores = new TextView[Game.MAX_TEAMS];

  final TextView[] liveTeamStates = new TextView[Game.MAX_TEAMS];
  final TextView[] liveTeamNames = new TextView[Game.MAX_TEAMS];

  SoftwareUpdateScreen softwareUpdates;
  int page = 0, shownWinner = -1, shownRound = 1;

  boolean destroyed = false;

  boolean foreground = false, timeoutPlayed = false, draftLoaded = false, pendingMiniScan = false;

  int ruleFieldsSeen = 0;

  long lastVerdict = -1000, lastSaved = 0, controllerSnapshotAt = 0;

  String exportData = "";

  int dSeconds = 30, dPoints = 1, dWrong = 0, dFalsePenalty = 1, dBrightness = 60, dAttempts = 1, dWrongMode = 0, dTimeout = 0, dQuestions = 0, dTarget = 0, dWait = 0;

  boolean dAuto = true;

  boolean dQueue = true, dSound = true, dFalseBlock = false, dFalsePoint = false;

  TextView brightnessLabel;

  final EditText[] ruleInputs = new EditText[8];

  int dp(float n) {
    return uiWidgets.dp(n);
  }

  long now() {
    return uiWidgets.now();
  }

  @Override
  public void onCreate(Bundle state) {
    super.onCreate(state);
    Runnable storageFailure=new Runnable(){public void run(){handler.post(new Runnable(){public void run(){if(!destroyed)toast("Не вдалося зберегти стан гри");}});}};
    SharedPreferences preferences = getSharedPreferences("demo", MODE_PRIVATE);
    otaNotice.migratePreferences(preferences);
    persistence=GamePersistence.acquire(this,storageFailure);
    restore();
    game.externalControl = true;
    lamp = LightSettings.decode(getSharedPreferences("demo", 0).getString("lampSettings", ""));
    led = LedSettings.decode(getSharedPreferences("demo", 0).getString("ledSettings", ""));
    if (!getSharedPreferences("demo", 0).contains("ledSettings") && getSharedPreferences("demo", 0).contains("ledEffect")) {
      int old = getSharedPreferences("demo", 0).getInt("ledEffect", 0);
      led.effects[2] = Math.max(0, Math.min(2, old));
    }
    sessionLease = SessionRepository.acquire(this,new MiniBle.Listener() {

      public void snapshot(int[] s) {
        ControllerSnapshot snapshot=sessionLease.repository.snapshot(sessionLease);
        if(destroyed||snapshot==null)return;
        boolean modeChanged = controllerLampMode != snapshot.lampMode();
        int priorTeamCount=game.teamCount;
        controllerLampMode = snapshot.lampMode();
        if(modeChanged)lamp.mode=controllerLampMode;
        remoteMode = !controllerLampMode;
        localMode = false;
        localBackup = null;
        game.externalControl = true;
        if (!preferences.getBoolean("controllerSeen", false))
          preferences.edit().putBoolean("controllerSeen", true).apply();
        snapshot.apply(game,now());controllerSnapshotAt=now();
        lastBoardScene=snapshot.scene();
        if(!mini.connected()||!mini.pendingChanges()){
          snapshot.applyLed(led);game.brightness=100;
        }
        teamExtension.rebuildQueue();
        if ((modeChanged || priorTeamCount!=game.teamCount) && root != null)
          build();
        else
          render();
      }

      private boolean lastWifiOnline;
      public void settings(byte[] p) { controllerEvents.settings(p); }
      public void sessionReset(){lastWifiOnline=false;game.wideScoreMask=0;arenaScreen.linkChanged();}
      public void wifiCommandRejected(int op,int reason){if(op>=9)arenaScreen.commandRejected(op);else wifiScreen.commandRejected(op,reason);}
      public void lampNetworkChanged(){
        if(mini==null||destroyed)return;
        LampNetwork current=mini.lampNetwork;
        boolean online=!current.address.isEmpty();
        if(lastWifiOnline&&!online&&foreground&&!arenaModernConsole.visible()&&wifiScreen.dialog==null)
          toast("Wi-Fi лампи втрачено. Bluetooth підключений.");
        lastWifiOnline=online;
        arenaModernConsole.networkChanged();
        arenaScreen.renderNetwork();
        wifiScreen.networkChanged();
      }
      public void scoreHistoryChanged() {
        if(!destroyed&&page==3&&root!=null&&mini!=null&&!journalStamp.equals(JournalScreen.stamp(MainActivity.this)))build();
      }
      public void roster(TeamRosterState.Update u,boolean historical){teamExtension.receive(u,historical);}

      public void status(String value) {
        teamScreen.transportStatus(value);
        wirelessScreen.transportStatus(value);
        artNetScreen.transportStatus(value);
        wifiScreen.transportStatus(value);
        arenaScreen.linkChanged();
        if (mini != null && mini.connected() && !shownConnection) {
          if(foreground && mini.gatt!=null)handler.post(new Runnable(){public void run(){if(foreground&&mini.connected()&&!ProductDialog.hasOpen(MainActivity.this))weather.ask();}});
          getSharedPreferences("demo", 0).edit().putString("ledSettings", led.encode()).putString("lampSettings", lamp.encode()).apply();
          sessionLease.repository.rememberConnected(sessionLease);
          sessionLease.repository.ensureLinkService(sessionLease,MainActivity.this);
          save(false);
        }
        if (mini != null && !mini.linkEstablished()) {
          startupUnlocked = false;
          startupRequested = false;
          wirelessScreen.reset();
        }
        if (mini != null && mini.connected() && !startupRequested && mini.audioSupported()) {
          startupRequested = true;
          mini.audioCommand(startupPacket(0));
        }
        if (miniStatus != null)
          put(miniStatus, value);
        quizGameScreen.refreshReturnToQuiz();
        if (!destroyed && root != null && mini != null && (shownConnection != mini.connected() || shownActivity != mini.active())) {
          shownConnection = mini.connected();
          shownActivity = mini.active();
          remoteMode = shownConnection && !controllerLampMode;
          handler.removeCallbacks(connectionRebuild);handler.post(connectionRebuild);
        }
      }

      public void hardware(int team, boolean down, int token, int action) {
        if(!destroyed)recordHardware(team, down, token, action);
      }
      public void historicalHardware(ControllerHardwareEvent event) {
        if(!destroyed&&!localMode){event.append(game);save(false);render();}
      }
      public void historyGap(int dropped) {
        if(!destroyed&&!localMode){game.log("Пропущено подій: "+dropped+" · історія неповна");save(false);}
      }

      public void devices(final java.util.List<android.bluetooth.BluetoothDevice> list) {
        if (!foreground || destroyed || !ownsSession())
          return;
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) {
          String device = mini.deviceName(list.get(i)), address = list.get(i).getAddress();
          names[i] = (device.startsWith("QuizGPIO10") ? "Контролер зі стрічкою" : device.startsWith("QuizMini") ? "Міні-контролер" : "Контролер") + " · " + address.substring(Math.max(0, address.length() - 5));
        }
        // The usual case is one lamp in the room: connect to it straight away.
        if (list.size() == 1) {
          connectFound(list, 0);
          return;
        }
        new ProductDialog.Builder(MainActivity.this, R.style.ProductDialog).setTitle("Оберіть контролер").setItems(names, new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            connectFound(list, which);
          }
        }).setNegativeButton("Скасувати", null).show();
      }
    });
    mini = sessionLease.transport;
    otaNotice.attachPlan();
    soundUi = new SoundUi(this, mini);
    if (state != null)
      soundUi.restorePending(state.getInt("soundPending", -1), state.getInt("soundMillis", 1000));
    if (state != null) {
      resumeAddress = state.getString("resumeAddress");
      int[] savedScroll = state.getIntArray("pageScroll");
      if (savedScroll != null)
        System.arraycopy(savedScroll, 0, pageScroll, 0, Math.min(4, savedScroll.length));
      int[] savedSections=state.getIntArray("settingsScroll");
      if(savedSections!=null)System.arraycopy(savedSections,0,settingsScroll,0,Math.min(3,savedSections.length));
      settingsSection = Math.max(0, Math.min(2, state.getInt("settingsSection", 0)));
      journalFilter = Math.max(0, Math.min(2, state.getInt("journalFilter", 0)));
      page = Math.max(0, Math.min(3, state.getInt("page", 0)));
      exportData = state.getString("exportData", "");
      if(state.getBoolean("localMode",false)){
        try{
          Game resumed=persistence.restore(true,now());
          if(resumed==null)throw new IllegalStateException("No rehearsal state");
          localBackup=game;game=resumed;localMode=true;remoteMode=false;controllerLampMode=false;game.externalControl=false;resumeAddress=null;
        }catch(Exception error){toast("Не вдалося відновити тренування. Гру збережено");}
      }
      if (state.getBoolean("draftLoaded", false)) {
        draftLoaded = true;
        dFalseBlock = state.getBoolean("dFalseBlock", false);
        dFalsePoint = state.getBoolean("dFalsePoint", false);
        dFalsePenalty = state.getInt("dFalsePenalty", 1);
        dAuto = state.getBoolean("dAuto", true);
        dWait = state.getInt("dWait", 0);
        dAttempts = state.getInt("dAttempts", 1);
        dWrongMode = state.getInt("dWrongMode", 0);
        dTimeout = state.getInt("dTimeout", 0);
        dQuestions = state.getInt("dQuestions", 0);
        dTarget = state.getInt("dTarget", 0);
        dSeconds = state.getInt("dSeconds", 60);
        dPoints = state.getInt("dPoints", 1);
        dWrong = state.getInt("dWrong", 0);
        dBrightness = state.getInt("dBrightness", 80);
        dQueue = state.getBoolean("dQueue");
        dSound = state.getBoolean("dSound", true);
      }
    }
    if (state == null && getSharedPreferences("demo", 0).getBoolean("rememberController", false))
      resumeAddress = getSharedPreferences("demo", 0).getString("controllerAddress", null);
    // Extend the app background beneath the system status bar, not just the gesture bar.
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
    if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
    getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
    getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    getWindow().getDecorView().setSystemUiVisibility(
      View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    if(Build.VERSION.SDK_INT>=29){
      getWindow().setStatusBarContrastEnforced(false);
      getWindow().setNavigationBarContrastEnforced(false);
    }
    if(Build.VERSION.SDK_INT>=28){
      WindowManager.LayoutParams layout=getWindow().getAttributes();
      layout.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
      getWindow().setAttributes(layout);
    }
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    FrameRatePolicy.window(getWindow());
    try {
      tone = new ToneGenerator(AudioManager.STREAM_MUSIC, 60);
    } catch (Exception ignored) {
    }
    build();
  }

  GradientDrawable shape(int fill, int radius, int border) {
    return uiWidgets.shape(fill, radius, border);
  }

  void style(View v, int fill, int border) {
    uiWidgets.style(v, fill, border);
  }

  TextView text(String value, int size, int color) {
    return uiWidgets.text(value, size, color);
  }

  void bold(TextView v) {
    uiWidgets.bold(v);
  }

  void put(TextView v, String value) {
    uiWidgets.put(v, value);
  }

  LinearLayout col() {
    return uiWidgets.col();
  }

  LinearLayout row() {
    return uiWidgets.row();
  }

  void gap(LinearLayout l, int h) {
    uiWidgets.gap(l, h);
  }

  TextView button(String label, int fill, int color, View.OnClickListener listener) {
    return uiWidgets.button(label, fill, color, listener);
  }

  LinearLayout card() {
    return uiWidgets.card();
  }

  boolean compact() {
    return uiWidgets.compact();
  }

  void pair(LinearLayout target, View a, View b, int h) {
    uiWidgets.pair(target, a, b, h);
  }

  ArrayAdapter<String> choices(String[] labels) {
    return uiWidgets.choices(labels);
  }

  boolean teamEditable() {
    if (!mini.connected() && !localMode)
      return false;
    return game.phase == Game.READING || game.phase == Game.DONE || !mini.connected() && game.phase == Game.GAME_OVER;
  }

  boolean editable() {
    if (!mini.connected() && !localMode)
      return false;
    return game.phase == Game.READING || game.phase == Game.DONE || game.phase == Game.GAME_OVER;
  }

  void heading(LinearLayout parent, String title, String description) {
    uiWidgets.heading(parent, title, description);
  }

  final Runnable connectionRebuild=new Runnable(){public void run(){if(!destroyed&&root!=null)build();}};
  void build() {
    final float preservedNav=navigationBackground!=null?navigationBackground.position:(page==3?2:page);
    if (mainScroll != null && builtPage >= 0)
      pageScroll[builtPage] = mainScroll.getScrollY();
    if(mainScroll!=null&&builtPage==2)settingsScroll[builtSection]=mainScroll.getScrollY();
    final int restoreY = page == 2 ? settingsScroll[settingsSection] : pageScroll[page];
    builtPage = page;
    builtSection = settingsSection;
    dashboardReady = false;
    motionPhase=-1;motionWinner=-1;motionRound=-1;
    connectionProgress = null;
    miniStatus = null;
    gameActions=null;teamGrid=null;
    teamCountSummary=null;
    rulesSave = null;
    saveHint = null;
    decisionRow = null;
    primary = null;
    shownConnection = mini.connected();
    shownActivity = mini.active();
    for (int i = 0; i < Game.MAX_TEAMS; i++) {
      tiles[i] = null;
      liveScores[i] = null;
      liveTeamStates[i] = null;
      liveTeamNames[i] = null;
    }
    // Retain the Activity window rather than replacing it on every tab/status change.
    if(root==null){
      root=new FloatingPageLayout(this);root.setBackgroundColor(android.graphics.Color.TRANSPARENT);
      FrameLayout chrome=new PanelChrome(this);chrome.setBackgroundColor(BG);
      weather.backdrop=new WeatherBackdrop(this);chrome.addView(weather.backdrop,new FrameLayout.LayoutParams(-1,-1));
      chrome.addView(root,new FrameLayout.LayoutParams(-1,-1));
      setContentView(chrome);
      chrome.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener(){public android.view.WindowInsets onApplyWindowInsets(View v,android.view.WindowInsets insets){
        // Safe insets affect content spacing and fixed controls only.
        int l=insets.getSystemWindowInsetLeft(),t=insets.getSystemWindowInsetTop(),r=insets.getSystemWindowInsetRight(),b=insets.getSystemWindowInsetBottom();
        if(Build.VERSION.SDK_INT>=30){android.graphics.Insets safe=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());l=safe.left;t=safe.top;r=safe.right;b=Math.max(safe.bottom,insets.getInsets(WindowInsets.Type.ime()).bottom);}
        ((FloatingPageLayout)root).insets(l,t,r,b);
        v.setPadding(0,0,0,0);
        return insets;
      }});
      chrome.requestApplyInsets();
    } else {
      teamScreen.cancelDrag();
      Motion.stopTree(root);root.removeAllViews();
    }
    ((FloatingPageLayout)root).configure(dp(UiSpacing.outer(this)),dp(12),dp(8));
    root.setClipToPadding(false);
    LinearLayout header = row(), left = col();
    TextView brand = text(new String[] { "Гра", "Команди", "Налаштування", "Історія" }[page], getResources().getConfiguration().fontScale>1.3f?22:32, INK);
    brand.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
    brand.setLetterSpacing(-.035f);
    left.addView(brand);
    gap(left, 5);
    left.addView(headerBadge = text("", 13, MUTED));
    header.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
    if(page==0&&(localMode||mini.connected()&&!controllerLampMode)){
      gameActions=button("Дії гри  ···",SOFT,ACC,null);
      gameActions.setContentDescription("Дії гри");
      gameActions.setMinHeight(dp(48));
      header.addView(gameActions,new LinearLayout.LayoutParams(-2,-2));
    }

    final ScrollView scroll = new EdgeFadeScrollView(this);
    mainScroll = scroll;
    scroll.setFillViewport(true);
    // Enter pages at their restored position; focus moves to an editor on tap.
    scroll.setFocusableInTouchMode(true);
    scroll.setDescendantFocusability(ViewGroup.FOCUS_BEFORE_DESCENDANTS);
    scroll.requestFocus();
    scroll.setVerticalScrollBarEnabled(false);
    scroll.setClipToPadding(true);
    scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
    body = col();
    if(page==1)teamScreen.attachDropTarget(header);
    // The title (and settings tabs) scroll with the content; nothing is pinned to the screen top.
    body.addView(header);
    gap(body, 16);
    body.setPadding(0, 0, 0, dp(8));
    scroll.addView(body);
    // Restore before first paint; a posted restore shows the top before jumping back.
    scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
      public boolean onPreDraw(){scroll.getViewTreeObserver().removeOnPreDrawListener(this);scroll.scrollTo(0,restoreY);return true;}
    });
    root.addView(scroll, new LinearLayout.LayoutParams(-1, -1));
    legacyBanner=row();
    legacyBanner.setGravity(Gravity.CENTER_VERTICAL);
    legacyBanner.setPadding(dp(12),dp(8),dp(8),dp(8));
    legacyBanner.setBackground(shape(0xffffb4ab,16,0));
    legacyBanner.setElevation(dp(2));
    LinearLayout copy=col();
    TextView note=text("Встановлено новий BrainRing",14,0xff1b1b1b);
    bold(note);copy.addView(note);
    TextView sub=text("Збережіть дані старої версії перед видаленням.",12,0xff1b1b1b);
    copy.addView(sub);
    legacyBanner.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    TextView remove=button("Видалити",0xffffdad5,0xff1b1b1b,v->{
      if(!LegacyBrainRing.requestRemoval(this)){
        refreshLegacyBanner();
        toast("Не вдалося відкрити видалення старої версії.");
      }
    });
    remove.setMinHeight(dp(48));
    remove.setContentDescription("Видалити старий BrainRing");
    legacyBanner.addView(remove,new LinearLayout.LayoutParams(-2,-2));
    LinearLayout.LayoutParams noticeLayout=new LinearLayout.LayoutParams(-1,-2);
    noticeLayout.bottomMargin=dp(8);
    root.addView(legacyBanner,noticeLayout);
    ((FloatingPageLayout)root).setTopNotice(legacyBanner);
    refreshLegacyBanner();
    if (page == 0)
      roundView();
    else if (page == 1)
      teamsView();
    else if (page == 2)
      rulesView();
    else
      journalView();
    gap(root, 8);
    final LinearLayout nav = row();
    FrameRatePolicy.view(nav);
    nav.setPadding(dp(5),dp(5),dp(5),dp(5));
    int selection=page==3?2:page;
    navigationBackground=new NavCapsuleDrawable(root,nav,dp(24),animateNextPage?navigationFrom:preservedNav,selection);
    nav.setBackground(navigationBackground);
    nav.setElevation(0);
    String[] labels = { "Гра", "Команди", "Налаштування" };
    for (int i = 0; i < 3; i++) {
      final int target = i;
      LinearLayout item = col();
      item.setGravity(Gravity.CENTER);
      item.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x2080e3c4), shape(android.graphics.Color.TRANSPARENT,24,0), shape(0xffffffff,24,0)));
      item.setSelected(i == page || (page == 3 && i == 2));
      Motion.press(item);
      boolean selected = i==page || (page==3&&i==2);
      ProductIcon icon = new ProductIcon(this, i, selected ? ACC : MUTED);
      item.addView(icon, new LinearLayout.LayoutParams(dp(23), dp(23)));
      gap(item, 4);
      TextView label = text(i==2 && getResources().getConfiguration().fontScale>1.3f ? "Опції" : labels[i], 11, selected ? ACC : MUTED);
      bold(label);
      label.setGravity(Gravity.CENTER);
      label.setMaxLines(2);
      item.addView(label, new LinearLayout.LayoutParams(-1, -2));

      item.setContentDescription(labels[i]);
      item.setFocusable(true);
      item.setOnClickListener(new View.OnClickListener() {

        public void onClick(View v) {
          selectPage(target);
        }
      });
      item.setMinimumHeight(dp(56));
      item.setPadding(dp(2), dp(6), dp(2), dp(6));
      nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }
    final LinearLayout saveBar=col();
    if(page==0&&primary!=null){
      ((ViewGroup)primary.getParent()).removeView(primary);
      LinearLayout.LayoutParams primaryLayout=new LinearLayout.LayoutParams(-1,-2);
      primaryLayout.bottomMargin=dp(8);
      root.addView(primary,primaryLayout);
    }
    if(page==0&&decisionRow!=null){
      ((ViewGroup)decisionRow.getParent()).removeView(decisionRow);
      LinearLayout.LayoutParams verdictLayout=new LinearLayout.LayoutParams(-1,-2);
      verdictLayout.bottomMargin=dp(8);
      root.addView(decisionRow,verdictLayout);
    }
    if(rulesSave!=null){
      if(saveHint!=null){LinearLayout.LayoutParams hintLp=new LinearLayout.LayoutParams(-1,-2);hintLp.bottomMargin=dp(6);saveBar.addView(saveHint,hintLp);}
      saveBar.addView(rulesSave);
      LinearLayout.LayoutParams saveLp=new LinearLayout.LayoutParams(-1,-2);saveLp.bottomMargin=dp(8);root.addView(saveBar,saveLp);
    }
    root.addView(nav,new LinearLayout.LayoutParams(-1,-2));
    body.setPadding(0,0,0,dp(8));
    ProductDialog.controls(root);
    ProductDialog.controls(saveBar);
    render();
    sceneFocus.refresh();
    animateNextPage = false;
  }

  void selectPage(final int target) {
    if (target == page)
      return;
    if (page == 2 && draftDirty()) {
      new ProductDialog.Builder(this, R.style.ProductDialog).setTitle("Зберегти змінені правила?").setMessage("Ви змінили налаштування гри.").setPositiveButton("Зберегти", new DialogInterface.OnClickListener() {

        public void onClick(DialogInterface d, int w) {
          if (applyRules())
            goPage(target);
        }
      }).setNegativeButton("Не зберігати", new DialogInterface.OnClickListener() {

        public void onClick(DialogInterface d, int w) {
          draftLoaded = false;
          goPage(target);
        }
      }).setNeutralButton("Залишитися", null).show();
      return;
    }
    goPage(target);
  }

  void goPage(int target) {
    if(!game.externalControl)game.releaseAll(now());
    if (page == 2)
      draftLoaded = false;
    navigationFrom=navigationBackground!=null?navigationBackground.position:(page==3?2:page);
    page = target;
    animateNextPage=true;
    build();
  }

  void divider(LinearLayout box) {
    uiWidgets.divider(box);
  }

  void actionRow(LinearLayout target, int symbol, String title, String note, View.OnClickListener action) {
    uiWidgets.actionRow(target, symbol, title, note, action);
  }

  void guideLine(LinearLayout target, String number, String title, String description) {
    uiWidgets.guideLine(target, number, title, description);
  }

  TextView textAction(String label,View.OnClickListener action){return uiWidgets.textAction(label,action);}

  TextView uiTab(String label,boolean selected,View.OnClickListener action) {return uiWidgets.tab(label,selected,action);}

  void settingsTabs() {
    settingsScreen.settingsTabs();
  }

  void connectionView() {
    deviceScreen.connectionView();
  }

  void roundView() {
    quizGameScreen.roundView();
  }

  void miniOptions() {
    deviceScreen.miniOptions();
  }

  void recordHardware(int team, boolean down, int token, int action) {
    if (action == 0 && !down)
      return;
    if (action == 12 && game.phase == Game.READING && ControllerState.early(game,team)) {
      // Each eligible team's false start is an independent event and penalty.
      // Show the latest offender instead of silently ignoring simultaneous teams.
      game.earlyTeam = team;
      game.falseStarts[team]++;
      final long notice=++earlyNoticeGeneration;
      handler.postDelayed(new Runnable() {

        public void run() {
          if(notice!=earlyNoticeGeneration)return;
          game.earlyTeam = -1;
          if (!destroyed)
            render();
        }
      }, 1500);
    }
    new ControllerHardwareEvent(team,down,token,action,game.phase).appendLive(game);
    save(false);
    render();
  }

  void hostOptions() {
    deviceScreen.hostOptions();
  }

  void indicatorOptions() {
    settingsScreen.indicatorOptions();
  }

  void playGuide() {
    deviceScreen.playGuide();
  }

  byte[] startupPacket(int mode) {
    return deviceScreen.startupPacket(mode);
  }

  String signalNote(int scene, int effect) {
    return quizGameScreen.signalNote(scene, effect);
  }

  void ledOptions() {
    settingsScreen.ledOptions();
  }

  void ledOptions(boolean outputFirst) {
    settingsScreen.ledOptions(outputFirst);
  }

  void addConnectionControls(LinearLayout target) {
    deviceScreen.addConnectionControls(target);
  }

  void disconnectController() {
    deviceScreen.disconnectController();
  }

  boolean requireEsp() {
    return deviceScreen.requireEsp();
  }

  void startMiniScan() {
    deviceScreen.startMiniScan();
  }

  void connectFound(java.util.List<android.bluetooth.BluetoothDevice> list, int which) {
    if(!foreground||destroyed||!ownsSession()||which<0||which>=list.size())return;
    if(!sessionLease.repository.normalConnectionAllowed(sessionLease))return;
    if (mini.deviceName(list.get(which)).startsWith("QuizGPIO10-S3")) {
      led.pin = 10;
      if (led.count < 2)
        led.count = 40;
      getSharedPreferences("demo", 0).edit().putString("ledSettings", led.encode()).apply();
    }
    sessionLease.repository.connect(sessionLease,list.get(which));
  }

  private boolean autoConnectTried;
  /** First start without a remembered lamp: look for it silently (no permission or Bluetooth prompts). */
  void autoConnectOnLaunch() {
    if (autoConnectTried || localMode || destroyed || !foreground || !ownsSession()) return;
    autoConnectTried = true;
    if (getSharedPreferences("demo", 0).getBoolean("rememberController", false)) return;
    if (mini.connected() || mini.active()) return;
    String[] permissions = Build.VERSION.SDK_INT >= 31 ? new String[] { "android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT" } : new String[] { "android.permission.ACCESS_FINE_LOCATION" };
    for (String p : permissions) if (checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
    try {
      android.bluetooth.BluetoothManager manager = (android.bluetooth.BluetoothManager) getSystemService(BLUETOOTH_SERVICE);
      android.bluetooth.BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
      if (adapter == null || !adapter.isEnabled()) return;
      SessionRepository.Lease lease = updateSessionLease();
      lease.repository.scan(lease);
    } catch (RuntimeException ignored) {}
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if(code==WeatherFeed.PERMISSION){weather.permissionResult();if(pendingMiniScan&&foreground){pendingMiniScan=false;startMiniScan();}return;}
    if(code==LocalWifiUpdater.PERMISSION){LocalWifiUpdater.permission(this);return;}
    if (code == 81) {
      for (int result : results) if (result != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        new ProductDialog.Builder(this, R.style.ProductDialog).setTitle("Дозвіл на підключення").setMessage(Build.VERSION.SDK_INT >= 31 ? "Дозвольте доступ до пристроїв поблизу в налаштуваннях застосунку." : "Для пошуку на Android 6–11 потрібен дозвіл на геолокацію.").setNegativeButton("Закрити", null).setPositiveButton("Налаштування", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            pendingMiniScan = true;
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName())));
          }
        }).show();
        return;
      }
      if (results.length > 0)
        startMiniScan();
    }
  }

  void judge(boolean correct) {
    quizGameScreen.judge(correct);
  }

  void tap(int i) {
    quizGameScreen.tap(i);
  }

  void feedback(int i) {
    quizGameScreen.feedback(i);
  }

  void ack() {
    quizGameScreen.ack();
  }

  void refreshTeamIdentity(int team) {
    if(team<0||team>=game.teamCount)return;
    if(liveTeamNames[team]!=null)put(liveTeamNames[team],game.names[team]);
    if(tiles[team]!=null)tiles[team].bind();
    render();
  }

  void tickSession() {
    int old=game.phase;game.tick(now());
    if(game.phase==Game.EXPIRED&&!timeoutPlayed){timeoutPlayed=true;if(game.sound&&tone!=null)tone.startTone(ToneGenerator.TONE_PROP_NACK,180);}
    if(old!=game.phase)save(false);
  }

  private android.view.Window.OnFrameMetricsAvailableListener frameDiagnostics;
  private void startFrameDiagnostics(){
    if(android.os.Build.VERSION.SDK_INT<24||frameDiagnostics!=null)return;
    final FrameDiagnosticSample sample=new FrameDiagnosticSample();
    final long[] cpu={android.os.Process.getElapsedCpuTime(),android.os.SystemClock.elapsedRealtime()};
    frameDiagnostics=(window,metrics,dropped)->{if(!foreground||destroyed||mini==null)return;
      FrameDiagnosticSample.Report report=sample.record(android.os.SystemClock.elapsedRealtime(),metrics.getMetric(android.view.FrameMetrics.TOTAL_DURATION),dropped);
      if(report!=null){mini.diag(DiagnosticJournal.UI,0,report.frames,report.slow,report.maxMs);mini.diag(DiagnosticJournal.UI,1,report.elapsedMs,report.dropped,0);long t=android.os.SystemClock.elapsedRealtime(),used=android.os.Process.getElapsedCpuTime();mini.diag(DiagnosticJournal.HEALTH,2,(int)(used-cpu[0]),(int)(t-cpu[1]),0);cpu[0]=used;cpu[1]=t;}
    };
    try{getWindow().addOnFrameMetricsAvailableListener(frameDiagnostics,handler);}catch(RuntimeException ignored){frameDiagnostics=null;}
  }
  private void stopFrameDiagnostics(){if(android.os.Build.VERSION.SDK_INT>=24&&frameDiagnostics!=null){try{getWindow().removeOnFrameMetricsAvailableListener(frameDiagnostics);}catch(RuntimeException ignored){}frameDiagnostics=null;}}
  private int diagPhase=-1,diagRound=-1;
  void render() {
    if(mini!=null&&(diagPhase!=game.phase||diagRound!=game.round)){diagPhase=game.phase;diagRound=game.round;mini.diag(DiagnosticJournal.GAME,diagRound,diagPhase,remoteMode?1:0,0);}
    if(connectionProgress!=null)connectionProgress.busy(mini!=null&&mini.active()&&!mini.connected());
    quizGameScreen.render();
  }

  String time(long ms) {
    return quizGameScreen.time(ms);
  }

  class TeamTile extends LinearLayout {

    final int i;

    int pointerId = -1;

    final TextView name, state, score;

    final View dot;

    TeamTile(final int id) {
      super(MainActivity.this);
      i = id;
      setOrientation(VERTICAL);
      setPadding(dp(10), dp(8), dp(10), dp(8));
      setGravity(Gravity.CENTER_VERTICAL);
      setFocusable(true);
      setClickable(true);
      setElevation(0);
      LinearLayout head = row();
      dot = new View(MainActivity.this);
      head.addView(dot, new LinearLayout.LayoutParams(dp(10), dp(10)));
      name = text("", 14, INK);
      bold(name);
      name.setMaxLines(2);
      name.setEllipsize(android.text.TextUtils.TruncateAt.END);
      LinearLayout.LayoutParams n = new LinearLayout.LayoutParams(0, -2, 1);
      n.leftMargin = dp(7);
      head.addView(name, n);
      score = text("", 22, INK);
      bold(score);
      score.setPadding(dp(6), dp(2), dp(6), dp(2));

      head.addView(score);
      addView(head);
      state = text("", 12, MUTED);
      state.setMaxLines(2);
      state.setEllipsize(android.text.TextUtils.TruncateAt.END);
      addView(state);
      setOnClickListener(new OnClickListener() {

        public void onClick(View v) {
          tap(i);
        }
      });
      setOnLongClickListener(new OnLongClickListener() {

        public boolean onLongClick(View v) {
          if (mini.connected() && remoteMode && led.pin == 48) {
            if(dispatchGameCommand(2,i)!=SessionRepository.CommandResult.ACCEPTED)toast("Контролер зайнятий. Повторіть дію");
            return true;
          }
          if (mini.connected()) {
            toast("Натисніть фізичну кнопку команди");
            return true;
          }
          boolean accepted = game.press(i, now());
          if (accepted) {
            ack();
            timeoutPlayed = false;
          } else
            feedback(i);
          save(false);
          render();
          return true;
        }
      });
      setOnTouchListener(new OnTouchListener() {

        public boolean onTouch(View v, MotionEvent e) {
          int a = e.getActionMasked();
          if (a == MotionEvent.ACTION_DOWN)
            pointerId = e.getPointerId(e.getActionIndex());
          if ((a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) && game.held[i]) {
            game.release(i, now());
            save(false);
            render();
          }
          return false;
        }
      });
    }

    void bind() {
      put(name, game.names[i]);
      boolean changedScore=!score.getText().toString().isEmpty()&&!score.getText().toString().equals(String.valueOf(game.scores[i]));
      put(score, String.valueOf(game.scores[i]));if(changedScore)Motion.pulse(score);
      if(!Integer.valueOf(game.colors[i]).equals(dot.getTag())){dot.setBackground(shape(game.colors[i], 8, 0));dot.setTag(Integer.valueOf(game.colors[i]));}
      boolean selected = game.winner == i && (game.phase == Game.WON || game.phase == Game.EXPIRED || game.phase == Game.DONE);
      setSelected(selected);
      style(this, selected ? blend(game.colors[i], WHITE, .9f) : WHITE, selected ? game.colors[i] : LINE);
      setEnabled(game.active[i] && game.phase != Game.DONE && game.phase != Game.GAME_OVER && (!mini.connected() || remoteMode && led.pin == 48));
      setAlpha(game.blocked(i) && !selected ? .65f : 1f);
      String s = game.phase == Game.GAME_OVER ? "Підсумковий рахунок" : game.phase == Game.DONE ? "Раунд завершено" : game.phase == Game.PAUSED ? "Пауза" : selected ? "Відповідає" : game.excluded[i] ? "Пропуск цього питання" : game.manual[i] ? "Заблокована" : game.rejected[i] ? "Спроби вичерпано" : game.pressTimes[i] >= 0 ? "У черзі №" + queuePlace(i) : game.held[i] ? "Відпустіть кнопку" : game.phase == Game.READING ? "Натискання закриті" : game.phase == Game.ARMING ? "Очікуємо відпускання" : mini.connected() ? "Може відповісти" : "Натиснути";
      put(state, s);
      // Common phase belongs in the main status, not in every team tile. Keep individual exceptions.
      boolean ordinary=s.equals("Натискання закриті")||s.equals("Може відповісти")||s.equals("Натиснути")||s.equals("Раунд завершено")||s.equals("Підсумковий рахунок")||s.equals("Пауза")||s.equals("Очікуємо відпускання");
      state.setVisibility(ordinary?View.GONE:View.VISIBLE);
      setContentDescription(game.names[i] + ", " + s + ", рахунок " + game.scores[i]);
    }
  }

  @Override
  public boolean dispatchTouchEvent(MotionEvent event) {
    boolean consumed = super.dispatchTouchEvent(event);
    int action = event.getActionMasked();
    if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
      int pointer = action == MotionEvent.ACTION_CANCEL ? -1 : event.getPointerId(event.getActionIndex());
      boolean changed = false;
      for (TeamTile tile : tiles) if (tile != null && game.held[tile.i] && (action == MotionEvent.ACTION_CANCEL || tile.pointerId == pointer)) {
        game.release(tile.i, now());
        changed = true;
      }
      if (changed) {
        save(false);
        if (page == 0)
          render();
      }
    }
    return consumed;
  }

  @Override
  public void onWindowFocusChanged(boolean focused) {
    super.onWindowFocusChanged(focused);
    if (!focused && root != null && !game.externalControl) {
      boolean held = false;
      for (boolean b : game.held) if (b)
        held = true;
      if (held) {
        game.releaseAll(now());
        save(false);
        if (page == 0)
          render();
      }
    }
  }

  int blend(int a, int b, float f) {
    return quizGameScreen.blend(a, b, f);
  }

  class Meter extends View {

    final Paint paint = new Paint(3);

    float fraction;
    int tint=ACC;

    Meter() {
      super(MainActivity.this);
    }

    protected void onDraw(Canvas c) {
      paint.setStyle(Paint.Style.FILL);
      float left=dp(12),right=getWidth()-dp(12),bottom=getHeight()-dp(3),top=bottom-dp(5);
      if(right<=left)return;
      paint.setColor(0xff353743);c.drawRoundRect(left,top,right,bottom,dp(3),dp(3),paint);
      float progress=Math.max(0,Math.min(1,fraction));
      if(progress>0){paint.setColor(tint);c.drawRoundRect(left,top,left+(right-left)*progress,bottom,dp(3),dp(3),paint);}
    }
  }

  void hexColor(final ColorWheel wheel, int color) {
    teamScreen.hexColor(wheel, color);
  }

  void teamsView() {
    teamScreen.teamsView();
  }

  void chooseFinalists() {
    teamScreen.chooseFinalists();
  }

  void colorPicker(final int team) {
    teamScreen.colorPicker(team);
  }

  boolean applyConfirmedTeamRemoval(int count){return teamScreen.applyConfirmedRemoval(count);}

  void onConfirmedTeamRosterCount(int count) {
    teamScreen.confirmedRosterCount(count);
  }

  void teamOptions(final int i) {
    teamScreen.teamOptions(i);
  }

  void loadDraft() {
    settingsScreen.loadDraft();
  }

  boolean draftDirty() {
    return settingsScreen.draftDirty();
  }

  void draftStatus() {
    settingsScreen.draftStatus();
  }

  void numberField(LinearLayout panel, String label, String note, int initial, final int key, boolean enabled) {
    settingsScreen.numberField(panel, label, note, initial, key, enabled);
  }

  void modeField(LinearLayout panel, String[] labels, int selected, final int key, boolean enabled) {
    settingsScreen.modeField(panel, labels, selected, key, enabled);
  }

  void rulesView() {
    settingsScreen.rulesView();
  }

  boolean validRules() {
    return settingsScreen.validRules();
  }

  boolean applyRules() {
    return settingsScreen.applyRules();
  }

  void confirmNewGame() {
    quizGameScreen.confirmNewGame();
  }

  void resetGame(boolean useDraft) {
    quizGameScreen.resetGame(useDraft);
  }

  void journalView() {
    journalScreen.journalView();
  }

  void editQuestion() {
    quizGameScreen.editQuestion();
  }

  void confirmUndo() {
    quizGameScreen.confirmUndo();
  }

  void confirmFinish() {
    quizGameScreen.confirmFinish();
  }

  int queuePlace(int team) {
    return quizGameScreen.queuePlace(team);
  }

  int waitingTeams() {
    return quizGameScreen.waitingTeams();
  }

  void showOrder() {
    quizGameScreen.showOrder();
  }

  void exportLog() {
    journalScreen.exportLog();
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if(arenaModernConsole.result(request,result,data))return;
    if(arenaConsole.result(request,result,data))return;
    if(request==AppInstaller.PERMISSION_REQUEST){AppInstaller.permissionResult(this);return;}
    if(request==SignedFirmwareUploader.PICK){SignedFirmwareUploader.result(this,result,data);return;}
    if(request==SuiteUpdater.PICK){SuiteUpdater.fileResult(this,result,data);return;}
    if (request == 73) {
      if (result == RESULT_OK && data != null)
        soundUi.file(data.getData());
      return;
    }
    if (request == 82) {
      if (result == RESULT_OK) {
        pendingMiniScan = true;
        if (foreground) {
          pendingMiniScan = false;
          startMiniScan();
        }
      } else
        toast("Bluetooth не ввімкнено");
      return;
    }
    if (request == 71 && result == RESULT_OK && data != null && data.getData() != null) {
      try {
        java.io.OutputStream out = getContentResolver().openOutputStream(data.getData());
        if (out == null)
          throw new java.io.IOException();
        try {
          out.write(exportData.getBytes("UTF-8"));
        } finally {
          out.close();
        }
        toast("Журнал збережено");
      } catch (Exception e) {
        toast("Не вдалося зберегти журнал");
      }
    }
  }

  void toast(String value) {
    Toast.makeText(this, value, Toast.LENGTH_SHORT).show();
  }

  // Keep a second last-known-good copy. All explicit changes use a synchronous
  // disk commit; an incomplete/undecodable primary must never silently reset the game.
  void restore() {
    try {
      Game restored=persistence.restore(false,now());
      if(restored!=null){game=restored;game.penalty=false;}
    } catch(Exception e){
      game=new Game();
      toast("Не вдалося прочитати збереження. Копії залишились для відновлення");
    }
  }

  boolean save(boolean synchronous) {
    if(mini!=null&&mini.receivingSettings())return true;
    if(persistence==null||!persistence.owns())return false;
    boolean ok=persistence.save(game,localMode,now(),synchronous);
    if(ok)lastSaved=now();
    else toast("Не вдалося зберегти стан гри");
    return ok;
  }

  void apkUpdateChanged(ApkUpdateJob.State state,boolean terminal){
    if(destroyed)return;
    ManualUpdatePlan plan=otaNotice.manual;
    boolean matching=plan.phase==ManualUpdatePlan.APP_WAIT&&state.target!=null&&state.target.code==plan.appTarget;
    if(matching&&state.phase==ApkUpdateJob.Phase.FAILED){plan.finish(state.message);return;}
    if(matching&&state.phase!=ApkUpdateJob.Phase.IDLE){plan.message=state.message;plan.render();}
    if(softwareUpdates!=null){
      if(state.phase!=ApkUpdateJob.Phase.IDLE)softwareUpdates.installMessage=state.message;
      softwareUpdates.render();
    }else if(terminal&&!matching)toast(state.message);
  }

  void recoverKnownController(){
    if(sessionLease!=null)sessionLease.repository.setRecoveryPermitted(sessionLease,foreground&&!destroyed&&!localMode&&!pendingMiniScan&&!otaNotice.manual.active()&&!otaTransferActive());
  }
  SessionRepository.CommandResult dispatchGameCommand(int kind,int team){
    return sessionLease==null?SessionRepository.CommandResult.RETIRED:sessionLease.repository.gameCommand(sessionLease,kind,team,remoteMode&&!localMode);
  }
  TeamRosterState rosterState(){return sessionLease==null?null:sessionLease.repository.roster(sessionLease);}
  void resetRosterState(){TeamRosterState state=rosterState();if(state!=null)state.reset();}
  void rebuildRosterQueue(){TeamRosterState state=rosterState();if(state!=null)state.rebuildQueue(game);}
  boolean sendTeamCommand(int kind,int index,int color,int enabled){return sessionLease!=null&&sessionLease.repository.teamCommand(sessionLease,kind,index,color,enabled);}
  boolean sendTeamName(int index,String name){return sessionLease!=null&&sessionLease.repository.teamName(sessionLease,index,name);}
  boolean canSendTeamName(int index,String name){return sessionLease!=null&&sessionLease.repository.canSaveName(sessionLease,index,name);}
  void sendControllerSettings(){if(sessionLease!=null&&!localMode)sessionLease.repository.sendSettings(sessionLease,game,led,lamp);}
  boolean teamRemovalPending(){return sessionLease!=null&&sessionLease.repository.removalPending(sessionLease,now());}
  boolean requestTeamRemoval(int index,int count,boolean arbitrary){return sessionLease!=null&&sessionLease.repository.removeTeam(sessionLease,index,count,arbitrary,now());}
  boolean applyTeamRemoval(int count){return sessionLease!=null&&sessionLease.repository.applyRemoval(sessionLease,game,count,now());}
  void confirmTeamRemovalCount(int count){if(sessionLease!=null)sessionLease.repository.rosterConfirmed(sessionLease,count);}
  void clearTeamRemoval(){if(sessionLease!=null)sessionLease.repository.clearRemoval(sessionLease);}
  boolean ownsSession(){return sessionLease!=null&&sessionLease.repository.owns(sessionLease);}
  SessionRepository.Lease updateSessionLease(){return sessionLease;}
  long connectionServiceToken(){return sessionLease==null?0:sessionLease.transportId;}
  final Runnable ticker = new Runnable() {

    public void run() {
      if (!foreground)
        return;
      recoverKnownController();
      tickSession();
      arenaScreen.tick();
      render();
      if (now() - lastSaved >= 2000 && (game.phase == Game.WON || game.phase == Game.OPEN))
        save(false);
      handler.postDelayed(this, 200);
    }
  };

  @Override
  protected void onNewIntent(android.content.Intent intent){
    super.onNewIntent(intent);
    setIntent(intent);
    if(AccessNotifications.OPEN.equals(intent.getAction()))arenaScreen.openPending();
  }

  void refreshLegacyBanner() {
    if(legacyBanner!=null)legacyBanner.setVisibility(LegacyBrainRing.shouldOffer(this)?View.VISIBLE:View.GONE);
  }

  @Override
  protected void onResume() {
    super.onResume();
    refreshLegacyBanner();
    if(sessionLease==null||!sessionLease.repository.owns(sessionLease)){finish();return;}
    FrameRatePolicy.window(getWindow());
    foreground = true;
    startFrameDiagnostics();
    arenaScreen.foregrounded();
    if(getIntent()!=null&&AccessNotifications.OPEN.equals(getIntent().getAction())){
      getIntent().setAction(null);
      arenaScreen.openPending();
    }
    arenaModernConsole.foregrounded();
    wifiScreen.foregrounded();
    weather.resume();
    LocalWifiUpdater.attach(this);
    ManagedUpdateScreen.attach(this);
    SignedFirmwareUploader.attach(this);
    otaNotice.start();
    AppInstaller.resume(this);
    pendingFirmwareInstall=0; // No automatic activation on returning to the app.
    boolean reused=!sessionResumed&&sessionLease.reused&&mini.linkEstablished();
    sessionLease.repository.resume(sessionLease,!sessionResumed);sessionResumed=true;
    sessionLease.repository.ensureLinkService(sessionLease,this);
    if(reused||LocalWifiUpdater.retained(this)||ManagedUpdateScreen.retained(this)||SignedFirmwareUploader.retained(this))resumeAddress=null;
    if (resumeAddress != null) {
      String address = resumeAddress;
      resumeAddress = null;
      sessionLease.repository.reconnectSaved(sessionLease,address);
    }
    if (!reused) autoConnectOnLaunch();
    handler.removeCallbacks(ticker);
    handler.post(ticker);
    if (pendingMiniScan) {
      pendingMiniScan = false;
      handler.post(new Runnable() {

        public void run() {
          startMiniScan();
        }
      });
    }
  }

  @Override
  public void onConfigurationChanged(android.content.res.Configuration config) {
    super.onConfigurationChanged(config);
    if(root!=null&&!destroyed){build();ProductDialog.relayoutAll(this);
      LocalWifiUpdater transfer=LocalWifiUpdater.get(this);
      if(transfer!=null&&transfer.dialog!=null)OtaNotice.center(transfer.dialog);
      ManagedUpdateScreen activation=ManagedUpdateScreen.get(this);
      if(activation!=null&&activation.expectedRelease>0)OtaNotice.center(activation.dialog);}
  }

  boolean otaTransferActive(){
    return UpdateLane.keepTransferAlive(this);
  }

  @Override
  protected void onPause() {
    lampDragging = false;
    teamScreen.cancelDrag();
    boolean ownsSession=sessionLease.repository.owns(sessionLease);
    if(ownsSession){
      if(AppInstaller.needsService()||otaTransferActive())ConnectionService.start(this);
      else sessionLease.repository.ensureLinkService(sessionLease,this);
    }
    foreground = false;
    stopFrameDiagnostics();
    arenaScreen.backgrounded();
    arenaModernConsole.backgrounded();
    wifiScreen.backgrounded();

    weather.pause();
    otaNotice.stop();
    LocalWifiUpdater.pause(this);
    if(navigationBackground!=null)navigationBackground.finish();
    if(root!=null)Motion.stopTree(root);
    handler.removeCallbacks(ticker);
    if (localMode)
      game.pause(now());
    if(!game.externalControl)game.releaseAll(now());
    if(ownsSession||localMode)save(true);
    if(ownsSession)sessionLease.repository.pause(sessionLease,otaTransferActive());
    super.onPause();
  }

  @Override
  protected void onDestroy() {
    boolean ownsSession=sessionLease!=null&&sessionLease.repository.owns(sessionLease);
    if(ownsSession||localMode)save(true);
    destroyed = true;
    stopFrameDiagnostics();
    arenaConsole.destroy();
    arenaModernConsole.destroy();
    arenaScreen.destroy();
    AppInstaller.detach(this);
    boolean handoff=ownsSession&&(LocalWifiUpdater.retained(this)||ManagedUpdateScreen.retained(this)||SignedFirmwareUploader.retained(this)||!localMode&&!UpdateLane.firmwareBusy(this)&&mini.keepGatt());
    otaNotice.detachPlan();
    if(ownsSession)sessionLease.repository.detachUi(sessionLease);
    weather.destroy();
    sceneFocus.destroy();
    if(softwareUpdates!=null)softwareUpdates.close();
    if(persistence!=null)persistence.release();
    LocalWifiUpdater.destroy(this);
    ManagedUpdateScreen.destroy(this);
    SignedFirmwareUploader.destroy(this);
    SuiteUpdater.close(this);
    wirelessScreen.close();
    ProductDialog.closeAll(this);
    lampScreen.close();
    wifiScreen.close();
    artNetScreen.close();
    if (soundUi != null)
      soundUi.close();
    handler.removeCallbacksAndMessages(null);
    if(ownsSession&&!sessionLease.repository.release(sessionLease,handoff)&&!AppInstaller.needsService())ConnectionService.stop(this);
    if (tone != null)
      tone.release();

    super.onDestroy();
  }

  @Override
  protected void onSaveInstanceState(Bundle b) {
    super.onSaveInstanceState(b);
    if (soundUi != null) {
      b.putInt("soundPending", soundUi.pending());
      b.putInt("soundMillis", soundUi.pendingMillis());
    }
    b.putString("resumeAddress", mini.reconnectAddress());
    if (mainScroll != null)
      pageScroll[page] = mainScroll.getScrollY();
    b.putIntArray("pageScroll", pageScroll);
    b.putInt("page", page);
    if(page==2&&mainScroll!=null)settingsScroll[settingsSection]=mainScroll.getScrollY();
    b.putIntArray("settingsScroll",settingsScroll);
    b.putInt("settingsSection", settingsSection);
    b.putInt("journalFilter", journalFilter);
    b.putString("exportData", exportData);
    b.putBoolean("localMode",localMode);
    b.putBoolean("draftLoaded", draftLoaded);
    b.putBoolean("dFalseBlock", dFalseBlock);
    b.putBoolean("dFalsePoint", dFalsePoint);
    b.putInt("dFalsePenalty", dFalsePenalty);
    b.putBoolean("dAuto", dAuto);
    b.putInt("dWait", dWait);
    b.putInt("dAttempts", dAttempts);
    b.putInt("dWrongMode", dWrongMode);
    b.putInt("dTimeout", dTimeout);
    b.putInt("dQuestions", dQuestions);
    b.putInt("dTarget", dTarget);
    b.putInt("dSeconds", dSeconds);
    b.putInt("dPoints", dPoints);
    b.putInt("dWrong", dWrong);
    b.putInt("dBrightness", dBrightness);
    b.putBoolean("dQueue", dQueue);
    b.putBoolean("dSound", dSound);
    save(false);
  }

  @Override
  public void onBackPressed() {
    if(softwareUpdates!=null){softwareUpdates.close();return;}
    if(teamScreen.cancelDrag())return;
    if (page == 3)
      selectPage(2);
    else if (page != 0)
      selectPage(0);
    else if (localMode && (game.phase == Game.OPEN || game.phase == Game.WON || game.phase == Game.ARMING || game.phase == Game.EXPIRED)) {
      game.pause(now());
      save(false);
      render();
    } else
      super.onBackPressed();
  }

  private final UiWidgets uiWidgets = new UiWidgets(this);

  private final QuizGameScreen quizGameScreen = new QuizGameScreen(this);

  final WirelessScreen wirelessScreen = new WirelessScreen(this);
  private final TeamScreen teamScreen = new TeamScreen(this);

  void showDiagnostics(){settingsScreen.showDebug();}
  private final SettingsScreen settingsScreen = new SettingsScreen(this);

  private final DeviceScreen deviceScreen = new DeviceScreen(this);

  private final JournalScreen journalScreen = new JournalScreen(this);
}
