package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.os.SystemClock;

/**
 * The lamp's own answer to "a game is running" over Bluetooth (operation 42,
 * firmware PhoneGame.h): end the game before an update, or change its teams.
 * Nothing here decides for the host: each start is one explicit tap, bound to
 * the lamp session and the game that were open at that moment.
 */
final class GameLane {
  static final int OPERATION = 42, SINCE = 2160078;
  static final int REPORT = 0, FINISH = 1, CLOSE = 2, TEAM_ACTIVE = 3, TEAM_ADD = 4;
  static final int NONE = 0, RUNNING = 1, SAVING = 2, FINISHED = 3, UNAVAILABLE = 4, WORKING = 0x80;
  static final int DONE = 0, REFUSED = 1;
  static final String END_AND_UPDATE = "Завершити гру й оновити";
  static final String END_NOTE = "Зараз іде гра. Вона завершиться, рахунок збережеться на лампі, і одразу почнеться оновлення.";
  private static final long STEP_MS = 350, LIMIT_MS = 60000;

  interface Outcome { void done(String problem); } // null: success

  private final MainActivity host;
  private final int generation, action, team;
  private final boolean on;
  private final Outcome outcome;
  private final long until = SystemClock.elapsedRealtime() + LIMIT_MS;
  private FirmwareBleLink link;
  private long session;
  private int refusals;
  private boolean over, sent;

  private GameLane(MainActivity host, int action, int team, boolean on, Outcome outcome) {
    this.host = host; this.action = action; this.team = team; this.on = on; this.outcome = outcome;
    generation = host.mini.connectionGeneration;
  }

  static boolean supported(MainActivity host) {
    return host.mini.connected() && FirmwareVersion.build(host.mini.firmwareVersion) >= SINCE;
  }

  /** A game of any kind that keeps the lamp from being updated right now. */
  static boolean open(MainActivity host) {
    return host.mini.connected() && !host.controllerLampMode && (host.gameHub.scenario() || !LocalWifiUpdater.idle(host));
  }

  static byte[] payload(int action, long session, int team, boolean on) {
    byte[] p = new byte[7];
    p[0] = (byte) action; FirmwareFile.word(p, 1, (int) session);
    if (action == TEAM_ACTIVE) { p[5] = (byte) team; p[6] = (byte) (on ? 1 : 0); }
    return p;
  }

  // ---- one team edit during a game
  static void team(MainActivity host, int action, int team, boolean on, Outcome outcome) {
    new GameLane(host, action, team, on, outcome).begin();
  }

  // ---- end the game, then update
  private static AlertDialog progress;

  /** Runs {@code update} at once, or after the host agreed to end the open game. */
  static void beforeUpdate(MainActivity host, Runnable update) {
    if (!open(host)) { update.run(); return; }
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Завершити гру?").setMessage(END_NOTE)
        .setNegativeButton("Скасувати", null)
        .setPositiveButton(END_AND_UPDATE, (d, w) -> endThen(host, update)).show();
  }

  /** The host has already agreed to end the game that is open now. */
  static void endThen(MainActivity host, Runnable update) {
    if (!open(host)) { update.run(); return; }
    if (progress != null && progress.isShowing()) return;
    final String lamp = lamp(host);
    final boolean[] cancelled = {false};
    AlertDialog wait = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Завершуємо гру")
        .setMessage("Зберігаємо рахунок. Оновлення почнеться саме.")
        .setNegativeButton("Не оновлювати", (d, w) -> cancelled[0] = true).create();
    wait.setCancelable(false);
    progress = wait; wait.show();
    Outcome ended = problem -> {
      if (cancelled[0]) return;
      if (problem != null) { dismiss(wait); host.toast(problem); return; }
      await(host, lamp, SystemClock.elapsedRealtime(), cancelled, () -> { dismiss(wait); update.run(); },
          () -> { dismiss(wait); host.toast("Гру завершено, але лампа ще зайнята. Натисніть «Оновити» ще раз."); });
    };
    if (!host.gameHub.scenario()) {
      // «Лише кнопки»: the ordinary «Завершити гру» of that mode; the score stays.
      SessionRepository.Lease lease = host.updateSessionLease();
      boolean ok = lease != null && lease.repository.gameCommand(lease, 5, 255, true) == SessionRepository.CommandResult.ACCEPTED;
      ended.done(ok ? null : "Лампа зайнята. Спробуйте ще раз за кілька секунд.");
      return;
    }
    if (supported(host)) { new GameLane(host, FINISH, 0, false, ended).begin(); return; }
    // Lamps before 2160078 end a game only through their Wi‑Fi remote.
    dismiss(wait);
    host.remote.endForUpdate(() -> await(host, lamp, SystemClock.elapsedRealtime(), cancelled, update,
        () -> host.toast("Гру закрито. Натисніть «Оновити» ще раз.")));
  }

  private static void dismiss(AlertDialog d) { if (progress == d) progress = null; if (d.isShowing()) d.dismiss(); }

  private static String lamp(MainActivity host) { return host.mini.reconnectAddress() + "|" + host.mini.firmwareVersion; }

  /**
   * The phone has to see the free lamp itself, not only the receipt. After a
   * scenario it also reads the restored classic rules back, which looks like a
   * short reconnection: the same lamp is required here, not the same moment.
   */
  private static void await(MainActivity host, String lamp, long since, boolean[] cancelled, Runnable free, Runnable late) {
    if (cancelled[0] || host.destroyed || !host.ownsSession()) return;
    long waited = SystemClock.elapsedRealtime() - since;
    MiniBle m = host.mini;
    if (m.connected() && !lamp.equals(lamp(host)) || waited >= 30000) { late.run(); return; }
    if (host.foreground && m.connected() && !open(host) && (host.game.points > 0 || waited > 12000)
        && m.ota == null && !m.receivingSettings()) { free.run(); return; }
    host.handler.postDelayed(() -> await(host, lamp, since, cancelled, free, late), 250);
  }

  // ---- the Bluetooth conversation
  private void begin() {
    if (over) return;
    if (stale()) { finish("Підключення змінилося. Повторіть дію."); return; }
    link = FirmwareBleLink.acquire(host.mini, why -> { link = null; finish(why); }, false);
    if (link == null) { host.handler.postDelayed(this::begin, 200); return; }
    byte[] hello = new byte[4]; FirmwareFile.word(hello, 0, link.nonce);
    link.exchange(16, hello, ignored -> ask(REPORT));
  }

  private boolean stale() {
    return host.destroyed || !host.ownsSession() || generation != host.mini.connectionGeneration
        || !host.mini.connected() || SystemClock.elapsedRealtime() >= until;
  }

  private void ask(int what) {
    if (over || link == null) return;
    if (stale()) { finish("Лампа не відповіла вчасно. Перевірте стан гри й повторіть."); return; }
    link.exchange(OPERATION, payload(what, what == REPORT ? 0 : session, team, on), reply -> received(what, reply));
  }

  private void later(int what) { host.handler.postDelayed(() -> ask(what), STEP_MS); }

  private void received(int asked, byte[] b) {
    if (over) return;
    int error = b[4] & 255;
    // Not started: busy saving, or the game changed. Look again before asking again.
    if (error == 11 || error == 12 && asked != REPORT) { sent = false; later(REPORT); return; }
    if (error != 0) { finish(error == 5 ? "Ця версія лампи не підтримує дію. Оновіть лампу." : "Лампа не прийняла дію (" + error + ")."); return; }
    int state = b[19] & 127;
    long open = FirmwareFile.word(b, 9) & 0xffffffffL;
    if ((b[19] & WORKING) != 0) { later(REPORT); return; }
    if (state == UNAVAILABLE) { finish("Лампа не відновила цю гру, тому не може її змінити. Відкрийте «Гра» й виберіть, що робити далі."); return; }
    if (session == 0) session = open;
    boolean ending = action == FINISH;
    if (state == NONE) { finish(ending ? null : "Гру вже закрито."); return; }
    if (open != session) { finish("На лампі вже інша гра. Повторіть дію."); return; }
    if (sent && b[8] != DONE) {
      if (!ending) { finish(b[8] == REFUSED ? "Кнопки зараз відкриті. Змініть склад після цього питання." : "Лампа не змогла зберегти зміну. Повторіть."); return; }
      if (++refusals > 5) { finish("Лампа не змогла зберегти гру. Рахунок залишився на лампі. Повторіть."); return; }
    } else if (sent && !ending) { finish(null); return; }
    if (!ending) { sent = true; ask(action); return; }
    if (state == SAVING) { sent = false; later(REPORT); return; }
    sent = true; ask(state == RUNNING ? FINISH : CLOSE);
  }

  private void finish(String problem) {
    if (over) return;
    over = true;
    FirmwareBleLink l = link; link = null;
    if (l != null) l.release();
    if (host.destroyed) return;
    outcome.done(problem);
  }
}
