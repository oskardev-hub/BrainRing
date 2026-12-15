package com.quizbuzzer.kolyademo;
public class Audit492 {
 static int errors=0,checks=0;
 static void check(String label,boolean good){checks++;System.out.println((good?"PASS ":"FAIL ")+label);if(!good)errors++;}
 static Game opened(boolean auto){Game g=new Game();g.autoAdvance=auto;g.waitSeconds=5;g.open(1000);return g;}
 public static void main(String[] args)throws Exception{
  Game g=opened(true);g.finish(6000);check("finish at exact deadline advances only once: round="+g.round,g.round==2);
  g=opened(true);g.next(6000);check("next at deadline advances only once: round="+g.round,g.round==2);
  g=opened(false);g.close(6000);check("close at deadline retains completed phase: phase="+g.phase,g.phase==Game.DONE);
  g=opened(true);g.resetAnswer(6000);check("reset at deadline retains timeout outcome",g.round==2&&g.outcome==3);
  g=new Game();g.resize(8);g.scores[7]=12;g.manual[7]=true;g.resize(4);g.newGame();g.resize(8);check("new game clears hidden teams: score="+g.scores[7],g.scores[7]==0&&!g.manual[7]);
  g=new Game();g.scores[0]=42;String valid=GameCodec.encode(g,1000);Game recovered=GameStateJournal.restore("{\"foo\":1}",valid,1000);check("non-game JSON falls back to valid backup: score="+recovered.scores[0],recovered.scores[0]==42);
  System.out.println("RESULT "+(checks-errors)+"/"+checks);if(errors!=0)System.exit(1);
 }
}
