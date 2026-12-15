package com.quizbuzzer.kolyademo;

import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The «Гра» tab with a connected lamp starts from one plain choice: a game with
 * questions (the user's own game file or a new one in the editor, run by the
 * lamp's game engine) or a quick buttons-only game. Nothing is built into the
 * app: the question game always comes from the user's file or editor.
 *
 * The choice is remembered, so after the first game the host lands straight in
 * the mode they used last. «Змінити гру» on the buttons screen returns here.
 */
final class GameHub {
  static final String PREFS = "game-hub", MODE = "mode", BUTTONS = "buttons";
  private final MainActivity host;

  GameHub(MainActivity host) { this.host = host; }

  /** True when the «Гра» tab should show this chooser instead of the buttons game. */
  /** Set only in CI screenshot-tour builds, see {@link BuildInfo#TOUR}. */
  static boolean tourPreview;

  boolean showing() {
    if (BuildInfo.TOUR && tourPreview) return true;
    return !host.localMode && host.mini != null && host.mini.connected() && !host.controllerLampMode
        && !BUTTONS.equals(host.getSharedPreferences(PREFS, 0).getString(MODE, ""));
  }

  void chooseButtons() {
    host.getSharedPreferences(PREFS, 0).edit().putString(MODE, BUTTONS).apply();
    host.build();
  }

  void backToChooser() {
    host.getSharedPreferences(PREFS, 0).edit().putString(MODE, "").apply();
    host.build();
  }

  void render() {
    host.dashboardReady = false;
    LinearLayout body = host.body;
    TextView lead = host.text("Що граємо сьогодні?", 17, host.INK);
    host.bold(lead);
    body.addView(lead);
    host.gap(body, 14);

    LampNetwork net = host.mini == null ? null : host.mini.lampNetwork;
    boolean wifiReady = net != null && !net.address.isEmpty();
    LinearLayout questions = choice(17, "Гра з питаннями",
        "Відкрийте свій файл гри або створіть нову в редакторі. Питання, медіа, бали й екран залу.",
        true);
    if (!wifiReady) {
      host.gap(questions, 12);
      TextView need = host.text(net != null && net.known && net.configured
          ? "Лампа зараз поза мережею Wi‑Fi. Пульт гри відкриється, коли зв’язок відновиться."
          : "Для гри з питаннями підключіть лампу до Wi‑Fi. Це потрібно зробити один раз.", 13, host.MUTED);
      questions.addView(need);
    }
    host.gap(questions, 14);
    TextView open = host.button(wifiReady ? "Відкрити пульт гри" : "Підключити лампу до Wi‑Fi",
        host.ACC, host.ON_ACC, v -> {
          if (wifiReady) host.arenaModernConsole.show();
          else host.wifiScreen.show();
        });
    open.setMinHeight(host.dp(52));
    questions.addView(open);
    body.addView(questions);
    host.gap(body, 12);

    LinearLayout buttons = choice(7, "Лише кнопки",
        "Швидка гра без підготовки: хто перший натиснув, той відповідає. Рахунок і таймер на телефоні.",
        false);
    host.gap(buttons, 14);
    TextView start = host.button("Почати", host.SOFT, host.INK, v -> chooseButtons());
    start.setMinHeight(host.dp(52));
    buttons.addView(start);
    body.addView(buttons);
    host.gap(body, 18);

    TextView note = host.text("Команди й кнопки, правила та налаштування лампи — у меню внизу.", 13, host.MUTED);
    note.setGravity(Gravity.CENTER);
    body.addView(note);
  }

  private LinearLayout choice(int icon, String title, String description, boolean primary) {
    LinearLayout card = host.card();
    if (primary) card.setBackground(host.shape(host.WHITE, 24, host.ACC));
    LinearLayout line = host.row();
    line.setGravity(Gravity.CENTER_VERTICAL);
    ProductIcon glyph = new ProductIcon(host, icon, primary ? host.ACC : host.INK);
    line.addView(glyph, new LinearLayout.LayoutParams(host.dp(36), host.dp(36)));
    TextView name = host.text(title, 20, host.INK);
    name.setTypeface(UiType.display(host));
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
    lp.leftMargin = host.dp(14);
    line.addView(name, lp);
    card.addView(line);
    host.gap(card, 10);
    card.addView(host.text(description, 14, host.MUTED));
    card.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
    return card;
  }
}
