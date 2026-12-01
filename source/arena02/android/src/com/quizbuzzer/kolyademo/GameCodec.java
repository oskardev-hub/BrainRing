package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/**
 * Versioned local state. Stopwatches use relative offsets, so reboot is safe.
 */
public final class GameCodec {

  public static String encode(Game game, long now) throws JSONException {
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
    o.put("elapsedOpen", Math.max(0, (g.phase == Game.PAUSED ? g.pausedAt : now) - g.openedAt));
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

  public static Game decode(String text, long now) throws JSONException {
    JSONObject root = new JSONObject(text);
    int version=root.optInt("formatVersion",1);
    if(version<1||version>5)throw new JSONException("Unsupported game state version");
    if(version==5){
      JSONArray teams=root.optJSONArray("teams");int count=root.optInt("teamCount",-1);
      if(!root.has("phase")||!root.has("round")||count<1||count>Game.MAX_TEAMS||teams==null||teams.length()!=count)throw new JSONException("Incomplete game state");
      for(int i=0;i<count;i++)if(teams.optJSONObject(i)==null)throw new JSONException("Incomplete team state");
    }
    Game game = read(root, now);
    JSONObject previous = root.optJSONObject("undo");
    if (previous != null)
      game.restoreUndo(read(previous, now), safe(root.optString("undoLabel", "Остання дія"), 80), now);
    if (game.phase == Game.OPEN || game.phase == Game.ARMING || game.phase == Game.WON || game.phase == Game.EXPIRED)
      game.pause(now);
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
      g.scores[i] = limit(t.optInt("score", 0), -9999, 9999);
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
    if(s==null)return "";
    int count=s.codePointCount(0,s.length());
    return count<=24?s:s.substring(0,s.offsetByCodePoints(0,24));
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
