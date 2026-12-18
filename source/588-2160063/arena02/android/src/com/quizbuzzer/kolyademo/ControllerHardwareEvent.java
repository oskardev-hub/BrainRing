package com.quizbuzzer.kolyademo;
/** Immutable event context. Historical replay updates history, not live gameplay. */
final class ControllerHardwareEvent {
 final int team,token,action,phase,observedQuestion;
 final boolean down;
 ControllerHardwareEvent(int team,boolean down,int token,int action,int phase){this(team,down,token,action,phase,0);}
 ControllerHardwareEvent(int team,boolean down,int token,int action,int phase,int question){this.team=team;this.down=down;this.token=token;this.action=action;this.phase=phase;this.observedQuestion=question;}
 // Prefer the scope observed with the event. A later hydration snapshot is useful
 // only when its token matches; never remap a question already observed.
 ControllerHardwareEvent withSnapshot(ControllerSnapshot snapshot){
  if(observedQuestion>0||snapshot==null)return this;
  int question=snapshot.questionFor(token);
  return question==0||question==observedQuestion?this:
    new ControllerHardwareEvent(team,down,token,action,phase,question);
 }
 boolean relevant(){return action!=0||down;}
 void append(Game game){append(game,true);}
 void appendLive(Game game){append(game,false);}
 private void append(Game game,boolean historical){
  if(!relevant())return;
  if(action==8)game.history.clear();
  String who=ControllerState.teamName(game,team);
  String message=action==12?who+" · фальстарт":action==0?who+(phase==Game.READING?" · фальстарт":" · натиснула кнопку"):action==1?"Наступне питання":action==2?"Скинуто попередження":action==3?"Ведучий дозволив відповіді":action==4?"Питання завершено без відповіді":action==5?"Час відповіді вийшов":action==6?"Правильна відповідь · "+who:action==7?"Неправильна відповідь · "+who:action==8?"Нова гра":action==9?"Зміна режиму":action==11?"Гру завершено · підсумки":"Світло змінено";
  int question=action==8?1:game.round;
  if(action!=8&&observedQuestion>0)question=observedQuestion;
  else if(action!=8&&historical&&observedQuestion<0){
   // A retry may advance only the token. Without a matching scoped snapshot the
   // number is unknown; the current game or token is not evidence by itself.
   question=0;
  }else if(action!=8&&historical){question=(game.round&~255)|(token&255);if(question>game.round+128)question-=256;else if(question<game.round-128)question+=256;question=Math.max(1,question);}
  else if(action!=8&&game.lastToken!=token&&(question&255)!=token&&((question-1)&255)==token)question--;
  game.log((question>0?"Питання "+question:"Номер питання не підтверджено")+" · "+message);
 }
}
