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
    boolean connecting = host.mini.active();
    android.content.res.Configuration config = host.getResources().getConfiguration();
    boolean split = !connecting && config.screenWidthDp >= 620 && config.fontScale <= 1.3f;
    boolean shortScreen = host.compact() || config.screenHeightDp < 720;
    // A fixed two-action dock can consume the entire viewport in split
    // screen or landscape at accessibility type sizes.
    boolean pinned = connecting || (shortScreen && !split && config.screenHeightDp>=500);
    String peer = SessionRepository.savedController(host);
    boolean paired = peer != null;
    boolean restoring = paired && connecting && peer.equals(host.mini.reconnectAddress());

    LinearLayout welcome = host.col();
    LinearLayout intro = host.col();
    welcome.addView(intro);
    ConnectionArtwork ring = new ConnectionArtwork(host);
    ring.scanning(connecting);
    int size = host.dp(pinned && shortScreen ? 58 : split ? 87 : 108);
    FrameLayout picture = new FrameLayout(host);
    if (!connecting) picture.addView(new KitArtwork(host),new FrameLayout.LayoutParams(-1,-1));
    picture.addView(ring,new FrameLayout.LayoutParams(size,size,Gravity.CENTER));
    intro.addView(picture,new LinearLayout.LayoutParams(-1,size));
    host.gap(intro,shortScreen ? 6 : 14);
    String heading = restoring ? "Відновлюємо зв’язок" : connecting ? "Шукаємо лампу"
        : paired ? "Лампу збережено" : "Підключіть лампу";
    intro.addView(title(heading,shortScreen ? 20 : 23));
    host.gap(intro,8);
    String instructions = connecting
        ? "Тримайте телефон поруч із лампою. Для тренування без лампи скасуйте пошук."
        : paired ? "Увімкніть лампу й Bluetooth. Налаштовувати комплект знову не потрібно."
        : "Увімкніть лампу й Bluetooth на телефоні. Далі оберіть гру з ноутбуком або лише з кнопками.";
    intro.addView(host.text(instructions,15,host.MUTED));
    host.miniStatus = host.text("",14,host.INK);
    host.miniStatus.setPadding(0,host.dp(10),0,0);
    host.miniStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    welcome.addView(host.miniStatus);
    renderConnectionStatus(host.mini.label());
    host.connectionProgress = new ExpressiveProgress(host,"Підключення лампи");
    welcome.addView(host.connectionProgress,new LinearLayout.LayoutParams(-1,host.dp(22)));
    host.connectionProgress.busy(connecting && !host.mini.connected());
    host.gap(welcome,shortScreen ? 6 : 16);

    host.primary = connecting
        ? host.button("Скасувати пошук",host.SOFT,host.INK,v -> cancelSearch())
        : host.button(paired ? "Відновити зв’язок" : "Знайти лампу",host.ACC,host.ON_ACC,v -> {
          if (!v.isShown() || host.mini.active() || host.mini.connected()) return;
          host.cancelDestination();
          startMiniScan(peer);
        });
    host.primary.setMinHeight(host.dp(56));
    if (!pinned) welcome.addView(host.primary);
    if (paired && (!connecting || restoring)) {
      welcome.addView(host.textAction("Знайти іншу лампу", v -> {
        if (v.isShown() && !host.mini.connected()) chooseAnother();
      }));
    }
    LinearLayout practice = pinned ? host.col() : host.card();
    connectionHelp(welcome, intro, pinned ? practice : null, paired);
    if (split) {
      LinearLayout columns = host.row();
      columns.setGravity(Gravity.TOP);
      LinearLayout.LayoutParams first = new LinearLayout.LayoutParams(0,-2,1);
      first.rightMargin = host.dp(24);
      columns.addView(welcome,first);
      columns.addView(practice,new LinearLayout.LayoutParams(0,-2,1));
      host.body.addView(columns);
    } else {
      host.body.addView(welcome);
      if (!connecting) {
        host.gap(host.body,pinned ? 8 : 14);
        host.body.addView(practice);
      }
    }
    if (!connecting) practiceEntry(practice,pinned);
    // At large type or on a short phone the actions share a fixed dock.
    // The guide cannot push either control below the fold.
    if (pinned) host.body.addView(host.primary);
  }

  private void practiceEntry(LinearLayout practice, boolean pinned) {
    boolean saved = host.persistence != null && host.persistence.mayResumePractice();
    if (pinned) {
      host.divider(practice);
      host.gap(practice,14);
    }
    LinearLayout line = host.row();
    line.addView(new ProductIcon(host,6,host.INK),new LinearLayout.LayoutParams(host.dp(22),host.dp(22)));
    TextView label = title("Тренування",host.compact() ? 17 : 19);
    label.setPadding(host.dp(8),0,0,0);
    line.addView(label);
    practice.addView(line);
    host.gap(practice,6);
    practice.addView(host.text(saved
        ? "Продовжуйте з місця зупинки. Рахунок гри в залі не зміниться."
        : "Проведіть раунд на телефоні. Замість кнопки торкніться команди.",15,host.MUTED));
    LinearLayout actions = host.row();
    TextView demo = host.button(saved ? "Продовжити тренування" : "Спробувати без лампи",
        host.SOFT,host.INK,v -> {
          if (!host.mini.active() && !host.mini.connected() && v.isShown()) host.quickPractice();
        });
    demo.setContentDescription(saved ? "Продовжити тренування без лампи" : "Спробувати тренування на телефоні без лампи");
    LinearLayout.LayoutParams expand = new LinearLayout.LayoutParams(0,-2,1);
    expand.rightMargin = host.dp(8);
    actions.addView(demo,expand);
    actions.addView(host.iconButton(19,"Дії тренування",v -> {
      if (!host.mini.active() && !host.mini.connected() && v.isShown()) host.trainingOptions();
    }), new LinearLayout.LayoutParams(host.dp(48),host.dp(48)));
    if (pinned) {
      LinearLayout.LayoutParams dock = new LinearLayout.LayoutParams(-1,-2);
      dock.bottomMargin = host.dp(8);
      host.root.addView(actions,dock);
    } else {
      host.gap(practice,14);
      practice.addView(actions);
    }
  }

  private void connectionHelp(LinearLayout welcome,LinearLayout intro,LinearLayout pinnedNote,boolean paired) {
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
        ? "Якщо лампа не відповідає, натисніть «Знайти іншу лампу» й виберіть свою зі списку."
        : "Торкніться своєї лампи у списку. Якщо Android попросить PIN для Bluetooth, введіть 6 цифр цієї лампи.");
    steps.addView(host.textAction("PIN лампи через USB",v ->
        host.startActivity(new Intent(host,UsbOwnerActivity.class))));
    steps.setVisibility(View.GONE);
    TextView help = host.textAction("Як підключити лампу",v -> {
      boolean open = steps.getVisibility() != View.VISIBLE;
      intro.setVisibility(open ? View.GONE : View.VISIBLE);
      if (pinnedNote != null) pinnedNote.setVisibility(open ? View.GONE : View.VISIBLE);
      host.mainScroll.scrollTo(0,0);
      steps.setVisibility(open ? View.VISIBLE : View.GONE);
      ((TextView)v).setText(open ? "Згорнути підказки" : "Як підключити лампу");
      if (Build.VERSION.SDK_INT >= 30) v.setStateDescription(open ? "Розгорнуто" : "Згорнуто");
    });
    if (Build.VERSION.SDK_INT >= 30) help.setStateDescription("Згорнуто");
    if (paired) help.setTextColor(host.MUTED);
    welcome.addView(help);
    welcome.addView(steps,new LinearLayout.LayoutParams(-1,-2));
  }

  private TextView title(String text, int size) {
    TextView heading = host.text(text, size, host.INK);
    heading.setTypeface(UiType.display(host));
    heading.setLetterSpacing(-.015f);
    if (Build.VERSION.SDK_INT >= 28) heading.setAccessibilityHeading(true);
    return heading;
  }

  private void connectionStep(LinearLayout parent,String number,String title,String note) {
    LinearLayout row=host.row(),copy=host.col();
    row.setGravity(Gravity.TOP);
    TextView index=host.text(number,13,host.ACC);host.bold(index);index.setGravity(Gravity.CENTER);
    index.setBackground(host.shape(host.SOFT,14,0));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(host.dp(28),host.dp(28));lp.rightMargin=host.dp(12);row.addView(index,lp);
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
    if (!host.foreground || host.destroyed || !host.ownsSession() || host.practicing()) return false;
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
    box.addView(host.button(linked ? "Знайти іншу лампу" : searching ? "Повторити підключення" : connectLabel(), host.ACC, host.ON_ACC, new View.OnClickListener() {

      public void onClick(View v) {
        holder[0].dismiss();
        if(!currentOptions(generation,linked,searching))return;
        if(linked)chooseAnother();
        else if(searching)host.mini.restartConnection();
        else host.startMiniScan();
      }
    }));
    if (linked && host.page==0 && !host.gameHub.showing() && !host.controllerLampMode && !host.gameHub.scenario()) {
      host.gap(box,10);
      box.addView(host.button("Тренування без лампи",host.SOFT,host.INK,v->{
        holder[0].dismiss();
        if(currentOptions(generation,linked,searching))host.offerConnectedPractice();
      }));
    }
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
      target.addView(host.textAction("Скасувати підключення",new View.OnClickListener(){public void onClick(View v){cancelSearch();}}));
    }else{
      TextView connect=host.button(connectLabel(),host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){host.startMiniScan();}});
      target.addView(connect,new LinearLayout.LayoutParams(-1,-2));
    }

  }

  private void chooseAnother() {
    if (!host.ownsSession() || !host.foreground || host.practicing()) return;
    SessionRepository.Lease lease = host.updateSessionLease();
    if (!lease.repository.stopSearch(lease, SessionRepository.SearchStop.TEMPORARY)) {
      host.toast("Дочекайтеся завершення поточної дії");
      return;
    }
    host.cancelDestination();
    host.resumeAddress = null;
    host.pendingMiniScan = false;
    startMiniScan(null);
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
    if(!host.ownsSession() || host.practicing() || host.mini.connected() || host.mini.active())return;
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
      } else if(!lease.repository.scan(lease))host.toast("Інше оновлення триває. Повторіть після завершення.");
    } catch (Exception e) {
      host.toast("Не вдалося запустити Bluetooth. Перевірте дозволи");
    }
  }
}
