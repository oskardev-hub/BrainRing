package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Describes the lamp's selected scene, not a promise that a projector rendered it.
 * An old operator projection may omit view altogether; keep its legacy controls,
 * but never send a new show command or advertise a capability based on a guess.
 */
final class RemoteStage {
  private RemoteStage() {}

  static String view(JSONObject a) {
    JSONObject stage = a.optJSONObject("stage");
    Object root = a.opt("view"), nested = stage == null ? null : stage.opt("view");
    if (root == null && nested == null) return ""; // legacy
    if (root instanceof String && nested != null && !root.equals(nested)) return "unknown";
    Object value = root == null ? nested : root;
    return value instanceof String && !((String)value).isEmpty() ? (String)value : "unknown";
  }

  static boolean automatic(JSONObject a) {
    String v = view(a);
    return v.isEmpty() || "auto".equals(v);
  }

  static boolean onStage(JSONObject a) {
    return RemotePresentation.running(a) && !a.optBoolean("paused") && !a.optBoolean("technical")
        && a.optInt("q",-1)>=0 && automatic(a) && (!a.has("publicView") || "question".equals(a.opt("publicView")));
  }

  /** The 606 lamp reports the public output of this very revision. It
   * cannot tell us whether the projector is physically connected. */
  static String audience(JSONObject a) {
    String output=a.optString("publicView");
    switch (output) {
      case "question": return onStage(a) ? scene(a) : "стан невідомий";
      case "pause": return "пауза";
      case "blank": return "чорний екран";
      case "board": return "поле";
      case "scores": return "рахунок";
      case "results": return "підсумки";
      case "final": return "нагородження";
      case "intro": return "intro".equals(view(a)) ? "інтро" : "вступ";
      case "prize": return "приз";
      case "dice": return "жеребкування";
      case "team": return "team".equals(view(a)) ? scene(a) : "команда";
      case "logo":
        // Card/lineup use a safe root logo on old screens. New hall
        // clients take their scene only from the matching stage DTO.
        JSONObject stage=a.optJSONObject("stage");
        if (stage!=null && "card".equals(view(a)) && stage.optJSONObject("team")!=null) return scene(a);
        if (stage!=null && "lineup".equals(view(a)) && stage.optJSONArray("lineup")!=null) return scene(a);
        return "заставка";
      default: return "стан невідомий";
    }
  }

  static boolean intro(JSONObject a) {
    JSONObject block = RemotePresentation.block(a);
    return RemotePresentation.running(a) && a.optInt("q",-1)<0 && !a.optBoolean("paused")
        && block != null && "info".equals(block.optString("kind"));
  }

  static boolean supportsCards(JSONObject a) {
    JSONObject stage = a.optJSONObject("stage");
    return stage != null && Boolean.TRUE.equals(stage.opt("lineupSupported"));
  }

  static int teamOnScreen(JSONObject a) {
    if (!"team".equals(view(a)) && !"card".equals(view(a))) return -1;
    JSONObject stage = a.optJSONObject("stage");
    JSONObject team = stage == null ? null : stage.optJSONObject("team");
    return team == null ? -1 : team.optInt("index",-1);
  }

  static String scene(JSONObject a) {
    // Match publicView() rather than the last private choice: a paused
    // video is covered, but a still team card and a blackout stay up.
    if (a.optBoolean("paused") || a.optBoolean("technical")) {
      JSONObject stage=a.optJSONObject("stage");
      JSONObject team=stage==null ? null : stage.optJSONObject("team");
      JSONObject media="team".equals(view(a)) && team!=null ? team.optJSONObject("video") :
          "intro".equals(view(a)) && stage!=null ? stage.optJSONObject("intro") : null;
      if (media!=null && "video".equals(media.optString("type"))) return "пауза";
    }
    switch (view(a)) {
      case "blank": return "чорний екран";
      case "logo": return "заставка";
      case "scores": case "board":
        // ScenarioProjection::publicView supersedes a score/board cut on
        // pause or finish; explicit show scenes (card, logo…) stay in front.
        if ("finished".equals(a.optString("state"))) return "підсумки";
        if (a.optBoolean("paused") || a.optBoolean("technical")) return "пауза";
        return "scores".equals(view(a)) ? "рахунок" : "поле";
      case "team": case "card":
        JSONObject stage = a.optJSONObject("stage");
        JSONObject team = stage == null ? null : stage.optJSONObject("team");
        return team == null ? "команда" : team.optString("name","команда");
      case "lineup": return "усі команди";
      case "intro": return "вступ";
      case "dice": return "жеребкування";
      case "final": return "нагородження";
      case "prize": return "приз";
      case "auto":
        if ("finished".equals(a.optString("state"))) return "підсумки";
        if (a.optBoolean("paused") || a.optBoolean("technical")) return "пауза";
        if (a.optInt("q",-1)>=0) {
          if (RemotePresentation.questionSealed(a)) return "ставки без питання";
          if (!(a.opt("answerShown") instanceof Boolean)) return "стан невідомий";
          if (a.optBoolean("answerShown")) return "відповідь";
          if (!(a.opt("textShown") instanceof Boolean)) return "стан невідомий";
          if (a.optBoolean("textShown")) return "питання";
          return "без тексту питання";
        }
        if (intro(a)) return "вступ";
        JSONObject block = RemotePresentation.block(a);
        return block != null && "board".equals(block.optString("kind")) ? "поле" : "заставка";
      default: return "стан невідомий";
    }
  }

  /** A snapshot score is not a projected reward. Never add a verdict
   * locally or fill an absent score with zero on handover. */
  static String score(JSONObject team) {
    if (team==null || !team.optBoolean("active",true) || !(team.opt("score") instanceof Number)) return "";
    int points=team.optInt("score");
    if (team.optDouble("score")!=points) return "";
    return points+" "+GameScreen.points(points);
  }

  /** Final reveals are per active team even when two places are tied. */
  static JSONObject ceremony(JSONObject a) {
    JSONObject stage = a.optJSONObject("stage");
    JSONObject finals = stage == null ? null : stage.optJSONObject("final");
    if (finals == null || !(finals.opt("shown") instanceof Number) || !(finals.opt("total") instanceof Number)) return null;
    int shown = finals.optInt("shown"), total = finals.optInt("total");
    return total > 0 && total <= 32 && shown >= 0 && shown <= total &&
        shown == finals.optDouble("shown") && total == finals.optDouble("total") ? finals : null;
  }

  static boolean mayAnnounce(JSONObject a) {
    JSONObject f = ceremony(a);
    return f != null && "finished".equals(a.optString("state")) && "final".equals(view(a))
        && f.optInt("shown") < f.optInt("total");
  }

  static String nextAward(JSONObject a, JSONArray teams) {
    JSONObject finalState=ceremony(a);
    if (finalState==null || teams==null) return "";
    JSONArray ranking=finalState.optJSONArray("ranking");
    if (ranking==null || ranking.length()!=finalState.optInt("total")) return "";
    JSONObject award=ranking.optJSONObject(ranking.length()-1-finalState.optInt("shown"));
    JSONObject team=award==null ? null : teams.optJSONObject(award.optInt("team",-1));
    if (team==null || !team.optBoolean("active",true) || award.optInt("place")<1) return "";
    return award.optInt("place")+" місце · "+team.optString("name","Команда");
  }

  static String leaders(JSONArray teams) {
    if (teams == null) return "";
    int high = Integer.MIN_VALUE, count = 0;
    StringBuilder names = new StringBuilder();
    for (int i=0; i<teams.length(); i++) {
      JSONObject team = teams.optJSONObject(i);
      if (team == null || !team.optBoolean("active",true)) continue;
      if (!(team.opt("score") instanceof Number)) return "";
      int points = team.optInt("score");
      if (points < high) continue;
      if (points > high) { names.setLength(0); count=0; high=points; }
      if (count++ > 0) names.append(" · ");
      names.append(team.optString("name","Команда "+(i+1)));
    }
    return count == 0 ? "" : names.toString();
  }

  static String pausedContext(JSONObject a, JSONArray teams) {
    JSONObject t = RemotePresentation.timer(a);
    boolean consult = t != null && t == a.optJSONObject("consult");
    int index = consult ? t.optInt("team",-1) : a.optInt("player",-1);
    JSONObject team = teams == null ? null : teams.optJSONObject(index);
    if (team != null && team.optBoolean("active",true) && (consult || "answer".equals(a.optString("phase")))) {
      String score=score(team);
      return (consult ? "Обговорює: " : "Відповідає: ") + team.optString("name","Команда "+(index+1)) +
          (score.isEmpty() ? "" : " · "+score);
    }
    switch (a.optString("phase")) {
      case "open": return "Прийом відповідей зупинено";
      case "ready": return "Далі прочитайте питання";
      case "resolved": return "Питання завершено";
      case "writing": return "Час на запис зупинено";
      case "entry": return "Оцінювання зупинено";
      case "bidding": return "Прийом ставок зупинено";
      default: return "Поверніться до гри, коли будете готові";
    }
  }

  static String clock(long millis) {
    long seconds = (Math.max(0,millis)+999)/1000;
    return seconds >= 60 ? (seconds/60)+":"+String.format(java.util.Locale.ROOT,"%02d",seconds%60) : String.valueOf(seconds);
  }
}
