package com.quizbuzzer.kolyademo;

import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Read-only form for the lamp's current question. No phone-side score logic:
 * every saved value is echoed in the next operator snapshot and only the lamp
 * applies awards or closes the bidding. A malformed snapshot gets no editor.
 */
final class RemoteEntryPlan {
  enum Mode { BID, AUCTION, WRITTEN, NUMERIC }
  final Mode mode;
  final boolean each, points;
  final int min, max, step;
  final List<Row> rows = new ArrayList<>();
  final List<Row> tied = new ArrayList<>();
  int filled;

  static final class Row {
    final int id, score;
    final String name;
    final JSONObject entry;
    Row(int id, JSONObject team, JSONObject entry) {
      this.id=id; this.entry=entry;
      score=team.optInt("score"); name=team.optString("name","Команда "+(id+1));
    }
    String value(String key) {
      return !entry.has(key) || entry.isNull(key) ? "" : entry.optString(key);
    }
    String mark() {
      switch (entry.optString("mark")) {
        case "correct": return "правильно";
        case "wrong": return "неправильно";
        case "points": return "бали: "+entry.optInt("points");
        default: return "";
      }
    }
    int bid() { return entry.optInt("bid",-1); }
  }

  private RemoteEntryPlan(Mode mode, JSONObject auction) {
    this.mode=mode;
    each=auction!=null && "each".equals(auction.optString("judge"));
    points=auction!=null && "points".equals(auction.optString("stake","points"));
    min=auction==null ? 0 : auction.optInt("min");
    int limit=auction==null ? 0 : auction.optInt("max");
    max=limit>0 ? Math.min(9999,limit) : 9999;
    step=auction==null ? 1 : Math.max(1,auction.optInt("step"));
  }

  static RemoteEntryPlan read(JSONObject arena, JSONObject question, JSONArray teams) {
    if (!RemotePresentation.running(arena) || arena.optBoolean("paused") || arena.optInt("q",-1)<0
        || teams==null || question==null) return null;
    String phase=arena.optString("phase");
    if (!"entry".equals(phase) && !"bidding".equals(phase)) return null;
    boolean bidding="bidding".equals(phase);
    Mode mode;
    JSONObject auction=null;
    switch (arena.optString("type")) {
      case "auction":
        auction=question.optJSONObject("auction");
        if (auction==null) {
          // An authored auction can omit the settings object entirely. Match
          // the lamp's best/points defaults, but not on missing or invalid data.
          if (question.has("auction") || !"auction".equals(question.optString("type"))) return null;
          auction=new JSONObject();
        }
        String judge=auction.optString("judge","best");
        if (!"each".equals(judge) && !("best".equals(judge) && bidding)) return null;
        mode=bidding ? Mode.BID : Mode.AUCTION;
        break;
      case "written": case "manual": mode=Mode.WRITTEN; break;
      case "numeric": mode=Mode.NUMERIC; break;
      default: return null;
    }
    if (bidding && mode!=Mode.BID) return null;
    JSONArray entries=arena.optJSONArray("entries");
    if (entries==null || entries.length()!=teams.length() || teams.length()>32) return null;
    RemoteEntryPlan plan=new RemoteEntryPlan(mode,auction);
    int high=-1;
    for (int i=0;i<teams.length();i++) {
      JSONObject team=teams.optJSONObject(i), e=entries.optJSONObject(i);
      if (team==null || e==null || !(e.opt("team") instanceof Number) || e.optDouble("team")!=i) return null;
      if (!team.optBoolean("active",true) || team.optBoolean("blocked")) continue;
      if (mode==Mode.AUCTION && !e.has("bid")) continue;
      Row row=new Row(i,team,e);
      plan.rows.add(row);
      if (mode==Mode.BID || mode==Mode.AUCTION) {
        if (e.has("bid") && (!(e.opt("bid") instanceof Number) || row.bid()<0 || row.bid()>9999 ||
            e.optDouble("bid")!=row.bid())) return null;
        if (mode==Mode.BID && row.bid()>=0 && row.bid()>=high) {
          if (row.bid()>high) plan.tied.clear();
          high=row.bid();
          plan.tied.add(row);
        }
      }
      if (mode==Mode.NUMERIC && e.has("value") && !(e.opt("value") instanceof Number)) return null;
      if (mode==Mode.BID ? row.bid()>=0 : mode==Mode.NUMERIC ? e.has("value") : !row.mark().isEmpty()) plan.filled++;
    }
    return plan.rows.isEmpty() ? null : plan;
  }

  boolean canCommit() {
    if (mode==Mode.AUCTION) return filled==rows.size();
    return filled>0 || mode==Mode.BID && each; // All teams may pass in the original scenario.
  }

  String label(Row row) {
    String name=row.name+" · ";
    switch (mode) {
      case BID: return name+(row.bid()<0 ? "додати ставку" : "ставка "+row.bid());
      case NUMERIC: return name+(row.value("value").isEmpty() ? "ввести число" : row.value("value"));
      case AUCTION: name+=row.bid()+" · "; break;
      default: break;
    }
    return name+(row.mark().isEmpty() ? "оцінити" : row.mark());
  }

  String title() {
    switch(mode) {
      case BID: return "Ставки команд";
      case NUMERIC: return "Числа команд";
      case AUCTION: return "Оцініть усі ставки";
      default: return "Оцініть відповіді";
    }
  }

  String hint() {
    switch(mode) {
      case BID: return (each ? "Грають усі, хто зробив ставку." : "Грає команда з найвищою ставкою.")
          + (step>1 ? " Крок: "+step+"." : "");
      case NUMERIC: return "Введіть відповіді. Бали за місця нарахує лампа.";
      case AUCTION: return "Бали зміняться тільки після підтвердження.";
      default: return "Торкніться команди. Перевірте оцінки перед нарахуванням.";
    }
  }

  String commitLabel() {
    return mode==Mode.BID ? "Закрити ставки" : "Зафіксувати результати";
  }

  String summary() {
    StringBuilder out = new StringBuilder();
    for (Row row: rows) {
      if (out.length()>0) out.append("\n");
      if (mode==Mode.BID && row.bid()<0) out.append(row.name).append(" · пас");
      else if (mode==Mode.NUMERIC && !row.entry.has("value") || mode==Mode.WRITTEN && row.mark().isEmpty())
        out.append(row.name).append(" · без оцінки");
      else out.append(label(row));
    }
    return out.toString();
  }

  /** Accept an ordinary Ukrainian decimal keyboard, not Java hex, Infinity or trailing junk. */
  Number parse(String raw, Row row) {
    String value=raw.trim().replace(',','.');
    if (value.length()>32) throw new IllegalArgumentException("Число задовге.");
    if (mode==Mode.NUMERIC) {
      // The lamp returns a JSON number; the phone may format it as 1.0E-7.
      if (!value.matches("[-+]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][-+]?[0-9]+)?")) throw new IllegalArgumentException("Введіть число, наприклад 12,5.");
      double parsed=Double.parseDouble(value);
      if (Double.isInfinite(parsed) || Double.isNaN(parsed) ||
          (parsed==0 && value.split("[eE]",2)[0].matches(".*[1-9].*")))
        throw new IllegalArgumentException("Перевірте число.");
      return parsed;
    }
    int number;
    if (mode==Mode.BID && !value.matches("[0-9]+")) throw new IllegalArgumentException("Введіть цілу невід’ємну ставку.");
    try { number=Integer.parseInt(value); }
    catch (NumberFormatException e) { throw new IllegalArgumentException("Введіть ціле число."); }
    if (mode==Mode.BID) {
      if (number<min || number>max) throw new IllegalArgumentException("Ставка: від "+min+" до "+max+".");
      if (number%step!=0) throw new IllegalArgumentException("Крок ставки: "+step+".");
      if (points && number>row.score) throw new IllegalArgumentException("У команди "+row.score+" балів. Зменште ставку або пропустіть.");
    } else if (number==Integer.MIN_VALUE) throw new IllegalArgumentException("Завелике число.");
    return number;
  }
}
