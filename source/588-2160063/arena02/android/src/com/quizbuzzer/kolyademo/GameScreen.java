package com.quizbuzzer.kolyademo;

/**
 * The host's visible step. Game rules live in Game, not in the layout.
 */
public final class GameScreen {

  public static final int NONE = 0, ALLOW = 1, PAUSE = 2, RESUME = 3, NEXT = 4;

  public String title, hint, status, action = "";

  public int primary = NONE;

  public boolean answering, timed;

  static String points(int value) {
    int v = Math.abs(value % 100), d = v % 10;
    if (v >= 11 && v <= 14) return "балів";
    return d == 1 ? "бал" : d >= 2 && d <= 4 ? "бали" : "балів";
  }

  public static String falseStartHint(Game g, int team) {
    String name = team >= 0 && team < g.teamCount ? g.names[team] : "Команда";
    String suffix = "";
    if (g.falseStartBlock) suffix += " Пропуск цього питання.";
    if (g.falseStartPoint) suffix += " Штраф: −" + g.falseStartPenalty + " " + points(g.falseStartPenalty) + ".";
    if (suffix.isEmpty()) suffix = " Без штрафу.";
    return name + ": кнопку натиснуто до дозволу відповідей." + suffix;
  }

  public static GameScreen from(Game g) {
    GameScreen s = new GameScreen();
    // A partial roster or a session switch must never present the previous
    // team's name and verdict, or index a missing team.
    boolean hasWinner = g.winner >= 0 && g.winner < g.teamCount && g.winner < g.names.length;
    if (!hasWinner && (g.phase == Game.WON || g.phase == Game.EXPIRED)) {
      s.status = "Чекаємо на дані";
      s.title = "Уточнюємо команду";
      s.hint = "Оцініть відповідь після підтвердження команди.";
      return s;
    }
    switch(g.phase) {
      case Game.READING:
        s.title = "Читання питання";
        s.hint = "Дозвольте відповіді, коли питання прочитано.";
        s.status = "Кнопки закриті";
        s.action = "Дозволити відповіді";
        s.primary = ALLOW;
        if (g.earlyTeam >= 0 && g.earlyTeam < g.teamCount) {
          s.title = "ФАЛЬСТАРТ";
          s.status = "Натискання до дозволу";
          s.hint = falseStartHint(g, g.earlyTeam);
        }
        break;
      case Game.ARMING:
        s.title = "Відпустіть кнопки";
        s.hint = "Почнемо, коли всі кнопки відпущено.";
        s.status = "Очікуємо відпускання";
        break;
      case Game.OPEN:
        s.title = "Очікуємо команду";
        s.hint = "";
        s.status = "Відповіді відкриті";
        s.action = "";
        s.primary = NONE;
        break;
      case Game.WON:
        s.title = g.names[g.winner];
        s.hint = "";
        s.status = "Команда відповідає";
        s.answering = s.timed = true;
        break;
      case Game.EXPIRED:
        s.title = "Час вийшов";
        s.hint = g.names[g.winner] + " — оцініть відповідь або додайте час.";
        s.status = "Очікуємо вашого рішення";
        s.answering = s.timed = true;
        break;
      case Game.PAUSED:
        s.title = "Пауза";
        s.hint = "Таймер зупинено.";
        s.status = "Кнопки закриті";
        s.action = "Продовжити";
        s.primary = RESUME;
        s.timed = g.pausedPhase == Game.WON || g.pausedPhase == Game.EXPIRED;
        break;
      case Game.GAME_OVER:
        s.title = g.resultTitle();
        s.hint = g.endReason.isEmpty()?g.standings():g.endReason+"\n"+g.standings();
        s.status = "Підсумковий рахунок";
        break;
      case Game.DONE:
        s.title = "Питання завершено";
        s.hint = hasWinner ? g.names[g.winner] + " · " + g.result : g.result;
        s.status = "Підсумок питання";
        s.action = "Наступне питання";
        s.primary = NEXT;
        break;
      default:
        s.title = "Гра";
        s.hint = "";
        s.status = "";
    }
    return s;
  }
}
