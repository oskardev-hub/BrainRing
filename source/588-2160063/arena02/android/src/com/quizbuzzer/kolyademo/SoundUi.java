package com.quizbuzzer.kolyademo;

import android.app.*;
import android.os.*;
import android.content.*;
import android.net.Uri;
import android.widget.*;
import android.view.*;

/**
 * Controller-owned event sounds. The phone only decodes and uploads the chosen clip.
 */
public final class SoundUi {

  private final Activity activity;

  private final MiniBle mini;

  private final Handler handler = new Handler(Looper.getMainLooper());

  private SoundSettings settings = new SoundSettings();

  private AlertDialog dialog;

  private Spinner events, modes;

  private TextView progress, fileInfo;
  private Button cancelUpload;

  private int pending = -1, pendingMillis = 1000;

  private SeekBar duration, volume;

  private Switch enabled;

  private volatile boolean closed;
  private boolean loading;
  private Thread importWorker;
  private int editorGeneration = -1, settingsGeneration = -1, pendingGeneration = -1, importToken;
  private boolean applying, globalDirty;
  private final boolean[] modeDirty = new boolean[16];
  private final int[] draftModes = new int[16];
  private byte[] pendingConfig;
  private int configFailureRevision;
  private long configDeadline, nextRead;
  private String notice = "";
  private Button listen, pickFile, deleteFile;
  interface Decoder { byte[] decode(Activity activity, Uri uri) throws Exception; }
  private final Decoder decoder;

  public SoundUi(Activity a, MiniBle b) {
    this(a,b,(activity,uri)->SoundImport.decode(activity,uri));
  }

  SoundUi(Activity a, MiniBle b, Decoder decoder) {
    activity = a;
    mini = b;
    this.decoder = decoder;
  }

  public int pending() {
    return pending;
  }

  public int pendingMillis() {
    return pendingMillis;
  }

  public void restorePending(int event, int millis) {
    restorePending(event, millis, -1);
  }

  public int pendingGeneration() { return pendingGeneration; }

  public void restorePending(int event, int millis, int generation) {
    pending = event;
    pendingMillis = Math.max(100, Math.min(3000, millis));
    pendingGeneration = generation;
  }

  private int dp(int n) {
    return (int) (n * activity.getResources().getDisplayMetrics().density + .5f);
  }

  private LinearLayout card(String title) {
    LinearLayout c = new LinearLayout(activity);
    c.setOrientation(LinearLayout.VERTICAL);
    c.setPadding(dp(16), dp(14), dp(16), dp(12));
    android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
    bg.setColor(UiPalette.ROW); bg.setCornerRadius(dp(22));
    c.setBackground(bg);
    TextView h = new TextView(activity);
    h.setText(title); h.setTextColor(UiPalette.INK); h.setTextSize(16);
    h.setTypeface(android.graphics.Typeface.create("sans-serif-medium", 0));
    c.addView(h);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.bottomMargin = dp(10);
    c.setLayoutParams(lp);
    return c;
  }

  private TextView text(String s) {
    TextView v = new TextView(activity);
    v.setText(s);
    v.setTextColor(UiPalette.INK);
    v.setTextSize(14);
    v.setPadding(0, dp(4), 0, dp(4));
    return v;
  }

  private void message(String s) {
    Toast.makeText(activity, s, Toast.LENGTH_LONG).show();
  }

  private Spinner spinner(String[] values) {
    Spinner s = new Spinner(activity);
    s.setAdapter(new ProductChoices(activity, values));
    return s;
  }

  private Button button(String title, View.OnClickListener l) {
    Button b = new Button(activity);
    b.setText(title);
    b.setAllCaps(false);
    b.setTextColor(UiPalette.INK);b.setTextSize(14);b.setMinHeight(dp(52));b.setPadding(dp(16),dp(14),dp(16),dp(14));
    float d=activity.getResources().getDisplayMetrics().density;
    b.setStateListAnimator(null);b.setTypeface(UiType.medium());
    b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x24c6bcff),
        new MorphShape(0xff383846,0xff464657,MorphShape.all(28*d),12*d,0,UiPalette.IRIS,d),
        new MorphShape(0xffffffff,0xffffffff,MorphShape.all(28*d),12*d,0,0,d)));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);b.setLayoutParams(lp);
    b.setOnClickListener(l);
    return b;
  }

  /** Opens the part below it; the arrow turns over instead of a changed label. */
  private Button section(String title, View content) {
    SelectBox box = new SelectBox(activity.getResources().getDisplayMetrics().density);
    Button b = button(title, v -> {
      boolean open = content.getVisibility() != View.VISIBLE;
      content.setVisibility(open ? View.VISIBLE : View.GONE);
      box.open(open);
      if (Build.VERSION.SDK_INT >= 30) v.setStateDescription(open ? "Розгорнуто" : "Згорнуто");
      ProductDialog.resize(dialog, true);
    });
    b.setBackground(box);
    b.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
    b.setPadding(dp(16), dp(14), dp(40), dp(14));
    if (Build.VERSION.SDK_INT >= 30) b.setStateDescription("Згорнуто");
    return b;
  }

  public void settings(byte[] p) {
    SoundSettings s = SoundSettings.read(p);
    if (s == null)
      return;
    settings = s;
    settingsGeneration = mini.connectionGeneration;
    for (int i = 0; i < 16; i++) if (!modeDirty[i]) draftModes[i] = s.modes[i];
    if (dialog != null && dialog.isShowing() && editorGeneration == mini.connectionGeneration)
      fill();
  }

  void transportStatus(String value) {
    if (pendingConfig == null || value == null) return;
    if (!current() || value.contains("не прийня") || value.startsWith("Не вдалося")) {
      // A matching status frame describes RAM; it cannot override a durable
      // write rejection, even when its values happen to equal this draft.
      pendingConfig = null;
      notice = "Збереження не підтверджено. Введені параметри залишено";
      renderTransferStatus();
    }
  }

  private boolean current() { return editorGeneration == mini.connectionGeneration && mini.audioSupported(); }
  private boolean loaded() { return current() && settingsGeneration == editorGeneration; }
  private boolean actionable() {
    if (!loaded()) { message("Дочекайтеся читання з лампи або відкрийте звуки знову"); return false; }
    if (loading || mini.audioBusy() || pendingConfig != null) { message("Дочекайтеся завершення передавання"); return false; }
    return true;
  }

  private void fill() {
    if (events == null)
      return;
    applying = true;
    if (!globalDirty) { enabled.setChecked(settings.enabled); volume.setProgress(settings.volume); }
    eventChanged();
    applying = false;
  }

  private void eventChanged() {
    int event = events.getSelectedItemPosition();
    if (event < 0)
      return;
    modes.setSelection(draftModes[event]);
    fileInfo.setText(settings.file(event) ? "Власний звук збережено" : "");fileInfo.setVisibility(settings.file(event)?View.VISIBLE:View.GONE);
  }

  private byte[] config() {
    return settings.configure(events.getSelectedItemPosition(), modes.getSelectedItemPosition(), enabled.isChecked(), settings.pin, volume.getProgress());
  }

  private boolean save() {
    if (!actionable()) return false;
    int event = events.getSelectedItemPosition();
    if (modes.getSelectedItemPosition() == 2 && !settings.file(event)) {
      message("Спочатку завантажте файл для цієї події");
      return false;
    }
    byte[] command = config();
    if (!mini.audioCommand(command)) {
      message("Підключіть лампу або дочекайтеся завершення передавання");
      return false;
    }
    pendingConfig = command; configFailureRevision = mini.commandFailureRevision; configDeadline = SystemClock.elapsedRealtime() + 20000;
    notice = "Очікуємо підтвердження налаштувань…";
    renderTransferStatus();
    return true;
  }

  public void show() {
    if(closed||dialog!=null&&dialog.isShowing())return;
    if(!mini.connected()){message("Підключіть лампу, щоб відкрити «Звуки»");return;}
    if (!mini.audioSupported()) {
      message("На цій лампі звук недоступний");
      return;
    }
    editorGeneration = mini.connectionGeneration;
    // Always refresh before the first write, including reopening on the same lamp.
    settingsGeneration = -1; globalDirty = false; java.util.Arrays.fill(modeDirty, false);
    pendingConfig = null; notice = "Читаємо звуки з лампи…"; nextRead = 0;
    LinearLayout box = new LinearLayout(activity);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(16), dp(8), dp(16), dp(12));
    LinearLayout general = card("Загальне"), detail = card("Звук події");
    box.addView(general);
    enabled = new Switch(activity);
    enabled.setText("Звук увімкнено");
    enabled.setTextColor(UiPalette.INK);
    enabled.setOnCheckedChangeListener((button, checked) -> { if (!applying && loaded()) globalDirty = true; });
    general.addView(enabled);
    final TextView volumeLabel = text("Гучність файлів · 100%");
    general.addView(volumeLabel);
    volume = new SeekBar(activity);
    volume.setMax(100);
    volume.setProgress(100);
    volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {

      public void onStartTrackingTouch(SeekBar s) {
      }

      public void onStopTrackingTouch(SeekBar s) {
      }

      public void onProgressChanged(SeekBar s, int p, boolean user) {
        volumeLabel.setText("Гучність файлів · " + p + "%");
        if (user && loaded()) globalDirty = true;
      }
    });
    general.addView(volume);
    general.addView(text("Гучність вбудованих сигналів фіксована."));
    detail.setVisibility(View.GONE);
    general.addView(section("Звуки подій", detail));

    events = spinner(SoundSettings.EVENTS);
    detail.addView(events);
    modes = spinner(new String[] { "Без звуку", "Стандартний сигнал події", "Власний файл" });
    detail.addView(modes);
    fileInfo = text("");
    detail.addView(fileInfo);
    events.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {

      public void onItemSelected(android.widget.AdapterView<?> a, View v, int p, long id) {
        eventChanged();
      }

      public void onNothingSelected(android.widget.AdapterView<?> a) {
      }
    });
    listen = button("Прослухати на лампі", new View.OnClickListener() {

      public void onClick(View v) {
        if (save()) {
          byte[] p = SoundSettings.packet(6);
          p[3] = (byte) events.getSelectedItemPosition();
          MiniPacket.checksum(p);
          if (!mini.audioCommand(p)) message("Тест не надіслано. Дочекайтеся збереження й повторіть");
        }
      }
    }); detail.addView(listen);
    final LinearLayout filePanel=new LinearLayout(activity);filePanel.setOrientation(LinearLayout.VERTICAL);
    final TextView lengthLabel = text("Тривалість власного звуку · 1,00 с");
    filePanel.addView(lengthLabel);
    duration = new SeekBar(activity);
    duration.setMax(290);
    duration.setProgress(90);
    duration.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {

      public void onStartTrackingTouch(SeekBar s) {
      }

      public void onStopTrackingTouch(SeekBar s) {
      }

      public void onProgressChanged(SeekBar s, int p, boolean user) {
        lengthLabel.setText(String.format(java.util.Locale.getDefault(), "Тривалість власного звуку · %.2f с", (100 + p * 10) / 1000f));
      }
    });
    filePanel.addView(duration);
    pickFile = button("Обрати власний аудіофайл", new View.OnClickListener() {

      public void onClick(View v) {
        if (!actionable() || pending >= 0) return;
        pending = events.getSelectedItemPosition();
        pendingMillis = 100 + duration.getProgress() * 10;
        pendingGeneration = editorGeneration;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        try { activity.startActivityForResult(intent, 73); }
        catch (ActivityNotFoundException | SecurityException unavailable) {
          pending = -1; pendingGeneration = -1;
          message("Не вдалося відкрити вибір аудіофайлу");
        }
      }
    }); filePanel.addView(pickFile);
    filePanel.addView(text("MP3, WAV, AAC, OGG · до 3 с. Завантажуйте між питаннями. Передавання через Bluetooth може тривати кілька десятків секунд."));
    deleteFile = button("Видалити файл цієї події", new View.OnClickListener() {

      public void onClick(View v) {
        if (!actionable()) return;
        final int event = events.getSelectedItemPosition();
        final int generation = editorGeneration;
        new ProductDialog.Builder(activity, R.style.ProductDialog).setTitle("Видалити звук?").setMessage(SoundSettings.EVENTS[event]).setNegativeButton("Скасувати", null).setPositiveButton("Видалити", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int w) {
            if (!actionable() || generation != mini.connectionGeneration) return;
            byte[] p = SoundSettings.packet(7);
            p[3] = (byte) event;
            MiniPacket.checksum(p);
            if (!mini.audioCommand(p))
              message("Передавання зайняте");
          }
        }).show();
      }
    }); filePanel.addView(deleteFile);
    final Button fileToggle=section("Власний аудіофайл",filePanel);
    filePanel.setVisibility(View.GONE);detail.addView(fileToggle);detail.addView(filePanel);
    modes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onItemSelected(AdapterView<?> parent,View view,int position,long id){int event=events.getSelectedItemPosition();if(!applying&&loaded()&&event>=0&&draftModes[event]!=position){draftModes[event]=position;modeDirty[event]=true;}if(position==2){filePanel.setVisibility(View.VISIBLE);fileToggle.setText("Власний аудіофайл  −");}}
      public void onNothingSelected(AdapterView<?> parent){}
    });
    progress = text("");
    general.addView(progress);
    cancelUpload=button("Скасувати завантаження", new View.OnClickListener() {

      public void onClick(View v) {
        cancelImport(); mini.cancelAudio();
      }
    });cancelUpload.setVisibility(View.GONE);general.addView(cancelUpload);
    ScrollView scroll = new ProductScrollView(activity);
    box.addView(detail);scroll.addView(box);
    dialog = new ProductDialog.Builder(activity, R.style.ProductDialog).setTitle("Звуки гри").setView(scroll).setNegativeButton("Закрити", null).setPositiveButton("Зберегти",null).create();
    final AlertDialog shown=dialog;
    shown.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface ignored){if(dialog==shown){handler.removeCallbacks(update);dialog=null;}}});
    fill();
    renderTransferStatus();
    shown.show();
    shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View v){save();}});
    mini.audioCommand(SoundSettings.packet(5));
    nextRead = SystemClock.elapsedRealtime() + 1500;
    renderTransferStatus();
    handler.removeCallbacks(update);
    handler.postDelayed(update, 300);
  }

  private void renderTransferStatus() {
      if (progress == null) return;
      boolean ready = loaded() && !loading && !mini.audioBusy() && pendingConfig == null;
      enabled.setEnabled(ready); volume.setEnabled(ready); modes.setEnabled(ready); events.setEnabled(ready);
      for (Button b : new Button[]{listen, pickFile, deleteFile}) if (b != null) b.setEnabled(ready);
      if (dialog != null && dialog.getButton(AlertDialog.BUTTON_POSITIVE) != null) dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ready);
      cancelUpload.setVisibility(loading||mini.audioBusy()?View.VISIBLE:View.GONE);
      String status=!current()?"Підключення змінилося. Відкрийте звуки знову":loading ? "Декодуємо аудіофайл…" : mini.audioBusy() ? "Завантаження на лампу · " + mini.audioProgress() + "%" : !mini.audioError().isEmpty() ? mini.audioError() : notice;
      if(!status.contentEquals(progress.getText()))progress.setText(status);progress.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
  }

  private final Runnable update = new Runnable() {

    public void run() {
      if (closed || dialog == null || !dialog.isShowing())
        return;
      if (editorGeneration != mini.connectionGeneration) cancelImport();
      long now = SystemClock.elapsedRealtime();
      if (current() && !mini.audioBusy() && !mini.pendingChanges() && now >= nextRead && (!loaded() || pendingConfig != null)) {
        mini.audioCommand(SoundSettings.packet(5)); nextRead = now + 1500;
      }
      confirmConfig(now);
      renderTransferStatus();
      handler.postDelayed(this, 300);
    }
  };

  public void file(final Uri uri) {
    final int event = pending, clipMillis = pendingMillis;
    final int generation = pendingGeneration;
    pending = -1;
    pendingGeneration = -1;
    if (event < 0 || event >= 16 || uri == null)
      return;
    if (!"content".equalsIgnoreCase(uri.getScheme())) { message("Оберіть аудіофайл через системний вибір документів"); return; }
    if (generation < 0 || generation != mini.connectionGeneration || !mini.audioSupported()) {
      message("Підключення змінилося. Оберіть аудіофайл знову"); return;
    }
    final int token = ++importToken;
    loading = true;
    importWorker=new Thread(new Runnable() {

      public void run() {
        try {
          final byte[] pcm = SoundPcm.prepare(decoder.decode(activity, uri), clipMillis);
          handler.post(new Runnable() {

            public void run() {
              if (closed || token != importToken)
                return;
              loading = false; importWorker = null;
              if (generation != mini.connectionGeneration || !mini.audioSupported()) {
                message("Підключення змінилося. Аудіофайл не надіслано"); return;
              }
              if (!mini.uploadAudio(event, pcm))
                message("Не вдалося почати передавання. Підключіть лампу і повторіть");
              else {
                message("Завантажуємо звук для: " + SoundSettings.EVENTS[event]);
                if (dialog == null || !dialog.isShowing())
                  show();
              }
            }
          });
        } catch (final Exception e) {
          handler.post(new Runnable() {

            public void run() {
              if (closed || token != importToken) return;
              loading = false; importWorker = null;
              message("Не вдалося прочитати аудіо: " + e.getMessage());
            }
          });
        }
      }
    }, "BrainRing-audio-import");
    importWorker.start();
  }

  public void close() {
    closed = true;
    cancelImport();
    handler.removeCallbacksAndMessages(null);
    if (dialog != null) {
      dialog.dismiss();
      dialog = null;
    }
  }

  void cancelImport() {
    importToken++; pending = -1; pendingGeneration = -1; loading = false;
    if (importWorker != null) importWorker.interrupt();
    importWorker = null; notice = "Завантаження скасовано";
  }

  private void confirmConfig(long now) {
    if (pendingConfig == null) { if (loaded() && notice.equals("Читаємо звуки з лампи…")) notice = ""; return; }
    if (!current() || configFailureRevision != mini.commandFailureRevision || !mini.audioError().isEmpty() || now >= configDeadline) {
      pendingConfig = null; notice = "Збереження не підтверджено. Введені параметри залишено"; return;
    }
    if (mini.pendingChanges()) return;
    int event = pendingConfig[6] & 255;
    if (settings.enabled != (pendingConfig[3] != 0) || settings.pin != (pendingConfig[4] & 255)
        || settings.volume != (pendingConfig[5] & 255) || settings.modes[event] != (pendingConfig[7] & 255)) return;
    pendingConfig = null; globalDirty = false; modeDirty[event] = false;
    notice = "Збережено на лампі"; fill();
  }
}
