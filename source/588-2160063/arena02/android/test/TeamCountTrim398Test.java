import com.quizbuzzer.kolyademo.Game;
import com.quizbuzzer.kolyademo.GameCodec;
public class TeamCountTrim398Test {
 static void ok(boolean b,String message){if(!b)throw new AssertionError(message);}
 public static void main(String[]args) throws Exception {
  Game g=new Game();g.resize(11);
  for(int i=0;i<11;i++){g.names[i]="Team-"+i;g.scores[i]=i*7;g.active[i]=true;}
  g.attempts[10]=2;g.falseStarts[10]=3;g.excluded[10]=g.rejected[10]=g.manual[10]=true;
  g.penaltyThrough[10]=4;g.held[10]=true;g.pressTimes[10]=250;g.order.add(10);
  int previousColor=g.colors[10];
  g.resize(10);ok(g.teamCount==10,"count reduced to 10");
  ok(!g.active[10],"last hardware slot inactive");
  for(int i=0;i<10;i++)ok(g.names[i].equals("Team-"+i)&&g.scores[i]==i*7&&g.active[i],"earlier slot unchanged "+i);
  Game roundtrip=GameCodec.decode(GameCodec.encode(g,100),100);
  ok(roundtrip.teamCount==10&&roundtrip.names[9].equals("Team-9"),"saved count survives restore");
  // Another host can grow the lamp roster before its fresh per-team rows arrive.
  // Removed competitors must not appear with old points or penalties in that gap.
  g.resize(11);
  ok(g.scores[10]==0 && g.attempts[10]==0 && g.falseStarts[10]==0 && g.penaltyThrough[10]==0,"re-added slot starts a clean game, even without restarting the app");
  ok(g.active[10]&&!g.held[10]&&!g.manual[10]&&!g.excluded[10]&&!g.rejected[10]&&!g.blocked(10),"re-added slot can answer");
  ok(g.pressTimes[10]<0&&!g.order.contains(10),"no old press for re-added slot");
  ok("Team-10".equals(g.names[10]) && g.colors[10]==previousColor,"slot keeps its hardware label and palette");
  g.resize(1);ok(g.teamCount==1&&g.active[0],"single team minimum");
  g.resize(0);ok(g.teamCount==1,"no zero team");
  g.resize(33);ok(g.teamCount==32,"max 32");
  System.out.println("PASS trim 11→10, slots, save/restore and count boundaries");
 }
}
