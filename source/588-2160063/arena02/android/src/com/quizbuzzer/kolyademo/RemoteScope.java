package com.quizbuzzer.kolyademo;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * What a remote action was decided on: the lamp address, its boot, the game
 * session, the state revision, the question and the answering team the host
 * saw. A confirmation dialog keeps the scope from the moment it opened, so a
 * game the laptop replaced in the meantime can never be finished or rescored
 * by a late tap (the lamp refuses a stale scope with 409, and the phone closes
 * the dialog before that).
 */
final class RemoteScope {
  final String address;
  final long boot, session, rev;
  final int question, player;

  RemoteScope(String address, long boot, long session, long rev, int question, int player) {
    this.address = address == null ? "" : address;
    this.boot = boot; this.session = session; this.rev = rev; this.question = question; this.player = player;
  }

  /** The scope of the state the screen shows now; null without a usable state. */
  static RemoteScope of(String address, JSONObject state) {
    if (state == null || address == null || address.isEmpty()) return null;
    long rev = state.optLong("rev", -1);
    if (rev < 0) return null; // a command just went out: wait for the next whole state
    JSONObject a = state.optJSONObject("arena");
    return new RemoteScope(address, state.optLong("boot"), a == null ? 0 : a.optLong("session"), rev,
        a == null ? -1 : a.optInt("q", -1), a == null ? -1 : a.optInt("player", -1));
  }

  /** Same lamp boot and the same game: false after a restart, a new game or another address. */
  boolean sameGame(RemoteScope o) {
    return o != null && address.equals(o.address) && boot == o.boot && session == o.session;
  }

  /** Nothing changed at all since the host decided. */
  boolean same(RemoteScope o) {
    return sameGame(o) && rev == o.rev && question == o.question && player == o.player;
  }

  /** Adds the lamp's scope fields to a command body (ScenarioService::scope). */
  JSONObject stamp(JSONObject body) throws JSONException {
    return body.put("boot", boot).put("session", session).put("expectedRev", rev);
  }

  /** Same words as the laptop console: a rehearsal is never written to the history (ScenarioService::archive). */
  static String finishMessage(boolean rehearsal) {
    return rehearsal ? "Підсумки репетиції побачать глядачі. Репетиція не записується в історію."
        : "Підсумки побачать глядачі, гра збережеться в історії.";
  }

  @Override public String toString() {
    return address + "/" + boot + "/" + session + "@" + rev + " q" + question + " p" + player;
  }
}
