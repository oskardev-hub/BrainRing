package com.quizbuzzer.kolyademo;

/**
 * Last-known-good game storage. The storage adapter must use synchronous atomic commit.
 */
public final class GameStateJournal {

  public interface Storage {

    String get(String key);

    boolean put(String current, String backup);
  }

  private GameStateJournal() {
  }

  static Game decodeStored(String text,long now)throws Exception{
    org.json.JSONObject root=new org.json.JSONObject(text);
    org.json.JSONArray teams=root.optJSONArray("teams");
    int count=root.optInt("teamCount",4);
    if(!root.has("phase")||!root.has("round")||count<1||count>Game.MAX_TEAMS||
       teams==null||teams.length()!=count)throw new org.json.JSONException("Incomplete saved game");
    for(int i=0;i<count;i++){
      org.json.JSONObject team=teams.optJSONObject(i);
      if(team==null||!(team.opt("score") instanceof Number)||
         !team.has("name"))throw new org.json.JSONException("Incomplete saved team");
    }
    return GameCodec.decode(text,now);
  }

  public static Game restore(String primary, String backup, long now) throws Exception {
    Exception first = null;
    if (primary != null && !primary.isEmpty())
      try {
        return decodeStored(primary, now);
      } catch (Exception e) {
        first = e;
      }
    if (backup != null && !backup.isEmpty())
      try {
        return decodeStored(backup, now);
      } catch (Exception e) {
        if (first == null)
          first = e;
      }
    if (first != null)
      throw first;
    return new Game();
  }

  public static boolean save(Game game, long now, Storage backend) throws Exception {
    String newData = GameCodec.encode(game, now);
    // Read the previous valid primary before committing; never back up corrupt data.
    String old = backend.get("game");
    String oldBackup = backend.get("game_backup");
    String backup = oldBackup;
    if (old != null && !old.isEmpty()) {
      try {
        decodeStored(old, now);
        backup = old;
      } catch (Exception ignored) {
      }
    }
    if (backup == null)
      backup = "";
    return backend.put(newData, backup);
  }

  public static String rules(Game game) {
    try {
      // User-requested rules live separately from ESP-origin snapshots, for recovery.
      org.json.JSONObject obj = new org.json.JSONObject();
      obj.put("falseStartBlock", game.falseStartBlock).put("falseStartPoint", game.falseStartPoint).put("falseStartPenalty", game.falseStartPenalty);
      obj.put("autoAdvance", game.autoAdvance).put("waitSeconds", game.waitSeconds);
      obj.put("attemptLimit", game.attemptLimit).put("wrongMode", game.wrongMode);
      obj.put("timeoutMode", game.timeoutMode).put("maxQuestions", game.maxQuestions);
      obj.put("targetScore", game.targetScore).put("seconds", game.seconds);
      obj.put("points", game.points).put("wrongPenalty", game.wrongPenalty);
      obj.put("useQueue", game.useQueue).put("sound", game.sound);
      return obj.toString();
    } catch (Exception e) {
      throw new IllegalStateException("Rules encode failed", e);
    }
  }

  /** Only the rules that differ from {@code base}, in the format of {@link #rules}. */
  static String changedRules(Game base, Game wanted) {
    try {
      org.json.JSONObject from = new org.json.JSONObject(rules(base)), to = new org.json.JSONObject(rules(wanted));
      org.json.JSONObject changed = new org.json.JSONObject();
      for (java.util.Iterator<String> it = to.keys(); it.hasNext();) {
        String key = it.next();
        if (!to.get(key).equals(from.get(key))) changed.put(key, to.get(key));
      }
      return changed.toString();
    } catch (org.json.JSONException e) {
      throw new IllegalStateException("Rules encode failed", e);
    }
  }

  static void readRules(Game g, String raw) {
    if (raw == null || raw.isEmpty()) return;
    try {
      org.json.JSONObject o = new org.json.JSONObject(raw);
      g.falseStartBlock = o.optBoolean("falseStartBlock", g.falseStartBlock);
      g.falseStartPoint = o.optBoolean("falseStartPoint", g.falseStartPoint);
      g.falseStartPenalty = o.optInt("falseStartPenalty", g.falseStartPenalty);
      g.autoAdvance = o.optBoolean("autoAdvance", g.autoAdvance);
      g.waitSeconds = o.optInt("waitSeconds", g.waitSeconds);
      g.attemptLimit = o.optInt("attemptLimit", g.attemptLimit);
      g.wrongMode = o.optInt("wrongMode", g.wrongMode);
      g.timeoutMode = o.optInt("timeoutMode", g.timeoutMode);
      g.maxQuestions = o.optInt("maxQuestions", g.maxQuestions);
      g.targetScore = o.optInt("targetScore", g.targetScore);
      g.seconds = o.optInt("seconds", g.seconds);
      g.points = o.optInt("points", g.points);
      g.wrongPenalty = o.optInt("wrongPenalty", g.wrongPenalty);
      g.useQueue = o.optBoolean("useQueue", g.useQueue);
      g.sound = o.optBoolean("sound", g.sound);
    } catch (org.json.JSONException ignored) {
    }
  }

  public static boolean matchesRules(Game g, String raw) {
    if (raw == null || raw.isEmpty())
      return false;
    try {
      org.json.JSONObject o = new org.json.JSONObject(raw);
      return g.falseStartBlock == o.optBoolean("falseStartBlock", false) && g.falseStartPoint == o.optBoolean("falseStartPoint", false) && g.falseStartPenalty == o.optInt("falseStartPenalty", 1) && g.autoAdvance == o.optBoolean("autoAdvance", true) && g.waitSeconds == o.optInt("waitSeconds", 0) && g.attemptLimit == o.optInt("attemptLimit", 1) && g.wrongMode == o.optInt("wrongMode", 0) && g.maxQuestions == o.optInt("maxQuestions", 0) && g.targetScore == o.optInt("targetScore", 0) && g.seconds == o.optInt("seconds", 30) && g.points == o.optInt("points", 1) && g.wrongPenalty == o.optInt("wrongPenalty", 0) && g.useQueue == o.optBoolean("useQueue", true);
    } catch (Exception ignored) {
      return false;
    }
  }
}
