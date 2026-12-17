import com.quizbuzzer.kolyademo.Game;
import com.quizbuzzer.kolyademo.GameStateJournal;
import com.quizbuzzer.kolyademo.GameCodec;
import java.util.HashMap;
import org.json.JSONObject;

public final class GameStateJournalTest {
 static int checks=0;
 static void ok(boolean x,String what){checks++;if(!x)throw new AssertionError(what);}
 static final class Mem implements GameStateJournal.Storage{
  final HashMap<String,String> map=new HashMap<>();boolean fail=false;
  public String get(String key){return map.containsKey(key)?map.get(key):"";}
  public boolean put(String current,String backup){if(fail)return false;map.put("game",current);map.put("game_backup",backup);return true;}
 }
 public static void main(String[] ignored)throws Exception{
  Mem storage=new Mem();Game game=new Game();game.points=6;game.falseStartPoint=true;game.falseStartBlock=true;game.seconds=65;
  ok(GameStateJournal.save(game,3,storage),"save initial state");
  game.points=9;
  ok(GameStateJournal.save(game,4,storage),"save newer state");
  Game restored=GameStateJournal.restore(storage.get("game"),storage.get("game_backup"),5);
  ok(restored.points==9&&restored.falseStartPoint,"latest state after process restart");
  Game old=GameStateJournal.restore("{broken",storage.get("game_backup"),5);
  ok(old.points==6,"backup recovery when latest corrupted");
  String prev=storage.get("game"); storage.fail=true;game.points=4;
  ok(!GameStateJournal.save(game,6,storage),"disk failure reported");
  ok(storage.get("game").equals(prev),"failed write preserves prior state");
  String rules=GameStateJournal.rules(restored);
  ok(GameStateJournal.matchesRules(restored,rules),"saved rules match actual state");
  restored.points=2;
  ok(!GameStateJournal.matchesRules(restored,rules),"stale controller settings detected");
  ok(GameStateJournal.restore("",storage.get("game_backup"),100).points==6,"missing primary recovered");
  Game latest=new Game();latest.adjustScore(0,73,10);
  JSONObject saved=new JSONObject(GameCodec.encode(latest,20));
  saved.put("undo",new JSONObject().put("round",1));
  Game noUndo=GameStateJournal.restore(saved.toString(),storage.get("game_backup"),25);
  ok(!noUndo.undo(26)&&noUndo.scores[0]==73,"a partial undo cannot clear a valid scoreboard");
  for(Number bad:new Number[]{0.5,2147483648L,-2147483648L}){
    saved.getJSONArray("teams").getJSONObject(0).put("score",bad);
    ok(GameStateJournal.restore(saved.toString(),storage.get("game_backup"),30).points==6,
       "invalid score uses the backup, not a silently rounded score");
  }
  saved.getJSONArray("teams").getJSONObject(0).put("score",Integer.MAX_VALUE);
  ok(GameStateJournal.restore(saved.toString(),null,40).scores[0]==Integer.MAX_VALUE,"valid wide score remains exact");
  saved.put("phase","bad");
  ok(GameStateJournal.restore(saved.toString(),storage.get("game_backup"),50).points==6,"invalid phase uses backup");
  System.out.println("PASS "+checks+" GameStateJournal tests");
 }
}
