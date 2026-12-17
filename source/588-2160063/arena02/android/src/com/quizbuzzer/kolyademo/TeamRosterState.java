package com.quizbuzzer.kolyademo;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.List;

/** Controller-session domain state. No Activity or view references.
 * The controller still owns roster order, counts, scores and names. */
final class TeamRosterState {
 static final int LIMIT=Game.MAX_TEAMS;
 private final byte[][] fragments=new byte[LIMIT][96];
 private final int[] received=new int[LIMIT], lengths=new int[LIMIT], queue=new int[LIMIT];
 private final LinkedHashMap<Integer,Update> deferred=new LinkedHashMap<>();
 private int count=-1,token=-1;
 private int observedPhase=-1,observedToken=-1,observedRevision,observedQuestion;
 private int eligibilitySeen,eligibilityAllowed;
 private boolean observedScoped;

 // TeamRuntime::0x70 byte 4, upper nibble. Old controllers only send team flags.
 enum Owner {
  UNKNOWN, CLASSIC, TOURNAMENT, SCENARIO, PAUSED, TECHNICAL, RECOVERY_BLOCKED;
  boolean scenario(){return this==SCENARIO||this==PAUSED||this==TECHNICAL;}
 }
 private Owner reported=Owner.UNKNOWN;
 // Initial 0x53 can warn about failed recovery before any owner row. It
 // cannot grant authority and only applies to this exact scoped final.
 private int blockedToken=-1,blockedRevision,blockedQuestion;
 void observeScores(byte[] frame){
  blockedToken=-1;
  if(reported!=Owner.UNKNOWN||!MiniPacket.configValid(frame,0x53)||
     (frame[12]&255)!=0xc0||frame[14]!=Game.GAME_OVER)return;
  blockedToken=frame[13]&255;
  blockedRevision=FirmwareFile.word(frame,15);
  blockedQuestion=(frame[10]&255)|((frame[11]&255)<<8);
  if(observedPhase>=0&&(!observedScoped||observedPhase!=Game.GAME_OVER||
      observedToken!=blockedToken||observedRevision!=blockedRevision||observedQuestion!=blockedQuestion))
   blockedToken=-1;
 }
 private boolean blockedScoreMatches(int[] board){
  return blockedToken>=0&&board.length>=19&&board[0]==Game.GAME_OVER&&board[2]==blockedToken&&
      board[17]==blockedRevision&&board[18]==blockedQuestion;
 }
 boolean legacyOwner(){return reported==Owner.UNKNOWN;}
 private void observeOwner(int flags,int phase,int round){
  // This frame has no revision: only use it for the last observed board.
  // A late row from the previous question must not change the controls.
  if(phase!=observedPhase||round!=observedToken)return;
  switch(flags&0xf0){
   case 0x80:reported=Owner.CLASSIC;break;
   case 0xa0:reported=Owner.TOURNAMENT;break;
   case 0xc0:reported=Owner.RECOVERY_BLOCKED;break;
   case 0x90:reported=Owner.SCENARIO;break;
   case 0xb0:reported=Owner.PAUSED;break;
   case 0xf0:reported=Owner.TECHNICAL;break;
  }
  if(reported!=Owner.UNKNOWN)blockedToken=-1;
 }
 Owner owner(int[] board,Game game){
  if(board==null||board.length<17||board[15]!=0)return Owner.UNKNOWN;
  if(reported!=Owner.UNKNOWN)return reported;
  if(blockedScoreMatches(board))return Owner.RECOVERY_BLOCKED;
  // Firmware 602: Scenario::project zeros the classic rules and parks the
  // controller in DONE/scene 5. A normal classic result is not a pause, and
  // zero points alone is ambiguous (ArenaTournament also owns its points).
  if(game.points!=0)return Owner.UNKNOWN;
  if(board[0]==Game.DONE&&board[13]==5&&board[14]==0)return Owner.PAUSED;
  if(game.attemptLimit==0&&!game.useQueue&&game.seconds==0)return Owner.SCENARIO;
  return Owner.UNKNOWN;
 }
 TeamRosterState(){reset();}
 static final class Update {
  final int team,count,token,bits,attempts,position,score,color;
  final boolean wideScore;
  final String name;
  private Update(int team,int count,int token,int bits,int attempts,int position,int score,int color,String name,boolean wideScore){
   this.team=team;this.count=count;this.token=token;this.bits=bits;this.attempts=attempts;this.position=position;this.score=score;this.color=color;this.name=name;this.wideScore=wideScore;
  }
  boolean isName(){return name!=null;}
 }
 static boolean response(byte[] p){
  if(p==null||p.length!=20||p[1]!=4||((p[0]&255)!=0x70&&(p[0]&255)!=0x71))return false;
  int sum=0;for(byte b:p)sum^=b&255;
  return sum==0&&(p[2]&255)<LIMIT;
 }
 Update receive(byte[] p){
  if(!response(p))return null;
  int team=p[2]&255;
  if((p[0]&255)==0x71){
   int at=p[3]&255,n=p[4]&255;
   if(count>=0&&team>=count||n<1||n>96||at>=n)return null;
   if(at==0){received[team]=0;lengths[team]=n;}
   if(lengths[team]!=n||received[team]!=at)return null;
   int take=Math.min(12,n-at);System.arraycopy(p,5,fragments[team],at,take);received[team]+=take;
   if(received[team]!=n)return null;
   String name=TeamNames.decode(Arrays.copyOf(fragments[team],n));
   received[team]=0;lengths[team]=0;
   return name==null?null:new Update(team,count,token,0,0,255,0,0,name,false);
  }
  int size=p[3]&255,position=p[6]&255,nextToken=p[12]&255;
  if(size<1||size>LIMIT||team>=size||position!=255&&position>=LIMIT||(p[18]&255)>1)return null;
  boolean wide=p[18]==1;
  int score=wide?FirmwareFile.word(p,14):(short)((p[7]&255)|((p[8]&255)<<8));
  if(score==Integer.MIN_VALUE)return null;
  if((p[4]&0x80)!=0&&observedPhase>=0&&
      ((p[13]&255)!=observedPhase||nextToken!=observedToken))return null;
  observeOwner(p[4]&255,p[13]&255,nextToken);
  if(count!=size){
   count=size;token=-1;Arrays.fill(queue,255);
   eligibilitySeen=eligibilityAllowed=0;
   // Initial count discovery must not destroy a name already being assembled.
   if(knownCount){Arrays.fill(received,0);Arrays.fill(lengths,0);deferred.clear();}
   knownCount=true;
  }
  if(token!=nextToken){token=nextToken;Arrays.fill(queue,255);for(java.util.Iterator<Update> it=deferred.values().iterator();it.hasNext();)if(!it.next().isName())it.remove();}
  if(observedPhase==Game.READING&&nextToken==observedToken){
   int bit=1<<team;eligibilitySeen|=bit;
   if((p[4]&3)==3)eligibilityAllowed|=bit;else eligibilityAllowed&=~bit;
  }
  queue[team]=position;
  return new Update(team,count,token,p[4]&255,p[5]&255,position,score,0xff000000|((p[9]&255)<<16)|((p[10]&255)<<8)|(p[11]&255),null,wide);
 }
 private boolean knownCount;
 void defer(Update u){if(u==null)return;int key=u.team+(u.isName()?LIMIT:0);deferred.remove(key);deferred.put(key,u);}
 List<Update> drain(){List<Update> copy=new ArrayList<>();for(Update u:deferred.values())if(!u.isName())copy.add(u);for(Update u:deferred.values())if(u.isName())copy.add(u);deferred.clear();return copy;}
 void reset(){blockedToken=-1;reported=Owner.UNKNOWN;count=-1;token=-1;knownCount=false;observedPhase=observedToken=-1;eligibilitySeen=eligibilityAllowed=0;observedScoped=false;Arrays.fill(received,0);Arrays.fill(lengths,0);Arrays.fill(queue,255);deferred.clear();}
 void observeSnapshot(int[] board){
  if(board==null||board.length<17)return;
  if(!blockedScoreMatches(board))blockedToken=-1;
  boolean scoped=board.length>=19;
  int revision=scoped?board[17]:0,question=scoped?board[18]:board[2];
  if(observedPhase!=board[0]||observedToken!=board[2]||observedScoped!=scoped||observedRevision!=revision||observedQuestion!=question)
   eligibilitySeen=eligibilityAllowed=0;
  observedPhase=board[0];observedToken=board[2];observedScoped=scoped;observedRevision=revision;observedQuestion=question;
 }
 boolean confirmedNoEligible(int[] board,int expectedCount){
  if(board==null||board.length<17||board[0]!=Game.READING||observedPhase!=Game.READING||board[2]!=observedToken||count!=expectedCount||count<1)return false;
  if(observedScoped&&(board.length<19||board[17]!=observedRevision||board[18]!=observedQuestion))return false;
  if(count<=4)return board[14]==0;
  int all=count==LIMIT?-1:(1<<count)-1;
  return (eligibilitySeen&all)==all&&(eligibilityAllowed&all)==0;
 }
 int token(){return token;}
 int position(int team){return queue[team];}
 int received(int team){return received[team];}
 static int inputToken(Game game){return game.lastToken>=0?game.lastToken:(game.round&255);}
 void rebuildQueue(Game game){
  if(token!=inputToken(game))return;
  game.order.clear();
  if(game.winner>=0&&(game.phase==Game.WON||game.phase==Game.EXPIRED))game.order.add(game.winner);
  for(int pos=0;pos<LIMIT;pos++)for(int team=0;team<game.teamCount;team++)
   if(queue[team]==pos&&!game.order.contains(team))game.order.add(team);
 }
}
