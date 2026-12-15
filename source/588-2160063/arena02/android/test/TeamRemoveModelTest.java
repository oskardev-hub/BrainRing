package com.quizbuzzer.kolyademo;
public class TeamRemoveModelTest{
 static void ok(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[]args){
  for(int count=2;count<=32;count++)for(int remove=0;remove<count;remove++){
   Game g=new Game();g.resize(count);g.phase=Game.READING;
   for(int i=0;i<count;i++){g.names[i]="Team "+i;g.scores[i]=i*7;g.colors[i]=0xff000000|i*97;g.attempts[i]=i;g.active[i]=i==remove;g.falseStarts[i]=i*2;}
   g.checkpoint(0,"Before");ok(g.removeTeam(remove,false));ok(g.teamCount==count-1&&!g.canUndo());
   for(int i=0;i<g.teamCount;i++){int source=i<remove?i:i+1;ok(g.names[i].equals("Team "+source)&&g.scores[i]==source*7&&g.colors[i]==(0xff000000|source*97)&&g.attempts[i]==source&&g.falseStarts[i]==source*2);}
   ok(g.active[0]&&g.scores[count-1]==0);g.resize(count);ok(g.scores[count-1]==0);
  }
  Game g=new Game();g.phase=Game.OPEN;ok(!g.removeTeam(1,false)&&g.teamCount==4);g.resize(1);ok(!g.removeTeam(0,false));
  System.out.println("PASS 527 deletion positions: identity, scores, colors, attempts, guard and undo invalidation");
 }
}
