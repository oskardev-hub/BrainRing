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

  DeviceScreen(MainActivity host) {
    this.host = host;
  }

  void connectionView() {
    host.body.setGravity(Gravity.TOP);
    boolean connecting=host.mini.active();
    LinearLayout welcome=host.col();welcome.setGravity(Gravity.CENTER_HORIZONTAL);
    host.gap(welcome,20);
    ConnectionArtwork ring=new ConnectionArtwork(host);ring.scanning(connecting);
    welcome.addView(ring,new LinearLayout.LayoutParams(host.dp(120),host.dp(120)));
    host.gap(welcome,20);
    TextView title=host.text(connecting?"Шукаємо лампу":"Підключіть лампу",24,host.INK);
    title.setTypeface(UiType.display(host));title.setGravity(Gravity.CENTER);welcome.addView(title);host.gap(welcome,10);
    TextView note=host.text(connecting?"Тримайте телефон поруч із лампою.":"Увімкніть лампу й натисніть «Знайти лампу». Телефон запам’ятає лампу й надалі підключатиметься сам.",15,host.MUTED);
    note.setGravity(Gravity.CENTER);note.setPadding(host.dp(12),0,host.dp(12),0);welcome.addView(note);host.gap(welcome,10);
    host.miniStatus=host.text("",14,host.INK);host.miniStatus.setGravity(Gravity.CENTER);
    host.miniStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    welcome.addView(host.miniStatus);renderConnectionStatus(host.mini.label());host.gap(welcome,6);
    host.connectionProgress=new ExpressiveProgress(host,"Підключення лампи");
    welcome.addView(host.connectionProgress,new LinearLayout.LayoutParams(-1,host.dp(16)));
    host.connectionProgress.busy(host.mini.active()&&!host.mini.connected());host.gap(welcome,18);
    final LinearLayout steps=host.card();
    connectionStep(steps,"1","Увімкніть лампу","Зачекайте, поки вона засвітиться.");
    host.gap(steps,12);
    connectionStep(steps,"2","Дозвольте «Пристрої поблизу»","На Android 6–11 система також просить дозвіл на геолокацію: без нього Bluetooth не шукає.");
    host.gap(steps,12);
    connectionStep(steps,"3","Оберіть лампу","Якщо ламп кілька, застосунок покаже список. Наступного разу підключиться сам.");
    steps.setVisibility(View.GONE);
    TextView help=host.textAction("Як підключити лампу",new View.OnClickListener(){public void onClick(View v){
      boolean open=steps.getVisibility()!=View.VISIBLE;Motion.changeLayout(welcome);steps.setVisibility(open?View.VISIBLE:View.GONE);((TextView)v).setText(open?"Згорнути підказки":"Як підключити лампу");
    }});
    welcome.addView(help);welcome.addView(steps,new LinearLayout.LayoutParams(-1,-2));
    
    host.body.addView(welcome,new LinearLayout.LayoutParams(-1,-2));
    // The one action of this screen sits in the thumb zone, docked above the navigation.
    host.primary=connecting
      ? host.button("Скасувати пошук",host.SOFT,host.INK,v->host.disconnectController())
      : host.button("Знайти лампу",host.ACC,host.ON_ACC,v->{host.cancelDestination();host.startMiniScan();});
    host.primary.setMinHeight(host.dp(56));
    host.body.addView(host.primary);
    if(!connecting){
      // A first-time host can try the game flow on the phone alone, without any hardware.
      TextView demo=host.textAction("Спробувати без лампи",v->host.trainingOptions());
      demo.setContentDescription("Спробувати гру на телефоні без лампи");
      host.body.addView(demo);
    }
  }

  private void connectionStep(LinearLayout parent,String number,String title,String note) {
    LinearLayout row=host.row(),copy=host.col();
    row.setGravity(Gravity.TOP);
    TextView index=host.text(number,13,host.ACC);host.bold(index);index.setGravity(Gravity.CENTER);
    index.setBackground(host.shape(host.SOFT,14,0));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(host.dp(28),host.dp(28));lp.rightMargin=host.dp(12);row.addView(index,lp);
    TextView heading=host.text(title,15,host.INK);host.bold(heading);copy.addView(heading);host.gap(copy,4);copy.addView(host.text(note,13,host.MUTED));
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
  }

  void renderConnectionStatus(String value){
    TextView line=host.miniStatus;if(line==null||host.mini==null)return;
    String visible=connectionLabel(value,host.mini.active());
    host.put(line,visible);
    line.setVisibility(visible.isEmpty()?View.GONE:View.VISIBLE);
  }
  static String connectionLabel(String value,boolean active){
    if(value==null||value.isEmpty()||value.equals("Лампу не підключено"))return active?"Шукаємо лампу…":"";
    return value;
  }

  void miniOptions() {
    final AlertDialog[] holder = new AlertDialog[1];
    LinearLayout box = host.col();
    box.setPadding(host.dp(12),host.dp(8),host.dp(12),host.dp(12));
    host.heading(box, host.mini.connected() ? "Лампа на зв’язку" : "Підключення", host.mini.label());
    box.addView(host.button(host.mini.connected() ? "Від’єднати й знайти інший" : host.mini.active() ? "Повторити підключення" : "Знайти лампу", host.ACC, host.ON_ACC, new View.OnClickListener() {

      public void onClick(View v) {
        holder[0].dismiss();
        if(host.mini.connected())host.disconnectController();
        else if(host.mini.active()){host.mini.restartConnection();return;}
        host.startMiniScan();
      }
    }));
    if (host.mini.active()) {
      host.gap(box, 10);
      box.addView(host.button("Відключити", host.WHITE, host.MUTED, new View.OnClickListener() {

        public void onClick(View v) {
          holder[0].dismiss();
          host.disconnectController();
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
      target.addView(host.textAction("Скасувати підключення",new View.OnClickListener(){public void onClick(View v){host.disconnectController();}}));
    }else{
      TextView connect=host.button("Знайти лампу",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){host.startMiniScan();}});
      target.addView(connect,new LinearLayout.LayoutParams(-1,-2));
    }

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

  void startMiniScan() {
    if(!host.ownsSession())return;
    String[] permissions = Build.VERSION.SDK_INT >= 31 ? new String[] { "android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT" } : new String[] { "android.permission.ACCESS_FINE_LOCATION" };
    java.util.ArrayList<String> missing = new java.util.ArrayList<String>();
    for (String p : permissions) if (host.checkSelfPermission(p) != android.content.pm.PackageManager.PERMISSION_GRANTED)
      missing.add(p);
    if (!missing.isEmpty()) {
      host.requestPermissions(missing.toArray(new String[0]), 81);
      return;
    }
    if (!host.foreground) {
      host.pendingMiniScan = true;
      return;
    }
    try {
      android.bluetooth.BluetoothManager manager = (android.bluetooth.BluetoothManager) host.getSystemService(host.BLUETOOTH_SERVICE);
      android.bluetooth.BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
      if (adapter != null && !adapter.isEnabled()) {
        host.startActivityForResult(new Intent(android.bluetooth.BluetoothAdapter.ACTION_REQUEST_ENABLE), 82);
        return;
      }
      SessionRepository.Lease lease=host.updateSessionLease();
      if(!lease.repository.scan(lease))host.toast("Інше оновлення триває. Повторіть після завершення.");
    } catch (Exception e) {
      host.toast("Не вдалося запустити Bluetooth. Перевірте дозволи");
    }
  }
}
