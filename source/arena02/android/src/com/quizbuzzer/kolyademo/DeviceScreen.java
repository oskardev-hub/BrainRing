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
    LinearLayout welcome=host.col();welcome.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout hero=host.card();hero.setPadding(host.dp(22),host.dp(24),host.dp(22),host.dp(18));hero.setBackground(host.shape(host.WHITE,28,host.LINE));
    boolean connecting=host.mini.active();
    hero.setGravity(Gravity.CENTER_HORIZONTAL);
    hero.addView(new ConnectionArtwork(host),new LinearLayout.LayoutParams(host.dp(58),host.dp(58)));
    host.gap(hero,12);
    TextView tag=host.text("BLUETOOTH",12,host.ACC);host.bold(tag);hero.addView(tag);host.gap(hero,3);
    TextView title=host.text(connecting?"Підключення":"Підключіть Bible Arena",24,host.INK);
    title.setGravity(Gravity.CENTER);host.bold(title);hero.addView(title);host.gap(hero,8);
    TextView note=host.text(connecting?"Тримайте телефон поруч із лампою.":"Увімкніть лампу й оберіть її зі списку. Для гри Wi-Fi не потрібен.",14,host.MUTED);
    note.setGravity(Gravity.CENTER);hero.addView(note);host.gap(hero,8);
    host.miniStatus=host.text("",14,host.INK);host.miniStatus.setGravity(Gravity.CENTER);
    host.miniStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    hero.addView(host.miniStatus);renderConnectionStatus(host.mini.label());host.gap(hero,4);
    host.connectionProgress=new ExpressiveProgress(host,"Підключення контролера");
    hero.addView(host.connectionProgress,new LinearLayout.LayoutParams(-1,host.dp(16)));
    host.connectionProgress.busy(host.mini.active()&&!host.mini.connected());host.gap(hero,8);
    host.addConnectionControls(hero);
    welcome.addView(hero);host.gap(welcome,6);
    LinearLayout steps=host.card();
    connectionStep(steps,"01","Увімкніть контролер","Телефон підключається до Bible Arena через Bluetooth.");
    host.gap(steps,12);
    connectionStep(steps,"02","Дозвольте пошук пристроїв","На Android 6–11 також потрібен дозвіл на геолокацію.");
    host.gap(steps,12);
    connectionStep(steps,"03","Оберіть свою Bible Arena","Інтернет та підключення до Wi-Fi не потрібні.");

    steps.setVisibility(View.GONE);
    TextView help=host.textAction("Як підключити контролер",new View.OnClickListener(){public void onClick(View v){
      boolean open=steps.getVisibility()!=View.VISIBLE;Motion.changeLayout(welcome);steps.setVisibility(open?View.VISIBLE:View.GONE);((TextView)v).setText(open?"Згорнути підказки":"Як підключити контролер");
    }});
    welcome.addView(help);welcome.addView(steps);
    welcome.addView(host.textAction("Тренування без контролера",v->host.trainingOptions()));
    host.body.addView(welcome,new LinearLayout.LayoutParams(-1,-2,1));
  }

  void renderConnectionStatus(String value){
    TextView line=host.miniStatus;if(line==null||host.mini==null)return;
    String visible=connectionLabel(value,host.mini.active());
    host.put(line,visible);
    line.setVisibility(visible.isEmpty()?View.GONE:View.VISIBLE);
  }
  static String connectionLabel(String value,boolean active){
    if(value==null||value.isEmpty()||value.equals("Контролер не підключено"))return active?"Шукаємо контролер…":"";
    return value;
  }

  private void connectionStep(LinearLayout parent,String number,String title,String note) {
    LinearLayout row=host.row(),copy=host.col();
    row.setGravity(Gravity.TOP);
    TextView index=host.text(number,12,host.ACC);host.bold(index);index.setGravity(Gravity.CENTER);
    index.setBackground(host.shape(host.SOFT,10,0));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(host.dp(32),host.dp(32));lp.rightMargin=host.dp(12);row.addView(index,lp);
    TextView heading=host.text(title,14,host.INK);host.bold(heading);copy.addView(heading);host.gap(copy,4);copy.addView(host.text(note,12,host.MUTED));
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));parent.addView(row);
  }

  void miniOptions() {
    final AlertDialog[] holder = new AlertDialog[1];
    LinearLayout box = host.col();
    box.setPadding(host.dp(12),host.dp(8),host.dp(12),host.dp(12));
    host.heading(box, host.mini.connected() ? "Пристрій підключено" : "Підключення", host.mini.label());
    box.addView(host.button(host.mini.connected() ? "Від’єднати й знайти інший" : host.mini.active() ? "Повторити підключення" : "Знайти пристрій", host.ACC, host.ON_ACC, new View.OnClickListener() {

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
    holder[0] = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Пристрій").setView(sc).setNegativeButton("Закрити", null).show();
  }

  void hostOptions() { playGuide(); }

  static void addGuide(MainActivity host, LinearLayout target) {
    String[][] sections = {
      {"Початок гри", "Підключіть контролер. Назви, кольори й участь команд змінюються у вкладці «Команди», правила — у «Налаштування → Гра». Кнопка «Нова гра» на головній обнуляє рахунок і номер питання, зберігаючи налаштування."},
      {"Як відповідати", "Ведучий читає питання, потім коротко натискає свою кнопку або «Дозволити відповіді» в додатку. Перша команда, яка натиснула, отримує право відповісти. Світлові бульбашки плавно рухаються й зливаються в кольорі команди; рух прискорюється в останні 5 секунд."},
      {"Правильно чи неправильно", "Під час відповіді коротке натискання кнопки ведучого означає «Правильно», утримання 1 секунду — «Неправильно». Те саме можна обрати на екрані. За правильну відповідь команда отримує налаштовану кількість балів. Зелений імпульс — правильно, два червоні — неправильно."},
      {"Спроби та черга", "Кількість спроб задається для кожної команди на одне питання. 0 — без обмежень, 1 — одна спроба, 3 — три. Неправильна відповідь витрачає спробу. Коли спроби закінчилися, команда чекає наступного питання. Якщо ввімкнено чергу, після помилки відповідає наступна команда, яка вже натиснула. Інакше допущені команди можуть натиснути знову. На новому питанні спроби відновлюються."},
      {"Фальстарт", "Натискання до дозволу ведучого — фальстарт. За налаштуваннями команда може пропустити це питання, втратити бали або отримати обидва покарання. Кожна команда штрафується лише один раз за питання. Якщо обидві галочки вимкнені, буде лише світлове попередження: три червоні спалахи, потім колір команди."},
      {"Повторення питання", "Якщо всі команди заблоковані, дозвіл відповідей не пропускає питання. У «Дії гри» оберіть «Повторити це питання» або свідомо пропустіть його. Повторення залишає номер, рахунок і журнал, але очищає спроби, фальстарти та чергу; уже застосовані штрафи не повертаються. На контролері, який підтримує повторення, утримання кнопки ведучого 3 секунди під час читання має ту саму дію. Для старішого ПЗ спочатку перевірте доступність дії в пульті."},
      {"Час та пропуск питання", "Можна задати час очікування кнопки та час на відповідь. 0 для очікування — без обмежень. Коли час відповіді вийшов, рішення приймає ведучий. Кнопка «Пропустити питання» переводить до наступного без балів за відповідь; попередні штрафи залишаються. Кнопкою ведучого можна завершити питання без відповіді: утримуйте її 3 секунди, коли чекаєте натискання команди."},
      {"Завершення та нова гра", "У «Дії гри» оберіть «Завершити гру», щоб показати підсумки. Під час очікування команди утримання кнопки ведучого 5 секунд також завершує гру. Рахунок залишиться. Після підсумків коротке натискання кнопки ведучого починає нову гру (не раніше ніж через 2 секунди після появи підсумків). Також є кнопка «Нова гра» на головній. Кількість питань обирайте праворуч від номера поточного питання: 0 — без обмежень; задана кількість — автоматичні підсумки на останньому питанні. Контролер показує світловий ефект завершення та зберігає рахунок і без підключеного телефона. Після вимкнення живлення лампа сама повертається до збереженої гри."},
      {"Wi-Fi контролера", "Налаштування → Пристрій → Wi-Fi. Оберіть мережу 2,4 ГГц або введіть SSID вручну, введіть пароль і натисніть «Зберегти та підключити». Домашня мережа потрібна для мережевих функцій. Для звичайної гри достатньо Bluetooth."},
      {"Звук та налаштування", "Звуки подій, налаштування стрічки й індикаторів доступні у розділі «Пристрій». Правила змінюються між питаннями; після змін натисніть «Зберегти». Контролер пам’ятає налаштування й може проводити гру без телефона."}
    };
    for(final String[] section:sections){
      final LinearLayout block=host.col(),row=host.row();row.setMinimumHeight(host.dp(56));row.setPadding(0,host.dp(14),0,host.dp(14));
      TextView title=host.text(section[0],16,host.INK);host.bold(title);row.addView(title,new LinearLayout.LayoutParams(0,-2,1));
      final TextView indicator=host.text("+",22,host.MUTED);indicator.setPadding(host.dp(12),0,host.dp(4),0);row.addView(indicator);
      final TextView detail=host.text(section[1],14,host.INK);detail.setPadding(0,host.dp(2),0,host.dp(18));detail.setVisibility(View.GONE);block.addView(row);block.addView(detail);
      row.setFocusable(true);row.setContentDescription(section[0]+". Розгорнути");row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1880e3c4),null,host.shape(0xffffffff,10,0)));
      row.setOnClickListener(new View.OnClickListener(){public void onClick(View v){boolean open=detail.getVisibility()!=View.VISIBLE;Motion.changeLayout(block);detail.setVisibility(open?View.VISIBLE:View.GONE);indicator.setText(open?"−":"+");row.setContentDescription(section[0]+(open?". Згорнути":". Розгорнути"));}});
      Motion.press(row);target.addView(block);host.divider(target);
    }

  }

  void playGuide() {
    host.settingsSection = 2;
    host.selectPage(2);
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
      TextView connect=host.button("Підключити пристрій",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){host.startMiniScan();}});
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

  boolean requireEsp() {
    if (host.mini.connected() || host.localMode)
      return true;
    host.toast("Підключіть пристрій, щоб зберегти зміни");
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
