package com.quizbuzzer.kolyademo;
public class AppRulesTrace{
  static long st=1;static int rnd(){st=(st*1664525L+1013904223L)&0xffffffffL;return (int)(st>>8);}
  public static void main(String[] x){
    StringBuilder o=new StringBuilder();
    for(int cfg=0;cfg<64;cfg++)for(int run=0;run<30;run++){
      st=cfg*1000+run+1;
      Game g=new Game();g.resize(4);
      g.wrongMode=cfg&1;g.useQueue=((cfg>>1)&1)==1;g.attemptLimit=(cfg&4)!=0?2:1;g.wrongPenalty=(cfg&8)!=0?1:0;
      g.falseStartBlock=((cfg>>4)&1)==1;g.falseStartPoint=((cfg>>4)&1)==1&&(cfg&32)!=0;g.falseStartPenalty=1;
      g.targetScore=(cfg&32)!=0?3:0;g.maxQuestions=0;g.points=1;g.waitSeconds=0;g.seconds=100000;g.autoAdvance=true;
      long now=1000;
      o.append("# cfg "+cfg+" run "+run+"\n");
      for(int s=0;s<40;s++){
        now+=100;int a=rnd()%6;int t=rnd()%4;
        switch(a){
          case 0:g.open(now);break;
          case 1:case 2:case 5:g.press(t,now);g.release(t,now);break;
          case 3:if(g.phase==Game.WON||g.phase==Game.EXPIRED)g.correct(now);break;
          case 4:if(g.phase==Game.WON||g.phase==Game.EXPIRED)g.wrong(now);break;}
        o.append(g.phase+" t"+g.winner+" q"+g.round+" s"+g.scores[0]+","+g.scores[1]+","+g.scores[2]+","+g.scores[3]+" a"+g.attempts[0]+","+g.attempts[1]+","+g.attempts[2]+","+g.attempts[3]+"\n");
        if(g.phase==Game.GAME_OVER)break;
      }
    }
    System.out.print(o);
  }
}
