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
  final RemoteConsole remote = new RemoteConsole(this);
  final GameHub gameHub = new GameHub(this);
  final ArtNetScreen artNetScreen = new ArtNetScreen(this);
  LightSettings lamp = new LightSettings();

  boolean controllerLampMode = false;

  Game game = new Game();

  int lastBoardScene = -1;

  boolean startupUnlocked = false, startupRequested = false;

  SoundUi soundUi;

  MiniBle mini;
  private SessionRepository.Lease sessionLease;
  boolean resetInFlight,resetReceiptVisible;
  private boolean sessionResumed;
  private static final String STARTUP_STATE = "br.startup.state";
  private static final String STARTUP_RESULTS = "br.startup.results";
  private static final String STARTUP_OPEN = "br.startup.open";
  private Bundle startupState;
  private final ArrayList<Bundle> startupResults = new ArrayList<>();
  private SessionRepository.LoadingHold startupHold;
  private boolean startupReady, startupPaused, startupResumed, startupRestored;
  private Game startupLive;
  private Exception startupLiveError;
  // An explicit destination continues after pairing. A recreated Activity
  // may only resume the same controller, never another lamp nearby.
  private Runnable afterLink;
  private String restorePeer="";
  String linkTarget="";
  private long linkUntil;
  String currentPeer(){
    try{return mini!=null&&mini.connected()&&mini.gatt!=null?mini.gatt.getDevice().getAddress():"";}
    catch(SecurityException denied){return "";}
  }
  private final Runnable expireDestination=this::cancelDestination;
  TextView linkTargetLabel;
  void cancelDestination(){
    handler.removeCallbacks(expireDestination);
    afterLink=null;restorePeer="";linkTarget="";
    if(linkTargetLabel!=null){linkTargetLabel.setVisibility(View.GONE);linkTargetLabel=null;}
  }
  /** One tap from any tab: show the connection screen and start looking for the lamp. */
  TextView connectButton(){
    return button(mini.active()?"Показати пошук":"Підключити лампу",ACC,ON_ACC,v->{
      leaveTo(0,()->{if(!mini.active()&&!mini.connected())startMiniScan();});
    });
  }
  void withLamp(Runnable action){withLamp("",action);}
  void withLamp(String destination,Runnable action){
    cancelDestination();
    if(localMode){messages.info("У локальній грі лампа недоступна");return;}
    if(mini.connected()){action.run();return;}
    linkUntil=android.os.SystemClock.elapsedRealtime()+90000;
    afterLink=action;linkTarget=destination;
    handler.postDelayed(expireDestination,90000);
    selectPage(0);
    if(!mini.active())startMiniScan();
  }
  private void continueLink(){
    if(destroyed||!foreground||root==null||mini==null||!mini.connected()||localMode)return;
    if(!restorePeer.isEmpty()){
      boolean same=restorePeer.equals(currentPeer());
      restorePeer="";
      if(same)afterLink=()->remote.show();
    }
    Runnable action=afterLink;
    cancelDestination();
    if(action==null)return;
    if(android.os.SystemClock.elapsedRealtime()>=linkUntil||remote.visible()||UpdateCoordinator.busy(this)||controllerLampMode){
      messages.info("Лампу підключено. Відкрийте потрібний розділ ще раз");
      return;
    }
    action.run();
  }

  LedSettings led = new LedSettings();

  TextView miniStatus,teamCountSummary;

  final Handler handler = new Handler(Looper.getMainLooper());
  final OtaNotice otaNotice = new OtaNotice(this);
  final StageTheme theme=new StageTheme();
  final SceneFocus sceneFocus=new SceneFocus(this);
  StageBackdrop backdrop;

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
  private enum GameSurface { CONNECT, SEARCH, CHOOSE, LAMP, BUTTONS, TRAINING }
  private GameSurface previousGameSurface;
  private int shownTab;

  private GameSurface gameSurface() {
    if (localMode) return GameSurface.TRAINING;
    if (!mini.connected()) return mini.active() ? GameSurface.SEARCH : GameSurface.CONNECT;
    if (controllerLampMode) return GameSurface.LAMP;
    return gameHub.showing() ? GameSurface.CHOOSE : GameSurface.BUTTONS;
  }

  View gameActions;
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

  // Only isolated model tests inject a local board. Production starts and
  // restores the live controller; old phone-only saves stay in their own store.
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
    // Reserve a healthy retained transport without attaching a game listener.
    startupHold = SessionRepository.holdForRestore(this);
    LanRoute.start(this);
    Runnable storageFailure = () -> {
      if (!destroyed) toast("Не вдалося зберегти стан гри");
    };
    persistence = GamePersistence.acquire(this, storageFailure);
    if (state != null) {
      Bundle restored = state.getBundle(STARTUP_STATE);
      startupState = restored == null ? new Bundle(state) : restored;
      // Ignore the obsolete screen *and its drafts and pending export* on
      // upgrade. Never reinterpret them as edits to a live controller.
      if (startupState.getBoolean("localMode",false)) startupState = null;
      ArrayList<Bundle> savedResults = state.getParcelableArrayList(STARTUP_RESULTS);
      if (savedResults != null) startupResults.addAll(savedResults);
      if (state.getBoolean(STARTUP_OPEN) && getIntent() != null) getIntent().setAction(AccessNotifications.OPEN);
    }
    TextView loading = text("Відновлюємо гру…", 18, TEXT);
    loading.setGravity(Gravity.CENTER);
    loading.setBackgroundColor(BG);
    setContentView(loading);
    persistence.restoreLiveAsync(now(), (live, liveError) -> {
          if (destroyed) return;
          startupLive = live; startupLiveError = liveError;
          startupRestored = true;
          completeStartupIfAvailable();
        });
  }

  private void completeStartupIfAvailable() {
    if (destroyed || startupPaused || startupReady || !startupRestored || startupHold == null) return;
    Bundle state = startupState;
    startupState = null;
    SharedPreferences preferences = getSharedPreferences("demo", MODE_PRIVATE);
    otaNotice.migratePreferences(preferences);
    if (startupLive != null) { game = startupLive; game.penalty = false; }
    else if (startupLiveError != null) toast("Не вдалося прочитати збереження. Копії залишились для відновлення");
    startupLive = null;
    game.externalControl = true;
    lamp = LightSettings.decode(getSharedPreferences("demo", 0).getString("lampSettings", ""));
    led = LedSettings.decode(getSharedPreferences("demo", 0).getString("ledSettings", ""));
    if (!getSharedPreferences("demo", 0).contains("ledSettings") && getSharedPreferences("demo", 0).contains("ledEffect")) {
      int old = getSharedPreferences("demo", 0).getInt("ledEffect", 0);
      led.effects[2] = Math.max(0, Math.min(2, old));
    }
    MiniBle.Listener listener = new MiniBle.Listener() {

      public void snapshot(int[] s) {
        if (localMode) return;
        ControllerSnapshot snapshot=sessionLease.repository.snapshot(sessionLease);
        if(destroyed||snapshot==null)return;
        boolean modeChanged = controllerLampMode != snapshot.lampMode();
        int priorTeamCount=game.teamCount;
        controllerLampMode = snapshot.lampMode();
        if(modeChanged)lamp.mode=controllerLampMode;
        remoteMode = !controllerLampMode;
        localMode = false;
        game.externalControl = true;
        if (!preferences.getBoolean("controllerSeen", false))
          preferences.edit().putBoolean("controllerSeen", true).apply();
        boolean wasFinal = game.phase == Game.GAME_OVER;
        snapshot.apply(game,now());controllerSnapshotAt=now();
        if (wasFinal) gameHub.afterFinal();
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
      public void settings(byte[] p) { if (!localMode) controllerEvents.settings(p); }
      public void sessionReset(){lastWifiOnline=false;game.wideScoreMask=0;arenaScreen.linkChanged();remote.hideHotspotPassword();}
      public void wifiCommandRejected(int op,int reason){
        if(op==LampHotspot.OP_MODE){toast("Лампа зараз зайнята грою. Змініть мережу між питаннями.");return;}
        if(op==LampHotspot.OP_READ)return;
        if(op>=9)arenaScreen.commandRejected(op);else wifiScreen.commandRejected(op,reason);}
      public void lampNetworkChanged(){
        if(mini==null||destroyed)return;
        LampNetwork current=mini.lampNetwork;
        boolean online=!current.address.isEmpty();
        if(lastWifiOnline&&!online&&foreground&&!remote.visible()&&wifiScreen.dialog==null)
          toast("Wi-Fi лампи втрачено. Bluetooth підключений.");
        lastWifiOnline=online;
        if(page==2&&settingsSection==1&&wifiScreen.dialog==null&&root!=null)build();
        // Offer network setup only when the user opens an Arena feature.
        gameHub.refreshNetwork();
        remote.networkChanged();
        arenaScreen.renderNetwork();
        wifiScreen.networkChanged();
      }
      public void scoreHistoryChanged() {
        if(!destroyed&&page==3&&root!=null&&mini!=null&&!journalStamp.equals(JournalScreen.stamp(MainActivity.this)))build();
      }
      public void roster(TeamRosterState.Update u,boolean historical){if(!localMode)teamExtension.receive(u,historical);}

      public void status(String value) {
        teamScreen.transportStatus(value);
        wirelessScreen.transportStatus(value);
        artNetScreen.transportStatus(value);
        wifiScreen.transportStatus(value);
        if(soundUi!=null)soundUi.transportStatus(value);
        arenaScreen.linkChanged();
        if (mini != null && mini.connected() && !shownConnection) {
          getSharedPreferences("demo", 0).edit().putString("ledSettings", led.encode()).putString("lampSettings", lamp.encode()).apply();
          sessionLease.repository.rememberConnected(sessionLease);
          sessionLease.repository.releaseVisibleLink(sessionLease);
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
        if (miniStatus != null) {
          if (connectionProgress != null) deviceScreen.renderConnectionStatus(value);
          else put(miniStatus, value);
        }
        quizGameScreen.refreshReturnToQuiz();
        quizGameScreen.transportChanged();
        if(mini!=null&&mini.connected()&&(afterLink!=null||!restorePeer.isEmpty()))handler.post(MainActivity.this::continueLink);
        if (!destroyed && root != null && mini != null && (shownConnection != mini.connected() || shownActivity != mini.active())) {
          shownConnection = mini.connected();
          shownActivity = mini.active();
          remoteMode = shownConnection && !controllerLampMode;
          handler.removeCallbacks(connectionRebuild);handler.post(connectionRebuild);
        }
      }

      public void hardware(int team, boolean down, int token, int action) {
        if(!destroyed&&!localMode)recordHardware(team, down, token, action);
      }
      public void historicalHardware(ControllerHardwareEvent event) {
        if(!destroyed&&!localMode){event.append(game);save(false);render();}
      }
      public void historyGap(int dropped) {
        if(!destroyed&&!localMode){game.log("Пропущено подій: "+dropped+" · історія неповна");save(false);}
      }

      public void devices(final java.util.List<android.bluetooth.BluetoothDevice> list) {
        if (!foreground || destroyed || !ownsSession() || localMode || list.isEmpty() || mini.connected())
          return;
        final int generation=mini.connectionGeneration;
        final java.util.List<android.bluetooth.BluetoothDevice> choices = new java.util.ArrayList<>(list);
        String[] names = new String[choices.size()];
        try {
          for (int i = 0; i < choices.size(); i++) {
            String device = mini.deviceName(choices.get(i)), address = choices.get(i).getAddress();
            names[i] = (device.startsWith("QuizGPIO10") ? "Лампа зі стрічкою" : device.startsWith("QuizMini") ? "Міні-лампа" : "Лампа") + " · " + address.substring(Math.max(0, address.length() - 5));
          }
        } catch (SecurityException denied) {
          toast("Надайте дозвіл Bluetooth і повторіть пошук");return;
        }
        // A general scan cannot prove that a sole nearby controller is ours.
        // Only the separate, address-bound recovery path reconnects silently.
        new ProductDialog.Builder(MainActivity.this, R.style.ProductDialog).setTitle("Оберіть лампу").setItems(names, new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            if(generation!=mini.connectionGeneration||mini.connected()||mini.active()){
              toast("Список змінився. Повторіть пошук");return;
            }
            try { connectFound(choices, which); }
            catch (SecurityException denied) { toast("Надайте дозвіл Bluetooth і повторіть пошук"); }
          }
        }).setNegativeButton("Скасувати", null).show();
      }
    };
    sessionLease = startupHold.promote(listener);
    startupHold = null;
    if (sessionLease == null) { finish(); return; }
    mini = sessionLease.transport;
    otaNotice.attachPlan();
    soundUi = new SoundUi(this, mini);
    if (state != null)
      soundUi.restorePending(state.getInt("soundPending", -1), state.getInt("soundMillis", 1000), state.getInt("soundGeneration", -1));
    if (state != null) {
      sessionLease.repository.restoreSuppressedPeer(sessionLease,state.getString("bleSuppressedPeer"));
      resumeAddress = state.getString("resumeAddress");
      deviceScreen.pendingPeer = state.getString("pendingPeer");
      pendingMiniScan = state.getBoolean("pendingMiniScan",false);
      restorePeer=state.getString("arenaPeer","");
      linkUntil=android.os.SystemClock.elapsedRealtime()+90000;
      int[] savedScroll = state.getIntArray("pageScroll");
      if (savedScroll != null)
        System.arraycopy(savedScroll, 0, pageScroll, 0, Math.min(4, savedScroll.length));
      int[] savedSections=state.getIntArray("settingsScroll");
      if(savedSections!=null)System.arraycopy(savedSections,0,settingsScroll,0,Math.min(3,savedSections.length));
      settingsSection = Math.max(0, Math.min(1, state.getInt("settingsSection", 0)));
      historyOrigin=state.getInt("historyOrigin",0);
      journalFilter = Math.max(0, Math.min(2, state.getInt("journalFilter", 0)));
      page = Math.max(0, Math.min(3, state.getInt("page", 0)));
      exportData = state.getString("exportData", "");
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
    if(BuildInfo.TOUR&&getIntent()!=null)GameHub.tourPreview="hub".equals(getIntent().getStringExtra("tour"));
    build();
    if(BuildInfo.TOUR&&getIntent()!=null&&getIntent().getStringExtra("console")!=null){
      String[] lamp=getIntent().getStringExtra("console").split(":");
      handler.postDelayed(()->remote.openForTour(lamp[0],lamp.length>1?Integer.parseInt(lamp[1]):-1),800);
    }
    startupReady = true;
    if (startupResumed) resumeReady();
    ArrayList<Bundle> deliveries = new ArrayList<>(startupResults);
    startupResults.clear();
    for (Bundle delivery : deliveries) {
      if (delivery.getBoolean("permission")) dispatchReadyPermissions(delivery.getInt("request"), delivery.getIntArray("results"));
      else dispatchReadyActivityResult(delivery.getInt("request"), delivery.getInt("result"), delivery.getParcelable("intent"));
    }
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
    if ((!mini.connected() && !localMode) || gameHub.scenario() || gameHub.blocked())
      return false;
    return game.phase == Game.READING || game.phase == Game.DONE || !mini.connected() && game.phase == Game.GAME_OVER;
  }

  boolean editable() {
    if ((!mini.connected() && !localMode) || gameHub.scenario() || gameHub.blocked())
      return false;
    return game.phase == Game.READING || game.phase == Game.DONE || game.phase == Game.GAME_OVER;
  }

  void heading(LinearLayout parent, String title, String description) {
    uiWidgets.heading(parent, title, description);
  }

  final Runnable connectionRebuild=new Runnable(){public void run(){if(!destroyed&&root!=null){build();continueLink();}}};
  UsbPinPanel pinPanel;
  void closePin(){if(pinPanel!=null)pinPanel.close();}
  void build() {
    closePin();
    messages.clear();
    final float preservedNav=navigationBackground!=null?navigationBackground.position:navIndex();
    if (mainScroll != null && builtPage >= 0)
      pageScroll[builtPage] = mainScroll.getScrollY();
    if(mainScroll!=null&&builtPage==2)settingsScroll[builtSection]=mainScroll.getScrollY();
    // Connection, the chooser and the current game share one tab, not a scroll position.
    boolean surfaceChanged=false;
    if (page == 0) {
      GameSurface surface = gameSurface();
      surfaceChanged = previousGameSurface != null && previousGameSurface != surface;
      if (surfaceChanged) pageScroll[0] = 0;
      previousGameSurface = surface;
    }
    final int restoreY = page == 2 ? settingsScroll[settingsSection] : pageScroll[page];
    // Only a different page or state is animated. A routine redraw of the same page stays still.
    final boolean tabChanged=builtPage>=0&&(builtPage!=page||page==2&&builtSection!=settingsSection);
    final PageTransition transition=root==null||!tabChanged&&!surfaceChanged?null:((FloatingPageLayout)root).transition;
    if(transition!=null)transition.capture(((FloatingPageLayout)root).dock());
    final int builtTab=shownTab;
    shownTab=navIndex();
    builtPage = page;
    builtSection = settingsSection;
    dashboardReady = false;
    gameHub.detach();
    motionPhase=-1;motionWinner=-1;motionRound=-1;
    connectionProgress = null;
    miniStatus = null;
    gameActions=null;teamGrid=null;
    teamCountSummary=null;teamScreen.detachRows();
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
      backdrop=new StageBackdrop(this);chrome.addView(backdrop,new FrameLayout.LayoutParams(-1,-1));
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
    header.setGravity(Gravity.TOP);
    brandTitle = text(pageTitle(), getResources().getConfiguration().screenWidthDp<=340||getResources().getConfiguration().fontScale>1.3f?22:28, INK);
    // A horizontally scrolling singleLine label measures as infinitely wide.
    // Let auto-size see the actual width left by the limit and menu button.
    brandTitle.setHorizontallyScrolling(false);
    if (Build.VERSION.SDK_INT >= 26)
      brandTitle.setAutoSizeTextTypeUniformWithConfiguration(15,28,1,android.util.TypedValue.COMPLEX_UNIT_SP);
    brandTitle.setTypeface(UiType.heavy(this));
    brandTitle.setLetterSpacing(-.04f);
    brandTitle.setMaxLines(Build.VERSION.SDK_INT >= 26 ? 1 : 2);
    brandTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
    if(android.os.Build.VERSION.SDK_INT>=28)brandTitle.setAccessibilityHeading(true);
    left.addView(brandTitle);
    gap(left, 2);
    left.addView(headerBadge = text("", 13, MUTED));
    headerBadge.setGravity(Gravity.CENTER_VERTICAL);
    headerBadge.setTypeface(UiType.medium());
    if(localMode)headerBadge.setVisibility(View.GONE);
    if (!localMode) {
      headerBadge.setOnClickListener(v -> miniOptions());
      headerBadge.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x22ffffff),null,shape(0xffffffff,15,0)));
      headerBadge.setFocusable(true);
      headerBadge.setMinHeight(dp(48));
    }
    header.addView(left, new LinearLayout.LayoutParams(0, -2, 1));
    if(page==0&&(localMode||mini.connected()&&!controllerLampMode)&&!gameHub.showing()){
      gameActions=iconButton(19,"Дії гри",null);
      header.addView(gameActions,new LinearLayout.LayoutParams(dp(48),dp(48)));
    }else{
      if(page==0 && !mini.connected() && !localMode && !compact()){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(48),dp(48));
        lp.rightMargin=dp(8);
        header.addView(iconButton(14,"Оновлення",v->SoftwareUpdateScreen.show(this)),lp);
      }
      header.addView(iconButton(15,"Довідка",v->HelpScreen.show(this)),new LinearLayout.LayoutParams(dp(48),dp(48)));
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
    gap(body, 12);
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
    if (gameHub.needsNotice())
      gameHub.renderBlocked();
    else if (page == 0)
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
    int selection=navIndex();
    navigationBackground=new NavCapsuleDrawable(root,nav,dp(15),animateNextPage?navigationFrom:preservedNav,selection,NAV_LABELS.length);
    nav.setBackground(navigationBackground);
    nav.setElevation(0);
    float tabTextSize = 0;
    for (int i = 0; i < NAV_LABELS.length; i++) {
      final int target = i;
      LinearLayout item = col();
      item.setGravity(Gravity.CENTER);
      item.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(StageTheme.alpha(UiPalette.ACC,30)), null, shape(0xffffffff,22,0)));
      boolean selected = i==selection;
      item.setSelected(selected);
      Motion.press(item);
      ProductIcon icon = new ProductIcon(this, NAV_ICONS[i], selected ? ACC : MUTED);
      item.addView(icon, new LinearLayout.LayoutParams(dp(24), dp(24)));
      gap(item, 7);
      TextView label = text(NAV_LABELS[i], 12, selected ? INK : MUTED);
      bold(label);
      // Keep all four full labels at the same size. At large font scales
      // only the fixed tab captions have to fit a finite width.
      if (tabTextSize == 0) {
        float available = (dp(getResources().getConfiguration().screenWidthDp)
            - 2 * dp(UiSpacing.outer(this)) - dp(10)) / (float) NAV_LABELS.length - dp(6);
        float longest = 0;
        for (String name : NAV_LABELS) longest = Math.max(longest, label.getPaint().measureText(name));
        tabTextSize = Math.max(dp(10), label.getTextSize() * Math.min(1f, available / Math.max(1f, longest)));
      }
      label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, tabTextSize);
      label.setGravity(Gravity.CENTER);
      label.setMaxLines(1);
      label.setEllipsize(android.text.TextUtils.TruncateAt.END);
      item.addView(label, new LinearLayout.LayoutParams(-1, -2));
      item.setContentDescription(NAV_LABELS[i]);
      item.setFocusable(true);
      item.setOnClickListener(new View.OnClickListener() {
        public void onClick(View v) {
          if(v.isShown()&&v.isEnabled()){UiWidgets.tick(v);selectTab(target);}
        }
      });
      item.setMinimumHeight(dp(56));
      item.setPadding(dp(2), dp(5), dp(2), dp(3));
      nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
    }
    final LinearLayout saveBar=col();
    // Only buttons placed directly in the body ask for the floating dock.
    // Inline entry buttons stay with their mode on larger screens.
    if(page==0&&primary!=null&&primary.getParent()==body){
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
    ((FloatingPageLayout)root).setDock(nav);
    body.setPadding(0,0,0,dp(8));
    ProductDialog.controls(root);
    ProductDialog.controls(saveBar);
    render();
    sceneFocus.refresh();
    animateNextPage = false;
    if(transition!=null){
      transition.play(tabChanged?Math.signum(shownTab-builtTab):0);
      if(!tabChanged&&transition.running())((FloatingPageLayout)root).holdContent(300);
    }
  }

  static final String[] NAV_LABELS = { "Гра", "Команди", "Правила", "Пристрої" };
  static final int[] NAV_ICONS = { 0, 1, 2, 20 };
  TextView brandTitle;

  /** Bottom navigation slot of the visible page. */
  int navIndex() {
    // History opened from another tab keeps that tab selected: «back» returns there.
    int owner = page == 3 ? historyOrigin : page;
    return owner == 1 ? 1 : owner == 2 ? settingsSection == 1 ? 3 : 2 : 0;
  }

  String pageTitle() {
    if (page == 0) return gameHub.showing() ? "Гра" : localMode || mini != null && mini.connected() ? "Питання " + game.round : "BrainRing";
    if (page == 1) return "Команди";
    if (page == 3) return "Історія гри";
    return settingsSection == 1 ? "Пристрої" : "Правила гри";
  }

  void selectTab(int tab) {
    cancelDestination();
    if(tab==navIndex()&&page!=3&&mainScroll!=null){mainScroll.smoothScrollTo(0,0);return;}
    if (tab < 2) selectPage(tab);
    else selectSection(tab == 3 ? 1 : 0);
  }

  /** Opens the rules (0) or the devices (1) tab. */
  void selectSection(final int section) {
    if (page == 2 && settingsSection == section) return;
    leaveRules(new Runnable(){public void run(){goTo(2, section);}}, page == 2 && section == 0);
  }

  void selectPage(final int target) {
    if (target == page)
      return;
    leaveTo(target,null);
  }
  /** Runs the follow-up only if the page was really left, not when the host stays on unsaved rules. */
  void leaveTo(final int target,final Runnable then) {
    leaveRules(()->{goTo(target, settingsSection);if(then!=null)then.run();}, false);
  }

  /** Unsaved rules are confirmed before the rules tab is left; staying on it needs no prompt. */
  private void leaveRules(final Runnable next, boolean stayingOnRules) {
    if (page == 2 && settingsSection == 0 && !stayingOnRules && draftDirty() && !settingsScreen.savedForLater()) {
      new ProductDialog.Builder(this, R.style.ProductDialog).setTitle("Зберегти змінені правила?").setMessage("Ви змінили правила гри, але ще не зберегли їх.").setPositiveButton("Зберегти", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) {
          if (applyRules()) next.run();
        }
      }).setNegativeButton("Не зберігати", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) {
          draftLoaded = false;
          next.run();
        }
      }).setNeutralButton("Залишитися", null).show();
      return;
    }
    next.run();
  }

  int historyOrigin=0;
  void goPage(int target) { goTo(target, settingsSection); }

  void goTo(int target, int section) {
    if(target!=0)cancelDestination();
    if(!game.externalControl)game.releaseAll(now());
    if (page == 2 && settingsSection == 0 && !(target == 2 && section == 0))
      draftLoaded = false;
    navigationFrom=navigationBackground!=null?navigationBackground.position:navIndex();
    if(target==3&&page!=3)historyOrigin=page;
    page = target;
    settingsSection = Math.max(0, Math.min(1, section));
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

  View iconButton(int symbol,String description,View.OnClickListener action) {return uiWidgets.iconButton(symbol,description,action);}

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
      final Game affected=game;
      handler.postDelayed(new Runnable() {

        public void run() {
          if(notice!=earlyNoticeGeneration)return;
          affected.earlyTeam = -1;
          if (!destroyed && affected==game)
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
    cancelDestination();
    deviceScreen.disconnectController();
  }

  boolean requireEsp() {
    return deviceScreen.requireEsp();
  }

  void startMiniScan() {
    deviceScreen.startMiniScan();
  }

  void connectFound(java.util.List<android.bluetooth.BluetoothDevice> list, int which) {
    if(!foreground||destroyed||!ownsSession()||localMode||which<0||which>=list.size())return;
    if(!sessionLease.repository.normalConnectionAllowed(sessionLease))return;
    if (mini.deviceName(list.get(which)).startsWith("QuizGPIO10-S3")) {
      led.pin = 10;
      if (led.count < 2)
        led.count = 40;
      getSharedPreferences("demo", 0).edit().putString("ledSettings", led.encode()).apply();
    }
    sessionLease.repository.connect(sessionLease,list.get(which));
  }

  @Override
  public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
    super.onRequestPermissionsResult(code, permissions, results);
    if (!startupReady) {
      Bundle pending = new Bundle();pending.putBoolean("permission",true);pending.putInt("request",code);
      pending.putIntArray("results",results.clone());startupResults.add(pending);return;
    }
    dispatchReadyPermissions(code, results);
  }

  private void dispatchReadyPermissions(int code,int[] results){
    if(code==LocalWifiUpdater.PERMISSION){LocalWifiUpdater.permission(this);return;}
    if (code == 81) {
      if(results.length==0){cancelDestination();return;}
      for (int result : results) if (result != android.content.pm.PackageManager.PERMISSION_GRANTED) {
        cancelDestination();
        new ProductDialog.Builder(this, R.style.ProductDialog).setTitle("Дозвіл на підключення").setMessage(Build.VERSION.SDK_INT >= 31 ? "Дозвольте доступ до пристроїв поблизу в налаштуваннях застосунку." : "Для пошуку на Android 6–11 потрібен дозвіл на геолокацію.").setNegativeButton("Закрити", null).setPositiveButton("Налаштування", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            pendingMiniScan = true;
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + getPackageName())));
          }
        }).show();
        return;
      }
      if (results.length > 0)
        deviceScreen.continueMiniScan();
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
    if(page==1)teamScreen.refreshRows();
    quizGameScreen.render();
  }

  String time(long ms) {
    return quizGameScreen.time(ms);
  }

  class TeamTile extends LinearLayout {

    final int i;
    final boolean spacious;

    int pointerId = -1;
    private String pressedScope;

    private boolean currentTouch() {
      String before = pressedScope;
      pressedScope = null;
      if (!isEnabled() || !isShown() || tiles[i] != this || destroyed || !foreground || !ownsSession()) return false;
      if (before != null && (before.isEmpty() || !before.equals(quizGameScreen.actionScope()))) {
        toast("Стан гри змінився. Перевірте питання та команду.");
        return false;
      }
      return true;
    }

    final TextView name, state, score;

    final View dot;

    TeamTile(final int id) {
      super(MainActivity.this);
      i = id;
      setOrientation(VERTICAL);
      android.content.res.Configuration layout=getResources().getConfiguration();
      spacious=layout.screenHeightDp>=840 && layout.screenWidthDp>=390 && !compact() && game.teamCount<=4;
      setPadding(dp(14),dp(spacious?16:12),dp(14),dp(spacious?14:10));
      setGravity(Gravity.START);
      setFocusable(true);
      setClickable(true);
      setElevation(0);
      LinearLayout lane=row();
      dot = new View(MainActivity.this);
      LinearLayout.LayoutParams swatch=new LinearLayout.LayoutParams(dp(10),dp(10));
      swatch.rightMargin=dp(8);
      lane.addView(dot,swatch);
      name=text("",spacious?16:14,INK);
      bold(name);
      name.setMaxLines(2);
      name.setEllipsize(android.text.TextUtils.TruncateAt.END);
      lane.addView(name,new LinearLayout.LayoutParams(0,-2,1));
      addView(lane,new LinearLayout.LayoutParams(-1,-2));
      score=text("",32,INK);
      score.setTypeface(UiType.heavy(MainActivity.this));
      score.setIncludeFontPadding(false);
      score.setPadding(0,dp(5),0,0);
      addView(score);
      state=text("",12,INK);
      state.setMaxLines(2);
      state.setEllipsize(android.text.TextUtils.TruncateAt.END);
      addView(state);
      setOnClickListener(new OnClickListener() {

        public void onClick(View v) {
          if (currentTouch()) {UiWidgets.tick(v);tap(i);}
        }
      });
      setOnKeyListener((v,key,event)->{
        if(key!=KeyEvent.KEYCODE_ENTER&&key!=KeyEvent.KEYCODE_NUMPAD_ENTER&&key!=KeyEvent.KEYCODE_DPAD_CENTER)return false;
        if(event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0)
          pressedScope=quizGameScreen.actionScope();
        if(event.getAction()==KeyEvent.ACTION_UP&&event.isCanceled()){
          pressedScope=null;v.setPressed(false);return true;
        }
        return false;
      });
      setOnLongClickListener(new OnLongClickListener() {

        public boolean onLongClick(View v) {
          if (!currentTouch() || !isShown()) return true;
          if (mini.connected() && remoteMode && led.pin == 48) {
            quizGameScreen.sendGameCommand(2,i);
            return true;
          }
          if (mini.connected()) {
            messages.info("Натисніть фізичну кнопку команди");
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
          if (a == MotionEvent.ACTION_DOWN) {
            pointerId = e.getPointerId(e.getActionIndex());
            pressedScope = quizGameScreen.actionScope();
          } else if (a == MotionEvent.ACTION_CANCEL) pressedScope = null;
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
      // While a team is answering the verdict buttons cover the lower grid: shrink the tiles.
      boolean answering = game.phase == Game.WON || game.phase == Game.EXPIRED;
      int size=compact()?26:spacious?(answering?32:38):answering?24:32;
      if(score.getText().length()>4)size=Math.min(size,22);
      score.setTextSize(size);
      setMinimumHeight(dp(compact() ? 64 : answering ? 74 : 92));
      if(!Integer.valueOf(game.colors[i]).equals(dot.getTag())){dot.setBackground(shape(game.colors[i], 6, 0x40ffffff));dot.setTag(Integer.valueOf(game.colors[i]));}
      boolean managed = gameHub.scenario();
      boolean selected = !managed && game.winner == i && (game.phase == Game.WON || game.phase == Game.EXPIRED || game.phase == Game.DONE);
      setSelected(selected);
      ArenaPanel.score(MainActivity.this,this,game.colors[i],selected);
      if (managed) {
        // The scenario console owns input. These are scores, not failing buttons.
        setEnabled(false);
        setAlpha(1f);
        state.setVisibility(View.GONE);
        setContentDescription(game.names[i] + ", рахунок " + game.scores[i]);
        return;
      }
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
    if(!focused&&pinPanel!=null)pinPanel.onFocusLost();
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

    private final Path line = new Path();
    float fraction;
    int tint=ACC;
    boolean rail,running;
    private float shown=-1,swell,turns;
    private long frame;

    Meter() {
      super(MainActivity.this);
    }

    /** Remaining answer time. On the main card it is a wave that lies flat on pause; elsewhere a ring. */
    protected void onDraw(Canvas c) {
      float ratio=Math.max(0f,Math.min(1f,fraction));
      paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);
      if(rail){
        long time=android.os.SystemClock.uptimeMillis();
        float dt=Math.min(64,Math.max(0,time-frame))/1000f;frame=time;
        boolean moving=Motion.enabled(getContext())&&isShown()&&foreground;
        boolean alive=moving&&running&&ratio>0;
        // Small steps of the clock are smoothed; a new question or extra time is shown at once.
        shown=!moving||shown<0||Math.abs(shown-ratio)>.06f?ratio:shown+(ratio-shown)*Math.min(1,dt*9);
        swell=moving?Math.max(0,Math.min(1,swell+(alive?dt*3:-dt*4))):0;
        turns=(turns+dt*.9f*swell)%1000;
        float stroke=dp(6),cap=stroke/2,left=cap,right=getWidth()-cap,y=getHeight()/2f;
        if(right<=left)return;
        float end=left+(right-left)*shown;
        paint.setStrokeWidth(stroke);
        float rest=shown>0?end+stroke+dp(4):left;
        if(rest<right){
          paint.setColor(0x3319162b);c.drawLine(rest,y,right,y,paint);
          paint.setStyle(Paint.Style.FILL);paint.setColor(UiPalette.ON_IRIS);
          c.drawCircle(right,y,dp(2),paint);paint.setStyle(Paint.Style.STROKE);
        }
        if(shown>0){
          paint.setColor(UiPalette.ON_IRIS);
          float room=Math.max(0,(getHeight()-stroke)/2f);
          ExpressiveProgress.wave(c,line,paint,left,end,y,Math.min(room,dp(3))*swell,dp(34),turns,dp(1));
        }
        if(moving&&(alive||swell>0))postInvalidateOnAnimation();
        return;
      }
      float stroke=dp(8),size=Math.min(getWidth(),getHeight())-stroke-dp(4);
      if(size<=0)return;
      float cx=getWidth()/2f,cy=getHeight()/2f,r=size/2f;
      paint.setStrokeWidth(stroke);
      // The two arcs never touch: a round cap on each side plus a small gap.
      float space=(float)Math.toDegrees((stroke+dp(4))/r),sweep=ratio>=1?360:Math.max(0,(360-2*space)*ratio);
      float rest=ratio<=0?360:360-2*space-sweep;
      paint.setColor(UiPalette.TRACK);
      if(rest>0&&ratio<1)c.drawArc(cx-r,cy-r,cx+r,cy+r,ratio<=0?-90:-90+sweep+space,rest,false,paint);
      if(ratio>0){
        paint.setColor(blend(tint,INK,.13f));
        c.drawArc(cx-r,cy-r,cx+r,cy+r,-90,Math.max(.1f,sweep),false,paint);
      }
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
    if (!startupReady) {
      Bundle pending = new Bundle();pending.putInt("request",request);pending.putInt("result",result);
      pending.putParcelable("intent",data);startupResults.add(pending);return;
    }
    dispatchReadyActivityResult(request,result,data);
  }

  void dispatchReadyActivityResult(int request,int result,Intent data){
    if(request==JournalScreen.EXPORT){journalScreen.exportResult(result,data);return;}
    if(request==AppInstaller.PERMISSION_REQUEST){AppInstaller.permissionResult(this);return;}
    if(request==SignedFirmwareUploader.PICK){SignedFirmwareUploader.result(this,result,data);return;}
    if(request==SuiteUpdater.PICK){SuiteUpdater.fileResult(this,result,data);return;}
    if (request == 73) {
      soundUi.file(result == RESULT_OK && data != null ? data.getData() : null);
      return;
    }
    if (request == 82) {
      if (result == RESULT_OK) {
        pendingMiniScan = true;
        if (foreground) {
          pendingMiniScan = false;
          deviceScreen.continueMiniScan();
        }
      } else {
        cancelDestination();pendingMiniScan=false;toast("Bluetooth не ввімкнено");
      }
      return;
    }
  }

  final ActionFeedback messages=new ActionFeedback(this);

  void toast(String value) {
    messages.system(value);
  }

  boolean save(boolean synchronous) { return save(synchronous,false); }

  private boolean save(boolean synchronous,boolean finalLifecycle) {
    if(!startupReady)return false;
    if(mini!=null&&mini.receivingSettings())return true;
    if(persistence==null||!persistence.owns())return false;
    boolean ok=finalLifecycle ? persistence.saveFinalLifecycle(game,localMode,now()) :
        persistence.save(game,localMode,now(),synchronous);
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
    return sessionLease==null?SessionRepository.CommandResult.RETIRED:sessionLease.repository.gameCommand(sessionLease,kind,team,remoteMode&&!localMode&&!gameHub.scenario()&&!gameHub.blocked());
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
    if(startupReady&&foreground)UpdateAlerts.consume(this);
    if(startupReady&&foreground&&AccessNotifications.OPEN.equals(intent.getAction())){
      intent.setAction(null);
      arenaScreen.openPending();
    }
  }

  void refreshLegacyBanner() {
    if(legacyBanner!=null)legacyBanner.setVisibility(LegacyBrainRing.shouldOffer(this)?View.VISIBLE:View.GONE);
  }

  @Override
  protected void onResume() {
    super.onResume();
    startupPaused = false;
    startupResumed = true;
    if (!startupReady) {
      if (startupHold == null) startupHold = SessionRepository.holdForRestore(this);
      completeStartupIfAvailable();
      return;
    }
    resumeReady();
  }

  private void resumeReady() {
    LampWatch.appVisible = true;
    if (Build.VERSION.SDK_INT >= 33 && !BuildInfo.TOUR &&
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
      android.content.SharedPreferences permissions = getSharedPreferences("demo", 0);
      if (!permissions.getBoolean("notificationsAsked", false)) {
        permissions.edit().putBoolean("notificationsAsked", true).apply();
        requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 84);
      }
    }
    LampWatch.ensure(this);
    refreshLegacyBanner();
    if(sessionLease==null||!sessionLease.repository.owns(sessionLease)){finish();return;}
    FrameRatePolicy.window(getWindow());
    foreground = true;
    handler.post(()->FactoryResetScreen.receipt(this));
    startFrameDiagnostics();
    arenaScreen.foregrounded();
    UpdateAlerts.clear(this);
    UpdateAlerts.consume(this);
    if(getIntent()!=null&&AccessNotifications.OPEN.equals(getIntent().getAction())){
      getIntent().setAction(null);
      arenaScreen.openPending();
    }
    remote.foregrounded();
    handler.post(this::continueLink);
    wifiScreen.foregrounded();
    LocalWifiUpdater.attach(this);
    ManagedUpdateScreen.attach(this);
    SignedFirmwareUploader.attach(this);
    otaNotice.start();
    AppInstaller.resume(this);
    pendingFirmwareInstall=0; // No automatic activation on returning to the app.
    boolean reused=!sessionResumed&&sessionLease.reused&&mini.linkEstablished();
    if(mini.pickerUntil>0)resumeAddress=null;
    sessionLease.repository.resume(sessionLease,!sessionResumed);sessionResumed=true;
    sessionLease.repository.releaseVisibleLink(sessionLease);
    if(reused||mini.active()||mini.pickerUntil>0||LocalWifiUpdater.retained(this)||ManagedUpdateScreen.retained(this)||SignedFirmwareUploader.retained(this))resumeAddress=null;
    if (resumeAddress != null) {
      String address = resumeAddress;
      resumeAddress = null;
      if (!localMode && !pendingMiniScan) sessionLease.repository.reconnectSaved(sessionLease,address);
    }
    // No stored identity means there is nothing to reconnect silently. A
    // nearby controller must not take over the new host's first screen.
    handler.removeCallbacks(ticker);
    handler.post(ticker);
    if (pendingMiniScan) {
      pendingMiniScan = false;
      handler.post(new Runnable() {

        public void run() {
          deviceScreen.continueMiniScan();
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
    if(pinPanel!=null){pinPanel.onFocusLost();pinPanel.hideSecrets();}
    messages.clear();
    startupPaused = true;
    startupResumed = false;
    if (!startupReady) {
      if (startupHold != null) startupHold.abandon();
      startupHold = null;
      super.onPause();
      return;
    }
    LampWatch.appVisible = false;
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
    remote.backgrounded();
    wifiScreen.backgrounded();

    otaNotice.stop();
    LocalWifiUpdater.pause(this);
    if(navigationBackground!=null)navigationBackground.finish();
    if(root!=null){Motion.stopTree(root);((FloatingPageLayout)root).transition.finish();}
    handler.removeCallbacks(ticker);
    if (localMode)
      game.pause(now());
    if(!game.externalControl)game.releaseAll(now());
    if(ownsSession||localMode)save(true);
    if(ownsSession)sessionLease.repository.pause(sessionLease,otaTransferActive());
    super.onPause();
  }

  @Override
  protected void onStop() {
    // Forget only the disclosure: never touch the device configuration.
    if (!isChangingConfigurations()) settingsScreen.closeTechnicalSettings();
    if (!startupReady) {
      startupPaused = true;
      startupResumed = false;
      if (startupHold != null) startupHold.abandon();
      startupHold = null;
    }
    super.onStop();
  }

  @Override
  protected void onDestroy() {
    closePin();
    messages.clear();
    if (!startupReady) {
      destroyed = true;
      if (startupHold != null) startupHold.abandon();
      if (persistence != null) persistence.release();
      handler.removeCallbacksAndMessages(null);
      super.onDestroy();
      return;
    }
    boolean ownsSession=sessionLease!=null&&sessionLease.repository.owns(sessionLease);
    if(ownsSession||localMode)save(true,true);
    destroyed = true;
    stopFrameDiagnostics();
    remote.destroy();
    arenaScreen.destroy();
    AppInstaller.detach(this);
    boolean handoff=ownsSession&&(LocalWifiUpdater.retained(this)||ManagedUpdateScreen.retained(this)||SignedFirmwareUploader.retained(this)||!localMode&&!UpdateLane.firmwareBusy(this)&&(mini.keepGatt()||sessionLease.repository.keepOnClose(sessionLease)));
    otaNotice.detachPlan();
    if(ownsSession)sessionLease.repository.detachUi(sessionLease);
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
    if (!startupReady) {
      if (startupState != null) b.putBundle(STARTUP_STATE,startupState);
      b.putParcelableArrayList(STARTUP_RESULTS,new ArrayList<>(startupResults));
      b.putBoolean(STARTUP_OPEN,getIntent()!=null&&AccessNotifications.OPEN.equals(getIntent().getAction()));
      return;
    }
    if(remote!=null&&remote.visible())b.putString("arenaPeer",currentPeer());
    if (soundUi != null) {
      b.putInt("soundPending", soundUi.pending());
      b.putInt("soundMillis", soundUi.pendingMillis());
      b.putInt("soundGeneration", soundUi.pendingGeneration());
    }
    b.putString("bleSuppressedPeer",sessionLease.repository.suppressedPeer(sessionLease));
    b.putString("resumeAddress", mini.reconnectAddress());
    b.putString("pendingPeer", deviceScreen.pendingPeer);
    b.putBoolean("pendingMiniScan",pendingMiniScan);
    if (mainScroll != null)
      pageScroll[page] = mainScroll.getScrollY();
    b.putIntArray("pageScroll", pageScroll);
    b.putInt("page", page);
    if(page==2&&mainScroll!=null)settingsScroll[settingsSection]=mainScroll.getScrollY();
    b.putIntArray("settingsScroll",settingsScroll);b.putInt("historyOrigin",historyOrigin);
    b.putInt("settingsSection", settingsSection);
    b.putInt("journalFilter", journalFilter);
    b.putString("exportData", exportData);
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
      selectPage(historyOrigin);
    else if (page != 0)
      selectPage(0);
    else if (localMode && (game.phase == Game.OPEN || game.phase == Game.WON || game.phase == Game.ARMING || game.phase == Game.EXPIRED)) {
      game.pause(now());
      save(false);
      render();
    } else
      super.onBackPressed();
  }

  final UiWidgets uiWidgets = new UiWidgets(this);

  private final QuizGameScreen quizGameScreen = new QuizGameScreen(this);

  final WirelessScreen wirelessScreen = new WirelessScreen(this);
  final TeamScreen teamScreen = new TeamScreen(this);

  void showDiagnostics(){settingsScreen.showDebug();}
  final SettingsScreen settingsScreen = new SettingsScreen(this);

  final DeviceScreen deviceScreen = new DeviceScreen(this);

  private final JournalScreen journalScreen = new JournalScreen(this);
}
