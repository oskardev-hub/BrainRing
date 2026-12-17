import com.quizbuzzer.kolyademo.Game;
import com.quizbuzzer.kolyademo.GameCodec;
import com.quizbuzzer.kolyademo.RehearsalFile;

/** Run a host action at the exact deadline, with no intervening frame callback. */
public final class GameDeadlineTest {
  private static int failures;
  private static void check(boolean ok, String label) {
    if (!ok) {
      failures++;
      System.err.println("FAIL " + label);
    }
  }

  private static Game queuedAnswer() {
    Game g = new Game();
    g.seconds = 5;
    g.timeoutMode = 1;
    g.wrongPenalty = 3;
    g.scores[0] = 10;
    g.open(100);
    g.press(0, 200);
    g.press(1, 300);
    g.releaseAll(301);
    return g;
  }

  public static void main(String[] args) throws Exception {
    Game g = new Game();
    g.falseStartBlock = g.falseStartPoint = true;
    g.waitSeconds = 1;
    g.open(100);
    check(!g.press(0, 1100) && g.phase == Game.READING && g.round == 2, "late press is not a capture");
    check(g.held[0] && !g.excluded[0] && g.scores[0] == 0 && g.falseStarts[0] == 0,
          "old contact is not a false start on the next question");
    g.open(1200);
    check(g.phase == Game.ARMING, "the held contact still has to be released");
    g.release(0, 1300);
    check(g.press(0, 1301) && g.winner == 0, "a fresh press is accepted");

    g = queuedAnswer();
    g.addTime(5200);
    check(g.winner == 1 && g.answerLeft == 5000 && g.scores[0] == 7,
          "late time extension cannot follow the queue to a different team");
    g = queuedAnswer();
    g.adjustScore(0, 1, 5200);
    check(g.winner == 1 && g.scores[0] == 8, "host adjustment preserves the simultaneous penalty");
    check(g.undo(5300) && g.winner == 1 && g.scores[0] == 7, "undo removes only the host adjustment");

    g = queuedAnswer();
    check(!g.configureTeam(1, g.names[1], true, true, false, 5200)
          && g.winner == 1 && !g.excluded[1] && g.scores[0] == 7,
          "a late team edit cannot exclude the new speaker");
    check(g.configureTeam(1, g.names[1], true, false, true, 5201)
          && g.manual[1] && g.decide(true, 1, g.round, 5202),
          "a manual block applies to new presses, not to an accepted answer");
    g = queuedAnswer();
    check(!g.setExcluded(1, true, 5200) && g.winner == 1 && !g.excluded[1] && g.scores[0] == 7,
          "a direct skip cannot exclude the speaker promoted at expiry");
    g = new Game();
    g.waitSeconds = 1;
    g.open(100);
    check(!g.configureTeam(1, g.names[1], true, true, false, 1100)
          && g.round == 2 && !g.excluded[1], "a skip must not follow an expired question");
    g = new Game();
    g.phase = Game.WON;
    g.winner = g.teamCount;
    check(!g.decide(true, g.winner, g.round, 50) && g.scores[g.teamCount] == 0,
          "a missing team cannot receive a score");
    g.winner = -1;
    g.phase = Game.EXPIRED;
    g.resolved = false;
    g.correct(51);
    g.wrong(52);
    check(!g.canUndo() && !g.resolved, "a verdict without a winner is ignored");

    g = queuedAnswer();
    Game restored = GameCodec.decode(GameCodec.encode(g, 4200), 10);
    check(restored.phase == Game.PAUSED && restored.winner == 0 && restored.answerLeft == 1000,
          "save between ticks captures actual time left");
    restored.resume(100);
    restored.tick(1100);
    check(restored.scores[0] == 7 && restored.winner == 1 && restored.answerLeft == 5000,
          "resumed clock transfers exactly once at the original deadline");
    restored = GameCodec.decode(GameCodec.encode(g, 5200), 10);
    check(restored.phase == Game.PAUSED && restored.winner == 1 && restored.scores[0] == 7,
          "a save exactly at expiry includes the pending penalty and queue transfer");
    check(g.winner == 0 && g.scores[0] == 10 && g.answerLeft == 4900, "saving never mutates the live game");
    restored.resume(20);
    restored.tick(21);
    check(restored.winner == 1 && restored.scores[0] == 7 && restored.answerLeft == 4999,
          "recovery does not charge the timeout twice");
    g.externalControl = true;
    restored = GameCodec.decode(GameCodec.encode(g, 12000), 10);
    check(restored.winner == 0 && restored.scores[0] == 10 && restored.answerLeft == 4900,
          "a phone snapshot cannot advance a lamp-owned game");

    g = new Game();
    long uptime = 9L * 86400000;
    g.adjustScore(0, 7, uptime);
    restored = RehearsalFile.decode(GameCodec.encode(g, uptime + 10), 1);
    check(restored.scores[0] == 7 && restored.undo(2) && restored.scores[0] == 0,
          "an export with undo remains importable after a week of phone uptime");

    g = new Game();
    g.externalControl = true;
    g.anchorQuestion = 38;
    g.anchorToken = 4;
    g.adoptController(Game.WON, 1, 4, 2100, 100);
    g.adoptController(Game.WON, 1, 4, 1800, 400);
    check(g.round == 38 && g.answerLeft == 1800 && g.history.size() == 1,
          "repeated lamp snapshots with a shifted token do not fill the journal");
    g.adoptController(Game.WON, 1, 5, 600);
    check(g.round == 39 && g.answerLeft == g.seconds * 1000L && g.history.size() == 2,
          "the same team on another question never inherits the old answer clock");
    g.adoptController(Game.WON, 2, 6, 1100, 700);
    check(!g.history.get(0).contains("перехід черги"),
          "the winner of the next question is not labelled as a queue transfer");
    g.waitSeconds=2;
    g.adoptController(Game.OPEN,0,7,1500,800);
    restored=GameCodec.decode(GameCodec.encode(g,5000),20);
    check(restored.phase==Game.PAUSED && restored.pausedPhase==Game.OPEN && restored.round==41,
          "restoring a stale lamp snapshot cannot advance the lamp's open question");
    check(restored.history.size()==g.history.size(),
          "deserialization does not fabricate a host action in the saved journal");
    restored.resume(30);
    restored.tick(1529);
    check(restored.phase == Game.OPEN, "resume uses the lamp's last confirmed time, not time offline");
    restored.tick(1530);
    check(restored.phase == Game.READING && restored.round == 42, "resumed capture expires once");
    if (failures != 0) throw new AssertionError(failures + " game deadline regressions");
    System.out.println("PASS local deadlines, false-start guard, score correction, recovery and export");
  }
}
