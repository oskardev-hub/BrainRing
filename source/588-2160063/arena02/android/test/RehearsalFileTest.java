package com.quizbuzzer.kolyademo;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONObject;

/** File admission exercises the same versioned codec as the real picker. */
public final class RehearsalFileTest {
  static int checks;
  static void ok(boolean condition, String name) {
    ++checks; if (!condition) throw new AssertionError(name);
  }
  interface Attempt { void run() throws Exception; }
  static void rejects(Attempt attempt, String name) throws Exception {
    boolean rejected = false;
    try { attempt.run(); } catch (Exception expected) { rejected = true; }
    ok(rejected, name);
  }
  static JSONObject sample() throws Exception { return new JSONObject(GameCodec.encode(new Game(), 100)); }
  public static void main(String[] args) throws Exception {
    Game source = new Game(); source.resize(32); source.autoAdvance = false;
    source.names[31] = "Команда 🌟"; source.scores[31] = 1408000;
    source.scores[0] = -Integer.MAX_VALUE; source.points = 20;
    source.open(100); source.press(31, 125); source.releaseAll(126);
    source.press(1, 140); source.releaseAll(141);
    source.addTime(150);
    String raw = GameCodec.encode(source, 200);
    Game value = RehearsalFile.read(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)), 5);
    ok(value.teamCount == 32 && value.scores[31] == 1408000 && value.scores[0] == -Integer.MAX_VALUE, "all 32 wide scores retained");
    ok(value.names[31].equals("Команда 🌟") && value.points == 20, "names and rules retained");
    ok(value.phase == Game.PAUSED && value.pausedPhase == Game.WON && value.winner == 31, "running answer imported paused");
    ok(!value.externalControl && value.order.contains(31) && value.order.contains(1), "isolated queue retained");
    for (boolean held : value.held) ok(!held, "button latch released");
    ok(value.canUndo() && value.undo(6), "one real prior action retained");
    ok(value.scores[31] == 1408000, "undo does not narrow scores");

    JSONObject legacy = sample(); legacy.remove("formatVersion"); legacy.remove("teamCount");
    legacy.put("phase", Game.WON).put("winner", 1).put("round", 7);
    legacy.getJSONArray("teams").getJSONObject(1).put("score", 17);
    value = RehearsalFile.decode(legacy.toString(), 10);
    ok(value.teamCount == 4 && value.round == 7 && value.scores[1] == 17 && value.phase == Game.PAUSED, "complete legacy file migrates");

    // A 602 export made before the first question used uptime for an unused
    // elapsedOpen, including in the optional undo. No clock is running here.
    JSONObject idle = sample();idle.put("elapsedOpen", 9L * 86400000);
    idle.put("undo",sample().put("elapsedOpen", 8L * 86400000));
    idle.getJSONArray("teams").getJSONObject(0).put("score",91);
    value=RehearsalFile.decode(idle.toString(),15);
    ok(value.scores[0]==91&&value.undo(16)&&value.scores[0]==0,"602 idle export after long phone uptime");
    final String invalidElapsed=idle.put("phase",Game.OPEN).toString();
    rejects(()->RehearsalFile.decode(invalidElapsed,15),"active clock remains bounded");

    JSONObject bad = sample(); bad.put("formatVersion", 6); final String future = bad.toString();
    rejects(() -> RehearsalFile.decode(future, 0), "unknown version rejected");
    bad = sample(); bad.remove("teams"); final String missing = bad.toString();
    rejects(() -> RehearsalFile.decode(missing, 0), "missing roster rejected");
    bad = sample(); bad.put("teamCount", 5); final String partial = bad.toString();
    rejects(() -> RehearsalFile.decode(partial, 0), "incomplete roster rejected");
    bad = sample(); bad.put("seconds", 4); final String range = bad.toString();
    rejects(() -> RehearsalFile.decode(range, 0), "out of range rule rejected, not silently clamped");
    bad = sample(); bad.put("phase", 2.5); final String fraction = bad.toString();
    rejects(() -> RehearsalFile.decode(fraction, 0), "fractional phase rejected");
    bad = sample(); bad.put("sound", "true"); final String bool = bad.toString();
    rejects(() -> RehearsalFile.decode(bool, 0), "string masquerading as switch rejected");
    bad = sample(); bad.getJSONArray("teams").getJSONObject(0).put("score", 2147483648L); final String score = bad.toString();
    rejects(() -> RehearsalFile.decode(score, 0), "overflow score rejected");
    bad = sample(); bad.getJSONArray("teams").getJSONObject(0).put("name", "bad\nname"); final String name = bad.toString();
    rejects(() -> RehearsalFile.decode(name, 0), "control characters in name rejected");
    bad = sample(); bad.put("order", new JSONArray().put(0).put(0)); final String queue = bad.toString();
    rejects(() -> RehearsalFile.decode(queue, 0), "duplicate queue rejected");
    bad = sample(); bad.put("phase", Game.WON).put("winner", -1); final String responder = bad.toString();
    rejects(() -> RehearsalFile.decode(responder, 0), "missing responder rejected");
    bad = sample(); JSONObject undo = sample(); undo.put("undo", sample()); bad.put("undo", undo); final String nested = bad.toString();
    rejects(() -> RehearsalFile.decode(nested, 0), "nested undo rejected");
    rejects(() -> RehearsalFile.read(new ByteArrayInputStream(new byte[]{(byte)0xc3, 0x28}), 0), "malformed UTF-8 rejected");
    rejects(() -> RehearsalFile.read(new ByteArrayInputStream(new byte[RehearsalFile.MAX_BYTES + 1]), 0), "bounded file reader");
    rejects(() -> RehearsalFile.read(null, 0), "unavailable document rejected");
    rejects(() -> RehearsalFile.decode(sample().toString()+"garbage",0), "trailing garbage rejected");
    rejects(() -> RehearsalFile.decode("[[[[[[[[[[]]]]]]]]]]",0), "deep JSON rejected before recursive parsing");
    ok(RehearsalFile.decode("\ufeff"+sample().toString(),0).teamCount==4,"UTF-8 BOM accepted");

    source = new Game(); source.adjustScore(0, 123, 10); source.externalControl = true;
    Game candidate = source.detachedCopy(); candidate.scores[0] = 456; candidate.names[0] = "Candidate";
    ok(source.scores[0] == 123 && !source.names[0].equals("Candidate"), "transaction candidate independent");
    ok(candidate.externalControl && candidate.undo(20) && candidate.scores[0] == 0 && source.canUndo(), "candidate keeps independent undo");
    System.out.println("PASS " + checks + " rehearsal file/transaction checks");
  }
}
