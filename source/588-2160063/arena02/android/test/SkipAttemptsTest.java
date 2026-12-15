import com.quizbuzzer.kolyademo.*;
public class SkipAttemptsTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  for(int limit:new int[]{0,1,3,255}){
   Game g=new Game();g.autoAdvance=false;g.attemptLimit=limit;g.seconds=300;g.open(1);
   for(int n=1;n<=(limit==0?300:limit);n++) {check(g.press(0,n*10));g.releaseAll(n*10+1);g.wrong(n*10+2);check(g.blocked(0)==(limit>0&&n>=limit));}
   check(g.attempts[0]==(limit==0?255:limit));g.next(5000);check(g.attempts[0]==0&&!g.blocked(0));
   check(MiniPacket.configValid(MiniPacket.rules(g),0x47));
   Game restored=GameCodec.decode(GameCodec.encode(g,5000),1);check(restored.attemptLimit==limit);
  }
  for(boolean auto:new boolean[]{true,false})for(int phase:new int[]{0,1,2,3,5,6}){
   Game g=new Game();g.autoAdvance=auto;g.phase=phase;g.winner=0;g.seconds=300;g.answerLeft=300000;g.scores[0]=7;g.attempts[0]=1;g.skip(1);
   check(g.round==2&&g.phase==Game.READING&&g.scores[0]==7&&g.attempts[0]==0&&g.winner==-1);
  }
  Game last=new Game();last.maxQuestions=1;last.skip(1);check(last.phase==Game.GAME_OVER&&last.round==1);
  System.out.println("PASS skips in all active phases, score retention, finite/unlimited attempts, packet and persistence");
 }
}
