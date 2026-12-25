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
  // Disclosure is navigation state, not a device setting or a saved preference.
  private boolean technicalOpen;
  private LinearLayout technicalRows;
  private TextView technicalToggle;

  SettingsScreen(MainActivity host) {
    this.host = host;
  }

  /** Rules and devices are separate bottom tabs now; only the page padding remains here. */
  void settingsTabs() {
    host.body.setPadding(0,host.dp(12),0,host.dp(16));
  }

  private void settingsCard(LinearLayout card) {
    host.body.addView(card);
    host.gap(host.body, 10);
  }

  void indicatorOptions() { new IndicatorSettingsEditor(host).show(); }

  void ledOptions() {
    host.ledOptions(false);
  }

  void ledOptions(boolean outputFirst){if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}new EffectEditor(host,false).show();}

  private String baseText="";
  private Game baseGame;
  /** The classic rules the fields start from. While a scenario runs the lamp
   * reports the scenario's own numbers (no classic points at all); the rules it
   * will restore afterwards are the last classic ones this phone read from it. */
  private Game rulesBase() {
    if (host.localMode || host.game.points > 0) return host.game;
    String text = ControllerRulesDraft.remembered(host);
    if (baseGame == null || !text.equals(baseText)) {
      baseText = text; baseGame = new Game(); GameStateJournal.readRules(baseGame, text);
    }
    return baseGame;
  }

  void loadDraft() {
    final Game base = rulesBase();
    host.dFalseBlock = base.falseStartBlock;
    host.dFalsePoint = base.falseStartPoint;
    host.dFalsePenalty = base.falseStartPenalty;
    host.dAuto = base.autoAdvance;
    host.dWait = base.waitSeconds;
    host.dAttempts = base.attemptLimit;
    host.dWrongMode = base.wrongMode;
    host.dTimeout = base.timeoutMode;
    host.dQuestions = base.maxQuestions;
    host.dTarget = base.targetScore;
    host.dSeconds = base.seconds;
    host.dPoints = base.points;
    host.dWrong = base.wrongPenalty;
    host.dBrightness = base.brightness;
    host.dQueue = base.useQueue;
    host.dSound = base.sound;
    SharedPreferences pr = host.getSharedPreferences(host.localMode?"rehearsal":"demo", host.MODE_PRIVATE);
    if ((host.localMode && pr.getBoolean("userRulesPending", false)) || ControllerRulesDraft.pending(host))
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
    ControllerRulesDraft.shown(host, draft());
  }

  boolean draftDirty() {
    final Game base = rulesBase();
    return host.draftLoaded && (host.dFalseBlock != base.falseStartBlock || host.dFalsePoint != base.falseStartPoint || host.dFalsePenalty != base.falseStartPenalty || host.dAuto != base.autoAdvance || host.dWait != base.waitSeconds || host.dAttempts != base.attemptLimit || host.dWrongMode != base.wrongMode || host.dTimeout != base.timeoutMode || host.dQuestions != base.maxQuestions || host.dTarget != base.targetScore || host.dSeconds != base.seconds || host.dPoints != base.points || host.dWrong != base.wrongPenalty || host.dQueue != base.useQueue || host.dSound != base.sound);
  }

  private long nextRules;
  /** Rules saved during a question or a game go to the lamp as soon as it is free. */
  void sendSavedRules() {
    if (!ControllerRulesDraft.mayApply(host) || host.now() < nextRules) return;
    // Fields that are being typed right now are newer than the saved wish.
    if (host.page == 2 && host.draftLoaded && !ControllerRulesDraft.unchanged(draft())) return;
    nextRules = host.now() + 5000;
    loadDraft();
    if (host.draftDirty()) applyRules(); else ControllerRulesDraft.discard(host);
  }

  boolean savedForLater() {
    return ControllerRulesDraft.deferred(host) && ControllerRulesDraft.unchanged(draft());
  }

  /** When a lamp that is busy with a game takes the saved rules. */
  private String laterText() {
    return host.gameHub.scenario() ? "Правила запрацюють одразу після цієї гри." : "Правила запрацюють одразу після цього питання.";
  }

  void draftStatus() {
    if (host.rulesSave != null) {
      boolean dirty = host.draftDirty();
      host.rulesSave.setVisibility(dirty || host.mini.pendingChanges() || host.mini.syncing() ? View.VISIBLE : View.GONE);
      boolean live=!host.localMode && host.mini.connected() && !host.gameHub.blocked();
      boolean saved=dirty && savedForLater();
      boolean canSave=dirty && !saved && (host.editable() || live) && !host.mini.pendingChanges() && !host.mini.syncing();
      host.rulesSave.setEnabled(canSave);
      if (host.saveHint != null) host.saveHint.setVisibility(dirty || host.mini.pendingChanges() || host.mini.syncing() ? View.VISIBLE : View.GONE);
      host.rulesSave.setAlpha(canSave ? 1 : .65f);
      if (host.saveHint != null)
        host.put(host.saveHint, dirty ? (ControllerRulesDraft.pending(host) ? "Чернетка на телефоні · ще не підтверджено лампою" : "Є незбережені зміни") : host.mini.connected() ? "Налаштування лампи" : host.localMode ? "Окремий тест на телефоні" : "Підключіть лампу для запису налаштувань");
      if(host.saveHint!=null && dirty && !host.editable()) host.put(host.saveHint,!live?"Підключіть лампу, щоб зберегти правила":saved?"Збережено. "+laterText():laterText());
      if(host.saveHint!=null && (host.mini.pendingChanges() || host.mini.syncing())) host.put(host.saveHint,"Очікуємо підтвердження лампи");
      host.put(host.rulesSave,host.mini.pendingChanges() || host.mini.syncing() ? "Зберігаємо…" : saved ? "Збережено" : dirty ? "Зберегти зміни" : host.mini.connected() ? "Налаштування актуальні" : "Змін немає");
    }
  }

  void numberField(LinearLayout panel, String label, String note, int initial, final int key, boolean enabled) {
    final boolean inline = !host.compact() && host.getResources().getConfiguration().screenWidthDp >= 400;
    LinearLayout field = inline ? host.row() : host.col();
    field.setPadding(0, host.dp(6), 0, host.dp(8));
    if (inline) field.setGravity(Gravity.CENTER_VERTICAL);
    LinearLayout copy = host.col();
    TextView caption = host.text(label, 15, host.INK);
    host.bold(caption);
    copy.addView(caption);
    TextView noteView = host.text(note, 12, host.MUTED);
    copy.addView(noteView);
    LinearLayout controls = host.row();
    controls.setGravity(Gravity.CENTER_VERTICAL);
    final EditText input = new EditText(host);
    host.ruleInputs[key] = input;
    input.setTextColor(host.ACC);
    input.setTextSize(20);
    input.setGravity(Gravity.CENTER);
    input.setSingleLine();
    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    input.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(4) });
    input.setText(String.valueOf(initial));
    input.setSelectAllOnFocus(true);
    input.setContentDescription(label);
    input.setEnabled(enabled);
    input.setAlpha(enabled ? 1 : .6f);
    input.setMinimumHeight(host.dp(48));
    input.setPadding(host.dp(6), host.dp(8), host.dp(6), host.dp(8));
    TextView minus = stepButton("−", label, input, key, -1, enabled);
    TextView plus = stepButton("+", label, input, key, 1, enabled);
    controls.addView(minus, new LinearLayout.LayoutParams(host.dp(52), -2));
    LinearLayout.LayoutParams valueLayout = inline ? new LinearLayout.LayoutParams(host.dp(68), -2) : new LinearLayout.LayoutParams(0, -2, 1);
    valueLayout.setMargins(host.dp(6),0,host.dp(6),0);
    controls.addView(input, valueLayout);
    controls.addView(plus, new LinearLayout.LayoutParams(host.dp(52), -2));
    if (inline) {
      field.addView(copy, new LinearLayout.LayoutParams(0, -2, 1));
      LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-2, -2);
      cl.leftMargin = host.dp(10);
      field.addView(controls, cl);
    } else {
      field.addView(copy);
      host.gap(field, 6);
      field.addView(controls);
    }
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
    TextView button = host.button(symbol, host.SOFT, host.INK, new View.OnClickListener() {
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
    button.setTextSize(20);
    button.setPadding(0, 0, 0, 0);
    button.setMinHeight(host.dp(52));
    return button;
  }

  private LinearLayout ruleBlock(String number, String title, String description) {
    LinearLayout card = host.card();
    LinearLayout top = host.row();
    TextView badge = host.uiWidgets.cookie(number, 12, UiPalette.IRIS, UiPalette.ON_IRIS);
    LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(host.dp(34), host.dp(34));
    bp.rightMargin = host.dp(12);
    top.addView(badge, bp);
    TextView heading = host.text(title, 18, host.INK);
    heading.setTypeface(UiType.display(host));heading.setTextSize(16);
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
      lp.rightMargin = host.dp(seconds == 60 ? 0 : 3);
      presets.addView(preset, lp);
    }
    EditText secondsInput=host.ruleInputs[0];
    Runnable refresh=()->{
      String value=secondsInput.getText().toString();
      for(int i=0;i<presets.getChildCount();i++){
        TextView item=(TextView)presets.getChildAt(i);
        boolean selected=value.equals(String.valueOf(15*(i+1)));
        item.setSelected(selected);
        host.uiWidgets.connected(item,i,presets.getChildCount(),selected,selected?host.ACC:UiPalette.SOFT,selected?host.ON_ACC:host.INK);
      }
    };
    secondsInput.addTextChangedListener(new android.text.TextWatcher(){
      public void onTextChanged(CharSequence s,int start,int before,int count){}
      public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      public void afterTextChanged(android.text.Editable value){refresh.run();}
    });
    refresh.run();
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
    // With a lamp the fields are never locked: rules saved during a game wait for its end.
    boolean now = host.editable(), can = now || !host.localMode && host.mini.connected() && !host.gameHub.blocked();
    host.rulesEditable = now;
    host.settingsTabs();
    if (host.settingsSection == 1) { deviceView(); return; }

    if (!host.mini.connected() && !host.localMode) { savedRules(); return; }

    LinearLayout overview = host.card();
    overview.setBackground(new ArenaPanel(host,host.ACC,20,false,false));
    host.heading(overview, "Правила класичної гри", now ? "" : can ? "Змінюйте зараз. "+laterText() : "Зміни доступні між питаннями.");
    if(!now)settingsCard(overview);
    LinearLayout shortcuts=host.col();
    host.body.addView(shortcuts);
    LinearLayout timing = ruleBlock("1", "Час", "Правила гри з питаннями задаються у файлі гри.");
    host.numberField(timing, "Очікування кнопки, с", "0 — чекати без обмеження", host.dWait, 6, can);
    host.numberField(timing, "Час на відповідь, с", "Від 5 до 300 секунд", host.dSeconds, 0, can);
    timePresets(timing, can);
    host.gap(timing,8);
    if (host.localMode) {
      timing.addView(host.text("Коли час відповіді вийшов",14,host.INK));
      modeField(timing,new String[]{"Рішення приймає ведучий","Зарахувати неправильну відповідь","Завершити питання без відповіді"},host.dTimeout,1,can);
    } else timing.addView(host.text("Коли час відповіді вийде, рішення приймає ведучий.",13,host.MUTED));
    settingsCard(timing);
    LinearLayout scoring = ruleBlock("2", "Спроби та бали", "");
    host.numberField(scoring, "Спроб на питання", "0 — без обмежень", host.dAttempts, 1, can);
    host.numberField(scoring, "Балів за відповідь", "Від 1 до 20 балів", host.dPoints, 2, can);
    host.numberField(scoring, "Штраф за неправильну відповідь", "0 — без штрафу; максимум 20 балів", host.dWrong, 3, can);
    scoring.addView(host.text("Після неправильної відповіді",14,host.INK));
    modeField(scoring,new String[]{"Дозволити наступну спробу","Завершити питання після помилки"},host.dWrongMode,0,can);
    Switch queue = new Switch(host);
    queue.setText("Черга відповідей");
    queue.setChecked(host.dQueue);
    queue.setEnabled(can);
    queue.setAlpha(can ? 1 : .5f);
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
    scoring.addView(host.text("Якщо дозволені наступні спроби, черга передає відповідь наступній допущеній команді. Без черги команди натискають знову.", 12, host.MUTED));
    settingsCard(scoring);
    LinearLayout rules = ruleBlock("3", "Фальстарт", "");
    CheckBox fsBlock = new CheckBox(host);
    fsBlock.setText("Пропуск питання за фальстарт");
    fsBlock.setTextColor(host.INK);
    fsBlock.setMinHeight(host.dp(48));
    fsBlock.setChecked(host.dFalseBlock);
    fsBlock.setEnabled(can);
    fsBlock.setAlpha(can ? 1 : .5f);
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
    fsPoint.setAlpha(can ? 1 : .5f);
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

    LinearLayout completion=ruleBlock("4","Перехід і підсумки","");
    host.numberField(completion,"Питань у грі","0 — без обмеження; максимум 500",host.dQuestions,4,can);
    host.numberField(completion,"Балів для перемоги","0 — без цілі; максимум 9999",host.dTarget,5,can);
    Switch automatic=new Switch(host); automatic.setText("Автоматично до наступного питання");
    automatic.setChecked(host.dAuto); automatic.setEnabled(can); automatic.setAlpha(can?1:.5f); automatic.setTextColor(host.INK); automatic.setMinHeight(host.dp(48));
    automatic.setOnCheckedChangeListener((button,on)->{host.dAuto=on;host.draftStatus();}); completion.addView(automatic);
    completion.addView(host.text("Після завершення питання перейти до читання наступного. Прийом кнопок усе одно відкриває ведучий. Ліміт питань або цільовий рахунок завершує гру.",12,host.MUTED));
    settingsCard(completion);
    View[] targets={timing,scoring,rules,completion};
    String[] labels={"Час","Бали","Старт","Фініш"};
    String[] names={"Час","Спроби та бали","Фальстарт","Перехід і підсумки"};
    int columns=host.compact()||host.getResources().getConfiguration().fontScale>1.12f?2:4;
    LinearLayout strip=null;
    for(int i=0;i<4;i++){
      if(i%columns==0){strip=host.row();shortcuts.addView(strip);host.gap(shortcuts,8);}
      View section=targets[i];
      TextView jump=host.button(labels[i],UiPalette.VIOLET,UiPalette.INK,v->{
        int y=section.getTop()-host.body.getPaddingTop();
        if(Motion.enabled(host))host.mainScroll.smoothScrollTo(0,y);else host.mainScroll.scrollTo(0,y);
        section.sendAccessibilityEvent(android.view.accessibility.AccessibilityEvent.TYPE_VIEW_FOCUSED);
      });
      jump.setContentDescription("Перейти до розділу «"+names[i]+"»");
      jump.setPadding(host.dp(3),host.dp(6),host.dp(3),host.dp(6));
      jump.setMinHeight(host.dp(48));
      LinearLayout.LayoutParams cell=new LinearLayout.LayoutParams(0,-2,1);
      if(i%columns!=0)cell.leftMargin=host.dp(3);
      host.uiWidgets.connected(jump,i%columns,columns,false,UiPalette.VIOLET,0xffe3dcff);
      strip.addView(jump,cell);
    }
    if (host.settingsSection == 0) {
      host.saveHint = host.text("", 12, host.MUTED);
      host.saveHint.setGravity(Gravity.CENTER);
      host.rulesSave = host.button("Зберегти", host.ACC, host.ON_ACC, new View.OnClickListener() {

        public void onClick(View v) {
          if (host.applyRules()){
            host.build();
            if(host.localMode)host.messages.done("Правила збережено на телефоні");
          }
        }
      });
      host.draftStatus();
    }
  }

  /** Without a lamp nothing can be saved, so the rules are shown to read, not as dead controls. */
  private void savedRules(){
    LinearLayout overview=host.card();
    host.heading(overview,"Правила класичної гри",host.draftDirty()&&!ControllerRulesDraft.pending(host)
        ? "Є незбережені зміни. Підключіть лампу, щоб зберегти їх."
        : ControllerRulesDraft.pending(host)
        ? "Чернетка на телефоні, лампа її ще не підтвердила. Щоб змінити правила, підключіть лампу."
        : "Останні відомі правила. Щоб змінити їх, підключіть лампу.");
    overview.addView(host.connectButton());
    settingsCard(overview);
    LinearLayout timing=ruleBlock("1","Час","");
    ruleValue(timing,"Очікування кнопки",host.dWait==0?"Без обмеження":host.dWait+" с");
    ruleValue(timing,"Час на відповідь",host.dSeconds+" с");
    settingsCard(timing);
    LinearLayout scoring=ruleBlock("2","Спроби та бали","");
    ruleValue(scoring,"Спроб на питання",host.dAttempts==0?"Без обмежень":String.valueOf(host.dAttempts));
    ruleValue(scoring,"Балів за відповідь",String.valueOf(host.dPoints));
    ruleValue(scoring,"Штраф за неправильну",host.dWrong==0?"Немає":"−"+host.dWrong);
    ruleValue(scoring,"Після неправильної",host.dWrongMode==0?"Наступна спроба":"Кінець питання");
    ruleValue(scoring,"Черга відповідей",host.dQueue?"Так":"Ні");
    settingsCard(scoring);
    LinearLayout early=ruleBlock("3","Фальстарт","");
    ruleValue(early,"Пропуск питання",host.dFalseBlock?"Так":"Ні");
    ruleValue(early,"Штраф",host.dFalsePoint?"−"+host.dFalsePenalty:"Немає");
    settingsCard(early);
    LinearLayout completion=ruleBlock("4","Перехід і підсумки","");
    ruleValue(completion,"Питань у грі",host.dQuestions==0?"Без обмеження":String.valueOf(host.dQuestions));
    ruleValue(completion,"Балів для перемоги",host.dTarget==0?"Без цілі":String.valueOf(host.dTarget));
    ruleValue(completion,"Автоматично далі",host.dAuto?"Так":"Ні");
    settingsCard(completion);
  }

  private void ruleValue(LinearLayout card,String label,String value){
    LinearLayout row=host.row();
    row.setPadding(0,host.dp(6),0,host.dp(6));
    row.addView(host.text(label,15,host.MUTED),new LinearLayout.LayoutParams(0,-2,1));
    TextView result=host.text(value,15,host.INK);host.bold(result);result.setGravity(Gravity.END);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);lp.leftMargin=host.dp(12);
    row.addView(result,lp);
    if(Build.VERSION.SDK_INT>=28)row.setScreenReaderFocusable(true);
    card.addView(row);
  }

  private void quickTools(Entry... entries){
    TextView heading=host.text("Швидкий доступ",16,host.INK);
    heading.setTypeface(UiType.display(host));
    host.body.addView(heading);host.gap(host.body,10);
    android.content.res.Configuration cfg=host.getResources().getConfiguration();
    int count=cfg.screenWidthDp>=720&&cfg.fontScale<=1.2f?4:
        cfg.screenWidthDp<350||cfg.fontScale>1.28f?1:2;
    LinearLayout line=null;
    for(int i=0;i<entries.length;i++){
      Entry item=entries[i];
      if(i%count==0){line=host.row();host.body.addView(line);host.gap(host.body,10);}
      int ink=i==0?UiPalette.ON_IRIS:host.INK;
      int color=i==0?ink:i==3?host.ACC:UiPalette.IRIS;
      int fill=i==0?UiPalette.IRIS:i==3?UiPalette.ACC_SOFT:host.WHITE;
      LinearLayout tile=count==1?host.row():host.col();
      tile.setPadding(host.dp(14),host.dp(14),host.dp(14),host.dp(14));
      tile.setBackground(host.uiWidgets.surface(fill,28,14));
      UiWidgets.interactive(tile,v->item.open.run());
      tile.setContentDescription(item.title+". "+item.hint);
      View seat=host.uiWidgets.iconSeat(item.icon,color,i==0?0x2419162b:StageTheme.alpha(color,38),44,24);
      TextView title=host.text(item.title,15,ink);host.bold(title);
      if(count==1){
        tile.addView(seat,new LinearLayout.LayoutParams(host.dp(44),host.dp(44)));
        title.setPadding(host.dp(12),0,host.dp(8),0);
        tile.addView(title,new LinearLayout.LayoutParams(0,-2,1));
      }else{
        tile.addView(seat,new LinearLayout.LayoutParams(host.dp(44),host.dp(44)));
        host.gap(tile,14);title.setGravity(Gravity.BOTTOM);tile.addView(title,new LinearLayout.LayoutParams(-1,-2,1));
        title.setMinLines(2);
      }
      LinearLayout.LayoutParams rule=new LinearLayout.LayoutParams(0,-1,1);
      if(i%count!=0)rule.leftMargin=host.dp(8);
      line.addView(tile,rule);
    }
    host.gap(host.body,8);
  }

  void deviceView() {
    boolean linked=host.mini.connected();
    LinearLayout summary=host.row();
    summary.setPadding(host.dp(14),host.dp(10),host.dp(10),host.dp(10));
    summary.setBackground(host.shape(host.WHITE,26,0));
    summary.addView(new ProductIcon(host,20,linked?UiPalette.SUCCESS:host.MUTED),
        new LinearLayout.LayoutParams(host.dp(32),host.dp(32)));
    LinearLayout copy=host.col();
    TextView name=host.text(linked?"Лампа на зв’язку":"Лампу не підключено",15,host.INK);host.bold(name);copy.addView(name);
    if(linked)copy.addView(host.text("Версія ПЗ "+SoftwareUpdateScreen.installedVersion(host.mini.firmwareVersion),13,UiPalette.SUCCESS));
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=host.dp(12);summary.addView(copy,cp);
    TextView action=linked?host.button("Керувати підключенням",host.SOFT,host.INK,v->host.miniOptions())
      : host.connectButton();
    host.body.addView(summary);
    if(host.compact()||linked||host.getResources().getConfiguration().fontScale>1.1f){
      host.gap(host.body,3);host.body.addView(action);
      // The state and its action read as one connected group.
      float big=host.dp(26),small=host.dp(5);
      summary.setBackground(new MorphShape(host.WHITE,host.WHITE,new float[]{big,big,small,small},big,0,0,1));
      action.setTag(null);
      action.setBackground(host.uiWidgets.joined(linked?host.SOFT:host.ACC,small,big));
    }else{
      action.setPadding(host.dp(8),host.dp(6),host.dp(8),host.dp(6));
      summary.addView(action,new LinearLayout.LayoutParams(0,-2,1.12f));
    }
    host.gap(host.body,20);
    if(!linked&&!host.localMode){offlineTools();return;}
    quickTools(
      new Entry(6,"Пульт ведучого на телефоні","Відкрити кнопки, оцінити відповідь, змінити бали",()->{if(host.remote.remembered())host.remote.show();else openTool(6,"Пульт ведучого на телефоні","Керуйте грою з телефона, коли лампа підключена.",host.remote::show);}),
      linked(22,"Гра на ноутбуці","Адреси пульта й екрана залу. Тему оберіть у налаштуваннях сайту.",host.arenaScreen::show),
      linked(7,"Кнопки команд і ведучого","Додати кнопки, перевірити заряд і ролі",host.wirelessScreen::show),
      new Entry(14,"Оновлення","Версії застосунку, лампи й кнопок",()->SoftwareUpdateScreen.show(host)));
    deviceGroup("Світло й звук",
      linked(10,"Світло гри","Виберіть ефект, яскравість і колір для кожної події",()->host.ledOptions(true)),
      linked(12,"Звуки","Увімкніть звук або змініть гучність файлів",()->host.soundUi.show()));
    if(host.mini.connected()){wifiCard();host.gap(host.body,18);}
    deviceGroup("Історія та обслуговування",
      new Entry(3,"Історія гри","Події та рахунок",()->host.selectPage(3)),
      new Entry(16,"PIN лампи через USB","Переглянути або змінити код доступу",null),
      new Entry(ProductIcon.TRASH,"Скинути лампу","Заводські налаштування · видалить усі дані лампи",()->FactoryResetScreen.show(host)));
    technicalSection();
  }

  /** Only what works without a lamp is a button; the rest is named once, next to «Підключити лампу». */
  private void offlineTools(){
    LinearLayout later=host.card();
    host.heading(later,"Після підключення лампи","");
    String[] names={"Пульт ведучого на телефоні","Гра на ноутбуці","Кнопки команд і ведучого","Світло гри та звуки","Wi‑Fi лампи","Скидання лампи"};
    int[] icons={6,22,7,10,20,ProductIcon.TRASH};
    boolean remote=host.remote.remembered();
    for(int i=remote?1:0;i<names.length;i++){
      LinearLayout row=host.row();row.setPadding(0,host.dp(6),0,host.dp(6));
      row.addView(new ProductIcon(host,icons[i],UiPalette.FAINT),new LinearLayout.LayoutParams(host.dp(20),host.dp(20)));
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.leftMargin=host.dp(12);
      row.addView(host.text(names[i],14,host.MUTED),lp);later.addView(row);
    }
    java.util.ArrayList<Entry> ready=new java.util.ArrayList<>();
    if(remote)ready.add(new Entry(6,"Пульт ведучого на телефоні","Відкрити через Wi‑Fi",host.remote::show));
    ready.add(new Entry(14,"Оновлення","Версії застосунку, лампи й кнопок",()->SoftwareUpdateScreen.show(host)));
    ready.add(new Entry(3,"Історія гри","Події та рахунок",()->host.selectPage(3)));
    ready.add(new Entry(16,"PIN лампи через USB","Переглянути або змінити код доступу",null));
    if(FactoryResetScreen.hasReceipt(host))ready.add(new Entry(ProductIcon.TRASH,"Скинути лампу","Стан незавершеного скидання",()->FactoryResetScreen.show(host)));
    deviceGroup("Доступно без лампи",ready.toArray(new Entry[0]));
    host.body.addView(later);host.gap(host.body,10);
    technicalSection();
  }

  private void technicalSection(){
    // Rarely used, technical settings stay available but out of the everyday path.
    technicalToggle=host.textAction("",v->{
      technicalOpen=!technicalOpen;
      // Opening: the page takes its full height at once, or the scroll below would stop short of it.
      Motion.reshape(technicalOpen?technicalRows:host.body);renderTechnical();
      if(technicalOpen)revealTechnical();
    });
    technicalToggle.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
    host.body.addView(technicalToggle);
    technicalRows=host.col();
    host.body.addView(technicalRows,new LinearLayout.LayoutParams(-1,-2));
    renderTechnical();
  }

  /** Opened rows appear below the fold: bring them into view instead of leaving the host to look. */
  private void revealTechnical(){
    final LinearLayout rows=technicalRows;final ScrollView scroll=host.mainScroll;
    scroll.post(()->{
      if(rows!=technicalRows||scroll!=host.mainScroll||!technicalOpen)return;
      if(Motion.enabled(host))scroll.smoothScrollTo(0,host.body.getHeight());else scroll.scrollTo(0,host.body.getHeight());
    });
  }

  void closeTechnicalSettings(){
    technicalOpen=false;
    if(technicalRows!=null)renderTechnical();
  }

  private void renderTechnical(){
    technicalToggle.setText(technicalOpen?"Сховати технічні налаштування":"Технічні налаштування");
    if(Build.VERSION.SDK_INT>=30)technicalToggle.setStateDescription(technicalOpen?"Розгорнуто":"Згорнуто");
    technicalRows.removeAllViews();
    technicalRows.setVisibility(technicalOpen?View.VISIBLE:View.GONE);
    Entry log=new Entry(18,"Діагностика","Журнал для підтримки",this::showDebug);
    if(technicalOpen&&!host.mini.connected()&&!host.localMode)deviceGroup(technicalRows,null,log);
    else if(technicalOpen)deviceGroup(technicalRows,null,
      linked(11,"Індикатори команд","Світлодіоди біля команд",host::indicatorOptions),
      linked(13,"MagicQ / Art‑Net","Світлові пульти в залі",host.artNetScreen::show),
      log);
  }

  /** Check the connection at tap time, including after a disconnect. */
  private Entry linked(int icon,String title,String hint,Runnable open) {
    return new Entry(icon,title,hint,()->openTool(icon,title,hint,open));
  }

  private AlertDialog connectionPrompt;
  void openTool(int icon,String title,String hint,Runnable open){
    if(!host.foreground||host.destroyed||!host.ownsSession())return;
    if(host.localMode){host.messages.info("Цей розділ доступний у грі з лампою");return;}
    if(host.mini.connected()){host.withLamp(open);return;}
    if(connectionPrompt!=null&&connectionPrompt.isShowing())return;
    LinearLayout box=host.col();
    LinearLayout card=host.col();
    card.setBackground(host.shape(UiPalette.VIOLET,22,0));
    card.setPadding(host.dp(16),host.dp(14),host.dp(16),host.dp(14));
    LinearLayout row=host.row();
    row.addView(new ProductIcon(host,icon,UiPalette.IRIS),new LinearLayout.LayoutParams(host.dp(28),host.dp(28)));
    TextView goal=host.text(title,16,host.INK);host.bold(goal);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=host.dp(12);row.addView(goal,cp);
    card.addView(row);host.gap(card,8);card.addView(host.text(hint,14,host.MUTED));
    box.addView(card);host.gap(box,14);
    box.addView(host.text("Увімкніть лампу поруч із телефоном. Після підключення цей розділ відкриється автоматично.",15,host.INK));
    host.gap(box,12);
    final int source=host.page;
    final LinearLayout origin=host.body;
    TextView connect=host.button(host.mini.active()?"До підключення":"Підключити лампу",host.ACC,host.ON_ACC,v->{
      if(connectionPrompt==null||!connectionPrompt.isShowing()||!v.isEnabled())return;
      v.setEnabled(false);
      connectionPrompt.dismiss();
      if(host.page!=source||host.destroyed||!host.foreground||!host.ownsSession()||host.localMode){
        host.toast("Екран змінився. Відкрийте розділ знову");return;
      }
      if(origin!=host.body&&!host.mini.connected()){host.toast("Стан лампи змінився. Відкрийте розділ знову");return;}
      host.withLamp(title,open);
    });
    box.addView(connect);
    ProductScrollView scroll=new ProductScrollView(host);scroll.addView(box);
    connectionPrompt=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Потрібна лампа")
        .setView(scroll).setNegativeButton("Скасувати",null).show();
    connectionPrompt.setOnDismissListener(d->{if(connectionPrompt==d)connectionPrompt=null;});
  }

  private static final class Entry {
    final int icon;
    final String title, hint;
    final Runnable open;
    Entry(int icon,String title,String hint,Runnable open) {
      this.icon=icon; this.title=title; this.hint=hint; this.open=open;
    }
  }

  /** Wi‑Fi is optional for a phone-only game but needed for the computer console and the hall screen. */
  private void wifiCard(){
    LampNetwork net=host.mini.lampNetwork;
    boolean linked=host.mini.connected();
    if(!linked)return;
    boolean online=linked&&!net.address.isEmpty();
    boolean saved=linked&&net.known&&net.configured;
    LinearLayout card=host.card();
    if(!online&&linked)card.setBackground(host.shape(UiPalette.ACC_SOFT,24,0));
    LinearLayout line=host.row();
    line.addView(new WifiArt.Glyph(host,online?UiPalette.SUCCESS:linked?host.ACC:host.MUTED),new LinearLayout.LayoutParams(host.dp(34),host.dp(34)));
    LinearLayout copy=host.col();
    TextView title=host.text("Wi‑Fi лампи",17,host.INK);host.bold(title);copy.addView(title);
    host.gap(copy,3);
    String note=!linked?"Спершу підключіть лампу. Потім її можна під’єднати до Wi‑Fi."
        :online?"Підключено · "+net.address
        :!net.known?"Перевіряємо стан мережі…"
        :saved?"Мережу збережено, але лампа зараз поза нею."
        :"Не підключено. Бажано під’єднати: так працюють пульт на комп’ютері й екран залу.";
    TextView state=host.text(note,14,online?UiPalette.SUCCESS:host.MUTED);copy.addView(state);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(0,-2,1);cp.leftMargin=host.dp(14);line.addView(copy,cp);
    card.addView(line);
    if(linked){
      host.gap(card,14);
      card.addView(online
        ? host.button("Керувати Wi‑Fi",host.SOFT,host.ACC,v->host.wifiScreen.show())
        : host.button(saved?"Відновити підключення":"Підключити до Wi‑Fi",host.ACC,host.ON_ACC,v->host.wifiScreen.show()));
    }
    card.setClickable(true);card.setFocusable(true);
    card.setContentDescription("Wi‑Fi лампи. "+note);
    card.setOnClickListener(v->host.wifiScreen.show());
    host.body.addView(card);
  }

  private void deviceGroup(String title, Entry... rows){deviceGroup(host.body,title,rows);}
  private void deviceGroup(LinearLayout parent,String title, Entry... rows){
    if(title!=null){
      TextView groupTitle=host.text(title,13,host.MUTED);host.bold(groupTitle);groupTitle.setLetterSpacing(.07f);groupTitle.setAllCaps(true);groupTitle.setTextSize(11);
      groupTitle.setPadding(host.dp(4),0,0,host.dp(8));parent.addView(groupTitle);
    }
    LinearLayout card=host.col();
    for(Entry row:rows)
      host.actionRow(card,row.icon,row.title,row.hint,v->{
        if(row.open==null)UsbPinPanel.toggle(host,v);else row.open.run();
      });
    host.uiWidgets.segments(card,host.WHITE);
    parent.addView(card);host.gap(parent,18);
  }

  void showDebug(){
    android.widget.ScrollView scroll=new android.widget.ScrollView(host);TextView log=host.text(host.mini.diagnostics(),11,host.INK);log.setTypeface(android.graphics.Typeface.MONOSPACE);log.setTextIsSelectable(true);log.setPadding(host.dp(12),host.dp(10),host.dp(12),host.dp(10));scroll.addView(log);
    android.app.AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Діагностика").setView(scroll).setNegativeButton("Закрити",null).setNeutralButton("Зчитати лампу",null).setPositiveButton("Копіювати",(dialog,w)->{android.content.ClipboardManager c=(android.content.ClipboardManager)host.getSystemService(android.content.Context.CLIPBOARD_SERVICE);if(c!=null){c.setPrimaryClip(android.content.ClipData.newPlainText("BrainRing debug",host.mini.diagnostics()));host.toast("Діагностику скопійовано");}}).show();
    if(host.mini.diagnosticRequested){d.getButton(-3).setEnabled(false);host.handler.post(new Runnable(){public void run(){if(!d.isShowing())return;if(host.mini.diagnosticRequested){host.handler.postDelayed(this,500);return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(true);}});}
    d.getButton(-3).setOnClickListener(v->{if(!host.mini.collectDiagnostic()){host.toast("Потрібна підключена лампа з BRD1 та MTU ≥ 247");return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(false);host.handler.post(new Runnable(){public void run(){if(!d.isShowing())return;if(host.mini.diagnosticRequested){host.handler.postDelayed(this,500);return;}log.setText(host.mini.diagnostics());d.getButton(-3).setEnabled(true);}});});
  }
  boolean validRules() {
    int[] values = { host.dSeconds, host.dAttempts, host.dPoints, host.dWrong, host.dQuestions, host.dTarget, host.dWait, host.dFalsePenalty }, minimum = { 5, 0, 1, 0, 0, 0, 0, 1 }, maximum = { 300, 255, 20, 20, 500, 9999, 120, 20 };
    boolean valid = true;
    EditText first=null;
    for (int i : new int[]{6,0,1,2,3,7,4,5}) {
      boolean ok = values[i] >= minimum[i] && values[i] <= maximum[i];
      if (host.ruleInputs[i] != null)
        host.ruleInputs[i].setError(ok ? null : "Від " + minimum[i] + " до " + maximum[i]);
      if (!ok) {
        valid = false;
        if(first==null&&host.ruleInputs[i]!=null&&host.ruleInputs[i].isShown())first=host.ruleInputs[i];
      }
    }
    if(first!=null){
      final EditText field=first;
      field.requestFocus();field.selectAll();
      field.post(()->{
        if(!field.isShown()||host.destroyed||field.getError()==null)return;
        Rect rect=new Rect();field.getDrawingRect(rect);
        host.body.offsetDescendantRectToMyCoords(field,rect);
        host.mainScroll.scrollTo(0,Math.max(0,rect.top-host.body.getPaddingTop()-host.dp(74)));
      });
    }
    return valid && host.dWrongMode>=0 && host.dWrongMode<=1 && host.dTimeout>=0 && host.dTimeout<=2;
  }

  Game draft() {
    final Game next = host.game.detachedCopy();
    next.checkpoint(host.now(), "Правила гри");
    next.falseStartBlock = host.dFalseBlock;
    next.falseStartPoint = host.dFalsePoint;
    next.falseStartPenalty = host.dFalsePenalty;
    next.autoAdvance = host.dAuto;
    next.waitSeconds = host.dWait;
    next.attemptLimit = host.dAttempts;
    next.wrongMode = host.dWrongMode;
    next.timeoutMode = host.dTimeout;
    next.maxQuestions = host.dQuestions;
    next.targetScore = host.dTarget;
    next.seconds = host.dSeconds;
    next.points = host.dPoints;
    next.wrongPenalty = host.dWrong;
    next.useQueue = host.dQueue;
    next.brightness = 100;
    next.sound = host.dSound;
    next.penalty = false;
    next.log("Правила гри оновлено");
    return next;
  }

  boolean applyRules() {
    if(host.destroyed||!host.ownsSession())return false;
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
      host.messages.warning("Виправте позначені поля");
      return false;
    }
    final Game base = rulesBase();
    boolean logicChanged = host.dFalseBlock != base.falseStartBlock || host.dFalsePoint != base.falseStartPoint || host.dFalsePenalty != base.falseStartPenalty || host.dAuto != base.autoAdvance || host.dWait != base.waitSeconds || host.dAttempts != base.attemptLimit || host.dWrongMode != base.wrongMode || host.dTimeout != base.timeoutMode || host.dQuestions != base.maxQuestions || host.dTarget != base.targetScore || host.dSeconds != base.seconds || host.dPoints != base.points || host.dWrong != base.wrongPenalty || host.dQueue != base.useQueue;
    if (logicChanged && !host.editable()) {
      if (host.localMode) { host.toast("Завершіть питання перед зміною правил"); return false; }
      if (!ControllerRulesDraft.defer(host, base, draft())) { host.toast("Не вдалося зберегти правила на телефоні"); return false; }
      host.draftStatus();
      host.messages.done("Збережено. " + laterText());
      return true;
    }
    final Game next = draft();
    if(!host.localMode){
      // Only a later authoritative 0x46/0x47 readback may update host.game.
      // NACK, disconnect and a partly accepted batch retain the requested draft.
      return ControllerRulesDraft.submit(host,next);
    }
    // Publish only after the state, backup and legacy-draft cleanup commit
    // together. A disk error leaves both the live model and edited fields intact.
    if (host.persistence == null || !host.persistence.saveRules(next, host.localMode, host.now())) {
      host.toast("Не вдалося зберегти правила. Чернетку залишено для повторної спроби");
      return false;
    }
    host.game = next;
    host.lastSaved = host.now();
    host.loadDraft();
    return true;
  }
}
