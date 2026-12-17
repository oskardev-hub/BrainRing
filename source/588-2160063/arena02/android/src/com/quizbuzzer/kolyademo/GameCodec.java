package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/**
 * Versioned local state. Stopwatches use relative offsets, so reboot is safe.
 */
public final class GameCodec {

  public static String encode(Game game, long now) throws JSONException {
    // A lifecycle save/export can occur between frames, even on a deadline.
    // Resolve the local clock on a copy so its score, queue and undo describe
    // one instant. Never infer a verdict for a lamp-owned game.
    if (!game.externalControl && (game.phase == Game.WON ||
        game.phase == Game.OPEN && game.waitSeconds > 0)) {
      game = game.detachedCopy();
      game.tick(now);
    }
    JSONObject root = node(game, now);
    root.put("formatVersion", 5);
    if (game.canUndo()) {
      root.put("undo", node(game.undoState(), game.undoReference()));
      root.put("undoLabel", game.undoLabel);
    }
    return root.toString();
  }

  private static JSONObject node(Game g, long now) throws JSONException {
    JSONObject o = new JSONObject();
    o.put("teamCount",g.teamCount);
    o.put("falseStartBlock", g.falseStartBlock);
    o.put("falseStartPoint", g.falseStartPoint);
    o.put("falseStartPenalty", g.falseStartPenalty);
    o.put("autoAdvance", g.autoAdvance);
    o.put("waitSeconds", g.waitSeconds);
    o.put("attemptLimit", g.attemptLimit);
    o.put("wrongMode", g.wrongMode);
    o.put("timeoutMode", g.timeoutMode);
    o.put("maxQuestions", g.maxQuestions);
    o.put("targetScore", g.targetScore);
    o.put("endReason", g.endReason);
    o.put("phase", g.phase);
    o.put("pausedPhase", g.pausedPhase);
    o.put("round", g.round);
    o.put("winner", g.winner);
    o.put("seconds", g.seconds);
    o.put("points", g.points);
    o.put("wrongPenalty", g.wrongPenalty);
    o.put("brightness", g.brightness);
    o.put("sound", g.sound);
    o.put("useQueue", g.useQueue);
    o.put("penalty", false);
    o.put("resolved", g.resolved);
    o.put("question", g.question);
    o.put("result", g.result);
    o.put("reaction", g.reactionMs);
    o.put("answerLeft", g.answerLeft);
    // An idle game can have openedAt == 0 on a phone with weeks of uptime.
    // Keep the same seven-day bound as the importer and the legacy decoder.
    long observedAt = g.phase == Game.PAUSED ? g.pausedAt :
        g.externalControl && g.phase == Game.OPEN ? g.lastTick : now;
    o.put("elapsedOpen", bound(observedAt - g.openedAt, 0, 604800000L));
    o.put("earlyTeam", g.earlyTeam);
    JSONArray ts = new JSONArray();
    for (int i = 0; i < g.teamCount; i++) {
      JSONObject t = new JSONObject();
      t.put("attempts", g.attempts[i]);
      t.put("color", g.colors[i]);
      t.put("name", g.names[i]);
      t.put("active", g.active[i]);
      t.put("manual", g.manual[i]);
      t.put("excluded", g.excluded[i]);
      t.put("rejected", g.rejected[i]);
      t.put("score", g.scores[i]);
      t.put("falseStarts", g.falseStarts[i]);
      t.put("pressTime", g.pressTimes[i]);
      ts.put(t);
    }
    o.put("teams", ts);
    JSONArray order = new JSONArray();
    for (Integer i : g.order) order.put(i);
    o.put("order", order);
    JSONArray h = new JSONArray();
    for (String s : g.history) h.put(s);
    o.put("history", h);
    return o;
  }

  private static boolean integer(Object value, int min, int max) {
    if (!(value instanceof Number)) return false;
    double n = ((Number) value).doubleValue();
    return n >= min && n <= max && n == Math.rint(n);
  }

  // A current save always has a complete scoreboard. Avoid turning a malformed
  // number into a different result through optInt/optLong conversions.
  private static boolean completeScoreboard(JSONObject node) {
    if (!integer(node.opt("teamCount"), 1, Game.MAX_TEAMS)
        || !integer(node.opt("phase"), Game.READING, Game.GAME_OVER)
        || !integer(node.opt("round"), 1, 1000000)) return false;
    JSONArray teams = node.optJSONArray("teams");
    if (teams == null || teams.length() != node.optInt("teamCount")) return false;
    for (int i = 0; i < teams.length(); i++) {
      JSONObject t = teams.optJSONObject(i);
      if (t == null || !(t.opt("name") instanceof String)
          || !integer(t.opt("score"), -Integer.MAX_VALUE, Integer.MAX_VALUE)) return false;
    }
    return true;
  }

  public static Game decode(String text, long now) throws JSONException {
    JSONObject root = new JSONObject(text);
    int version=root.optInt("formatVersion",1);
    if(version<1||version>5)throw new JSONException("Unsupported game state version");
    if(version==5 && !completeScoreboard(root)) throw new JSONException("Incomplete game state");
    Game game = read(root, now);
    JSONObject previous = root.optJSONObject("undo");
    // An incomplete optional undo must not wipe a valid current scoreboard.
    // Keep the v1–4 migration path, where older snapshots may omit fields.
    if (previous != null && (version < 5 || completeScoreboard(previous)))
      game.restoreUndo(read(previous, now), safe(root.optString("undoLabel", "Остання дія"), 80), now);
    if (game.phase == Game.OPEN || game.phase == Game.ARMING || game.phase == Game.WON || game.phase == Game.EXPIRED) {
      // Restore is not a host action. pause() would tick an expired reading
      // from an older lamp snapshot and could advance to the next question.
      game.pausedPhase = game.phase;
      game.phase = Game.PAUSED;
    }
    game.releaseAll(now);
    return game;
  }

  private static Game read(JSONObject o, long now) throws JSONException {
    Game g = new Game();g.resize(limit(o.optInt("teamCount",4),1,Game.MAX_TEAMS));
    g.falseStartBlock = o.optBoolean("falseStartBlock", false);
    g.falseStartPoint = o.optBoolean("falseStartPoint", false);
    g.falseStartPenalty = limit(o.optInt("falseStartPenalty", 1), 1, 20);
    g.autoAdvance = o.optBoolean("autoAdvance", true);
    g.waitSeconds = limit(o.optInt("waitSeconds", 0), 0, 120);
    g.phase = limit(o.optInt("phase", 0), 0, 7);
    g.attemptLimit = limit(o.optInt("attemptLimit", 1), 0, 255);
    g.wrongMode = limit(o.optInt("wrongMode", 0), 0, 1);
    g.timeoutMode = limit(o.optInt("timeoutMode", 0), 0, 2);
    g.maxQuestions = limit(o.optInt("maxQuestions", 0), 0, 500);
    g.targetScore = limit(o.optInt("targetScore", 0), 0, 9999);
    g.endReason = safe(o.optString("endReason", ""), 256);
    g.pausedPhase = limit(o.optInt("pausedPhase", 0), 0, 6);
    if (g.pausedPhase == Game.PAUSED)
      g.pausedPhase = Game.READING;
    g.round = limit(o.optInt("round", 1), 1, 1000000);
    g.winner = o.optInt("winner", -1);
    if (g.winner < 0 || g.winner >= g.teamCount)
      g.winner = -1;
    g.seconds = o.optInt("seconds", 30);
    if (g.seconds < 5 || g.seconds > 300)
      g.seconds = 30;
    g.points = limit(o.optInt("points", 1), 1, 20);
    g.wrongPenalty = limit(o.optInt("wrongPenalty", 0), 0, 20);
    g.brightness = 100;
    g.sound = o.optBoolean("sound", true);
    g.useQueue = o.optBoolean("useQueue", true);
    g.penalty = false;
    g.resolved = o.optBoolean("resolved", false);
    g.question = safe(o.optString("question", ""), 200);
    g.result = safe(o.optString("result", g.resolved ? "Правильна відповідь" : "Питання завершено"), 256);
    g.reactionMs = bound(o.optLong("reaction", 0), 0, 604800000L);
    long oldWon = o.optLong("won", now);
    long fallback = (oldWon <= now && oldWon >= 0) ? Math.max(0, g.seconds * 1000L - (now - oldWon)) : g.seconds * 1000L;
    g.answerLeft = bound(o.optLong("answerLeft", fallback), 0, 600000);
    long elapsed = o.has("elapsedOpen") ? o.optLong("elapsedOpen", 0) : (g.phase == Game.PAUSED ? o.optLong("pausedAt", now) : now) - o.optLong("opened", now);
    elapsed = bound(elapsed, 0, 604800000L);
    g.openedAt = now - elapsed;
    g.pausedAt = g.lastTick = g.wonAt = now;
    boolean answering = g.phase == Game.WON || g.phase == Game.EXPIRED || g.phase == Game.PAUSED && (g.pausedPhase == Game.WON || g.pausedPhase == Game.EXPIRED);
    if (answering && g.winner < 0) {
      g.phase = Game.READING;
      g.resolved = false;
    }
    if (g.phase == Game.WON && g.answerLeft == 0)
      g.phase = Game.EXPIRED;
    g.earlyTeam = o.optInt("earlyTeam", -1);
    if (g.earlyTeam < 0 || g.earlyTeam >= g.teamCount || g.phase != Game.READING)
      g.earlyTeam = -1;
    JSONArray teams = o.optJSONArray("teams");
    for (int i = 0; i < g.teamCount; i++) {
      JSONObject t = teams == null ? null : teams.optJSONObject(i);
      if (t == null)
        continue;
      g.colors[i] = t.optInt("color", g.colors[i]) | 0xff000000;
      String name = safeName(t.optString("name", g.names[i])).trim();
      if (name.length() > 0)
        g.names[i] = name;
      g.active[i] = t.optBoolean("active", true);
      g.manual[i] = t.optBoolean("manual", false);
      g.excluded[i] = t.optBoolean("excluded", false);
      g.rejected[i] = t.optBoolean("rejected", false);
      g.attempts[i] = limit(t.optInt("attempts", g.rejected[i] ? 1 : 0), 0, 1000000);
      g.scores[i] = Game.scoreValue(t.optLong("score", 0));
      g.falseStarts[i] = limit(t.optInt("falseStarts", 0), 0, 10000);
      g.pressTimes[i] = bound(t.optLong("pressTime", -1), -1, 604800000L);
    }
    JSONArray order = o.optJSONArray("order");
    if (order != null)
      for (int n = 0; n < order.length() && g.order.size() < g.teamCount; n++) {
        int i = order.optInt(n, -1);
        if (i >= 0 && i < g.teamCount && !g.order.contains(i) && g.pressTimes[i] >= 0)
          g.order.add(i);
      }
    if (answering && g.winner >= 0 && g.pressTimes[g.winner] < 0) {
      g.pressTimes[g.winner] = g.reactionMs;
      g.order.add(0, g.winner);
    }
    JSONArray history = o.optJSONArray("history");
    if (history != null)
      for (int n = 0; n < history.length() && g.history.size() < 150; n++) g.history.add(safe(history.optString(n, ""), 512));
    return g;
  }

  private static int limit(int n, int lo, int hi) {
    return Math.max(lo, Math.min(hi, n));
  }

  private static long bound(long n, long lo, long hi) {
    return Math.max(lo, Math.min(hi, n));
  }

  private static String safeName(String s){
    return TeamNames.prefix(s,TeamNames.MAX_CODEPOINTS);
  }

  private static String safe(String s, int max) {
    if (s == null)
      return "";
    if (s.length() <= max)
      return s;
    int end = max;
    if (Character.isHighSurrogate(s.charAt(end - 1)))
      end--;
    return s.substring(0, end);
  }
}
