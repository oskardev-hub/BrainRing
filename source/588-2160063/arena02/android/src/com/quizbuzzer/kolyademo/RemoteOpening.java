package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;

/** A private opening prompt, not an alternate engine or a local playlist.
 * Old lamps still let the host start the game and show team cards. */
final class RemoteOpening {
  private RemoteOpening() {}

  static boolean active(JSONObject a) {
    if (!RemoteStage.intro(a) || a.optInt("block",-1)!=0 || a.optBoolean("technical")) return false;
    JSONArray blocks=a.optJSONObject("header").optJSONArray("blocks");
    return blocks!=null && blocks.length()>1;
  }

  static JSONObject data(JSONObject a) {
    JSONObject stage=a.optJSONObject("stage");
    return stage==null || !active(a) ? null : stage.optJSONObject("opening");
  }

  static boolean replay(JSONObject a) {
    JSONObject stage=a.optJSONObject("stage");
    return stage!=null && Boolean.TRUE.equals(stage.opt("cueSupported"));
  }

  static boolean video(JSONObject data,int team) {
    if (team<0 || team>=32) return false;
    if (data==null || !data.has("teamVideos")) return true; // old optional video mode
    long mask=data.optLong("teamVideos",-1);
    return data.opt("teamVideos") instanceof Number && mask>=0 && mask<=0xffffffffL &&
        data.optDouble("teamVideos")==mask && (mask & (1L<<team))!=0;
  }

  static int nextTeam(JSONArray teams,int current) {
    if (teams==null || current<0 || current>=teams.length()) return -1;
    for (int i=current+1;i<teams.length();i++) {
      JSONObject team=teams.optJSONObject(i);
      if (team!=null && team.optBoolean("active",true)) return i;
    }
    return -1;
  }

  private static String time(JSONObject rules,String key,String label) {
    int s=rules.optInt(key,-1);
    if (!(rules.opt(key) instanceof Number) || s<0 || s>3600 || rules.optDouble(key)!=s) return "";
    return label+(s==0?"без обмеження":s+" с")+".\n";
  }

  private static String points(Object value,boolean penalty) {
    String label=penalty?"Помилка: ":"Правильна відповідь: ";
    String sign=penalty?"мінус ":"";
    if ("price".equals(value)) return label+sign+"вартість питання.\n";
    if ("none".equals(value)) return label+"без зміни балів.\n";
    if (!(value instanceof Number)) return "";
    int n=((Number)value).intValue();
    if (n<0 || n>9999 || n!=((Number)value).doubleValue()) return "";
    return label+(n==0?"без зміни балів":sign+n+" "+GameScreen.points(n))+".\n";
  }

  /** Defaults are supplied by the lamp. No assumptions about question-level
   * overrides or the two incompatible ways of judging the auction. */
  static String rules(JSONObject data) {
    if (data==null) return "";
    JSONObject r=data.optJSONObject("rules");
    StringBuilder lines=new StringBuilder();
    if (r!=null && r.opt("buzzer") instanceof Boolean) {
      if (r.optBoolean("buzzer")) {
        lines.append("Відкрийте кнопки після питання. Відповідає команда, яка натиснула першою.\n\n");
        lines.append(time(r,"captureSeconds","Час на натискання: "));
        switch (r.optString("falseStart")) {
          case "ignore": lines.append("Фальстарт не враховується.\n");break;
          case "block": lines.append("Фальстарт: команда пропускає питання.\n");break;
          case "penalty": lines.append("Фальстарт: штраф.\n");break;
          case "block+penalty": lines.append("Фальстарт: штраф і пропуск питання.\n");break;
        }
      } else lines.append("Команду, яка відповідає, обирає ведучий.\n\n");
      lines.append(time(r,"answerSeconds","Час на відповідь: "));
      lines.append(points(r.opt("correct"),false)).append(points(r.opt("wrong"),true));
      if ("lastCorrect".equals(r.optString("chooser")))
        lines.append("Наступне питання обирає команда, яка відповіла правильно.\n");
      if ("rotate".equals(r.optString("chooser")))
        lines.append("Команди обирають питання по черзі.\n");
    }
    switch (data.optString("auction")) {
      case "each": lines.append("\nАукціон: прийміть ставки й оцініть кожну відповідь окремо.\n");break;
      case "highest": lines.append("\nАукціон: прийміть ставки й вислухайте переможця торгів.\n");break;
      case "mixed": lines.append("\nПорядок оцінювання ставок залежить від питання.\n");break;
    }
    return lines.length()==0 ? "" : "Базові налаштування сценарію. Окремі раунди й питання можуть мати свої правила.\n\n"+lines.toString().trim();
  }
}
