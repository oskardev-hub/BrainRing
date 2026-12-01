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

  public SoundUi(Activity a, MiniBle b) {
    activity = a;
    mini = b;
  }

  public int pending() {
    return pending;
  }

  public int pendingMillis() {
    return pendingMillis;
  }

  public void restorePending(int event, int millis) {
    pending = event;
    pendingMillis = Math.max(100, Math.min(3000, millis));
  }

  private int dp(int n) {
    return (int) (n * activity.getResources().getDisplayMetrics().density + .5f);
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
    android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();bg.setColor(UiPalette.DARK);bg.setCornerRadius(dp(14));bg.setStroke(dp(1),UiPalette.LINE);
    b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x2080e3c4),bg,null));
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(10);b.setLayoutParams(lp);
    b.setOnClickListener(l);
    return b;
  }

  public void settings(byte[] p) {
    SoundSettings s = SoundSettings.read(p);
    if (s == null)
      return;
    settings = s;
    if (dialog != null && dialog.isShowing())
      fill();
  }

  private void fill() {
    if (events == null)
      return;
    enabled.setChecked(settings.enabled);
    volume.setProgress(settings.volume);
    eventChanged();
  }

  private void eventChanged() {
    int event = events.getSelectedItemPosition();
    if (event < 0)
      return;
    modes.setSelection(settings.modes[event]);
    fileInfo.setText(settings.file(event) ? "Власний звук збережено" : "");fileInfo.setVisibility(settings.file(event)?View.VISIBLE:View.GONE);
  }

  private byte[] config() {
    return settings.configure(events.getSelectedItemPosition(), modes.getSelectedItemPosition(), enabled.isChecked(), settings.pin, volume.getProgress());
  }

  private boolean save() {
    int event = events.getSelectedItemPosition();
    if (modes.getSelectedItemPosition() == 2 && !settings.file(event)) {
      message("Спочатку завантажте файл для цієї події");
      return false;
    }
    if (!mini.audioCommand(config())) {
      message("Підключіть контролер або дочекайтеся завершення передавання");
      return false;
    }
    return true;
  }

  public void show() {
    if(closed||dialog!=null&&dialog.isShowing())return;
    if (!mini.audioSupported()) {
      message("На цьому контролері звук недоступний");
      return;
    }
    LinearLayout box = new LinearLayout(activity);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(20), dp(8), dp(20), dp(12));
    enabled = new Switch(activity);
    enabled.setText("Звук увімкнено");
    enabled.setTextColor(UiPalette.INK);
    box.addView(enabled);
    final TextView volumeLabel = text("Гучність · 100%");
    box.addView(volumeLabel);
    volume = new SeekBar(activity);
    volume.setMax(100);
    volume.setProgress(100);
    volume.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {

      public void onStartTrackingTouch(SeekBar s) {
      }

      public void onStopTrackingTouch(SeekBar s) {
      }

      public void onProgressChanged(SeekBar s, int p, boolean user) {
        volumeLabel.setText("Гучність · " + p + "%");
      }
    });
    box.addView(volume);
    
    TextView eventLabel=text("Подія");
    eventLabel.setTextSize(17);eventLabel.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
    box.addView(eventLabel);
    events = spinner(SoundSettings.EVENTS);
    box.addView(events);
    modes = spinner(new String[] { "Без звуку", "Стандартний сигнал події", "Власний файл" });
    box.addView(modes);
    fileInfo = text("");
    box.addView(fileInfo);
    events.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {

      public void onItemSelected(android.widget.AdapterView<?> a, View v, int p, long id) {
        eventChanged();
      }

      public void onNothingSelected(android.widget.AdapterView<?> a) {
      }
    });
    box.addView(button("Прослухати на контролері", new View.OnClickListener() {

      public void onClick(View v) {
        if (save()) {
          byte[] p = SoundSettings.packet(6);
          p[3] = (byte) events.getSelectedItemPosition();
          MiniPacket.checksum(p);
          mini.audioCommand(p);
        }
      }
    }));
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
    filePanel.addView(button("Обрати власний аудіофайл", new View.OnClickListener() {

      public void onClick(View v) {
        if (mini.audioBusy() || loading) {
          message("Дочекайтеся завершення передавання");
          return;
        }
        pending = events.getSelectedItemPosition();
        pendingMillis = 100 + duration.getProgress() * 10;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("audio/*");
        activity.startActivityForResult(intent, 73);
      }
    }));
    filePanel.addView(text("MP3, WAV, AAC, OGG · до 3 с. Завантажуйте між питаннями. Передавання через Bluetooth може тривати кілька десятків секунд."));
    filePanel.addView(button("Видалити файл цієї події", new View.OnClickListener() {

      public void onClick(View v) {
        final int event = events.getSelectedItemPosition();
        new ProductDialog.Builder(activity, R.style.ProductDialog).setTitle("Видалити звук?").setMessage(SoundSettings.EVENTS[event]).setNegativeButton("Скасувати", null).setPositiveButton("Видалити", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int w) {
            byte[] p = SoundSettings.packet(7);
            p[3] = (byte) event;
            MiniPacket.checksum(p);
            if (!mini.audioCommand(p))
              message("Передавання зайняте");
          }
        }).show();
      }
    }));
    final Button fileToggle=button("Власний аудіофайл  ›",new View.OnClickListener(){public void onClick(View v){
      boolean open=filePanel.getVisibility()!=View.VISIBLE;filePanel.setVisibility(open?View.VISIBLE:View.GONE);
      ((Button)v).setText(open?"Власний аудіофайл  −":"Власний аудіофайл  ›");ProductDialog.resize(dialog,true);
    }});
    filePanel.setVisibility(View.GONE);box.addView(fileToggle);box.addView(filePanel);
    modes.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
      public void onItemSelected(AdapterView<?> parent,View view,int position,long id){if(position==2){filePanel.setVisibility(View.VISIBLE);fileToggle.setText("Власний аудіофайл  −");}}
      public void onNothingSelected(AdapterView<?> parent){}
    });
    progress = text("");
    box.addView(progress);
    cancelUpload=button("Скасувати завантаження", new View.OnClickListener() {

      public void onClick(View v) {
        mini.cancelAudio();
      }
    });cancelUpload.setVisibility(View.GONE);box.addView(cancelUpload);
    ScrollView scroll = new ProductScrollView(activity);
    scroll.addView(box);
    dialog = new ProductDialog.Builder(activity, R.style.ProductDialog).setTitle("Звуки гри").setView(scroll).setNegativeButton("Закрити", null).setPositiveButton("Зберегти",null).create();
    final AlertDialog shown=dialog;
    shown.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface ignored){if(dialog==shown){handler.removeCallbacks(update);dialog=null;}}});
    fill();
    renderTransferStatus();
    shown.show();
    shown.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View v){if(save()) message("Налаштування надіслано");}});
    mini.audioCommand(SoundSettings.packet(5));
    handler.removeCallbacks(update);
    handler.postDelayed(update, 300);
  }

  private void renderTransferStatus() {
      cancelUpload.setVisibility(loading||mini.audioBusy()?View.VISIBLE:View.GONE);
      String status=loading ? "Декодуємо аудіофайл…" : mini.audioBusy() ? "Завантаження на контролер · " + mini.audioProgress() + "%" : mini.audioError().isEmpty() ? "" : mini.audioError();
      if(!status.contentEquals(progress.getText()))progress.setText(status);progress.setVisibility(status.isEmpty()?View.GONE:View.VISIBLE);
  }

  private final Runnable update = new Runnable() {

    public void run() {
      if (closed || dialog == null || !dialog.isShowing())
        return;
      renderTransferStatus();
      handler.postDelayed(this, 300);
    }
  };

  public void file(final Uri uri) {
    final int event = pending, clipMillis = pendingMillis;
    pending = -1;
    if (event < 0 || event >= 16 || uri == null)
      return;
    loading = true;
    importWorker=new Thread(new Runnable() {

      public void run() {
        try {
          final byte[] pcm = SoundPcm.prepare(SoundImport.decode(activity, uri), clipMillis);
          handler.post(new Runnable() {

            public void run() {
              loading = false;
              if (closed)
                return;
              if (!mini.uploadAudio(event, pcm))
                message("Не вдалося почати передавання. Підключіть контролер і повторіть");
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
              loading = false;
              if (!closed)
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
    if(importWorker!=null)importWorker.interrupt();
    handler.removeCallbacksAndMessages(null);
    if (dialog != null) {
      dialog.dismiss();
      dialog = null;
    }
  }
}
