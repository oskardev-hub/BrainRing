package com.quizbuzzer.kolyademo;

import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Chooses between a laptop game with a phone remote and the standalone buttons.
 * Choosing buttons persists until the host explicitly returns to the chooser. */
final class GameHub {
  static final String PREFS = "game-hub", MODE = "mode", BUTTONS = "buttons";
  static final String RETAINED_SCORE_HINT = "На лампі залишилися бали. Перед новою грою перевірте рахунок.";
  private final MainActivity host;
  private TextView network, liveAction, liveHint, guide, remote;
  private boolean resumeHighlight, usedRemote;
  private int legacyScoreGeneration = -1;

  GameHub(MainActivity host) { this.host = host; }

  /** Set only in CI screenshot-tour builds, see {@link BuildInfo#TOUR}. */
  static boolean tourPreview;

  TeamRosterState.Owner owner() {
    if (host.localMode || host.mini == null || !host.mini.connected() || host.controllerLampMode)
      return TeamRosterState.Owner.UNKNOWN;
    TeamRosterState roster = host.rosterState();
    return roster == null ? TeamRosterState.Owner.UNKNOWN : roster.owner(host.mini.boardSnapshot, host.game);
  }

  boolean scenario() { return owner().scenario(); }

  // On a 602 lamp, a different operator may close the finished game. The
  // first reading after that final is a reason to re-read the actual rules,
  // never proof by itself that classic controls may already be unlocked.
  void afterFinal() {
    TeamRosterState roster = host.rosterState();
    if (host.game.phase == Game.READING && host.game.round == 1 && roster != null &&
        roster.legacyOwner() && scenario()) checkClassicRules(true);
  }

  // Closing a scenario restores the classic timers and points on the lamp.
  // These fields aren't in the status notification. Read them back once, after
  // the transport is idle, without resending a cached set of rules.
  private int readGeneration = -1;
  void checkClassicRules(boolean confirmedClose) {
    TeamRosterState.Owner current = owner();
    if (!confirmedClose && host.game.points > 0) readGeneration = -1;
    if (readGeneration == host.mini.connectionGeneration ||
        !confirmedClose && (host.game.points > 0 || current != TeamRosterState.Owner.CLASSIC)) return;
    SessionRepository.Lease lease = host.updateSessionLease();
    if (lease != null && host.ownsSession() && host.mini.connected() && !host.localMode) {
      readGeneration = host.mini.connectionGeneration;
      lease.repository.refreshAfterStage();
    }
  }

  boolean showing() {
    if (BuildInfo.TOUR && tourPreview || blocked()) return true;
    return !host.localMode && host.mini != null && host.mini.connected() && !host.controllerLampMode
        && !scenario() && !BUTTONS.equals(host.getSharedPreferences(PREFS, 0).getString(MODE, ""));
  }

  void chooseButtons() {
    host.getSharedPreferences(PREFS, 0).edit().putString(MODE, BUTTONS).apply();
    host.build();
  }

  void backToChooser() {
    host.getSharedPreferences(PREFS, 0).edit().putString(MODE, "").apply();
    host.build();
  }

  boolean recoveryNotice;
  boolean blocked() { return owner() == TeamRosterState.Owner.RECOVERY_BLOCKED; }
  boolean needsNotice() { return (host.page == 0 || host.page == 1 || host.page == 3) && blocked(); }
  void detach() {
    network = liveAction = liveHint = guide = remote = null;
    recoveryNotice = false;
  }

  private String recoveryScope() {
    int[] board = host.mini.boardSnapshot;
    if (!blocked() || host.page != 0 || board == null || board.length < 19 || board[0] != Game.GAME_OVER) return "";
    return host.mini.connectionGeneration + "/" + board[2] + "/" + board[17] + "/" + board[18];
  }

  private void confirmRestart() {
    final String displayed = recoveryScope();
    if (displayed.isEmpty()) return;
    new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Почати нову гру?")
        .setMessage("Попередню гру може бути втрачено. Нова гра почнеться з нульовим рахунком.")
        .setNegativeButton("Скасувати", null)
        .setPositiveButton("Почати з нуля", (d, w) -> {
          SessionRepository.Lease lease = host.updateSessionLease();
          if (host.destroyed || !host.foreground || !host.ownsSession() || lease == null ||
              !displayed.equals(recoveryScope())) {
            host.toast("Стан лампи змінився. Перевірте гру.");
            return;
          }
          // The recovery latch admits exactly one kind of classic action.
          // Do not apply a rules draft or clear scores on the phone first.
          if (lease.repository.gameCommand(lease, 3, 255, true) != SessionRepository.CommandResult.ACCEPTED)
            host.toast("Лампа зайнята. Повторіть дію.");
        }).show();
  }

  void renderBlocked() {
    recoveryNotice = true;
    host.dashboardReady = false;
    host.put(host.brandTitle, "Відновлення гри");
    LinearLayout info = host.card();
    host.heading(info, "Гру не відновлено",
        "Лампа не підтвердила попередній рахунок. Якщо він важливий, не починайте нову гру.");
    host.body.addView(info);
    if (host.page == 0) {
      host.gap(host.body, 16);
      host.primary = host.button("Почати нову гру", host.SOFT, host.INK, null);
      VerdictBar.protect(host, host.primary, this::recoveryScope, this::confirmRestart);
      host.body.addView(host.primary);
    } else {
      host.gap(host.body, 16);
      host.body.addView(host.button("До гри", host.SOFT, host.INK, v -> host.selectPage(0)));
      if (host.page == 3) host.journalStamp = JournalScreen.stamp(host);
    }
  }

  /** The Bluetooth session and the Wi-Fi route to the laptop are independent.
   * The status lives below the actions, so gaining or losing an address cannot
   * shift a button under a finger. No address or SSID is taken from the phone. */
  void refreshNetwork() {
    if (network == null || host.mini == null) return;
    refreshClassic();
    LampNetwork lan = host.mini.lampNetwork;
    boolean fresh = lan != null && lan.fresh(host.now());
    String message;
    int color = host.MUTED;
    if (!host.mini.connected()) {
      message = "Перевірте зв’язок із лампою.";
    } else if (fresh && !lan.address.isEmpty()) {
      message = "Лампа в мережі Wi‑Fi. Під’єднайте ноутбук і телефон до тієї ж мережі.";
      color = UiPalette.SUCCESS;
    } else if (fresh && lan.configured) {
      message = "Лампа поза мережею. Натисніть «Відкрити пульт», щоб налаштувати Wi‑Fi.";
      color = host.ACC;
    } else {
      message = "Натисніть «Відкрити пульт», щоб підключити лампу до вашого Wi‑Fi.";
    }
    host.put(network, message);
    if (network.getCurrentTextColor() != color) network.setTextColor(color);
  }

  // No inference from yesterday's phone cache. The authoritative question in
  // a scoped board is not the 8-bit radio token. Unknown owners stay neutral.
  private int classicRound() {
    int[] board = host.mini.boardSnapshot;
    if (board == null || board.length < 17 || !host.mini.connected() || board[15] != 0 ||
        board[0] != host.game.phase || board[2] != host.game.lastToken) return 0;
    TeamRosterState.Owner current = owner();
    if (current != TeamRosterState.Owner.CLASSIC &&
        !(current == TeamRosterState.Owner.UNKNOWN && host.game.points > 0)) return 0;
    int round = board.length >= 19 ? board[18] : host.game.round;
    if (round < 1 || round != host.game.round || board[0] < Game.READING || board[0] > Game.GAME_OVER)
      return 0;
    return round;
  }

  // Called after a valid score read has been applied. A saved phone model
  // alone is not evidence that this connection has any carried-over points.
  void scoresReceived(boolean legacy) {
    if (legacy && host.mini != null && host.mini.connected())
      legacyScoreGeneration = host.mini.connectionGeneration;
    if (liveAction != null) refreshClassic();
  }

  boolean retainedClassicScore() { return retainedClassicScore(classicRound()); }

  boolean scoreSeen(int team) {
    return team >= 0 && team < host.game.teamCount && ((host.game.wideScoreMask & (1<<team)) != 0 ||
        team < 4 && legacyScoreGeneration == host.mini.connectionGeneration);
  }

  private boolean retainedClassicScore(int round) {
    if (round != 1 || host.game.phase != Game.READING) return false;
    for (int i=0; i<host.game.teamCount; i++)
      if (scoreSeen(i) && host.game.scores[i] != 0) return true;
    return false;
  }

  /** Only called for a matching, live lamp snapshot. Never propose a cached
   * winner or imply that leaving the controls paused the hardware. */
  private String resumeHint(int round) {
    String question = "Питання " + round + " на лампі. ";
    int phase = host.game.phase, team = host.game.winner;
    if ((phase == Game.WON || phase == Game.EXPIRED) && team >= 0 && team < host.game.teamCount &&
        host.mini.boardSnapshot[1] == team + 1)
      return question + host.game.names[team] + (phase == Game.EXPIRED
          ? ": час вийшов. Оцініть відповідь." : ": команда відповідає.");
    return question + (phase == Game.OPEN ? "Кнопки відкриті." : "Рахунок збережеться.");
  }

  private void refreshClassic() {
    int round = classicRound();
    boolean ongoing = round > 0 && (round > 1 || host.game.phase != Game.READING);
    boolean finalScore = ongoing && host.game.phase == Game.GAME_OVER;
    boolean retained = retainedClassicScore(round);
    boolean highlightClassic = ongoing || retained || !usedRemote;
    host.put(host.brandTitle, finalScore ? "Гру завершено" : ongoing ? "Гра триває" : "Як граємо?");
    host.put(liveHint, finalScore ? "Рахунок на лампі. Перегляньте результат перед новою грою."
        : ongoing ? resumeHint(round)
        : retained ? RETAINED_SCORE_HINT
        : "Читайте свої питання вголос. Лампа визначить першу команду. Без ноутбука й Wi‑Fi.");
    String action = finalScore ? "До підсумків" : ongoing ? "Продовжити" : retained ? "До рахунку" : "Почати";
    if (!liveAction.getText().toString().equals(action)) {
      host.put(liveAction, action);
      liveAction.setContentDescription(finalScore ? "Підсумки гри лише з кнопками"
          : ongoing ? "Продовжити гру лише з кнопками"
          : retained ? "Перевірити рахунок гри лише з кнопками" : "Почати гру лише з кнопками");
    }
    if (resumeHighlight != highlightClassic) {
      resumeHighlight = highlightClassic;
      highlight(liveAction, highlightClassic);
      highlight(usedRemote ? remote : guide, !highlightClassic);
    }
  }

  private void highlight(TextView view, boolean on) {
    host.style(view, on ? (view==liveAction?UiPalette.ON_IRIS:host.ACC) : host.SOFT, 0);
    view.setTypeface(on?android.graphics.Typeface.DEFAULT_BOLD:UiType.medium());
    view.setTextColor(on ? (view==liveAction?host.ACC:host.ON_ACC) : host.INK);
  }

  private View.OnClickListener whileChoosing(Runnable action) {
    int generation = host.mini.connectionGeneration;
    return view -> {
      if (!view.isShown() || host.destroyed || !host.foreground || !host.ownsSession() || host.page!=0) return;
      if (!host.mini.connected() || host.mini.connectionGeneration!=generation || !showing() || blocked()) {
        host.build();
        host.toast("Стан лампи змінився. Перевірте режим гри");
        return;
      }
      action.run();
    };
  }

  void render() {
    host.dashboardReady = false;
    // A last-used remote is only a shortcut. It is never proof that a game
    // was loaded on the laptop, nor permission to contact that address here.
    usedRemote = host.remote.remembered();
    resumeHighlight = false;
    LinearLayout buttons = host.card();
    buttons.setBackground(host.shape(UiPalette.IRIS,28,0));
    title(buttons, 7, "Лише кнопки");
    liveHint = host.text("", 15, UiPalette.ON_IRIS);
    liveHint.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    buttons.addView(liveHint);
    host.gap(buttons,14);
    liveAction = host.button("",host.SOFT,host.INK,whileChoosing(this::chooseButtons));
    buttons.addView(liveAction);
    TextView charge=host.textAction("Кнопки й заряд", whileChoosing(host.wirelessScreen::show));
    charge.setTextColor(UiPalette.ON_IRIS);
    buttons.addView(charge);

    LinearLayout questions = host.card();
    questions.setBackground(host.shape(host.WHITE,28,0));
    title(questions,17,"Гра з питаннями");
    questions.addView(host.text("Відкрийте гру на ноутбуці. Коли питання готові, керуйте грою з телефона.",15,host.INK));
    host.gap(questions,14);
    guide = host.button("Ноутбук і проєктор",usedRemote ? host.SOFT : host.ACC,
        usedRemote ? host.INK : host.ON_ACC,whileChoosing(host.arenaScreen::show));
    remote = host.button("Відкрити пульт",usedRemote ? host.ACC : host.SOFT,
        usedRemote ? host.ON_ACC : host.INK,whileChoosing(host.remote::show));
    questions.addView(usedRemote ? remote : guide);
    host.gap(questions,8);
    questions.addView(usedRemote ? guide : remote);
    host.gap(questions,12);
    network = host.text("",14,host.MUTED);
    network.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    questions.addView(network);

    android.content.res.Configuration screen = host.getResources().getConfiguration();
    if (screen.screenWidthDp >= 700 && screen.fontScale <= 1.25f) {
      LinearLayout columns = host.row();
      columns.setGravity(Gravity.TOP);
      buttons.setPadding(host.dp(12),host.dp(16),host.dp(12),host.dp(8));
      LinearLayout.LayoutParams left=new LinearLayout.LayoutParams(0,-2,1);left.rightMargin=host.dp(12);columns.addView(buttons,left);
      columns.addView(questions,new LinearLayout.LayoutParams(0,-2,1));
      host.body.addView(columns);
    } else {
      host.body.addView(buttons);
      host.gap(host.body,12);
      host.body.addView(questions);
    }
    refreshNetwork();
  }

  private void title(LinearLayout panel,int icon,String title) {
    LinearLayout line = host.row();
    line.setGravity(Gravity.CENTER_VERTICAL);
    int side = host.compact() ? 36 : 44;
    int tint = icon==7?UiPalette.ON_IRIS:UiPalette.IRIS;
    line.addView(host.uiWidgets.iconSeat(icon,tint,StageTheme.alpha(tint,icon==7?30:38),side,host.compact()?20:24),
        new LinearLayout.LayoutParams(host.dp(side),host.dp(side)));
    TextView name = host.text(title,host.compact() ? 17 : 19,icon==7?UiPalette.ON_IRIS:host.INK);
    name.setTypeface(UiType.display(host));
    name.setLetterSpacing(-.015f);
    if (Build.VERSION.SDK_INT >= 28) name.setAccessibilityHeading(true);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,-2,1);
    lp.leftMargin = host.dp(12);
    line.addView(name,lp);
    panel.addView(line);
    host.gap(panel,8);
  }
}
