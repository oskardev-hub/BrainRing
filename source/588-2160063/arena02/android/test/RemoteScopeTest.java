package com.quizbuzzer.kolyademo;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONObject;

/**
 * Audit 588→593 risk 1: a confirmation opened on the phone must act only on
 * the game it was opened for. Replays the audit case (game A 101 replaced by
 * game B 103 while «Завершити гру?» is open) on the phone side: the decided
 * scope differs from the new state, so the command is never sent, and if it
 * were, it carries A's boot/session/revision, which the lamp refuses (409).
 */
public class RemoteScopeTest {
  private static int checks;
  private static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }

  private static JSONObject state(long boot, long session, long rev, int q, int player) throws Exception {
    return new JSONObject().put("boot", boot).put("rev", rev).put("mode", "arena")
        .put("arena", new JSONObject().put("session", session).put("q", q).put("player", player));
  }

  public static void main(String[] args) throws Exception {
    String ip = "192.168.1.40";
    RemoteScope a = RemoteScope.of(ip, state(7, 101, 40, -1, -1));
    check(a != null, "scope from a whole state");

    // Same game, nothing moved: the confirmation may act.
    check(a.same(RemoteScope.of(ip, state(7, 101, 40, -1, -1))), "unchanged state");
    // The laptop replaced the game: B is another session.
    RemoteScope b = RemoteScope.of(ip, state(7, 103, 2, -1, -1));
    check(!a.sameGame(b) && !a.same(b), "new game closes the confirmation");
    // The lamp restarted (new boot), same session number restored from checkpoint.
    check(!a.same(RemoteScope.of(ip, state(8, 101, 40, -1, -1))), "lamp restart");
    // The lamp moved to another address.
    check(!a.same(RemoteScope.of("192.168.1.41", state(7, 101, 40, -1, -1))), "new address");
    // A button, the laptop or another phone acted meanwhile.
    check(!a.same(RemoteScope.of(ip, state(7, 101, 41, -1, -1))), "newer revision");
    RemoteScope answering = RemoteScope.of(ip, state(7, 101, 50, 3, 1));
    check(!answering.same(RemoteScope.of(ip, state(7, 101, 50, 3, 2))), "another team answering");
    check(!answering.same(RemoteScope.of(ip, state(7, 101, 50, 4, 1))), "another question");
    check(a.sameGame(RemoteScope.of(ip, state(7, 101, 41, 2, 0))), "same game across revisions");

    // Right after a command the phone waits for a whole state (rev -1): no scope, no action.
    check(RemoteScope.of(ip, state(7, 101, -1, -1, -1)) == null, "no scope while waiting for state");
    check(RemoteScope.of("", state(7, 101, 40, -1, -1)) == null, "no scope without an address");
    check(RemoteScope.of(ip, null) == null, "no scope without state");
    RemoteScope classic = RemoteScope.of(ip, new JSONObject().put("boot", 7).put("rev", 3));
    check(classic != null && classic.session == 0 && classic.question == -1, "no game running: session 0");

    // The body carries the decided scope, never the latest one.
    JSONObject body = a.stamp(new JSONObject().put("op", "session.finish"));
    check(body.getLong("boot") == 7 && body.getLong("session") == 101 && body.getLong("expectedRev") == 40, "stamp uses decided scope");

    // Rehearsal wording matches the laptop and the engine (no history entry).
    check(RemoteScope.finishMessage(true).contains("не записується"), "rehearsal is not saved");
    check(RemoteScope.finishMessage(false).contains("збережеться в історії"), "game is saved");

    // Every deferred action in the remote goes through a decided scope.
    String src = new String(Files.readAllBytes(Paths.get("src/com/quizbuzzer/kolyademo/RemoteConsole.java")), StandardCharsets.UTF_8);
    for (String op : new String[]{"session.finish", "score.adjust", "undo", "session.pause", "question.close"}) {
      check(src.contains("command(decided, \"" + op + "\""), op + " uses the scope of the dialog");
      check(!src.contains("command(\"" + op + "\""), op + " never uses the latest state");
    }
    check(src.contains("checkConfirm();"), "poll re-checks an open confirmation");
    // This plain JVM runner has no ConnectivityManager. Keep a wiring guard
    // here; StageJourneyTest exercises cancellation, queued callbacks, close,
    // replacement and loss/reacquisition through Android APIs on SDK 32/35.
    String console = src.replaceAll("\\s+", "");
    check(console.contains("hotspotRequest=LampWifiJoin.join(")
            && console.contains("if(!answered[0])releaseHotspot();"),
        "dismissing an unanswered join releases this console's Wi-Fi request");
    check(console.contains("if(hotspotRequest!=null)hotspotRequest.release();")
            && console.contains("hotspotRequest=null;"),
        "console releases and forgets its own request");
    String join = new String(Files.readAllBytes(Paths.get("src/com/quizbuzzer/kolyademo/LampWifiJoin.java")),
        StandardCharsets.UTF_8).replaceAll("\\s+", "");
    check(join.contains("voidrelease(){if(active!=this)return;")
            && join.contains("manager.unregisterNetworkCallback(this);"),
        "only the active owner may unregister its Wi-Fi callback");
    String arena = new String(Files.readAllBytes(Paths.get("src/com/quizbuzzer/kolyademo/ArenaScreen.java")), StandardCharsets.UTF_8);
    check(arena.contains("ownCode=0;ownUntil=0;"), "link change forgets the self-approval");
    System.out.println("PASS " + checks + " remote scope checks: stale confirmation, new game, restart, address, revision, rehearsal text");
  }
}
