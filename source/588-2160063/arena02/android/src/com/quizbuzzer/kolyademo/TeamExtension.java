package com.quizbuzzer.kolyademo;
final class TeamExtension {
 private final MainActivity host;
 TeamExtension(MainActivity host){this.host=host;}
 static boolean response(byte[] p){return TeamRosterState.response(p);}
 void receive(byte[] p){if(host.mini!=null)host.mini.listener.settings(p);}
 void receive(TeamRosterState.Update u,boolean historical){
  if(host.destroyed||u==null)return;
  Game game=host.game;
  if(u.isName()){
   // Base four names may have been freshly read during hydration.
   if(u.team>=game.teamCount||historical&&u.team<4&&host.mini.namesSupported())return;
   if(!u.name.equals(game.names[u.team])){game.names[u.team]=u.name;host.save(false);if(host.root!=null)host.refreshTeamIdentity(u.team);}
   return;
  }
  // No sequence in the legacy roster wire format: do not overwrite a newer round with gap telemetry.
  if(historical&&u.token!=TeamRosterState.inputToken(game))return;
  boolean changed=u.count!=game.teamCount;
  if(changed)host.applyConfirmedTeamRemoval(u.count);
  game.resize(u.count);host.onConfirmedTeamRosterCount(u.count);
  boolean active=(u.bits&1)!=0,rejected=active&&(u.bits&2)==0;
  // A paused scenario has a closed capture gate (live.mask=0), even when an
  // individual team still has attempts left. On 602 those are different BLE
  // fields. Follow the same live mask as ControllerState for the base four.
  int[] board=host.mini.boardSnapshot;
  if(u.team<4&&host.gameHub.scenario()&&board!=null&&board.length>=17)
   rejected=active&&board[0]!=Game.READING&&(board[14]&(1<<u.team))==0;
  boolean persistent=changed||game.active[u.team]!=active||game.rejected[u.team]!=rejected||game.attempts[u.team]!=u.attempts||game.colors[u.team]!=u.color;
  game.active[u.team]=active;game.rejected[u.team]=rejected;game.attempts[u.team]=u.attempts;game.colors[u.team]=u.color;
  // Scores for base four teams are provided by the fresh hydration score read.
  if((!historical||u.team>=4)&&(u.wideScore||(game.wideScoreMask&(1<<u.team))==0)){
   persistent|=game.scores[u.team]!=u.score;game.scores[u.team]=u.score;
   if(u.wideScore)game.wideScoreMask|=1<<u.team;
  }
  rebuildQueue();
  if(persistent)host.save(false);
  if(!historical)host.gameHub.checkClassicRules(false);
  if(host.root!=null){if(changed)host.build();else host.render();}
 }
 void reset(){host.resetRosterState();}
 void rebuildQueue(){host.rebuildRosterQueue();}
}
