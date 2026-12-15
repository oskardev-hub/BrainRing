import com.quizbuzzer.kolyademo.Game;
import java.util.Random;
import java.util.HashSet;
public class GameBranchesTest {
 public static void main(String[] args) {
  Game edge=new Game();edge.scores[0]=1;edge.adjustScore(0,Integer.MAX_VALUE,1);
  if(edge.scores[0]!=Integer.MAX_VALUE)throw new AssertionError("positive score overflow");
  edge.scores[0]=-1;edge.adjustScore(0,Integer.MIN_VALUE,2);if(edge.scores[0]!=-Integer.MAX_VALUE)throw new AssertionError("negative score overflow");
  Random random=new Random(339);int phases=0;
  for(int trial=0;trial<256;trial++){
   Game g=new Game();g.autoAdvance=(trial&1)!=0;g.useQueue=(trial&2)!=0;g.falseStartBlock=(trial&4)!=0;g.falseStartPoint=(trial&8)!=0;
   g.timeoutMode=trial%3;g.wrongMode=(trial>>4)&1;g.attemptLimit=trial%4;g.points=1+trial%20;g.wrongPenalty=trial%21;g.waitSeconds=trial%2;g.seconds=1;g.maxQuestions=trial%5;g.targetScore=trial%4;
   long now=100;
   for(int step=0;step<512;step++){
    now+=random.nextInt(1200);int team=random.nextInt(4);
    switch(random.nextInt(22)){
     case 0:g.open(now);break;case 1:g.press(team,now);break;case 2:g.release(team,now);break;case 3:g.releaseAll(now);break;
     case 4:g.correct(now);break;case 5:g.wrong(now);break;case 6:g.finish(now);break;case 7:g.next(now);break;
     case 8:g.pause(now);break;case 9:g.resume(now);break;case 10:g.addTime(now);break;case 11:g.resetAnswer(now);break;
     case 12:g.close(now);break;case 13:g.undo(now);break;case 14:g.setExcluded(team,random.nextBoolean(),now);break;
     case 15:g.toggleBlock(team,now);break;case 16:g.teamCount(random.nextBoolean()?2:4,now);break;
     case 17:g.adjustScore(team,random.nextInt(),now);break;case 18:g.decide(random.nextBoolean(),team,g.round,now);break;
     case 19:if(random.nextInt(8)==0)g.newGame();else g.endGame(now);break;
     case 20:g.setColor(team,random.nextInt(),now);break;default:g.tick(now);
    }
    phases|=1<<g.phase;g.visualScene(now);g.remaining(now);g.standings();
    if(g.phase<0||g.phase>7||g.winner< -1||g.winner>3||g.round<1||g.answerLeft<0||g.history.size()>150)throw new AssertionError("state invariant");
    if((g.phase==Game.WON||g.phase==Game.EXPIRED)&&g.winner<0)throw new AssertionError("answer without team");
    if(g.order.size()>4||new HashSet<Integer>(g.order).size()!=g.order.size())throw new AssertionError("queue duplication");
    for(int score:g.scores)if(score==Integer.MIN_VALUE)throw new AssertionError("score bounds");
   }
  }
  Game result=new Game();result.colors[0]=0xffff0000;result.colors[1]=0xff0000ff;result.colors[2]=0xff00ff00;result.colors[3]=0xffffff00;
  result.scores[0]=10;result.scores[1]=1;result.scores[2]=4;result.scores[3]=3;result.endGame(100);
  if(result.leadingTeams()!=1||!result.resultTitle().contains(result.names[0]))throw new AssertionError("unique winner");
  for(int effect=0;effect<13;effect++)for(int t=0;t<20000;t+=37){
   if(result.resultColor(100+t)!=0xffff0000)throw new AssertionError("winner color must persist");
   if(com.quizbuzzer.kolyademo.LedEngine.pixel(7,effect,result.resultColor(100+t),55,100,40,3,t,0)!=0xff0000)throw new AssertionError("results effects must preserve winner hue");
  }
  result.active[2]=result.active[3]=false;result.scores[1]=10;result.resultsAt=500;
  if(result.leadingTeams()!=3||!result.resultTitle().equals("Нічия"))throw new AssertionError("top-score tie");
  if(result.resultColor(500)!=0xffff0000||result.resultColor(2500)!=0xff81007e||result.resultColor(3300)!=0xff0000ff||result.resultColor(6100)!=0xffff0000)throw new AssertionError("C++/Java two-team fade golden points");
  for(int count=3;count<=4;count++){
   for(int i=0;i<4;i++){result.active[i]=i<count;result.scores[i]=2;}
   result.resultsAt=1000;
   for(int i=0;i<count;i++)if(result.resultColor(1000+i*2800)!=result.colors[i])throw new AssertionError("all tied leaders must appear");
  }
  result.scores[0]=-5;result.scores[1]=-2;result.scores[2]=-2;result.scores[3]=-9;
  if(result.leadingTeams()!=6)throw new AssertionError("negative scores");
  System.out.println("PASS result colors: unique champion, all13 effects, exact C++ fade vectors, 2/3/4-way ties, inactive and negative scores");
  if(phases!=255)throw new AssertionError("missing phase mask "+phases);
  System.out.println("PASS 131072 deterministic local-game actions across all 8 states, queue uniqueness, score overflow, pause/undo/end and timer invariants");
 }
}
