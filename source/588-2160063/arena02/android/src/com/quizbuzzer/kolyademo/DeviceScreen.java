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

/**
 * Internal DeviceScreen module. Session/activity state is owned by MainActivity.
 */
final class DeviceScreen {

  private final MainActivity host;
  String pendingPeer;

  DeviceScreen(MainActivity host) {
    this.host = host;
  }

  void connectionView() {
    host.body.setGravity(Gravity.TOP);
    // Keep one accessible heading. Game titles and the clock stay unbranded.
    android.text.SpannableString wordmark = new android.text.SpannableString("BrainRing");
    wordmark.setSpan(new android.text.style.ForegroundColorSpan(UiPalette.ACC),5,wordmark.length(),
        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    host.brandTitle.setText(wordmark);
    host.brandTitle.setMinHeight(host.dp(44));
    host.brandTitle.setGravity(Gravity.CENTER_VERTICAL);
    boolean connecting = host.mini.active();
    android.content.res.Configuration config = host.getResources().getConfiguration();
    boolean split = config.screenWidthDp >= 620 && config.fontScale <= 1.3f;
    boolean shortScreen = host.compact() || config.screenHeightDp < 720;
    // Keep the connection action visible at large type without stealing a short landscape viewport.
    // Searching replaces the button where it stands; only a short phone docks it.
    boolean pinned = shortScreen && !split && (connecting || config.screenHeightDp>=500);
    String peer = SessionRepository.savedController(host);
    boolean paired = peer != null;
    boolean restoring = paired && connecting && peer.equals(host.mini.reconnectAddress());

    LinearLayout welcome = host.col();
    LinearLayout intro = host.col();
    welcome.addView(intro);
    int height=split?Math.min(300,config.screenWidthDp/3):shortScreen?128:
        Math.min(326,Math.min(config.screenWidthDp*4/5,config.screenHeightDp/3));
    int size=host.dp(height);
    FrameLayout picture=new FrameLayout(host);
    if(connecting){
      picture.setBackground(host.shape(UiPalette.VIOLET,28,0));
      ConnectionArtwork ring=new ConnectionArtwork(host);
      ring.scanning(true);
      picture.addView(ring,new FrameLayout.LayoutParams(size*3/4,size*3/4,Gravity.CENTER));
    }else picture.addView(new KitArtwork(host),new FrameLayout.LayoutParams(-1,-1));
    if (!split) {
      intro.addView(picture,new LinearLayout.LayoutParams(-1,size));
      host.gap(intro,shortScreen ? 12 : 24);
    }
    if(!host.linkTarget.isEmpty()){
      TextView destination=host.text("Після підключення · "+host.linkTarget,14,UiPalette.IRIS);
      host.linkTargetLabel=destination;
      destination.setGravity(connecting&&!split?Gravity.CENTER_HORIZONTAL:Gravity.START);
      destination.setPadding(0,0,0,host.dp(8));
      host.bold(destination);intro.addView(destination);
    }
    String heading = restoring ? "Відновлюємо зв’язок" : connecting ? "Шукаємо лампу"
        : paired ? "Лампу збережено" : "Підключіть лампу";
    // Align the setup instructions to the left edge of the illustration.
    // The tablet's two-column layout and the numbered help steps stay left aligned.
    int copyGravity = connecting && !split ? Gravity.CENTER_HORIZONTAL : Gravity.START;
    TextView connectionTitle = title(heading,shortScreen ? 20 : config.screenWidthDp>=400 ? 27 : 23);
    connectionTitle.setGravity(copyGravity);
    intro.addView(connectionTitle,new LinearLayout.LayoutParams(-1,-2));
    host.gap(intro,8);
    String instructions = connecting
        ? "Тримайте телефон поруч із увімкненою лампою."
        : paired ? "Увімкніть лампу та Bluetooth на телефоні."
        : "Увімкніть лампу та Bluetooth на телефоні. Виберіть свою лампу зі списку поруч.";
    TextView instruction = host.text(instructions,16,host.MUTED);
    instruction.setGravity(copyGravity);
    intro.addView(instruction,new LinearLayout.LayoutParams(-1,-2));
    host.miniStatus = host.text("",14,host.INK);
    host.miniStatus.setGravity(copyGravity);
    host.miniStatus.setPadding(0,host.dp(10),0,0);
    host.miniStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    renderConnectionStatus(host.mini.label());
    host.connectionProgress = new ExpressiveProgress(host,"Підключення лампи");
    // One slot for the state line and the progress marks: the actions below never jump.
    LinearLayout slot = host.col();
    slot.setMinimumHeight(shortScreen ? 0 : host.dp(54));
    slot.addView(host.miniStatus,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout.LayoutParams wave=new LinearLayout.LayoutParams(host.dp(144),host.dp(22));
    wave.gravity=split?Gravity.START:Gravity.CENTER_HORIZONTAL;
    slot.addView(host.connectionProgress,wave);
    welcome.addView(slot,new LinearLayout.LayoutParams(-1,-2));
    host.connectionProgress.busy(connecting && !host.mini.connected());
    host.gap(welcome,split ? 20 : 8);

    host.primary = connecting
        ? host.button("Скасувати пошук",host.SOFT,host.INK,v -> cancelSearch())
        : host.button(paired ? "Відновити зв’язок" : "Знайти лампу",host.ACC,host.ON_ACC,v -> {
          if (!v.isShown() || host.mini.active() || host.mini.connected()) return;
          if(host.linkTarget.isEmpty())host.cancelDestination();
          startMiniScan(peer);
        });
    host.primary.setMinHeight(host.dp(60));
    if (!connecting && !host.compact()) {
      host.primary.setTextSize(16);
      host.primary.setCompoundDrawablePadding(host.dp(9));
      host.primary.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.radio_link,0,0,0);
      host.primary.setPadding(host.dp(18),host.dp(12),host.dp(49),host.dp(12));
    }
    if (!pinned) welcome.addView(host.primary);
    if (paired) {
      if (!pinned) host.gap(welcome,10);
      TextView change=host.button("Змінити лампу",host.WHITE,host.INK,v -> {
        if (v.isShown() && !host.mini.connected()) chooseAnother();
      });
      change.setMinHeight(host.dp(48));
      change.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.switch_lamp,0,0,0);
      change.setCompoundDrawablePadding(host.dp(8));
      change.setPadding(host.dp(18),host.dp(10),host.dp(46),host.dp(10));
      // Already choosing another lamp: keep the place, not the button.
      if (connecting && !restoring) change.setVisibility(View.INVISIBLE);
      welcome.addView(change,new LinearLayout.LayoutParams(-1,-2));
    }
    connectionHelp(welcome, intro, paired);
    welcome.setGravity(Gravity.CENTER_VERTICAL);
    if (split) {
      LinearLayout columns = host.row();
      columns.setGravity(Gravity.CENTER_VERTICAL);
      LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(0,size,1);
      first.rightMargin = host.dp(24);
      columns.addView(picture,first);
      columns.addView(welcome,new LinearLayout.LayoutParams(0,-2,1));
      host.body.addView(columns,new LinearLayout.LayoutParams(-1,-2,1));
    } else {
      host.body.addView(welcome,new LinearLayout.LayoutParams(-1,-2,1));
    }
    // The guide scrolls independently of a pinned primary action.
    if (pinned) host.body.addView(host.primary);
  }

  private void connectionHelp(LinearLayout welcome,LinearLayout intro,boolean paired) {
    LinearLayout steps = host.card();
    connectionStep(steps,"1","Увімкніть лампу","Зачекайте, поки вона засвітиться.");
    host.gap(steps,12);
    String action = paired ? "Відновити зв’язок" : "Знайти лампу";
    if (Build.VERSION.SDK_INT >= 31) {
      connectionStep(steps,"2","Дозвольте пошук поблизу",
          "Натисніть «" + action + "» й дозвольте доступ до пристроїв поблизу.");
    } else {
      connectionStep(steps,"2","Дозвольте пошук Bluetooth",
          "Натисніть «" + action + "» й дозвольте доступ до геолокації. На цій версії Android він потрібен для пошуку.");
    }
    host.gap(steps,12);
    connectionStep(steps,"3","Оберіть лампу",paired
        ? "Якщо лампа не відповідає, натисніть «Змінити лампу» й виберіть свою зі списку."
        : "Торкніться своєї лампи у списку. Якщо Android попросить PIN для Bluetooth, введіть 6 цифр цієї лампи.");
    steps.addView(host.textAction("PIN лампи через USB",v -> UsbPinPanel.toggle(host,v)));
    steps.setVisibility(View.GONE);
    TextView help = host.textAction("Як підключити лампу",v -> {
      boolean open = steps.getVisibility() != View.VISIBLE;
      if(!open)host.closePin();
      Motion.reshape(welcome);
      intro.setVisibility(open ? View.GONE : View.VISIBLE);
      host.mainScroll.scrollTo(0,0);
      steps.setVisibility(open ? View.VISIBLE : View.GONE);
      // The steps start under the title, not after an empty half of a tall screen.
      welcome.setGravity(open ? Gravity.TOP : Gravity.CENTER_VERTICAL);
      ((TextView)v).setText(open ? "Згорнути підказки" : "Як підключити лампу");
      if (Build.VERSION.SDK_INT >= 30) v.setStateDescription(open ? "Розгорнуто" : "Згорнуто");
    });
    if (Build.VERSION.SDK_INT >= 30) help.setStateDescription("Згорнуто");
    help.setTextColor(UiPalette.IRIS);
    host.gap(welcome,6);
    welcome.addView(help);
    welcome.addView(steps,new LinearLayout.LayoutParams(-1,-2));
  }

  private TextView title(String text, int size) {
    TextView heading = host.text(text, size, host.INK);
    heading.setTypeface(UiType.heavy(host));
    heading.setLetterSpacing(-.04f);
    if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    return heading;
  }

  private void connectionStep(LinearLayout parent,String number,String title,String note) {
    LinearLayout row=host.row(),copy=host.col();
    row.setGravity(Gravity.TOP);
    TextView index=host.uiWidgets.cookie(number,13,host.ACC,host.ON_ACC);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(host.dp(32),host.dp(32));lp.rightMargin=host.dp(12);row.addView(index,lp);
    TextView heading=host.text(title,15,host.INK);host.bold(heading);copy.addView(heading);host.gap(copy,4);copy.addView(host.text(note,14,host.MUTED));
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
  }

  void renderConnectionStatus(String value){
    TextView line=host.miniStatus;if(line==null||host.mini==null)return;
    String visible=connectionLabel(value,host.mini.active());
    // Avoid reading the same search message twice (heading + live region).
    if (host.mini.active() && ("Шукаємо лампу…".equals(visible) ||
        "Пошук лампи…".equals(visible) || "Пошук контролера…".equals(visible))) visible = "";
    host.put(line,visible);
    line.setVisibility(visible.isEmpty()?View.GONE:View.VISIBLE);
  }
  static String connectionLabel(String value,boolean active){
    if(value==null||value.isEmpty()||value.equals("Лампу не підключено"))return active?"Шукаємо лампу…":"";
    return value;
  }

  private boolean currentOptions(int generation,boolean linked,boolean searching) {
    if (!host.foreground || host.destroyed || !host.ownsSession() || host.localMode) return false;
    SessionRepository.Lease lease=host.updateSessionLease();
    if (generation!=host.mini.connectionGeneration || linked!=host.mini.connected() || searching!=host.mini.active()
        || !lease.repository.normalConnectionAllowed(lease)) {
      host.toast("Стан лампи змінився. Перевірте підключення");return false;
    }
    return true;
  }

  void miniOptions() {
    final AlertDialog[] holder = new AlertDialog[1];
    final int generation=host.mini.connectionGeneration;
    final boolean linked=host.mini.connected(),searching=host.mini.active();
    LinearLayout box = host.col();
    box.setPadding(host.dp(12),host.dp(8),host.dp(12),host.dp(12));
    host.heading(box, host.mini.connected() ? "Лампа на зв’язку" : "Підключення", host.mini.label());
    box.addView(host.button(linked ? "Змінити лампу" : searching ? "Повторити підключення" : connectLabel(), host.ACC, host.ON_ACC, new View.OnClickListener() {

      public void onClick(View v) {
        holder[0].dismiss();
        if(!currentOptions(generation,linked,searching))return;
        if(linked)chooseAnother();
        else if(searching)host.mini.restartConnection();
        else host.startMiniScan();
      }
    }));
    if(!linked)box.addView(host.textAction("Другий пульт через Wi‑Fi",v->{
      holder[0].dismiss();
      host.remote.joinSharedLamp();
    }));
    if (linked || searching) {
      host.gap(box, 10);
      box.addView(host.button(linked ? "Від’єднати й забути лампу" : "Скасувати пошук", host.WHITE, host.MUTED, new View.OnClickListener() {

        public void onClick(View v) {
          holder[0].dismiss();
          if(!currentOptions(generation,linked,searching))return;
          if(linked) host.disconnectController();
          else cancelSearch();
        }
      }));
    }
    ScrollView sc = new ProductScrollView(host);
    sc.addView(box);
    holder[0] = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Лампа").setView(sc).setNegativeButton("Закрити", null).show();
  }

  void hostOptions() { playGuide(); }

  /** «Як грати» lives in the offline help now; one place for every explanation. */
  void playGuide() {
    HelpScreen.show(host);
  }

  byte[] startupPacket(int mode) {
    byte[] p = SoundSettings.packet(mode);
    p[0] = 0x62;
    p[3] = (byte) 0xa5;
    MiniPacket.checksum(p);
    return p;
  }

  void addConnectionControls(LinearLayout target) {
    if(host.mini.active()){
      if(!host.mini.manualLookup&&!host.mini.connected()&&host.mini.reconnectAddress()!=null){
        target.addView(host.button("Продовжити пошук у фоні",host.ACC,host.ON_ACC,v->{
          if(!host.ownsSession()||!host.mini.active()||host.mini.connected())return;
          host.mini.manualLookup=true;
          SessionRepository.Lease lease=host.updateSessionLease();
          lease.repository.ensureLinkService(lease,host);
          host.build();
        }));
      }
      target.addView(host.textAction("Скасувати підключення",new View.OnClickListener(){public void onClick(View v){cancelSearch();}}));
    }else{
      TextView connect=host.button(connectLabel(),host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){host.startMiniScan();}});
      target.addView(connect,new LinearLayout.LayoutParams(-1,-2));
    }
    target.addView(host.textAction("Другий пульт через Wi‑Fi",v->host.remote.joinSharedLamp()));

  }

  /** Leaving a game is not the explicit “forget this lamp” action in connection settings. */
  void leaveGame(int generation, Object connection) {
    if (!currentOptions(generation,true,true)) return;
    if (connection != host.mini.gatt || !host.dashboardReady || host.page != 0 ||
        host.controllerLampMode || host.gameHub.blocked() || host.gameHub.scenario()) {
      host.toast("Стан гри змінився. Перевірте підключення");return;
    }
    if (host.mini.pendingChanges() || host.mini.writePending || host.mini.busy || host.mini.receivingSettings()) {
      host.toast("Дочекайтеся завершення поточної дії");return;
    }
    if (host.save(true)) detachTemporarily();
  }

  private void chooseAnother() {
    if (detachTemporarily()) startMiniScan(null);
  }

  private boolean detachTemporarily() {
    if (!host.ownsSession() || !host.foreground || host.localMode) return false;
    SessionRepository.Lease lease = host.updateSessionLease();
    if (!lease.repository.stopSearch(lease, SessionRepository.SearchStop.TEMPORARY)) {
      host.toast("Дочекайтеся завершення поточної дії");
      return false;
    }
    host.cancelDestination();
    host.resumeAddress = null;
    host.pendingMiniScan = false;
    pendingPeer = null;
    return true;
  }

  private void cancelSearch() {
    if (!host.ownsSession() || host.mini.connected() || !host.mini.active()) return;
    SessionRepository.Lease lease = host.updateSessionLease();
    if (!lease.repository.stopSearch(lease, SessionRepository.SearchStop.CANCEL)) {
      host.toast("Дочекайтеся завершення поточної дії");
      return;
    }
    host.cancelDestination();
    host.resumeAddress = null;
    host.pendingMiniScan = false;
  }

  void disconnectController() {
    if(!host.ownsSession())return;
    host.resumeAddress = null;
    host.pendingMiniScan=false;
    LocalWifiUpdater.disconnect(host);
    ManagedUpdateScreen.cancelForDetach(host);
    SignedFirmwareUploader.disconnect(host);
    SessionRepository.Lease lease=host.updateSessionLease();lease.repository.disconnectByUser(lease);
  }

  /** Sections that talk to the lamp still open without it: they explain what they do and offer to connect. */
  boolean offlineSheet(String title,String what){
    if(host.mini.connected()||host.localMode)return false;
    LinearLayout box=host.col();box.setPadding(host.dp(20),host.dp(4),host.dp(20),host.dp(8));
    box.addView(host.text(what,15,host.INK));host.gap(box,10);
    box.addView(host.text("Підключіть лампу по Bluetooth — тоді тут можна буде змінювати налаштування.",14,host.MUTED));
    final android.app.AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(title).setView(box)
      .setNegativeButton("Закрити",null).setPositiveButton("Підключити лампу",null).create();
    ProductDialog.onShow(d,x->d.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{d.dismiss();host.selectPage(0);host.startMiniScan();}));
    d.show();return true;
  }

  boolean requireEsp() {
    if (host.mini.connected() || host.localMode)
      return true;
    host.toast("Підключіть лампу, щоб зберегти зміни");
    return false;
  }

  private String connectLabel() {
    return SessionRepository.savedController(host)==null ? "Знайти лампу" : "Відновити зв’язок";
  }
  void startMiniScan() { startMiniScan(SessionRepository.savedController(host)); }
  void continueMiniScan() { startMiniScan(pendingPeer); }

  private void startMiniScan(String peer) {
    pendingPeer=null;
    if(!host.ownsSession() || host.localMode || host.mini.connected() || host.mini.active())return;
    if(peer!=null && !peer.equals(SessionRepository.savedController(host))) {
      host.toast("Збережена лампа змінилася. Перевірте підключення");
      host.build(); return;
    }
    String[] permissions = Build.VERSION.SDK_INT >= 31 ? new String[] { "android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT" } : new String[] { "android.permission.ACCESS_FINE_LOCATION" };
    java.util.ArrayList<String> missing = new java.util.ArrayList<String>();
    for (String p : permissions) if (host.checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED)
      missing.add(p);
    if (!missing.isEmpty()) {
      pendingPeer=peer;
      host.requestPermissions(missing.toArray(new String[0]), 81);
      return;
    }
    if (!host.foreground) {
      pendingPeer=peer;
      host.pendingMiniScan = true;
      return;
    }
    try {
      android.bluetooth.BluetoothManager manager = (android.bluetooth.BluetoothManager) host.getSystemService(host.BLUETOOTH_SERVICE);
      android.bluetooth.BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
      if (adapter != null && !adapter.isEnabled()) {
        pendingPeer=peer;
        host.startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), 82);
        return;
      }
      SessionRepository.Lease lease=host.updateSessionLease();
      if(peer!=null) {
        if(!lease.repository.retrySaved(lease,peer))host.toast("Не вдалося відновити зв’язок. Виберіть лампу зі списку.");
      } else if(!lease.repository.scan(lease)){host.cancelDestination();host.toast("Інше оновлення триває. Повторіть після завершення.");}
    } catch (Exception e) {
      host.cancelDestination();host.toast("Не вдалося запустити Bluetooth. Перевірте дозволи");
    }
  }
}
