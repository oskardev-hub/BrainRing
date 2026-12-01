package com.quizbuzzer.kolyademo;
final class ControllerState {
 static void apply(Game game,int[] s,long now){
  if(s==null||s.length<17)return;
  int required=game.teamCount;
  if(s[1]>0&&s[1]<=Game.MAX_TEAMS)required=Math.max(required,s[1]);
  for(int n=9;n<13;n++)if(s[n]>=0&&s[n]<Game.MAX_TEAMS)required=Math.max(required,s[n]+1);
  if(required>game.teamCount)game.resize(required);
  game.externalControl=true;game.adoptController(s[0],s[1],s[2],s[4],now);
  for(int i=0;i<Math.min(4,game.teamCount);i++){
   game.manual[i]=game.excluded[i]=false;game.penaltyThrough[i]=0;
   game.rejected[i]=game.active[i]&&(s[14]&(1<<i))==0;
   game.held[i]=(s[16]&(1<<i))!=0;
  }
  for(int n=9;n<13;n++)if(s[n]>=0&&s[n]<game.teamCount&&!game.order.contains(s[n])){game.order.add(s[n]);game.pressTimes[s[n]]=0;}
 }
 static String teamName(Game game,int team){return team>=0&&team<game.teamCount?game.names[team]:"Команда";}
 static boolean early(Game game,int team){return team>=0&&team<game.teamCount;}
 private ControllerState(){}
}
