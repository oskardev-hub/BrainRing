import com.quizbuzzer.kolyademo.Game;
import com.quizbuzzer.kolyademo.GameCodec;
public class TeamCountTrim398Test {
 static void ok(boolean b,String message){if(!b)throw new AssertionError(message);}
 public static void main(String[]args) throws Exception {
  Game g=new Game();g.resize(11);
  for(int i=0;i<11;i++){g.names[i]="Team-"+i;g.scores[i]=i*7;g.active[i]=true;}
  g.resize(10);ok(g.teamCount==10,"count reduced to 10");
  ok(!g.active[10],"last hardware slot inactive");
  for(int i=0;i<10;i++)ok(g.names[i].equals("Team-"+i)&&g.scores[i]==i*7&&g.active[i],"earlier slot unchanged "+i);
  Game roundtrip=GameCodec.decode(GameCodec.encode(g,100),100);
  ok(roundtrip.teamCount==10&&roundtrip.names[9].equals("Team-9"),"saved count survives restore");
  g.resize(1);ok(g.teamCount==1&&g.active[0],"single team minimum");
  g.resize(0);ok(g.teamCount==1,"no zero team");
  g.resize(33);ok(g.teamCount==32,"max 32");
  System.out.println("PASS trim 11→10, slots, save/restore and count boundaries");
 }
}
