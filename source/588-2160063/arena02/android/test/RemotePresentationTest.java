package com.quizbuzzer.kolyademo;

import org.json.JSONArray;
import org.json.JSONObject;

public class RemotePresentationTest {
  private static int checks;
  private static void check(boolean value, String why) {
    checks++;
    if (!value) throw new AssertionError(why);
  }

  public static void main(String[] args) throws Exception {
    JSONArray blocks = new JSONArray().put(new JSONObject().put("kind","board"))
        .put(new JSONObject().put("kind","sequence"));
    JSONObject a = new JSONObject().put("state","running").put("phase","idle")
        .put("header",new JSONObject().put("blocks",blocks)).put("q",-1).put("block",0)
        .put("questions",new JSONArray().put(new JSONArray().put("item").put(0)))
        .put("status",new JSONArray().put(0));
    check(RemotePresentation.label(a).isEmpty(),"choose an unplayed cell, never auto-select");
    check(RemotePresentation.remaining(a,true)==1,"one valid cell");
    JSONArray cell = a.getJSONArray("questions").getJSONArray(0);
    cell.put(0).put(0).put(99).put(JSONObject.NULL).put(true);
    check("?".equals(RemotePresentation.cellLabel(cell)),"hidden price without a label");
    cell.put(5,"*");
    check("*".equals(RemotePresentation.cellLabel(cell)),"prefer explicit cell caption");
    cell.put(5,"").put(6,false);
    check("99".equals(RemotePresentation.cellLabel(cell)),"ordinary cell shows price");
    for (Object bad : new Object[]{JSONObject.NULL,"0",-1,3,1.5}) {
      a.getJSONArray("status").put(0,bad);
      check(RemotePresentation.remaining(a,true)==-1 && RemotePresentation.label(a).isEmpty(),
          "incomplete status cannot be mistaken for a completed round");
    }
    a.getJSONArray("status").put(0,1);
    check("Наступний раунд".equals(RemotePresentation.label(a)),"completed board advances");
    blocks.getJSONObject(1).put("locked",true);
    check(RemotePresentation.label(a).isEmpty(),"do not offer locked round");
    a.put("q",0).put("phase","resolved");
    check("Назад на поле".equals(RemotePresentation.label(a)),"resolved board returns");
    a.put("q",-1).put("phase","idle").put("block",1);
    check("Завершити гру".equals(RemotePresentation.label(a)),"last exhausted block");
    a.put("q",0).put("phase","entry");
    check(RemotePresentation.label(a).isEmpty(),"the lamp rejects next while writing scores");
    a.put("phase","open").put("rules",new JSONObject().put("buzzer",false));
    check("Оберіть команду".equals(RemotePresentation.label(a)),"manual judging without buzzers");
    a.put("paused",true);
    check("Продовжити гру".equals(RemotePresentation.label(a)),"resume only while paused");
    a.put("packageMissing",true);
    check(RemotePresentation.label(a).isEmpty(),"missing package cannot resume");
    a.remove("packageMissing");
    a.put("paused",false).put("type","cascade").put("clue",0).put("clues",2);
    check(RemotePresentation.nextClue(a),"clue remains");
    a.put("clue",1);
    check(!RemotePresentation.nextClue(a),"no phantom clue");
    JSONObject data = new JSONObject().put("clues",new JSONArray().put(new JSONObject().put("text","Перша"))
        .put(new JSONObject().put("text","Друга"))).put("target",0);
    check(RemotePresentation.question(data,0).contains("Перша") && !RemotePresentation.question(data,0).contains("Друга"),"hide future clues");
    check("0".equals(RemotePresentation.answer(data)),"numeric zero is an answer");
    data = new JSONObject().put("media",new JSONArray().put(new JSONObject().put("show","host")));
    check(!RemotePresentation.canShowText(data) && RemotePresentation.answer(data).isEmpty(),"host-only media is not a public action");
    data.getJSONArray("media").put(new JSONObject().put("show","answer"));
    check(!RemotePresentation.answer(data).isEmpty(),"media-only answer");
    JSONArray teams = new JSONArray().put(new JSONObject().put("name","Сині"));
    JSONArray journal = new JSONArray().put(new JSONObject().put("seq",41).put("team",0).put("kind","award").put("delta",2))
        .put(new JSONObject().put("seq",42).put("team",0).put("kind","penalty").put("undone",true))
        .put(new JSONObject().put("seq",43).put("team",0).put("kind","ability").put("undoable",false))
        .put(new JSONObject().put("seq",44).put("kind","undo"));
    a.put("journal",journal);
    RemotePresentation.Correction c = RemotePresentation.latestCorrection(a,teams);
    check(c != null && c.arguments().getLong("seq")==41 && c.description.contains("Сині") && c.description.contains("+2"),"last undoable seq and explicit team");
    journal.put(new JSONObject().put("seq",4294967295L).put("team",0).put("kind","adjust").put("delta",-5));
    check(RemotePresentation.latestCorrection(a,teams).arguments().getLong("seq")==4294967295L,"unsigned 32-bit seq");
    check(c.arguments().getLong("seq")==41,"open confirmation keeps its original sequence");
    journal.getJSONObject(4).put("seq",-1);
    check(RemotePresentation.latestCorrection(a,teams)==null,"malformed sequence is never submitted");
    a.put("paused",true);
    check(RemotePresentation.latestCorrection(a,teams)==null,"no correction during pause");
    a.put("paused",false).put("state","finished");
    check(RemotePresentation.label(a).isEmpty() && RemotePresentation.latestCorrection(a,teams)==null,"results are read only");
    System.out.println("PASS " + checks + " remote presentation checks");
  }
}
