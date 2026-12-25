package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONException;

/** Read-only presentation of the operator projection, not a second game engine.
 * The lamp owns every transition. Don't offer an action from a different phase. */
final class RemotePresentation {
  private RemotePresentation() {}

  enum Action { NONE, NEXT, RESUME, FINISH, BOARD, NEXT_ROUND, MANUAL }

  static JSONObject block(JSONObject a) {
    JSONObject header = a.optJSONObject("header");
    JSONArray blocks = header == null ? null : header.optJSONArray("blocks");
    return blocks == null ? null : blocks.optJSONObject(a.optInt("block"));
  }

  /** -1 means the projection is incomplete, not that the round is over.
   * The firmware sends one status (unplayed, played, void) per question. */
  static int remaining(JSONObject a, boolean board) {
    JSONArray qs = a.optJSONArray("questions"), status = a.optJSONArray("status");
    if (qs == null || status == null || qs.length() != status.length()) return -1;
    int q = a.optInt("q", -1), block = a.optInt("block"), count = 0;
    for (int i = 0; i < qs.length(); i++) {
      JSONArray row = qs.optJSONArray(i);
      int mark = status.optInt(i, -1);
      if (row == null || row.optInt(1, -1) < 0 || !(status.opt(i) instanceof Number)
          || mark < 0 || mark > 2 || status.optDouble(i) != mark) return -1;
      if (row.optInt(1) == block && mark == 0 && (board || q < 0 || i > q)) count++;
    }
    return count;
  }

  /** Match the projector's question caption, including mystery-price cells.
   * An undisclosed price must not be read aloud by TalkBack either. */
  static String cellLabel(JSONArray row) {
    Object label = row.opt(5);
    if (label instanceof String && !((String)label).isEmpty()) return (String)label;
    return row.optBoolean(6) ? "?" : String.valueOf(row.optInt(4));
  }

  /** The package allows 12 categories × 16 prices, storage order is free.
   * Zero denotes a real hole, otherwise the value is the immutable q + 1.
   * Neither playing nor cancelling a cell renumbers its neighbours. */
  static final class Board {
    final int[][] cells=new int[12][16];
    int categories,prices;
  }

  static Board board(JSONObject a,JSONObject block) {
    JSONArray qs=a.optJSONArray("questions"),cols=block.optJSONArray("columns"),rows=block.optJSONArray("rows");
    if (qs==null) return null;
    Board result=new Board();
    result.prices=rows==null?0:rows.length();
    result.categories=cols==null?0:cols.length();
    if (result.categories>12 || result.prices>16) return null;
    for (int i=0;i<qs.length();i++) {
      JSONArray row=qs.optJSONArray(i);
      if (row==null || row.optInt(1,-1)!=a.optInt("block")) continue;
      int c=row.optInt(2,-1),r=row.optInt(3,-1);
      if (!(row.opt(2) instanceof Number) || !(row.opt(3) instanceof Number) ||
          c<0 || r<0 || c>=12 || r>=16 || c!=row.optDouble(2) || r!=row.optDouble(3) ||
          cols!=null && c>=cols.length() || rows!=null && r>=rows.length() || result.cells[c][r]!=0) return null;
      result.cells[c][r]=i+1;
      result.categories=Math.max(result.categories,c+1);
      result.prices=Math.max(result.prices,r+1);
    }
    return result;
  }

  static boolean running(JSONObject a) {
    return a != null && "running".equals(a.optString("state")) && !a.optBoolean("packageMissing");
  }

  /** Server authority: the client does not infer this from package type. */
  static boolean questionSealed(JSONObject a) {
    return a!=null && Boolean.TRUE.equals(a.opt("questionSealed"));
  }

  static boolean saved(JSONObject state) {
    JSONObject persist = state == null ? null : state.optJSONObject("persist");
    return persist != null && persist.optBoolean("ok") && !persist.optBoolean("pending")
        && !persist.optBoolean("recoveryFailed");
  }

  static boolean readOnly(JSONObject state) {
    if (state == null) return true;
    JSONObject a = state.optJSONObject("arena");
    return state.optBoolean("readOnly") || a!=null && a.optBoolean("readOnly");
  }

  static boolean permitted(JSONObject state, String op) {
    if (readOnly(state) || !"arena".equals(state.optString("mode"))) return false;
    JSONObject a = state.optJSONObject("arena"), persist = state.optJSONObject("persist");
    if (a == null || persist != null && persist.optBoolean("recoveryFailed")) return false;
    if ("session.recover".equals(op)) return "running".equals(a.optString("state"))
        && Boolean.TRUE.equals(a.opt("packageMissing")) && Boolean.TRUE.equals(a.opt("canRecoverSource"));
    if (a.optBoolean("packageMissing") || "reveal".equals(op) && questionSealed(a)) return false;
    if ("timer.correct".equals(op)) return !RemoteTimerCorrection.waitingForSave(state) && !RemoteTimerCorrection.lanes(state).isEmpty();
    if ("session.resume".equals(op) && RemoteTimerCorrection.blocksResume(state)) return false;
    if ("view".equals(op)) return !RemoteStage.view(a).isEmpty()
        && (running(a) || "finished".equals(a.optString("state")) && saved(state));
    if ("final.next".equals(op)) return saved(state) && RemoteStage.mayAnnounce(a);
    if ("session.classic".equals(op)) return "finished".equals(a.optString("state")) && saved(state)
        && Boolean.TRUE.equals(a.opt("canStartClassic")) && !a.optBoolean("rehearsal");
    if ("session.close".equals(op)) return "finished".equals(a.optString("state")) && saved(state);
    return running(a);
  }

  static String statePath(JSONObject state) {
    if (state == null || state.optLong("rev", -1) < 0) return "state";
    // 602 does not echo flash transitions at an unchanged revision. Read a
    // complete state until the pending result commits, including on old lamps.
    JSONObject persist = state.optJSONObject("persist");
    if (persist != null && !persist.has("pending") && !saved(state)) return "state";
    String path = "state?rev=" + state.optLong("rev") + "&boot=" + state.optLong("boot");
    if (persist != null) path += "&persist=" + (persist.optBoolean("pending") ? 2 : saved(state) ? 1 : 0);
    JSONObject a=state.optJSONObject("arena");
    Object gate=a==null?null:a.opt("timerCorrectionPending");
    // A later hall update can still be pending after the clock revision was
    // saved. The lamp must echo this clock fence independently of revision.
    if (gate instanceof Boolean) path += "&timerGate=" + (Boolean.TRUE.equals(gate) ? 1 : 0);
    // An AI-made game: its page on the laptop changed its controls.
    if (state.has("panel")) path += "&panel=" + state.optLong("panel");
    return path;
  }

  /** The game is a page on the laptop; the lamp's own question is only its carrier. */
  static boolean pageGame(JSONObject a) { return a != null && "hra-vid-shi".equals(a.optString("scenario")); }

  static Action action(JSONObject a) {
    if (!running(a)) return Action.NONE;
    if (a.optBoolean("paused")) return Action.RESUME;
    int q = a.optInt("q", -1);
    String phase = a.optString("phase");
    if ("open".equals(phase)) {
      JSONObject rules = a.optJSONObject("rules");
      return q >= 0 && rules != null && !rules.optBoolean("buzzer", true) ? Action.MANUAL : Action.NONE;
    }
    if ("ready".equals(phase) || "writing".equals(phase)) return q >= 0 ? Action.NEXT : Action.NONE;
    if (!"idle".equals(phase) && !"resolved".equals(phase)) return Action.NONE;
    JSONObject block = block(a);
    if (block == null) return Action.NONE;
    boolean board = "board".equals(block.optString("kind"));
    int remaining = remaining(a, board);
    if (remaining < 0) return Action.NONE;
    // Returning from a resolved board cell must not silently pick the next cell.
    if (board && q >= 0 && "resolved".equals(phase)) return Action.BOARD;
    if (remaining > 0) return board ? Action.NONE : Action.NEXT;
    JSONArray blocks = a.optJSONObject("header").optJSONArray("blocks");
    int next = a.optInt("block") + 1;
    if (next >= blocks.length()) return Action.FINISH;
    JSONObject upcoming = blocks.optJSONObject(next);
    return upcoming == null || upcoming.optBoolean("locked") ? Action.NONE : Action.NEXT_ROUND;
  }

  static String label(JSONObject a) {
    switch (action(a)) {
      case RESUME: return "Продовжити гру";
      case BOARD: return "Назад на поле";
      case FINISH: return "Завершити гру";
      case NEXT_ROUND: return RemoteOpening.active(a) ?
          (a.optBoolean("rehearsal")?"Почати репетицію":"Почати гру") : "Наступний раунд";
      case MANUAL: return "Оберіть команду";
      case NEXT: break;
      default: return "";
    }
    if ("writing".equals(a.optString("phase"))) return "Зупинити час";
    if (!"ready".equals(a.optString("phase"))) return "Наступне питання";
    switch (a.optString("type")) {
      case "written": case "numeric": return "Почати час на запис";
      case "auction": return "Почати ставки";
      case "info": return "Далі";
      case "manual": return "Перейти до оцінювання";
      default: return "Відкрити прийом відповідей";
    }
  }

  static JSONObject timer(JSONObject a) {
    JSONObject consultation = a.optJSONObject("consult");
    return consultation != null && (RemoteTimerCorrection.frozenConsultation(a,consultation) ||
        (consultation.optBoolean("running") || a.optBoolean("paused")) && consultation.optLong("left") > 0)
        ? consultation : a.optJSONObject("timer");
  }

  static boolean nextClue(JSONObject a) {
    String phase = a.optString("phase");
    return running(a) && !a.optBoolean("paused") &&
        "cascade".equals(a.optString("type")) && a.optInt("q", -1) >= 0 &&
        a.optInt("clue") + 1 < a.optInt("clues") &&
        ("ready".equals(phase) || "open".equals(phase) || "answer".equals(phase));
  }

  private static boolean media(JSONObject data, String visibility) {
    JSONArray items = data.optJSONArray("media");
    if (items == null) return false;
    for (int i = 0; i < items.length(); i++) {
      JSONObject item = items.optJSONObject(i);
      if (item != null && visibility.equals(item.optString("show", "question"))) return true;
    }
    return false;
  }

  static boolean canShowText(JSONObject data) {
    if (data == null) return false;
    JSONArray clues = data.optJSONArray("clues");
    return !data.optString("text", "").isEmpty() || clues != null && clues.length() > 0 ||
        media(data, "question");
  }

  static String question(JSONObject data, int clue) {
    if (data == null) return "Завантажуємо текст питання…";
    StringBuilder text = new StringBuilder(data.optString("text", data.optString("title", "")));
    JSONArray clues = data.optJSONArray("clues");
    if (clues != null) for (int i = 0; i <= clue && i < clues.length(); i++) {
      JSONObject item = clues.optJSONObject(i);
      String hint = item == null ? "" : item.optString("text");
      if (hint.isEmpty()) continue;
      if (text.length() > 0) text.append("\n");
      text.append(i + 1).append(". ").append(hint);
    }
    return text.length() > 0 ? text.toString() :
        media(data, "question") ? "Медіапитання · дивіться на ноутбуці" : "Без тексту";
  }

  static String answer(JSONObject data) {
    if (data == null) return "";
    String answer = data.optString("answer", "");
    if (!answer.isEmpty()) return answer;
    if (data.opt("target") instanceof Number) return data.optString("target");
    return media(data, "answer") ? "Медіавідповідь · дивіться на ноутбуці" : "";
  }

  /** A correction must name the exact entry, not merely the current team.
   * The lamp sends an oldest-to-newest journal tail, including consumed entries. */
  static final class Correction {
    final long sequence;
    final String team, description;
    final String score;
    final int question;

    private Correction(long seq, int question, String team, String description, String score) {
      this.question = question;
      this.sequence = seq;
      this.team = team;
      this.description = description;
      this.score = score;
    }

    JSONObject arguments() throws JSONException { return new JSONObject().put("seq", sequence); }
  }

  static Correction latestCorrection(JSONObject a, JSONArray teams) {
    return running(a) && !a.optBoolean("paused") ? lastEntry(a,teams) : null;
  }

  /** Read-only context for a handover. This never grants permission to undo. */
  static String resolvedScore(JSONObject a, JSONArray teams) {
    if (!running(a) || !"resolved".equals(a.optString("phase")) || a.optInt("q",-1)<0) return "";
    Correction recent=lastEntry(a,teams);
    return recent==null || recent.question!=a.optInt("q") || recent.score.isEmpty() ?
        "" : recent.team+" · "+recent.score;
  }

  private static Correction lastEntry(JSONObject a, JSONArray teams) {
    if (teams==null) return null;
    JSONArray journal = a.optJSONArray("journal");
    if (journal == null) return null;
    for (int i = journal.length() - 1; i >= 0; i--) {
      JSONObject e = journal.optJSONObject(i);
      if (e == null || e.optBoolean("undone") || !e.optBoolean("undoable", true)) continue;
      String label;
      switch (e.optString("kind")) {
        case "award": label = "Нарахування"; break;
        case "penalty": label = "Штраф"; break;
        case "falseStart": label = "Фальстарт"; break;
        case "adjust": label = "Корекція"; break;
        case "purchase": label = "Купівля карти"; break;
        case "ability": label = "Застосування карти"; break;
        case "grant": label = "Видача карти"; break;
        default: continue;
      }
      JSONObject team = teams.optJSONObject(e.optInt("team", -1));
      long seq = e.optLong("seq");
      if (team == null || !(e.opt("seq") instanceof Number) || seq < 1 || seq > 0xffffffffL ||
          e.optDouble("seq") != seq) return null;
      int delta = e.optInt("delta"), q = e.optInt("q", -1);
      String name = team.optString("name", "Команда " + (e.optInt("team") + 1));
      return new Correction(seq, q, name, name + " · " + label +
          (delta == 0 ? "" : " " + (delta > 0 ? "+" : "") + delta) +
          (q < 0 ? "" : " · питання " + (q + 1)),RemoteStage.score(team));
    }
    return null;
  }
}
