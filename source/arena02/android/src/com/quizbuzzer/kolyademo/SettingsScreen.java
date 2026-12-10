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
 * Internal SettingsScreen module. Session/activity state is owned by MainActivity.
 */
final class SettingsScreen {

  private final MainActivity host;

  SettingsScreen(MainActivity host) {
    this.host = host;
  }

  void settingsTabs() {
    LinearLayout tabs = host.row();tabs.setPadding(host.dp(4),host.dp(4),host.dp(4),host.dp(4));tabs.setBackground(host.shape(0xff1c211e,18,0));
    String[] labels = { "Гра", "Пристрій", "Як грати" };
    for (int i = 0; i < 3; i++) {
      final int section = i;
      TextView tab = host.uiTab(labels[i], host.settingsSection == i, new View.OnClickListener() {

        public void onClick(View v) {
          if(host.settingsSection==section)return;
          host.settingsSection = section;
          host.build();
        }
      });
      if(host.compact()){tab.setTextSize(12);tab.setPadding(host.dp(4),host.dp(10),host.dp(4),host.dp(10));}
      tab.setMaxLines(2);
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,-2,host.compact()?(i==0?.65f:i==1?1.25f:1.1f):1f);
      if(i<2)lp.rightMargin=host.dp(4);
      tabs.addView(tab, lp);
    }
    // «?» opens the full offline knowledge base.
    ProductIcon help=new ProductIcon(host,15,host.ACC);int pad=host.dp(12);help.setPadding(pad,pad,pad,pad);
    android.widget.FrameLayout helpBox=new android.widget.FrameLayout(host);helpBox.addView(help,new android.widget.FrameLayout.LayoutParams(host.dp(24),host.dp(24),android.view.Gravity.CENTER));
    helpBox.setContentDescription("Довідка");helpBox.setFocusable(true);
    helpBox.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x30ffffff),null,host.shape(0xffffffff,14,0)));
    helpBox.setOnClickListener(v->HelpScreen.show(host));Motion.press(helpBox);
    LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(host.dp(48),host.dp(48));hp.leftMargin=host.dp(4);tabs.addView(helpBox,hp);
    host.body.addView(tabs,Math.min(2,host.body.getChildCount()),new LinearLayout.LayoutParams(-1,-2));host.body.addView(new android.view.View(host),Math.min(3,host.body.getChildCount()),new LinearLayout.LayoutParams(-1,host.dp(12)));
    host.body.setPadding(0,host.dp(12),0,host.dp(16));
  }

  private void settingsCard(LinearLayout card) {
    host.body.addView(card);
    host.gap(host.body, 10);
  }

  void indicatorOptions() {
    final LedSettings draft = host.led.copy();
    LinearLayout box = host.col();
    box.setPadding(host.dp(12),host.dp(12),host.dp(12),host.dp(12));

    LinearLayout samples=host.row();for(int i=0;i<Math.min(4,host.game.teamCount);i++){View dot=new View(host);dot.setBackground(host.shape(host.game.colors[i],8,0));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(24),1);lp.rightMargin=host.dp(6);samples.addView(dot,lp);}host.gap(box,8);box.addView(samples);
    box.addView(host.text("Кольори команд (змінюються на вкладці «Команди»)",12,host.MUTED));
    host.gap(box, 12);
    final Spinner effect = new Spinner(host);
    effect.setAdapter(host.choices(new String[] { "Постійне світло", "Плавне дихання", "Плавна пробіжка" }));
    effect.setSelection(draft.indicatorEffect);
    box.addView(effect);
    final TextView speedLabel = host.text("Швидкість · " + draft.indicatorSpeed + "%", 14, host.INK);
    box.addView(speedLabel);
    final SeekBar speed = new SeekBar(host);
    speed.setMax(99);
    speed.setProgress(draft.indicatorSpeed - 1);
    box.addView(speed);
    speed.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {

      public void onProgressChanged(SeekBar s, int p, boolean user) {
        speedLabel.setText("Швидкість · " + (p + 1) + "%");
      }

      public void onStartTrackingTouch(SeekBar s) {
      }

      public void onStopTrackingTouch(SeekBar s) {
      }
    });
    ScrollView scroll = new ProductScrollView(host);
    scroll.addView(box);
    final AlertDialog editor=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Індикатори команд").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
    ProductDialog.onShow(editor,new DialogInterface.OnShowListener(){public void onShow(DialogInterface ignored){editor.getButton(-1).setOnClickListener(new View.OnClickListener(){public void onClick(View v){
      if(!host.requireEsp())return;
      host.led.indicatorEffect=effect.getSelectedItemPosition();host.led.indicatorBrightness=100;host.led.indicatorSpeed=speed.getProgress()+1;
      host.getSharedPreferences("demo",0).edit().putString("ledSettings",host.led.encode()).apply();
      host.sendControllerSettings();host.toast("Параметри індикаторів надіслані");editor.dismiss();
    }});}});editor.show();
  }

  void ledOptions() {
    host.ledOptions(false);
  }

  void ledOptions(boolean outputFirst){new EffectEditor(host,false).show();}

  void loadDraft() {
    host.dFalseBlock = host.game.falseStartBlock;
    host.dFalsePoint = host.game.falseStartPoint;
    host.dFalsePenalty = host.game.falseStartPenalty;
    host.dAuto = host.game.autoAdvance;
    host.dWait = host.game.waitSeconds;
    host.dAttempts = host.game.attemptLimit;
    host.dWrongMode = host.game.wrongMode;
    host.dTimeout = host.game.timeoutMode;
    host.dQuestions = host.game.maxQuestions;
    host.dTarget = host.game.targetScore;
    host.dSeconds = host.game.seconds;
    host.dPoints = host.game.points;
    host.dWrong = host.game.wrongPenalty;
    host.dBrightness = host.game.brightness;
    host.dQueue = host.game.useQueue;
    host.dSound = host.game.sound;
    SharedPreferences pr = host.getSharedPreferences(host.localMode?"rehearsal":"demo", host.MODE_PRIVATE);
    if (host.localMode && pr.getBoolean("userRulesPending", false))
      try {
        org.json.JSONObject o = new org.json.JSONObject(pr.getString("userRules", ""));
        host.dFalseBlock = o.optBoolean("falseStartBlock", host.dFalseBlock);
        host.dFalsePoint = o.optBoolean("falseStartPoint", host.dFalsePoint);
        host.dFalsePenalty = o.optInt("falseStartPenalty", host.dFalsePenalty);
        host.dAuto = o.optBoolean("autoAdvance", host.dAuto);
        host.dWait = o.optInt("waitSeconds", host.dWait);
        host.dAttempts = o.optInt("attemptLimit", host.dAttempts);
        host.dWrongMode = o.optInt("wrongMode", host.dWrongMode);
        host.dTimeout = o.optInt("timeoutMode", host.dTimeout);
        host.dQuestions = o.optInt("maxQuestions", host.dQuestions);
        host.dTarget = o.optInt("targetScore", host.dTarget);
        host.dSeconds = o.optInt("seconds", host.dSeconds);
        host.dPoints = o.optInt("points", host.dPoints);
        host.dWrong = o.optInt("wrongPenalty", host.dWrong);
        host.dQueue = o.optBoolean("useQueue", host.dQueue);
        host.dSound = o.optBoolean("sound", host.dSound);
      } catch (Exception ignored) {
      }
    host.draftLoaded = true;
  }

  boolean draftDirty() {
    return host.draftLoaded && (host.dFalseBlock != host.game.falseStartBlock || host.dFalsePoint != host.game.falseStartPoint || host.dFalsePenalty != host.game.falseStartPenalty || host.dAuto != host.game.autoAdvance || host.dWait != host.game.waitSeconds || host.dAttempts != host.game.attemptLimit || host.dWrongMode != host.game.wrongMode || host.dTimeout != host.game.timeoutMode || host.dQuestions != host.game.maxQuestions || host.dTarget != host.game.targetScore || host.dSeconds != host.game.seconds || host.dPoints != host.game.points || host.dWrong != host.game.wrongPenalty || host.dQueue != host.game.useQueue || host.dSound != host.game.sound);
  }

  void draftStatus() {
    if (host.rulesSave != null) {
      boolean dirty = host.draftDirty();
      host.rulesSave.setVisibility(dirty || host.mini.pendingChanges() || host.mini.syncing() ? View.VISIBLE : View.GONE);
      boolean canSave=dirty && host.editable() && !host.mini.pendingChanges() && !host.mini.syncing();
      host.rulesSave.setEnabled(canSave);
      if (host.saveHint != null) host.saveHint.setVisibility(dirty || host.mini.pendingChanges() || host.mini.syncing() ? View.VISIBLE : View.GONE);
      host.rulesSave.setAlpha(canSave ? 1 : .65f);
      if (host.saveHint != null)
        host.put(host.saveHint, dirty ? (host.getSharedPreferences("demo", host.MODE_PRIVATE).getBoolean("userRulesPending", false) ? "Локально збережено · очікує підтвердження контролера" : "Є незбережені зміни") : host.mini.connected() ? "Налаштування контролера" : host.localMode ? "Окремий тест на телефоні" : "Підключіть контролер для запису налаштувань");
      if(host.saveHint!=null && dirty && !host.editable()) host.put(host.saveHint,"Чернетку збережено на екрані · дочекайтеся завершення питання або підключення");
      if(host.saveHint!=null && (host.mini.pendingChanges() || host.mini.syncing())) host.put(host.saveHint,"Очікуємо підтвердження контролера");
      host.put(host.rulesSave,host.mini.pendingChanges() || host.mini.syncing() ? "Зберігаємо…" : dirty ? "Зберегти зміни" : host.mini.connected() ? "Налаштування актуальні" : "Змін немає");
    }
  }

  void numberField(LinearLayout panel, String label, String note, int initial, final int key, boolean enabled) {
    LinearLayout field = host.col();
    field.setPadding(0, host.dp(4), 0, host.dp(6));
    TextView caption = host.text(label, 14, host.INK);
    host.bold(caption);
    field.addView(caption);
    host.gap(field, 4);
    LinearLayout controls = host.row();
    final EditText input = new EditText(host);
    host.ruleInputs[key] = input;
    input.setTextColor(host.ACC);
    input.setTextSize(22);
    input.setGravity(Gravity.CENTER);
    input.setSingleLine();
    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    input.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(4) });
    input.setText(String.valueOf(initial));
    input.setSelectAllOnFocus(true);
    input.setContentDescription(label);
    input.setEnabled(enabled);
    input.setAlpha(enabled ? 1 : .6f);
    input.setMinimumHeight(host.dp(50));
    input.setPadding(host.dp(8), host.dp(10), host.dp(8), host.dp(10));
    input.setBackground(host.shape(host.BG, 12, host.LINE));
    TextView minus = stepButton("−", label, input, key, -1, enabled);
    TextView plus = stepButton("+", label, input, key, 1, enabled);
    controls.addView(minus, new LinearLayout.LayoutParams(host.dp(48), -2));
    LinearLayout.LayoutParams valueLayout = new LinearLayout.LayoutParams(0, -2, 1);
    valueLayout.setMargins(host.dp(8), 0, host.dp(8), 0);
    controls.addView(input, valueLayout);
    controls.addView(plus, new LinearLayout.LayoutParams(host.dp(48), -2));
    field.addView(controls);
    host.gap(field, 4);
    field.addView(host.text(note, 12, host.MUTED));
    panel.addView(field);
    input.addTextChangedListener(new android.text.TextWatcher() {

      public void beforeTextChanged(CharSequence c, int a, int count, int after) {
      }

      public void onTextChanged(CharSequence c, int a, int before, int count) {
        int value = -1;
        try {
          value = Integer.parseInt(c.toString());
        } catch (Exception ignored) {
        }
        switch(key) {
          case 0:
            host.dSeconds = value;
            break;
          case 1:
            host.dAttempts = value;
            break;
          case 2:
            host.dPoints = value;
            break;
          case 3:
            host.dWrong = value;
            break;
          case 4:
            host.dQuestions = value;
            break;
          case 5:
            host.dTarget = value;
            break;
          case 6:
            host.dWait = value;
            break;
          case 7:
            host.dFalsePenalty = value;
            break;
        }
        host.draftStatus();
      }

      public void afterTextChanged(android.text.Editable e) {
      }
    });
  }

  private TextView stepButton(String symbol, String label, final EditText input, final int key, final int direction, boolean enabled) {
    TextView button = host.button(symbol, host.SOFT, host.ACC, new View.OnClickListener() {
      public void onClick(View view) {
        final int[] min = {5,0,1,0,0,0,0,1}, max = {300,255,20,20,500,9999,120,20};
        int value;
        try { value = Integer.parseInt(input.getText().toString()); }
        catch (NumberFormatException error) { value = min[key]; }
        int next = Math.max(min[key], Math.min(max[key], value + direction));
        input.setText(String.valueOf(next));
        input.setSelection(input.length());
        Motion.pulse(input);
      }
    });
    button.setContentDescription((direction < 0 ? "Зменшити: " : "Збільшити: ") + label);
    button.setEnabled(enabled);
    button.setAlpha(enabled ? 1 : .45f);
    button.setPadding(0, host.dp(12), 0, host.dp(12));
    button.setMinHeight(host.dp(50));
    return button;
  }

  private LinearLayout ruleBlock(String number, String title, String description) {
    LinearLayout card = host.card();
    LinearLayout top = host.row();
    TextView heading = host.text(title, 18, host.INK);
    host.bold(heading);
    top.addView(heading, new LinearLayout.LayoutParams(0, -2, 1));
    card.addView(top);
    if(!description.isEmpty()){host.gap(card,4);card.addView(host.text(description,12,host.MUTED));}
    host.gap(card,8);
    return card;
  }

  private void timePresets(LinearLayout target, final boolean enabled) {
    LinearLayout presets = host.row();
    for (final int seconds : new int[] {15, 30, 45, 60}) {
      TextView preset = host.button(seconds + " с", host.BG, host.ACC, new View.OnClickListener() {
        public void onClick(View view) { host.ruleInputs[0].setText(String.valueOf(seconds)); }
      });
      preset.setContentDescription("Час на відповідь: " + seconds + " секунд");
      preset.setEnabled(enabled);
      preset.setAlpha(enabled ? 1 : .45f);
      preset.setPadding(host.dp(2), host.dp(10), host.dp(2), host.dp(10));
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
      lp.rightMargin = host.dp(seconds == 60 ? 0 : 6);
      presets.addView(preset, lp);
    }
    target.addView(presets);
  }

  void modeField(LinearLayout panel, String[] labels, int selected, final int key, boolean enabled) {
    RadioGroup group = new RadioGroup(host);
    for (int n = 0; n < labels.length; n++) {
      RadioButton r = new RadioButton(host);
      r.setId(200 + key * 10 + n);
      r.setText(labels[n]);
      r.setTextColor(host.INK);
      r.setTextSize(14);
      r.setPadding(0, host.dp(7), 0, host.dp(7));
      r.setEnabled(enabled);
      r.setAlpha(enabled ? 1 : .5f);
      group.addView(r);
    }
    group.check(200 + key * 10 + selected);
    group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {

      public void onCheckedChanged(RadioGroup group, int id) {
        int mode = id - 200 - key * 10;
        switch(key) {
          case 0:
            host.dWrongMode = mode;
            break;
          case 1:
            host.dTimeout = mode;
            break;
          case 2:
            host.dQueue = mode == 1;
            break;
        }
        host.draftStatus();
      }
    });
    panel.addView(group);
    host.gap(panel, 12);
  }

  void rulesView() {
    if (!host.draftLoaded)
      host.loadDraft();
    for (int i = 0; i < 8; i++) host.ruleInputs[i] = null;
    boolean can = host.editable();
    host.rulesEditable = can;
    host.settingsTabs();
    if (host.settingsSection != 0 && host.draftDirty()) {
      LinearLayout pending=host.card();
      host.heading(pending,"Незбережені правила","Чернетка не втрачена. Поверніться до правил, щоб перевірити та зберегти її.");
      pending.addView(host.button("До правил гри",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){host.settingsSection=0;host.build();}}));
      settingsCard(pending);
    }
    if (host.settingsSection == 1) { deviceView(); return; }
    if (host.settingsSection == 2) {
      LinearLayout full=host.card();
      host.heading(full,"Довідка Bible Arena","Кнопки, турнір Bible Arena, публічний екран, Wi‑Fi, оновлення, безпека акумуляторів. Пошук працює без інтернету.");
      full.addView(host.button("Відкрити довідку",host.ACC,host.ON_ACC,v->HelpScreen.show(host)));
      settingsCard(full);
      DeviceScreen.addGuide(host, host.body);
      TextView credit=host.text("Погодні дані: Open-Meteo (CC BY 4.0)",11,host.MUTED);
      credit.setAutoLinkMask(android.text.util.Linkify.WEB_URLS);credit.setText("Погодні дані: https://open-meteo.com (CC BY 4.0)");
      host.gap(host.body,12);host.body.addView(credit);
      return;
    }
    if (host.mini.connected() && !can && host.settingsSection == 0) {
      host.body.addView(host.text("Редагування доступне між питаннями", 12, host.MUTED));
      host.gap(host.body, 12);
    }
    LinearLayout overview = host.card();
    host.heading(overview, "Правила матчу", can ? "" : host.mini.connected() || host.localMode ? "Зміни доступні між питаннями." : "Підключіть контролер для змін.");
    if (!host.mini.connected() && !host.localMode) {
      overview.addView(host.button("Підключити контролер", host.SOFT, host.ACC, new View.OnClickListener() {
        public void onClick(View view) { host.selectPage(0); }
      }));
    }
    if(!can || !host.mini.connected() && !host.localMode)settingsCard(overview);
    LinearLayout timing = ruleBlock("01", "Час", "");
    host.numberField(timing, "Очікування кнопки, с", "0 — чекати без обмеження", host.dWait, 6, can);
    host.numberField(timing, "Час на відповідь, с", "Від 5 до 300 секунд", host.dSeconds, 0, can);
    timePresets(timing, can);
    settingsCard(timing);
    LinearLayout scoring = ruleBlock("02", "Спроби та бали", "");
    host.numberField(scoring, "Спроб на питання", "0 — без обмежень", host.dAttempts, 1, can);
    host.numberField(scoring, "Балів за відповідь", "Від 1 до 20 балів", host.dPoints, 2, can);
    Switch queue = new Switch(host);
    queue.setText("Черга відповідей");
    queue.setChecked(host.dQueue);
    queue.setEnabled(can);
    queue.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {

      public void onCheckedChanged(CompoundButton b, boolean on) {
        host.dQueue = on;
        host.draftStatus();
      }
    });
    queue.setTextColor(host.INK);
    queue.setMinHeight(host.dp(48));
    scoring.addView(queue);
    host.gap(scoring, 6);
    scoring.addView(host.text("Після помилки відповідає наступна команда.", 12, host.MUTED));
    settingsCard(scoring);
    LinearLayout rules = ruleBlock("03", "Фальстарт", "");
    CheckBox fsBlock = new CheckBox(host);
    fsBlock.setText("Пропуск питання за фальстарт");
    fsBlock.setTextColor(host.INK);
    fsBlock.setMinHeight(host.dp(48));
    fsBlock.setChecked(host.dFalseBlock);
    fsBlock.setEnabled(can);
    fsBlock.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {

      public void onCheckedChanged(CompoundButton b, boolean on) {
        host.dFalseBlock = on;
        host.draftStatus();
      }
    });
    rules.addView(fsBlock);
    final LinearLayout penalty = host.col();
    CheckBox fsPoint = new CheckBox(host);
    fsPoint.setText("Знімати бали за фальстарт");
    fsPoint.setTextColor(host.INK);
    fsPoint.setMinHeight(host.dp(48));
    fsPoint.setChecked(host.dFalsePoint);
    fsPoint.setEnabled(can);
    fsPoint.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {

      public void onCheckedChanged(CompoundButton b, boolean on) {
        host.dFalsePoint = on;
        if (!on && (host.dFalsePenalty < 1 || host.dFalsePenalty > 20)) {
          host.dFalsePenalty = 1;
          if (host.ruleInputs[7] != null) host.ruleInputs[7].setText("1");
        }
        Motion.changeLayout((ViewGroup)penalty.getParent());
        penalty.setVisibility(on ? View.VISIBLE : View.GONE);
        if (host.ruleInputs[7] != null) {
          EditText field=host.ruleInputs[7];
          ViewGroup row=(ViewGroup)field.getParent();
          for(int i=0;i<row.getChildCount();i++){
            View control=row.getChildAt(i);control.setEnabled(can&&on);
            control.setAlpha(can&&on?1f:control==field?.6f:.45f);
          }
        }
        host.draftStatus();
      }
    });
    rules.addView(fsPoint);
    host.numberField(penalty, "Штрафних балів", "1–20", host.dFalsePenalty, 7, can && host.dFalsePoint);
    penalty.setVisibility(host.dFalsePoint ? View.VISIBLE : View.GONE);
    rules.addView(penalty);
    settingsCard(rules);

    if (host.settingsSection == 0) {
      host.saveHint = host.text("", 12, host.MUTED);
      host.saveHint.setGravity(Gravity.CENTER);
      host.rulesSave = host.button("Зберегти", host.ACC, host.ON_ACC, new View.OnClickListener() {

        public void onClick(View v) {
          if (host.applyRules())
            host.build();
        }
      });
      host.draftStatus();
    }
  }

  void deviceView() {
    LinearLayout summary=host.card();
    summary.setPadding(host.dp(14),host.dp(10),host.dp(14),host.dp(10));
    if(!host.mini.connected())host.heading(summary,"Контролер","");
    if(!host.mini.connected())summary.addView(host.button("Підключити контролер",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){host.selectPage(0);}}));
    else {TextView version=host.text("Контролер · "+SoftwareUpdateScreen.installedVersion(host.mini.firmwareVersion),14,UiPalette.SUCCESS);host.bold(version);summary.addView(version);}
    host.body.addView(summary);host.gap(host.body,6);
    String[] titles={"Безпроводові кнопки","Wi-Fi","Arena · турнір, табло, ПК","Ефекти гри","Індикатори команд","Звуки гри","MagicQ / Art-Net","Історія гри","Оновлення ПЗ"};
    String[] notes={"","","Пульт турніру й класики, другий екран, доступ комп’ютерів","","","","","",""};
    int[] icons={7,9,9,10,11,12,13,3,14};
    String[] groups={"Підключення","Світло та звук","Історія та оновлення"};
    int[] starts={0,3,7,9};
    for(int g=0;g<groups.length;g++){
      LinearLayout device=host.card();
      TextView groupTitle=host.text(groups[g],14,host.MUTED);
      host.bold(groupTitle);groupTitle.setPadding(host.dp(4),host.dp(4),0,host.dp(6));host.body.addView(groupTitle);
      device.setPadding(host.dp(14),0,host.dp(14),0);
      for(int i=starts[g];i<starts[g+1];i++){
        final int action=i;
        host.actionRow(device,icons[i],titles[i],notes[i],new View.OnClickListener(){public void onClick(View v){
          switch(action){case 0:host.wirelessScreen.show();break;case 1:host.wifiScreen.show();break;case 2:host.arenaScreen.show();break;case 3:host.ledOptions(true);break;case 4:host.indicatorOptions();break;case 5:host.soundUi.show();break;case 6:host.artNetScreen.show();break;case 7:host.selectPage(3);break;default:SoftwareUpdateScreen.show(host);}
        }});
        if(i==0){host.divider(device);host.actionRow(device,7,"Дротові входи світильника","Підтяжка GPIO",v->host.wirelessScreen.showWiredPull());}
        if(i+1<starts[g+1])host.divider(device);
      }
      if(g==groups.length-1){host.divider(device);host.actionRow(device,14,"Діагностика · DEBUG","Журнал гри, системи та контролера",v->showDebug());}
      host.body.addView(device);host.gap(host.body,8);
    }
  }

  void showDebug(){
    android.widget.ScrollView scroll=new android.widget.ScrollView(host);TextView log=host.text(host.mini.diagnostics(),11,host.INK);log.setTypeface(android.graphics.Typeface.MONOSPACE);log.setTextIsSelectable(true);log.setPadding(host.dp(12),host.dp(10),host.dp(12),host.dp(10));scroll.addView(log);
    android.app.AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Діагностика · DEBUG").setView(scroll).setNegativeButton("Закрити",null).setNeutralButton("Зчитати лампу",null).setPositiveButton("Копіювати",(dialog,w)->{android.content.ClipboardManager c=(android.content.ClipboardManager)host.getSystemService(android.content.Context.CLIPBOARD_SERVICE);if(c!=null){c.setPrimaryClip(android.content.ClipData.newPlainText("BrainRing debug",host.mini.diagnostics()));host.toast("Діагностику скопійовано");}}).show();
    if(host.mini.diagnosticRequested){d.getButton(-3).setEnabled(false);host.handler.post(new Runnable(){public void run(){if(!d.isShowing())return;if(host.mini.diagnosticRequested){host.handler.postDelayed(this,500);return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(true);}});}
    d.getButton(-3).setOnClickListener(v->{if(!host.mini.collectDiagnostic()){host.toast("Потрібен підключений контролер з BRD1 та MTU ≥ 247");return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(false);host.handler.post(new Runnable(){public void run(){if(!d.isShowing())return;if(host.mini.diagnosticRequested){host.handler.postDelayed(this,500);return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(true);}});});
  }
  boolean validRules() {
    int[] values = { host.dSeconds, host.dAttempts, host.dPoints, host.dWrong, host.dQuestions, host.dTarget, host.dWait, host.dFalsePenalty }, minimum = { 5, 0, 1, 0, 0, 0, 0, 1 }, maximum = { 300, 255, 20, 20, 500, 9999, 120, 20 };
    boolean valid = true;
    for (int i = 0; i < 8; i++) {
      boolean ok = values[i] >= minimum[i] && values[i] <= maximum[i];
      if (host.ruleInputs[i] != null)
        host.ruleInputs[i].setError(ok ? null : "Від " + minimum[i] + " до " + maximum[i]);
      if (!ok) {
        valid = false;
        if (host.ruleInputs[i] != null && host.ruleInputs[i].isShown())
          host.ruleInputs[i].requestFocus();
      }
    }
    return valid;
  }

  boolean applyRules() {
    if (!host.requireEsp())
      return false;
    if (!host.draftDirty())
      return true;
    if(host.mini.pendingChanges() || host.mini.syncing()){host.toast("Дочекайтеся синхронізації");return false;}
    if (!host.validRules()) {
      if (host.settingsSection != 0) {
        host.settingsSection = 0;
        host.build();
        host.validRules();
      }
      host.toast("Виправте позначені поля");
      return false;
    }
    boolean logicChanged = host.dFalseBlock != host.game.falseStartBlock || host.dFalsePoint != host.game.falseStartPoint || host.dFalsePenalty != host.game.falseStartPenalty || host.dAuto != host.game.autoAdvance || host.dWait != host.game.waitSeconds || host.dAttempts != host.game.attemptLimit || host.dWrongMode != host.game.wrongMode || host.dTimeout != host.game.timeoutMode || host.dQuestions != host.game.maxQuestions || host.dTarget != host.game.targetScore || host.dSeconds != host.game.seconds || host.dPoints != host.game.points || host.dWrong != host.game.wrongPenalty || host.dQueue != host.game.useQueue;
    if (logicChanged && !host.editable()) {
      host.toast("Завершіть раунд перед зміною правил");
      return false;
    }
    host.game.checkpoint(host.now(), "Правила гри");
    host.game.falseStartBlock = host.dFalseBlock;
    host.game.falseStartPoint = host.dFalsePoint;
    host.game.falseStartPenalty = host.dFalsePenalty;
    host.game.autoAdvance = host.dAuto;
    host.game.waitSeconds = host.dWait;
    host.game.attemptLimit = host.dAttempts;
    host.game.wrongMode = host.dWrongMode;
    host.game.timeoutMode = host.dTimeout;
    host.game.maxQuestions = host.dQuestions;
    host.game.targetScore = host.dTarget;
    host.game.seconds = host.dSeconds;
    host.game.points = host.dPoints;
    host.game.wrongPenalty = host.dWrong;
    host.game.useQueue = host.dQueue;
    host.game.brightness = 100;
    host.game.sound = host.dSound;
    host.game.penalty = false;
    host.game.log("Правила гри оновлено");
    if (!host.save(true))
      return false;
    if (host.localMode) {
      if (!host.getSharedPreferences("rehearsal", host.MODE_PRIVATE).edit().putString("userRules", GameStateJournal.rules(host.game)).putBoolean("userRulesPending", false).commit()) {
        host.toast("Не вдалося зберегти тренування"); return false;
      }
    } else {
      host.getSharedPreferences("demo", host.MODE_PRIVATE).edit().remove("userRulesPending").remove("userRules").apply();
    }
    host.loadDraft();
    host.sendControllerSettings();
    return true;
  }
}
