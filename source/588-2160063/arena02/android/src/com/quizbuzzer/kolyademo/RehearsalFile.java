package com.quizbuzzer.kolyademo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

/** Explicit file import is stricter than last-known-good storage recovery.
 * It never uploads a score, rule or command to a controller. */
public final class RehearsalFile {
  public static final int MAX_BYTES = 1024 * 1024;
  private RehearsalFile() {}

  public static Game read(InputStream input, long now) throws Exception {
    if (input == null) throw new IOException("Файл недоступний");
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    byte[] buffer = new byte[8192];
    int count;
    while ((count = input.read(buffer)) != -1) {
      if (Thread.currentThread().isInterrupted()) throw new java.io.InterruptedIOException();
      if (count > MAX_BYTES - out.size()) throw new IOException("Файл завеликий: максимум 1 МБ");
      out.write(buffer, 0, count);
    }
    String text = StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(out.toByteArray())).toString();
    return decode(text, now);
  }

  public static Game decode(String text, long now) throws Exception {
    if (text == null || text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES)
      throw new JSONException("Некоректний розмір файлу");
    if(text.startsWith("\ufeff"))text=text.substring(1);
    nesting(text);
    JSONTokener parser=new JSONTokener(text);
    Object parsed=parser.nextValue();
    if(!(parsed instanceof JSONObject)||parser.nextClean()!=0)throw new JSONException("Некоректний JSON-файл гри");
    JSONObject root = (JSONObject)parsed;
    integer(root, "formatVersion", 1, 5, false);
    validate(root);
    if (root.has("undo")) {
      JSONObject undo = root.optJSONObject("undo");
      if (undo == null || undo.has("undo")) throw new JSONException("Некоректне збереження скасування");
      validate(undo);
      string(root, "undoLabel", 80, false);
    }
    // Existing versions 1–5 keep their migration rules. Active timers resume
    // paused and held buttons are released by the canonical codec.
    Game game = GameStateJournal.decodeStored(text, now);
    game.externalControl = false;
    return game;
  }

  private static void nesting(String text)throws JSONException{
    int depth=0;boolean quoted=false,escaped=false;
    for(int i=0;i<text.length();++i){
      char ch=text.charAt(i);
      if(quoted){if(escaped)escaped=false;else if(ch=='\\')escaped=true;else if(ch=='"')quoted=false;continue;}
      if(ch=='"'){quoted=true;continue;}
      if(ch=='{'||ch=='['){if(++depth>8)throw new JSONException("Надто глибока структура JSON");}
      else if(ch=='}'||ch==']')--depth;
    }
  }

  private static void validate(JSONObject node) throws JSONException {
    integer(node, "teamCount", 1, Game.MAX_TEAMS, false);
    int count = node.optInt("teamCount", 4);
    integer(node, "phase", Game.READING, Game.GAME_OVER, true);
    integer(node, "round", 1, 1000000, true);
    integer(node, "winner", -1, count - 1, false);
    integer(node, "pausedPhase", Game.READING, Game.EXPIRED, false);
    integer(node, "seconds", 5, 300, false);
    integer(node, "points", 1, 20, false);
    integer(node, "wrongPenalty", 0, 20, false);
    integer(node, "falseStartPenalty", 1, 20, false);
    integer(node, "attemptLimit", 0, 255, false);
    integer(node, "waitSeconds", 0, 120, false);
    integer(node, "maxQuestions", 0, 500, false);
    integer(node, "targetScore", 0, 9999, false);
    integer(node, "wrongMode", 0, 1, false);
    integer(node, "timeoutMode", 0, 2, false);
    integer(node, "answerLeft", 0, 600000, false);
    // Build 602 could export the phone uptime as elapsedOpen before a clock
    // had ever started. It is unused in resting phases; active clocks still
    // have the seven-day validation limit. The codec bounds migrated data.
    int current = node.getInt("phase");
    boolean resting = current == Game.READING || current == Game.DONE || current == Game.GAME_OVER;
    integer(node, "elapsedOpen", 0, resting ? Long.MAX_VALUE : 604800000L, false);
    integer(node, "reaction", 0, 604800000, false);
    integer(node, "earlyTeam", -1, count - 1, false);
    string(node, "question", 200, false);
    string(node, "result", 256, false);
    string(node, "endReason", 256, false);
    booleans(node, "falseStartBlock", "falseStartPoint", "autoAdvance", "sound", "useQueue", "resolved");
    JSONArray teams = node.optJSONArray("teams");
    if (teams == null || teams.length() != count) throw new JSONException("Неповний склад команд");
    boolean active = false;
    for (int i = 0; i < count; ++i) {
      JSONObject team = teams.optJSONObject(i);
      if (team == null) throw new JSONException("Некоректна команда");
      String name = string(team, "name", 80, true);
      try{TeamNames.encode(name);}catch(IllegalArgumentException error){
        throw new JSONException("Назва команди: 1–40 символів, до 96 байтів UTF-8");
      }
      for (int n = 0; n < name.length(); ++n)
        if (Character.isISOControl(name.charAt(n))) throw new JSONException("Некоректна назва команди");
      integer(team, "score", -Integer.MAX_VALUE, Integer.MAX_VALUE, true);
      integer(team, "color", Integer.MIN_VALUE, Integer.MAX_VALUE, false);
      integer(team, "attempts", 0, 1000000, false);
      integer(team, "falseStarts", 0, 10000, false);
      integer(team, "pressTime", -1, 604800000, false);
      booleans(team, "active", "manual", "excluded", "rejected");
      active |= team.optBoolean("active", true);
    }
    if (!active) throw new JSONException("Потрібна хоча б одна активна команда");
    JSONArray order = node.optJSONArray("order");
    if (node.has("order") && (order == null || order.length() > count))
      throw new JSONException("Некоректна черга команд");
    boolean[] seen = new boolean[count];
    if (order != null) for (int i = 0; i < order.length(); ++i) {
      long team = number(order.opt(i), 0, count - 1, "order");
      if (seen[(int) team]) throw new JSONException("Повтор команди в черзі");
      seen[(int) team] = true;
    }
    JSONArray history = node.optJSONArray("history");
    if (node.has("history") && (history == null || history.length() > 150))
      throw new JSONException("Некоректний журнал");
    if (history != null) for (int i = 0; i < history.length(); ++i)
      if (!(history.opt(i) instanceof String) || history.getString(i).length() > 512)
        throw new JSONException("Некоректний запис журналу");
    int phase = node.getInt("phase"), paused = node.optInt("pausedPhase", 0);
    if (phase == Game.PAUSED && paused == Game.PAUSED) throw new JSONException("Некоректний стан паузи");
    if ((phase == Game.WON || phase == Game.EXPIRED ||
        phase == Game.PAUSED && (paused == Game.WON || paused == Game.EXPIRED)) &&
        node.optInt("winner", -1) < 0) throw new JSONException("Не вказано команду, яка відповідає");
  }

  private static long number(Object value, long min, long max, String field) throws JSONException {
    if (!(value instanceof Number)) throw new JSONException("Потрібне ціле число: " + field);
    Number n = (Number) value;
    double exact = n.doubleValue();
    long integer = n.longValue();
    if (Double.isNaN(exact) || Double.isInfinite(exact) || exact != (double) integer || integer < min || integer > max)
      throw new JSONException("Число поза межами: " + field);
    return integer;
  }
  private static void integer(JSONObject node, String key, long min, long max, boolean required) throws JSONException {
    if (!node.has(key)) { if (required) throw new JSONException("Немає поля: " + key); return; }
    number(node.opt(key), min, max, key);
  }
  private static String string(JSONObject node, String key, int max, boolean required) throws JSONException {
    if (!node.has(key)) { if (required) throw new JSONException("Немає поля: " + key); return ""; }
    Object value = node.opt(key);
    if (!(value instanceof String) || ((String) value).length() > max)
      throw new JSONException("Некоректний текст: " + key);
    return (String) value;
  }
  private static void booleans(JSONObject node, String... keys) throws JSONException {
    for (String key : keys) if (node.has(key) && !(node.opt(key) instanceof Boolean))
      throw new JSONException("Некоректний перемикач: " + key);
  }
}
