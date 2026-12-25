#pragma once
// Pure bounded controller-owned scenario state. Storage, transport ownership,
// command receipts and immutable package bytes belong to the runtime adapter.
#include "ScenarioPackage.h"
#include "../runtime/ControllerCore.h"
#include <type_traits>
#include <limits.h>
#include <new>

namespace Scenario {
constexpr uint32_t GameMagic=0x53434731u; // SCG1
constexpr unsigned JournalCapacity=192;
enum State : uint8_t { Off=0, Running=1, Finished=2 };
enum Phase : uint8_t { Idle, Ready, Open, Answer, Writing, Entry, Bidding, Resolved };
enum View : uint8_t { AutoView, ScoresView, BoardView, BlankView, LogoView, TeamView, IntroView, DiceView, FinalView, PrizeView, CardView, LineupView };
constexpr uint8_t LastView=LineupView;
constexpr const char *ViewNames[]={"auto","scores","board","blank","logo","team","intro","dice","final","prize","card","lineup"};
static_assert(sizeof(ViewNames)/sizeof(*ViewNames)==LastView+1,"scene names must match the view enum");
inline bool guestScene(uint8_t view){return view==CardView||view==LineupView;}
enum FinalMode : uint8_t { FinalUnspecified, FinalStaged, FinalPublished };
enum Mark : uint8_t { NoMark, CorrectMark, WrongMark, PointsMark };
enum JournalKind : uint8_t { Award, Penalty, FalseStart, Adjust, Purchase, AbilityUse, Grant, Undo, Void, Reset, Stake };
enum JournalFlags : uint8_t { Undone=1, Consumed=2, ScoreReversed=4 };
enum Result : uint8_t { Accepted, BadArg, BadPhase, Paused, NotRunning, Locked, Limit, Funds, Waiting, Tie, Stale };

inline const char *resultName(Result r) {
  static const char *names[]={"ok","bad_arg","bad_phase","paused","not_running","locked","limit","funds","waiting","tie","stale"};
  return names[unsigned(r)<=unsigned(Stale)?unsigned(r):unsigned(BadArg)];
}
inline const char *phaseName(Phase p) { static const char *names[]={"idle","ready","open","answer","writing","entry","bidding","resolved"};return names[unsigned(p)<8?unsigned(p):0]; }
inline const char *journalName(JournalKind k) {static const char *names[]={"award","penalty","falseStart","adjust","purchase","ability","grant","undo","void","reset","stake"};return names[unsigned(k)<11?unsigned(k):0];}

struct Timer {
  uint32_t remaining=0,total=0,anchor=0;
  bool running=false;
};
struct TeamEntry {
  double value=0;
  int32_t points=0,bid=0;
  uint8_t mark=NoMark;
  bool hasValue=false,hasBid=false;
};
struct Cards { uint16_t used=0;uint8_t have=0; };
struct EffectState { uint8_t multiplier=1,shield=0,extraAttempts=0; };
// Forty bytes per retained entry. The runtime drains new seq values to the
// full append-only journal before committing the atomic Game + Core record.
// `target` links compensation; `aux` captures an effect's previous value.
// `count` is the inventory change. The full operator reason can additionally
// be stored by the transport; this compact tail carries a UTF-8-safe prefix.
struct JournalEntry {
  uint32_t seq=0,target=0;
  int32_t delta=0,aux=0;
  int16_t q=-1;
  int8_t team=-1;
  uint8_t kind=Award;
  int16_t count=0;
  uint8_t ability=255,flags=0;
  char reason[16]={};
};
struct ClassicSettings {
  uint16_t answerSeconds=0,maxQuestions=0,targetScore=0;
  uint8_t waitSeconds=0,attemptLimit=0,points=1,wrongPenalty=0,falseStartPenalty=0,wrongMode=0;
  bool falseStartBlock=false,falseStartPoint=false,autoAdvance=true,useQueue=false;
};
struct Game {
  uint32_t magic=GameMagic,sessionId=0,rev=0,epoch=0,nextSeq=1;
  uint16_t version=1,journalCount=0,questions=0;
  uint8_t state=Off,phase=Idle,block=0,view=AutoView,teams=0;
  int16_t q=-1;
  int8_t player=-1,chooser=-1,consultTeam=-1;
  uint8_t circle=1,clue=0,clues=0,queueCount=0;
  bool rehearsal=false,paused=false,technical=false,textShown=false,answerShown=false;
  bool answerExpired=false,bidsClosed=false,entriesCommitted=false;
  bool timerWasRunning=false,consultWasRunning=false,consultSuspends=false,touched=false;
  uint8_t resultScene=9;
  char scenario[16]={};
  uint8_t sourceDigest[32]={};
  Timer timer,consult;
  uint32_t captureRemaining=0,captureTotal=0;
  Rules rules;
  ClassicSettings classic;
  int32_t price=0;
  uint32_t falseStartSeen=0,falseStartBlocked=0;
  uint8_t status[MaxQuestions]={},attempts[MaxTeams]={},queue[MaxTeams]={};
  TeamEntry entries[MaxTeams];
  Cards cards[MaxTeams][MaxAbilities];
  EffectState effects[MaxTeams];
  uint16_t usedAbilities[MaxTeams]={};
  // Aggregate for the current question, including earlier replays when the
  // storage adapter supplies their net before select. Score corrections and
  // compensations update this, purchases do not belong to a question award.
  int64_t questionNet[MaxTeams]={};
  JournalEntry journal[JournalCapacity];
  // Show extension (Dec 2026). Appended after the 588 layout so an older
  // checkpoint is an exact prefix; zero/neutral defaults are a valid state.
  struct alignas(8) Show {
    uint32_t sitOut=0;        // teams barred from the current question by Block cards
    uint32_t carried=0;       // part of sitOut that came from earlier questions' blocks
    uint32_t consumed=0;      // teams whose blockLeft select() decremented (restored by unselect)
    uint32_t entered=0;       // blocks already entered (hidden titles become visible)
    uint8_t blockLeft[MaxTeams]={}; // further questions each team still sits out
    int8_t viewTeam=-1,prize=-1;
    uint8_t finalShown=0,diceCount=0,diceSides=6,dice[3]={};
    uint16_t diceSeq=0;
    uint8_t finalMode=FinalUnspecified; // previously reserved, BRS2 layout unchanged
    uint8_t checkpointCover=AutoView,checkpointCoverRev[4]={}; // encoder/decoder only
    // Distinct from the open ceremony's checkpointCover bytes. Persist only
    // with this exact revision so a 603 writer cannot carry a stale hold.
    uint8_t closedHall=0,checkpointClosedHallRev[4]={};
    // Revision at the last successful select. Keep the extension byte-aligned:
    // the 588 prefix and the size of BRS2 records must not change.
    uint8_t selectedAt[4]={},reserved[7]={};
  } show;
};
static_assert(sizeof(Game::Show)==80,"show persistence layout changed");
static_assert(offsetof(Game::Show,closedHall)==offsetof(Game::Show,checkpointCover)+5,
              "the closed-session hold must not overlap the open ceremony");
static_assert(sizeof(JournalEntry)==40,"journal persistence layout changed");
static_assert(std::is_trivially_copyable<Game>::value,"scenario state must be serializable");
static_assert(sizeof(Game)<=12*1024,"scenario state exceeds bounded checkpoint budget");
// 588 checkpoint layout = everything before `show`. Never reorder fields above.
constexpr size_t LegacyGameSize=10960;
static_assert(offsetof(Game,show)==LegacyGameSize,"588 scenario checkpoint prefix changed");

static_assert(offsetof(Game::Show,selectedAt)==offsetof(Game::Show,checkpointClosedHallRev)+4,
              "the play identity must stay inside reserved checkpoint bytes");
inline uint32_t selectedAt(const Game &g) {
  uint32_t value;memcpy(&value,g.show.selectedAt,sizeof value);return value;
}
inline bool active(const Game &g) { return g.magic==GameMagic&&g.state!=Off; }
// Legacy checkpoints can still identify a final that was on screen or had
// already opened a place. A real staged final no longer depends on View.
inline bool stagedFinal(const Game &g) {
  return g.show.finalMode==FinalStaged || (g.show.finalMode==FinalUnspecified &&
    (g.view==FinalView||g.show.finalShown!=0));
}
inline bool finalOnScreen(const Game &g) {
  return g.view==FinalView || (g.state==Finished&&g.view<=BoardView&&stagedFinal(g));
}
inline uint32_t timerLeft(const Timer &t,uint32_t now) {
  const uint32_t age=t.running?ControllerCore::elapsed(now,t.anchor):0;
  return age<t.remaining?t.remaining-age:0;
}
inline void timerStart(Timer &t,uint32_t duration,uint32_t now) {t.remaining=t.total=duration;t.anchor=now;t.running=duration!=0;}
inline void timerFreeze(Timer &t,uint32_t now) {t.remaining=timerLeft(t,now);t.anchor=now;t.running=false;}
inline void timerResume(Timer &t,uint32_t now) {t.anchor=now;t.running=t.total!=0;}
// Only a clock that was actively counting before recovery may be corrected.
// The full duration (including granted extra time) is unchanged and remains
// the bound for repeated corrections. A consultation's suspended main clock
// was not counting; its already-resolved duration needs no repair.
inline uint32_t timerCorrectionMax(const Game &g,bool consult) {
  if(g.state!=Running||!g.paused||!g.technical||g.q<0||g.q>=int(g.questions)||
     (g.phase!=Open&&g.phase!=Answer&&g.phase!=Writing&&g.phase!=Bidding))return 0;
  if(consult)return g.consultWasRunning&&g.consultTeam>=0&&g.consultTeam<int(g.teams)?g.consult.total:0;
  return g.timerWasRunning&&!g.consultSuspends&&!(g.phase==Answer&&g.answerExpired)?g.timer.total:0;
}
inline bool team(const Game &g,const ControllerCore &core,int t) {return t>=0&&t<g.teams&&t<core.teamCount&&(core.activeMask&(1u<<t));}
inline bool sittingOut(const Game &g,int t) {return t>=0&&t<int(MaxTeams)&&(g.show.sitOut&(1u<<t));}
inline bool eligible(const Game &g,const ControllerCore &core,int t) {
  return team(g,core,t)&&!(g.falseStartBlocked&(1u<<t))&&!sittingOut(g,t)&&
    (!g.rules.attempts||unsigned(g.attempts[t])<unsigned(g.rules.attempts)+g.effects[t].extraAttempts);
}
inline uint32_t eligibleMask(const Game &g,const ControllerCore &core) {uint32_t m=0;for(unsigned i=0;i<g.teams;++i)if(eligible(g,core,i))m|=1u<<i;return m;}
inline bool isBuzzer(Kind k) {return k==Buzzer||k==Cascade;}
inline Kind currentType(const Game &g,const Package &p) {return g.q>=0&&g.q<p.count?p.questions[g.q].type:Info;}
inline void touch(Game &g,ControllerCore &core) {++g.rev;if(!g.rev)++g.rev;++core.generation;core.dirty=true;}
inline void boundary(ControllerCore &core,uint32_t now) {core.inputBoundary(now);core.live.roundToken=uint8_t(core.inputRound);}
inline void cue(ControllerCore &core,uint8_t scene,int t,uint32_t now) {core.cueScene=scene;core.cueTeam=t;core.cueAt=now;core.cueActive=true;}
inline void stopTimers(Game &g,uint32_t now) {timerFreeze(g.timer,now);timerFreeze(g.consult,now);g.consultTeam=-1;g.consultSuspends=false;g.timerWasRunning=g.consultWasRunning=false;}
inline void saveClassic(Game &g,const ControllerCore &c) {
  ClassicSettings &s=g.classic;s.answerSeconds=c.answerSeconds;s.maxQuestions=c.maxQuestions;s.targetScore=c.targetScore;
  s.waitSeconds=c.waitSeconds;s.attemptLimit=c.attemptLimit;s.points=c.points;s.wrongPenalty=c.wrongPenalty;
  s.falseStartPenalty=c.falseStartPenalty;s.wrongMode=c.wrongMode;s.falseStartBlock=c.falseStartBlock;
  s.falseStartPoint=c.falseStartPoint;s.autoAdvance=c.autoAdvance;s.useQueue=c.useQueue;
}
inline void restoreClassic(const Game &g,ControllerCore &c) {
  const ClassicSettings &s=g.classic;c.answerSeconds=s.answerSeconds;c.maxQuestions=s.maxQuestions;c.targetScore=s.targetScore;
  c.waitSeconds=s.waitSeconds;c.attemptLimit=s.attemptLimit;c.points=s.points;c.wrongPenalty=s.wrongPenalty;
  c.falseStartPenalty=s.falseStartPenalty;c.wrongMode=s.wrongMode;c.falseStartBlock=s.falseStartBlock;
  c.falseStartPoint=s.falseStartPoint;c.autoAdvance=s.autoAdvance;c.useQueue=s.useQueue;
}
// Core remains the physical/lighting projection and the common score store.
// All autonomous game transitions are disabled while this engine owns it.
// The runtime must route presses, host gestures and tick here, not core.tick.
// Teams whose colours may light the lamp after the game. While places are
// still hidden: everyone before the first reveal, then the last revealed team.
inline uint32_t resultLight(const Game &g,const ControllerCore &c) {
  uint32_t playing=0;unsigned n=0;
  for(unsigned i=0;i<g.teams&&i<c.teamCount;++i)if(c.activeMask&(1u<<i)){playing|=1u<<i;++n;}
  if(g.state!=Finished||!stagedFinal(g)||g.show.finalShown>=n)return c.leadingTeams();
  if(!g.show.finalShown)return playing;
  for(unsigned i=0;i<c.teamCount;++i)if(playing&(1u<<i)){
    unsigned better=0; // same order as the hall: equal scores by team number
    for(unsigned j=0;j<c.teamCount;++j)if((playing&(1u<<j))&&(c.scores[j]>c.scores[i]||(c.scores[j]==c.scores[i]&&j<i)))++better;
    if(better+g.show.finalShown==n)return 1u<<i;
  }
  return playing;
}
inline void project(const Game &g,ControllerCore &c,uint32_t now) {
  if(!active(g))return;
  c.lamp.mode=false;c.waitSeconds=0;c.answerSeconds=0;c.points=c.wrongPenalty=0;
  c.attemptLimit=0;c.falseStartBlock=c.falseStartPoint=false;c.autoAdvance=false;c.useQueue=false;
  c.maxQuestions=c.targetScore=0;c.question=g.q>=0?uint16_t(g.q+1):1;
  c.falseStartSeenMask=g.falseStartSeen;c.falseStartBlockedMask=g.falseStartBlocked;
  memcpy(c.attempts,g.attempts,sizeof g.attempts);c.clearQueue();
  if(!g.paused){c.queueCount=g.queueCount;memcpy(c.queue,g.queue,g.queueCount);}
  c.live.mask=(!g.paused&&g.state==Running&&g.q>=0)?eligibleMask(g,c):0;
  c.live.urgency=0;
  if(g.state==Finished){c.live.phase=7;c.live.scene=7;c.setResultTeam(resultLight(g,c));return;}
  if(g.paused){c.live.phase=4;c.live.scene=5;c.setTeam(-1);return;}
  c.live.phase=g.phase==Ready?0:g.phase==Open||g.phase==Writing||g.phase==Bidding?2:
    g.phase==Answer?(g.answerExpired?6:3):4;
  c.live.scene=g.phase==Open||g.phase==Writing||g.phase==Bidding?1:g.phase==Answer?(g.answerExpired?6:2):
    g.phase==Resolved?g.resultScene:0;
  c.setTeam(g.phase==Answer?g.player:-1);
  const Timer &shown=g.consult.running?g.consult:g.timer;
  const uint32_t left=timerLeft(shown,now);
  if(shown.running&&left<5000)c.live.urgency=uint8_t((5000-left)*255u/5000u);
}
inline bool journalRoom(const Game &g,unsigned count) {return count<=JournalCapacity&&g.nextSeq&&uint64_t(g.nextSeq)+count<=uint64_t(UINT32_MAX);}
inline void reasonPrefix(char *out,const char *s) {
  if(!s){*out=0;return;}size_t n=strlen(s);if(n>15){n=15;while(n&&(uint8_t(s[n])&0xc0)==0x80)--n;}
  memcpy(out,s,n);out[n]=0;
}
inline JournalEntry &append(Game &g,JournalKind kind,int t,int q,int32_t delta=0,uint32_t target=0,const char *reason=nullptr) {
  if(g.journalCount==JournalCapacity){memmove(g.journal,g.journal+1,(JournalCapacity-1)*sizeof(JournalEntry));--g.journalCount;}
  JournalEntry &e=g.journal[g.journalCount++];e=JournalEntry();e.seq=g.nextSeq++;e.kind=kind;e.team=int8_t(t);e.q=int16_t(q);e.delta=delta;e.target=target;reasonPrefix(e.reason,reason);return e;
}
inline JournalEntry *findEntry(Game &g,uint32_t seq) {for(unsigned i=0;i<g.journalCount;++i)if(g.journal[i].seq==seq)return &g.journal[i];return nullptr;}
inline const JournalEntry *findEntry(const Game &g,uint32_t seq) {for(unsigned i=0;i<g.journalCount;++i)if(g.journal[i].seq==seq)return &g.journal[i];return nullptr;}
inline bool canScore(const ControllerCore &c,unsigned t,int64_t delta) {
  if(t>=c.teamCount)return false;
  return delta>=int64_t(ControllerCore::ScoreMin)-c.scores[t]&&delta<=int64_t(ControllerCore::ScoreMax)-c.scores[t];
}
inline void score(Game &g,ControllerCore &c,JournalKind kind,unsigned t,int q,int32_t delta,uint32_t target=0,const char *reason=nullptr) {
  c.scores[t]=int32_t(int64_t(c.scores[t])+delta);
  if(q>=0&&q==g.q)g.questionNet[t]+=delta;
  append(g,kind,int(t),q,delta,target,reason);
}
inline void consumeEffect(Game &g,const Package &p,unsigned t,Effect effect) {
  for(unsigned i=g.journalCount;i;--i){auto &e=g.journal[i-1];if(e.kind==AbilityUse&&e.team==int(t)&&e.q==g.q&&
      e.ability<p.abilityCount&&p.abilities[e.ability].effect==effect&&!(e.flags&(Consumed|Undone))){e.flags|=Consumed;break;}}
}
// attempts counts wrong verdicts within this circle. The persisted extra
// count includes both this circle's spent allowances and still-unused cards.
inline unsigned spentExtraAttempts(const Game &g,unsigned t) {
  return g.rules.attempts&&g.attempts[t]>g.rules.attempts?unsigned(g.attempts[t]-g.rules.attempts):0;
}
inline bool answeringOnExtra(const Game &g,unsigned t) {
  return g.phase==Answer&&g.player==int(t)&&g.rules.attempts&&g.attempts[t]>=g.rules.attempts;
}
inline void resetAttemptWindow(Game &g) {
  for(unsigned t=0;t<g.teams;++t){
    auto &extra=g.effects[t].extraAttempts;const auto spent=spentExtraAttempts(g,t);
    extra=spent>=extra?0:uint8_t(extra-spent);
  }
  memset(g.attempts,0,sizeof g.attempts);
}
// Advancing a clue or closing a live answer is not a wrong verdict. Still,
// the team already took the microphone: don't let it reuse or refund that card.
inline void retireInterruptedAttempt(Game &g,const Package &p) {
  if(g.player<0||!isBuzzer(currentType(g,p)))return;
  const unsigned t=unsigned(g.player);
  if(answeringOnExtra(g,t)&&g.effects[t].extraAttempts>spentExtraAttempts(g,t)){
    consumeEffect(g,p,t,ExtraAttempt);--g.effects[t].extraAttempts;
  }
}
inline int64_t awardDelta(const Game &g,unsigned t,int32_t base,bool correct) {
  if(correct)return int64_t(base)*g.effects[t].multiplier;
  return base<0&&g.effects[t].shield?0:base;
}
inline void useAwardEffects(Game &g,const Package &p,unsigned t,int32_t base,bool correct) {
  if(correct&&g.effects[t].multiplier!=1){g.effects[t].multiplier=1;consumeEffect(g,p,t,Multiplier);}
  if(!correct&&base<0&&g.effects[t].shield){g.effects[t].shield=0;consumeEffect(g,p,t,Shield);}
}
inline void rotateChooser(Game &g,const ControllerCore &c,int winner) {
  if(g.rules.chooser==0)g.chooser=-1;
  else if(g.rules.chooser==1){if(team(g,c,winner))g.chooser=int8_t(winner);}
  else for(unsigned n=1;n<=g.teams;++n){const unsigned t=unsigned(int(g.chooser)+int(n)+g.teams)%g.teams;if(team(g,c,int(t))){g.chooser=int8_t(t);break;}}
}
inline void resolve(Game &g,ControllerCore &c,int winner,uint8_t scene,uint32_t now) {
  stopTimers(g,now);g.phase=Resolved;g.resultScene=scene;g.player=-1;g.queueCount=0;
  if(g.q>=0)g.status[g.q]=1;rotateChooser(g,c,winner);boundary(c,now);cue(c,scene,winner,now);
}
inline bool validTeamName(const char *name) {
  if(!name)return false;const size_t n=strlen(name);if(!n||n>96||!utf8(name,n))return false;
  unsigned characters=0;for(size_t i=0;i<n;++i){const uint8_t b=uint8_t(name[i]);if(b<32||b==127)return false;if((b&0xc0)!=0x80)++characters;}return characters<=40;
}
inline uint32_t parseColor(const char *s) {return uint32_t(strtoul(s+1,nullptr,16));}
inline unsigned played(const Game &g) {unsigned n=0;for(unsigned i=0;i<g.questions&&i<MaxQuestions;++i)if(g.status[i])++n;return n;}
// A block with `requires: N` opens once N questions have been played or voided.
inline bool blockOpen(const Game &g,const Package &p,unsigned b) {return b<p.blocks&&played(g)>=unsigned(p.block(b)["requires"]|0);}
// A show scene (team, intro, dice, final, prize) is a moment, not a mode:
// moving on in the game returns the screens to the automatic view.
inline void endScene(Game &g) {if(g.view>=TeamView)g.view=AutoView;}
inline void enterBlock(Game &g,unsigned b) {g.block=uint8_t(b);if(b<32)g.show.entered|=1u<<b;endScene(g);}
inline uint32_t blockAffected(const Game &g,const ControllerCore &c,const Ability &def,int user,int victim) {
  if(def.target==BlockChosen)return victim!=user&&team(g,c,victim)?1u<<victim:0;
  uint32_t m=0;for(unsigned i=0;i<g.teams;++i)if(int(i)!=user&&team(g,c,int(i)))m|=1u<<i;return m;
}
// Rebuild the current question's barred set from carried blocks and the
// retained Block uses of this question, optionally ignoring one entry.
inline void rebuildSitOut(Game &g,const Package &p,uint32_t ignoreSeq=0) {
  uint32_t m=g.show.carried;
  for(unsigned i=0;i<g.journalCount;++i){const auto &e=g.journal[i];
    if(e.kind==AbilityUse&&e.q==g.q&&e.seq!=ignoreSeq&&!(e.flags&(Undone|Consumed))&&e.ability<p.abilityCount&&p.abilities[e.ability].effect==Block)m|=uint32_t(e.aux);}
  g.show.sitOut=m;
}
inline void restoreConsumedBlocks(Game &g) {
  for(unsigned t=0;t<MaxTeams;++t)if((g.show.consumed&(1u<<t))&&g.show.blockLeft[t]<99)++g.show.blockLeft[t];
  g.show.sitOut=g.show.carried=g.show.consumed=0;
}
inline Result start(Game &g,ControllerCore &c,const Package &p,uint32_t sessionId,uint32_t epoch,bool rehearsal,uint32_t now,JsonArrayConst roster=JsonArrayConst()) {
  if(!sessionId||!p.blocks||p.count>MaxQuestions||g.state==Running)return BadPhase;
  if(c.lamp.mode==false&&c.live.phase!=0&&c.live.phase!=4&&c.live.phase!=7)return BadPhase;
  JsonArrayConst names=roster.isNull()?p.root()["teams"].as<JsonArrayConst>():roster;
  const unsigned n=names.size()?names.size():c.teamCount;
  if(n<1||n>MaxTeams)return BadArg;
  for(JsonVariantConst v:names){auto t=v.as<JsonObjectConst>();if(t.isNull()||(t.containsKey("name")&&!validTeamName(t["name"]|""))||(t.containsKey("color")&&!Package::validColor(t["color"])))return BadArg;}
  const uint32_t rev=g.rev;ClassicSettings saved;
  if(active(g)){saved=g.classic;}else{saveClassic(g,c);saved=g.classic;}
  // Placement construction avoids a >10 KiB temporary on an ESP32 task stack.
  new(&g) Game();g.classic=saved;g.rev=rev;g.sessionId=sessionId;g.epoch=epoch;g.rehearsal=rehearsal;
  g.state=Running;g.teams=uint8_t(n);g.questions=p.count;strncpy(g.scenario,p.id(),15);enterBlock(g,0);
  c.lamp.mode=false;c.live.phase=0;c.resizeTeams(n);c.activeMask=n==32?UINT32_MAX:(1u<<n)-1;
  for(unsigned i=0;i<n;++i){auto t=names[i].as<JsonObjectConst>();if(t.containsKey("name")){memset(c.teamNames[i],0,sizeof c.teamNames[i]);strncpy(c.teamNames[i],t["name"].as<const char*>(),96);}if(t.containsKey("color"))c.colors[i]=parseColor(t["color"]);c.scores[i]=0;
    for(unsigned a=0;a<p.abilityCount;++a)g.cards[i][a].have=p.abilities[a].grant;}
  c.scoreJournal.clear();c.cueActive=false;c.resultsAt=0;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
}
// The same question index can be played repeatedly. Retire old effect receipts
// without changing the checkpoint layout or the append-only score history.
// No effect has aux=-1: even a 32-team block always excludes its owner.
constexpr int32_t PreviousPlay=-1;
inline void retirePreviousPlay(Game &g,const Package &p,int q) {
  for(unsigned i=0;i<g.journalCount;++i){
    auto &e=g.journal[i];
    if(e.kind!=AbilityUse||e.q!=q||e.ability>=p.abilityCount)continue;
    e.aux=PreviousPlay;
    // Bonus is a score transaction, not a transient effect. Keep its refund.
    if(p.abilities[e.ability].effect!=Bonus)e.flags|=Consumed;
  }
}
// Existing imported Bible Arena packages have no named provenance. Their
// hidden block is the declaration; custom open blocks retain normal reveal.
inline bool blindAuction(const Package &p,int q) {
  if(q<0||q>=p.count||p.questions[q].type!=Auction)return false;
  const auto override=p.question(q)["auction"]["blind"];
  return override.is<bool>()?override.as<bool>():(p.block(p.questions[q].block)["hidden"]|false);
}
inline bool questionSealed(const Game &g,const Package &p) {
  return g.state==Running&&!g.bidsClosed&&blindAuction(p,g.q);
}
inline Result select(Game &g,ControllerCore &c,const Package &p,int q,bool replay,uint32_t now,const int64_t *previousNet=nullptr) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(q<0||q>=p.count)return BadArg;
  if(g.phase!=Idle&&g.phase!=Resolved)return BadPhase;
  if(g.status[q]&&!replay)return Locked;
  if(!blockOpen(g,p,p.questions[q].block))return Locked;
  int64_t net[MaxTeams]={};if(previousNet)memcpy(net,previousNet,sizeof net);else if(g.q==q)memcpy(net,g.questionNet,sizeof net);
  const int64_t netLimit=int64_t(uint64_t(g.nextSeq)*uint64_t(INT32_MAX));
  for(unsigned t=0;t<MaxTeams;++t)if(net[t]<-netLimit||net[t]>netLimit)return BadArg;
  retirePreviousPlay(g,p,q);
  const auto &ref=p.questions[q];g.q=int16_t(q);enterBlock(g,ref.block);g.phase=Ready;
  // A score table shown between questions must not hide the new one. A logo
  // or a blackout is deliberate and stays until the host lifts it.
  if(g.view==ScoresView||g.view==BoardView)g.view=AutoView;
  // Each newly selected question consumes one pending Block turn per team.
  g.show.sitOut=g.show.carried=g.show.consumed=0;
  for(unsigned t=0;t<g.teams;++t)if(g.show.blockLeft[t]){--g.show.blockLeft[t];g.show.carried|=1u<<t;}
  g.show.sitOut=g.show.consumed=g.show.carried;g.rules=ref.rules;g.price=ref.price;
  g.player=-1;g.circle=1;g.clue=0;g.clues=ref.type==Cascade?uint8_t(p.question(q)["clues"].size()):0;
  if(g.clues&&p.question(q)["clues"][0].containsKey("price"))g.price=p.question(q)["clues"][0]["price"];
  g.textShown=g.rules.reveal==0&&!blindAuction(p,q);g.answerShown=false;g.answerExpired=g.bidsClosed=g.entriesCommitted=g.touched=false;
  g.falseStartSeen=g.falseStartBlocked=0;g.queueCount=0;stopTimers(g,now);
  // Ready and manual questions have no clock of their own yet. Don't show
  // the last team's frozen answer or carry it into a later clue.
  g.timer=Timer();g.consult=Timer();g.captureRemaining=g.captureTotal=0;
  memset(g.attempts,0,sizeof g.attempts);memset(g.usedAbilities,0,sizeof g.usedAbilities);
  for(unsigned i=0;i<MaxTeams;++i){g.entries[i]=TeamEntry();g.effects[i]=EffectState();g.questionNet[i]=net[i];}
  c.cueActive=false;boundary(c,now);touch(g,c);
  memcpy(g.show.selectedAt,&g.rev,sizeof g.rev); // unchanged by a pause, clue or an ordinary entry
  project(g,c,now);return Accepted;
}

// The adapter calls this on its checkpoint COPY before serializing. Persisted
// deadlines are remaining durations, never millis() anchors from another boot.
inline void prepareCheckpoint(Game &snapshot,uint32_t now) {
  if(snapshot.timer.running)snapshot.timer.remaining=timerLeft(snapshot.timer,now);
  if(snapshot.consult.running)snapshot.consult.remaining=timerLeft(snapshot.consult,now);
  snapshot.timer.anchor=snapshot.consult.anchor=0;
}
inline bool valid(const Game &g,const Package &p,const ControllerCore &c) {
  if(g.magic!=GameMagic||g.version!=1||g.state>Finished||g.phase>Resolved||g.view>LastView||
      g.questions!=p.count||g.teams<1||g.teams>MaxTeams||g.teams!=c.teamCount||g.block>=p.blocks||
      g.q<-1||g.q>=int(p.count)||g.player<-1||g.player>=int(g.teams)||g.consultTeam<-1||g.consultTeam>=int(g.teams)||
      g.chooser<-1||g.chooser>=int(g.teams)||g.journalCount>JournalCapacity||!g.nextSeq||
      memchr(g.scenario,0,sizeof g.scenario)==nullptr||strcmp(g.scenario,p.id())||!g.sessionId)return false;
  if(g.queueCount>g.teams||g.circle<1||g.circle>10||g.clues>8||g.clue>7)return false;
  const auto &x=g.show;const uint32_t teamBits=g.teams>=32?UINT32_MAX:(1u<<g.teams)-1;
  if((x.sitOut|x.carried|x.consumed)&~teamBits||(x.carried&~x.sitOut)||x.viewTeam<-1||x.viewTeam>=int(g.teams)||x.prize<-1||x.prize>=int(MaxTeams)||
     x.finalShown>g.teams||x.finalMode>FinalPublished||x.diceCount>3||x.diceSides<2||x.diceSides>20)return false;
  for(unsigned i=0;i<3;++i)if(x.dice[i]>x.diceSides||(i<x.diceCount&&!x.dice[i]))return false;
  for(unsigned i=0;i<MaxTeams;++i)if(x.blockLeft[i]>99||(i>=g.teams&&x.blockLeft[i]))return false;
  for(unsigned i=0;i<MaxQuestions;++i)if(g.status[i]>2)return false;
  for(unsigned i=0;i<g.queueCount;++i)if(g.queue[i]>=g.teams)return false;
  const int64_t netLimit=int64_t(uint64_t(g.nextSeq)*uint64_t(INT32_MAX));
  for(unsigned i=0;i<g.teams;++i){if(c.scores[i]<ControllerCore::ScoreMin||g.questionNet[i]<-netLimit||g.questionNet[i]>netLimit||!isfinite(g.entries[i].value)||g.entries[i].mark>PointsMark||g.effects[i].multiplier<1||g.effects[i].multiplier>10||g.effects[i].shield>1)return false;
    for(unsigned a=0;a<p.abilityCount;++a)if(g.cards[i][a].have>99)return false;}
  for(unsigned i=0;i<g.journalCount;++i){const auto &e=g.journal[i];if(!e.seq||e.seq>=g.nextSeq||e.kind>Stake||e.team<-1||e.team>=int(g.teams)||e.q<-1||e.q>=int(p.count)||e.flags>7||!memchr(e.reason,0,sizeof e.reason)||(i&&e.seq!=g.journal[i-1].seq+1))return false;}
  return true;
}
inline bool recover(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  if(!valid(g,p,c))return false;
  if(questionSealed(g,p))g.textShown=g.answerShown=false; // 604 could persist early disclosure
  // Older writers reset the circle's attempts without retiring spent cards.
  // Only a complete journal can prove an allowance has no remaining receipt.
  // Don't infer missing cards from an evicted journal prefix.
  if(g.state==Running&&g.q>=0&&(g.circle>1||g.clue)&&g.rules.attempts&&g.nextSeq-1==g.journalCount){
    uint8_t unused[MaxTeams]={}; // at most JournalCapacity=192 receipts
    for(unsigned i=0;i<g.journalCount;++i){const auto &e=g.journal[i];
      if(e.kind==AbilityUse&&e.q==g.q&&e.team>=0&&e.ability<p.abilityCount&&
         p.abilities[e.ability].effect==ExtraAttempt&&!(e.flags&(Consumed|Undone)))++unused[e.team];
    }
    for(unsigned t=0;t<g.teams;++t){const unsigned bound=spentExtraAttempts(g,t)+unused[t];
      if(g.effects[t].extraAttempts>bound)g.effects[t].extraAttempts=uint8_t(bound);}
  }
  if(g.state==Running){if(!g.paused){g.timerWasRunning=g.timer.running;g.consultWasRunning=g.consult.running;}g.paused=g.technical=true;g.timer.running=g.consult.running=false;g.timer.anchor=g.consult.anchor=now;}
  boundary(c,now);touch(g,c);project(g,c,now);return true;
}

// Undo can only refund time on the countdown that received the card. The
// same Timer storage is reused across captures, queued answers and replays.
// Resuming a paused clock keeps its cards. Consultations use a separate clock.
inline void replaceClock(Game &g,const Package &p,uint32_t duration,uint32_t now,bool consult=false) {
  for(unsigned i=0;p.abilityCount&&i<g.journalCount;++i){
    auto &e=g.journal[i];
    if(e.kind!=AbilityUse||e.q!=g.q||e.ability>=p.abilityCount||(e.flags&(Undone|Consumed)))continue;
    const Effect effect=p.abilities[e.ability].effect;
    if((effect==ExtraTime&&(e.aux!=0)==consult)||(effect==Consult&&consult))e.flags|=Consumed;
  }
  timerStart(consult?g.consult:g.timer,duration,now);
}
inline void answer(Game &g,ControllerCore &c,const Package &p,int t,uint32_t now) {
  if(g.phase==Open){g.captureRemaining=timerLeft(g.timer,now);g.captureTotal=g.timer.total;}
  stopTimers(g,now);g.phase=Answer;g.player=int8_t(t);g.answerExpired=false;
  // Capture itself is not a new physical-input generation: other contacts
  // from the same simultaneous batch must still be able to join the queue.
  replaceClock(g,p,uint32_t(g.rules.answerSeconds)*1000u,now);c.cueActive=false;
}
// Exhausting a capture window does not invent a verdict. A configured next
// circle or clue waits in Ready for the host; otherwise this question closes.
inline void captureEnded(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  stopTimers(g,now);g.player=-1;g.queueCount=0;
  if(g.circle<g.rules.circles&&eligibleMask(g,c)){
    ++g.circle;resetAttemptWindow(g);g.phase=Ready;boundary(c,now);
  }else if(currentType(g,p)==Cascade&&g.clue+1<g.clues){g.phase=Ready;boundary(c,now);}
  else resolve(g,c,-1,9,now);
}
inline Result open(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(g.phase!=Ready||g.q<0)return BadPhase;
  const Kind k=currentType(g,p);
  if(isBuzzer(k)&&!eligibleMask(g,c))return Waiting;
  if(g.rules.reveal==1&&!questionSealed(g,p))g.textShown=true;
  g.touched=true;g.answerExpired=false;c.cueActive=false;
  if(isBuzzer(k)){g.phase=Open;replaceClock(g,p,uint32_t(g.rules.captureSeconds)*1000u,now);}
  else if(k==Written||k==Numeric){g.phase=Writing;replaceClock(g,p,uint32_t(g.rules.writeSeconds)*1000u,now);}
  else if(k==Auction){g.phase=Bidding;replaceClock(g,p,uint32_t(g.rules.writeSeconds)*1000u,now);}
  else if(k==Manual)g.phase=Entry;
  else resolve(g,c,-1,9,now);
  boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
}
inline Result next(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(g.phase==Ready)return open(g,c,p,now);
  if(g.phase==Writing){stopTimers(g,now);g.phase=Entry;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;}
  if(g.phase!=Idle&&g.phase!=Resolved)return BadPhase;
  const char *kind=p.block(g.block)["kind"]|"sequence";
  if(strcmp(kind,"info")){
    // A board still supports deliberate host-only operation: Next selects the
    // first unplayed cell; explicit Select may choose any current board cell.
    unsigned startAt=!strcmp(kind,"sequence")&&g.q>=0?unsigned(g.q)+1u:0u;
    for(unsigned i=startAt;i<p.count;++i)if(p.questions[i].block==g.block&&!g.status[i])return select(g,c,p,int(i),false,now);
  }
  if(unsigned(g.block)+1u>=p.blocks)return Waiting; // Finish is an explicit operation.
  if(!blockOpen(g,p,g.block+1u))return Locked;
  enterBlock(g,g.block+1u);g.q=-1;g.phase=Idle;g.player=-1;g.falseStartBlocked=g.falseStartSeen=0;g.textShown=g.answerShown=false;stopTimers(g,now);
  boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
}
inline int press(Game &g,ControllerCore &c,const Package &p,int t,uint32_t at) {
  if(g.state!=Running||g.paused||g.q<0||!g.rules.buzzer||!isBuzzer(currentType(g,p))||
      (c.inputRoundTimed&&int32_t(at-c.inputRoundAt)<0)||!eligible(g,c,t))return -1;
  if(g.phase==Ready){
    const uint32_t bit=1u<<t;if(g.falseStartSeen&bit)return -1;
    const bool penalize=(g.rules.falseStart&2)!=0;
    if(penalize&&(!journalRoom(g,1)||!canScore(c,unsigned(t),-int32_t(g.rules.falseStartPenalty))))return -1;
    g.falseStartSeen|=bit;if(g.rules.falseStart&1)g.falseStartBlocked|=bit;
    if(penalize)score(g,c,FalseStart,unsigned(t),g.q,-int32_t(g.rules.falseStartPenalty));
    g.touched=true;cue(c,8,t,at);touch(g,c);project(g,c,at);return 0;
  }
  if(g.phase==Open){
    if(g.timer.running&&!timerLeft(g.timer,at))return -1;
    g.touched=true;answer(g,c,p,t,at);touch(g,c);project(g,c,at);return 1;
  }
  if(g.phase==Answer&&g.rules.queue&&t!=g.player){
    for(unsigned i=0;i<g.queueCount;++i)if(g.queue[i]==t)return -1;
    if(g.queueCount>=g.teams)return -1;g.queue[g.queueCount++]=uint8_t(t);
    touch(g,c);project(g,c,at);return 0;
  }
  return -1;
}
inline bool tick(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  if(g.state!=Running||g.paused){project(g,c,now);return false;}
  bool changed=false;
  if(g.consult.running&&!timerLeft(g.consult,now)){
    const uint32_t due=g.consult.anchor+g.consult.remaining;
    timerFreeze(g.consult,now);g.consultTeam=-1;
    if(g.consultSuspends){g.consultSuspends=false;timerResume(g.timer,due);}changed=true;
  }
  if(g.timer.running&&!timerLeft(g.timer,now)){
    timerFreeze(g.timer,now);changed=true;
    if(g.phase==Answer){g.answerExpired=true;cue(c,6,g.player,now);}
    else if(g.phase==Open)captureEnded(g,c,p,now);
    else if(g.phase==Writing){g.phase=Entry;boundary(c,now);cue(c,6,-1,now);}
    // Bidding timeout is a visible cutoff; the host still closes the recorded
    // bids and resolves ties. It never silently selects or scores a team.
    else if(g.phase==Bidding)cue(c,6,-1,now);
  }
  if(changed)touch(g,c);project(g,c,now);return changed;
}
// `judge:"each"` (Misha's original auction): every team may bid or pass, the
// host marks each bid right (+bid) or wrong (-bid) and several teams may win.
// `judge:"best"` (default): the highest bid alone answers.
inline bool auctionEach(const Package &p,int q) {return q>=0&&!strcmp(p.question(q)["auction"]["judge"]|"best","each");}
// Old checkpoints can contain a bid from a team sitting this question out.
// Use the same filter for ranking, stake records and settlement. Otherwise
// a blocked team can win or strand the operator waiting for an illegal mark.
inline bool participating(const Game &g,const ControllerCore &c,int t) {
  return team(g,c,t)&&!sittingOut(g,t);
}
inline bool participatingBid(const Game &g,const ControllerCore &c,int t) {
  return participating(g,c,t)&&g.entries[t].hasBid;
}
// Only after validation succeeds: keep the adjudicated set stable even if
// the host reactivates an absent team while the result is still on screen.
inline void discardIneligibleEntries(Game &g,const ControllerCore &c) {
  for(unsigned t=0;t<g.teams;++t)if(!participating(g,c,int(t)))g.entries[t]=TeamEntry();
}
inline int32_t auctionBase(const Package &p,const Game &g,unsigned t,bool ok) {
  const auto a=p.question(g.q)["auction"].as<JsonObjectConst>();
  const char *win=a["win"]|"bid",*stake=a["stake"]|"points";
  return ok?(!strcmp(win,"price")?g.price:!strcmp(win,"price+bid")?g.price+g.entries[t].bid:g.entries[t].bid):
    (!strcmp(stake,"count")?-int32_t(a["lose"]|0):-g.entries[t].bid);
}
inline int32_t correctBase(const Game &g) {return g.rules.correctPrice?g.price:int32_t(g.rules.correct);}
inline int32_t wrongBase(const Game &g) {return g.rules.wrongPrice?-g.price:-int32_t(g.rules.wrong);}
inline Result judge(Game &g,ControllerCore &c,const Package &p,int q,int t,bool ok,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(q!=g.q)return Stale;
  const Kind k=currentType(g,p);
  const bool manualCapture=g.phase==Open&&isBuzzer(k)&&!g.rules.buzzer&&eligible(g,c,t);
  if(!manualCapture&&(g.phase!=Answer||t!=g.player))return BadPhase;
  if(!team(g,c,t))return BadArg;
  int32_t base=ok?correctBase(g):wrongBase(g);
  if(k==Auction){
    if(!g.bidsClosed||!participatingBid(g,c,t))return BadPhase;
    base=auctionBase(p,g,unsigned(t),ok);
  }
  const int64_t delta=awardDelta(g,unsigned(t),base,ok);
  if(delta<ControllerCore::ScoreMin||delta>ControllerCore::ScoreMax||!canScore(c,unsigned(t),delta)||!journalRoom(g,1))return Limit;
  score(g,c,ok?Award:Penalty,unsigned(t),g.q,int32_t(delta));useAwardEffects(g,p,unsigned(t),base,ok);
  if(isBuzzer(k)&&g.rules.attempts&&g.attempts[t]>=g.rules.attempts)consumeEffect(g,p,unsigned(t),ExtraAttempt);
  g.touched=true;
  if(ok){resolve(g,c,t,3,now);}
  else {
    if(g.attempts[t]<255)++g.attempts[t];
    cue(c,4,t,now);stopTimers(g,now);g.player=-1;g.answerExpired=false;
    if(k==Auction||g.rules.wrongEndsQuestion)resolve(g,c,-1,4,now);
    else {
      int queued=-1;
      while(g.queueCount){const int candidate=g.queue[0];memmove(g.queue,g.queue+1,--g.queueCount);if(eligible(g,c,candidate)){queued=candidate;break;}}
      if(queued>=0)answer(g,c,p,queued,now);
      else if(eligibleMask(g,c)){g.phase=Open;replaceClock(g,p,uint32_t(g.rules.captureSeconds)*1000u,now);boundary(c,now);}
      else if(g.circle<g.rules.circles){++g.circle;resetAttemptWindow(g);g.phase=Ready;boundary(c,now);}
      else captureEnded(g,c,p,now);
    }
  }
  touch(g,c);project(g,c,now);return Accepted;
}
inline Result clueNext(Game &g,ControllerCore &c,const Package &p,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(currentType(g,p)!=Cascade||(g.phase!=Ready&&g.phase!=Open&&g.phase!=Answer)||g.clue+1>=g.clues)return BadPhase;
  const bool wasOpen=g.phase!=Ready,wasAnswer=g.phase==Answer;
  ++g.clue;const auto nextClue=p.question(g.q)["clues"][g.clue].as<JsonObjectConst>();
  g.price=nextClue.containsKey("price")?nextClue["price"].as<int32_t>():p.questions[g.q].price;
  retireInterruptedAttempt(g,p);
  if(g.rules.cascadeResetAttempts){resetAttemptWindow(g);g.circle=1;}
  // A clue is a new capture boundary. Late verdicts/queued contacts from the
  // preceding clue cannot answer it, even when attempt counters are retained.
  stopTimers(g,now);g.queueCount=0;g.player=-1;g.answerExpired=false;
  g.phase=wasOpen?Open:Ready;
  if(wasOpen){
    if(g.rules.cascadeRestartTimer)replaceClock(g,p,uint32_t(g.rules.captureSeconds)*1000u,now);
    else if(wasAnswer){
      replaceClock(g,p,g.captureTotal,now);
      g.timer.remaining=g.captureRemaining;
    }else timerResume(g.timer,now);
  }
  g.touched=true;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
}

struct Distance {double value=0;bool half=false;};
// Work backwards from the persisted double, never an epsilon. Short decimal
// literals round-trip either by ordinary division or by the *same* powers
// used by the vendored JSON reader (it parses "0.3" as 0.30000000000000004).
// Accept a candidate only if its exact reconstruction is the original input.
// The limits keep subtraction exact in integer units and bound work per team.
inline bool decimalUnits(double value,double &units,double &scale) {
  scale=1;
  for(int digits=0;digits<=15;++digits,scale*=10){
    units=round(value*scale);
    if(fabs(units)>=1e15)return false;
    if(units/scale==value)return true;
    if(units&&ARDUINOJSON_NAMESPACE::FloatTraits<double>::make_float(units,-digits)==value)return true;
  }
  return false;
}
inline Distance distance(double value,double target) {
  Distance d;d.value=fabs(value-target);
  if(!isfinite(d.value)){d.half=true;d.value=fabs(value*0.5-target*0.5);return d;}
  if(value==trunc(value)&&target==trunc(target))return d;
  // Subtract in common decimal units before sorting. A fuzzy comparison
  // would make chained ties depend on team order.
  double a,b,sa,sb;
  if(decimalUnits(value,a,sa)&&decimalUnits(target,b,sb)){
    const double scale=sa>sb?sa:sb;
    a*=scale/sa;b*=scale/sb;
    if(fabs(a)<1e15&&fabs(b)<1e15)d.value=fabs(a-b)/scale;
  }
  return d;
}
inline int compare(Distance a,Distance b) {
  if(a.half&&!b.half)b.value*=0.5;else if(b.half&&!a.half)a.value*=0.5;
  return a.value<b.value?-1:a.value>b.value?1:0;
}
inline Result entriesCommit(Game &g,ControllerCore &c,const Package &p,int q,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(q!=g.q)return Stale;
  const Kind k=currentType(g,p);
  const bool each=k==Auction&&auctionEach(p,q);
  if(g.phase!=Entry||g.entriesCommitted||(k!=Written&&k!=Numeric&&k!=Manual&&!each))return BadPhase;
  int32_t base[MaxTeams]={};int64_t delta[MaxTeams]={};uint8_t apply[MaxTeams]={};
  unsigned entered=0;
  if(k==Numeric){
    uint8_t order[MaxTeams];Distance distances[MaxTeams];const double target=p.question(q)["target"].as<double>();
    for(unsigned t=0;t<g.teams;++t)if(participating(g,c,int(t))&&g.entries[t].hasValue){
      if(!isfinite(g.entries[t].value))return BadArg;distances[t]=distance(g.entries[t].value,target);
      unsigned at=entered;while(at&&compare(distances[t],distances[order[at-1]])<0){order[at]=order[at-1];--at;}order[at]=uint8_t(t);++entered;
    }
    if(!entered)return Waiting;
    const auto awards=p.question(q)["awards"].as<JsonArrayConst>();
    const unsigned prizes=awards.size()?awards.size():1;
    for(unsigned rank=0;rank<entered;){unsigned end=rank+1;while(end<entered&&!compare(distances[order[rank]],distances[order[end]]))++end;
      if(rank<prizes&&(end==rank+1||g.rules.numericTieAll))for(unsigned i=rank;i<end;++i){const unsigned t=order[i];base[t]=awards.size()?awards[rank].as<int32_t>():correctBase(g);apply[t]=1;}
      rank=end; // competition ranking: a tie consumes all occupied places
    }
  }else if(each){
    // Nothing is scored until every bid has its verdict.
    for(unsigned t=0;t<g.teams;++t)if(participatingBid(g,c,int(t))){
      const uint8_t m=g.entries[t].mark;if(m!=CorrectMark&&m!=WrongMark)return Waiting;
      ++entered;base[t]=auctionBase(p,g,t,m==CorrectMark);apply[t]=m==CorrectMark?1:2;
    }
  }else for(unsigned t=0;t<g.teams;++t)if(participating(g,c,int(t))&&g.entries[t].mark!=NoMark){
    const auto &e=g.entries[t];++entered;
    if(e.mark==CorrectMark){base[t]=correctBase(g);apply[t]=1;}
    else if(e.mark==WrongMark){base[t]=wrongBase(g);apply[t]=2;}
    else {base[t]=e.points;apply[t]=3;}
  }
  if(!entered)return Waiting;
  unsigned logs=0;for(unsigned t=0;t<g.teams;++t)if(apply[t]){
    delta[t]=apply[t]==3?base[t]:awardDelta(g,t,base[t],apply[t]==1);
    if(delta[t]<ControllerCore::ScoreMin||delta[t]>ControllerCore::ScoreMax||!canScore(c,t,delta[t]))return Limit;++logs;
  }
  if(!journalRoom(g,logs?logs:1))return Limit;
  discardIneligibleEntries(g,c);
  int winner=-1;int64_t best=0;bool tied=false;
  for(unsigned t=0;t<g.teams;++t)if(apply[t]){
    score(g,c,apply[t]==2?Penalty:apply[t]==3?Adjust:Award,t,q,int32_t(delta[t]));
    if(apply[t]!=3)useAwardEffects(g,p,t,base[t],apply[t]==1);
    if(delta[t]>best){best=delta[t];winner=int(t);tied=false;}else if(delta[t]==best&&best>0)tied=true;
  }
  if(!logs)append(g,Award,-1,q,0); // all submitted numeric answers tied with no award
  g.entriesCommitted=g.touched=true;resolve(g,c,tied?-1:winner,3,now);touch(g,c);project(g,c,now);return Accepted;
}
inline Result bid(Game &g,ControllerCore &c,const Package &p,int q,int t,bool clear,int32_t value,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(q!=g.q)return Stale;
  if(currentType(g,p)!=Auction||g.phase!=Bidding||g.bidsClosed)return BadPhase;
  if(!team(g,c,t))return BadArg;
  if(sittingOut(g,t))return Locked;
  if(!clear){const auto a=p.question(q)["auction"].as<JsonObjectConst>();const int32_t lo=a["min"]|0,hi=a["max"]|0;
    const int32_t step=a["step"]|0;
    if(value<lo||value<0||value>9999||(hi&&value>hi)||(step>1&&value%step))return BadArg;
    if(!strcmp(a["stake"]|"points","points")&&value>c.scores[t])return Funds;
  }
  g.entries[t].hasBid=!clear;g.entries[t].bid=clear?0:value;g.touched=true;touch(g,c);project(g,c,now);return Accepted;
}
inline void commitBidReveal(Game &g,const Package &p) {
  g.bidsClosed=g.touched=true;
  if(blindAuction(p,g.q)){
    // The automatic selection/open cues both become valid only at a
    // successful close; manual stays hidden until the host explicitly cues.
    g.textShown=g.rules.reveal!=2;
    g.answerShown=false;
  }
}
inline Result bidsClose(Game &g,ControllerCore &c,const Package &p,int q,int selected,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(q!=g.q)return Stale;
  if(currentType(g,p)!=Auction||g.phase!=Bidding||g.bidsClosed)return BadPhase;
  if(selected<-1||selected>=g.teams)return BadArg;
  if(auctionEach(p,q)){
    if(selected>=0)return BadArg;
    // A correction or purchase may have changed the balance since bid entry.
    // Validate every stake before recording any of them or locking the bids.
    const bool points=!strcmp(p.question(q)["auction"]["stake"]|"points","points");
    unsigned bids=0;
    for(unsigned t=0;t<g.teams;++t)if(participatingBid(g,c,int(t))){
      if(points&&g.entries[t].bid>c.scores[t])return Funds;
      ++bids;
    }
    if(!journalRoom(g,bids?bids:1))return Limit;
    discardIneligibleEntries(g,c);
    commitBidReveal(g,p);
    if(!bids){ // everybody passed: the topic is opened, no score changes
      append(g,Award,-1,q,0);g.entriesCommitted=true;resolve(g,c,-1,3,now);touch(g,c);project(g,c,now);return Accepted;
    }
    for(unsigned t=0;t<g.teams;++t)if(participatingBid(g,c,int(t))){auto &e=append(g,Stake,int(t),q);e.aux=g.entries[t].bid;}
    stopTimers(g,now);g.phase=Entry;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  int best=-1;int32_t highest=-1;unsigned ties=0;
  for(unsigned t=0;t<g.teams;++t)if(participatingBid(g,c,int(t))){const int32_t b=g.entries[t].bid;
    if(b>highest){best=int(t);highest=b;ties=1;}else if(b==highest)++ties;}
  if(best<0)return Waiting;
  if(selected>=0){if(!participatingBid(g,c,selected)||g.entries[selected].bid!=highest)return BadArg;best=selected;}
  else if(ties>1)return Tie;
  const auto a=p.question(q)["auction"].as<JsonObjectConst>();
  if(!strcmp(a["stake"]|"points","points")&&highest>c.scores[best])return Funds;
  if(!journalRoom(g,1))return Limit;
  discardIneligibleEntries(g,c);
  commitBidReveal(g,p);auto &e=append(g,Stake,best,q);e.aux=highest;
  answer(g,c,p,best,now);touch(g,c);project(g,c,now);return Accepted;
}
inline Result timerAdd(Game &g,ControllerCore &c,uint32_t seconds,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(!seconds||seconds>3600)return BadArg;
  Timer &t=g.consult.running?g.consult:g.timer;
  if(!t.running||!timerLeft(t,now))return BadPhase;
  const uint32_t add=seconds*1000u;
  if(t.total>86400000u-add)return Limit;
  t.remaining=timerLeft(t,now)+add;t.total+=add;t.anchor=now;g.touched=true;
  touch(g,c);project(g,c,now);return Accepted;
}
inline int abilityIndex(const Package &p,const char *id) {if(!id)return -1;for(unsigned a=0;a<p.abilityCount;++a)if(!strcmp(p.ability(a)["id"]|"",id))return int(a);return -1;}
inline Result ability(Game &g,ControllerCore &c,const Package &p,JournalKind operation,int t,int index,unsigned count,uint32_t now,int victim=-1) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(!team(g,c,t)||index<0||index>=p.abilityCount)return BadArg;
  const unsigned ai=unsigned(index),ti=unsigned(t);const Ability &def=p.abilities[ai];Cards &card=g.cards[ti][ai];
  if(!journalRoom(g,1))return Limit;
  if(operation==Purchase||operation==Grant){
    if(operation==Purchase){if(!def.cost)return BadArg;count=1;if(c.scores[ti]<def.cost)return Funds;}
    if(!count||count>99||unsigned(card.have)+count>99)return Limit;
    if(def.limit&&unsigned(card.have)+card.used+count>def.limit)return Limit;
    const int32_t delta=operation==Purchase?-int32_t(def.cost):0;
    if(!canScore(c,ti,delta))return Limit;
    c.scores[ti]+=delta;card.have=uint8_t(card.have+count);
    auto &e=append(g,operation,t,-1,delta);e.ability=uint8_t(ai);e.count=int16_t(count);
    touch(g,c);project(g,c,now);return Accepted;
  }
  if(operation!=AbilityUse)return BadArg;
  if(g.q<0||g.phase==Idle||g.phase==Resolved)return BadPhase;
  const Kind type=currentType(g,p);
  if(!(def.types&(1u<<unsigned(type))))return BadPhase;
  if(!card.have)return Funds;
  if((def.limit&&card.used>=def.limit)||card.used==UINT16_MAX)return Limit;
  EffectState &effect=g.effects[ti];int32_t aux=0,delta=0;uint32_t affected=0;
  switch(def.effect){
    case Block:{
      // Played before the question opens, like the original cards.
      if(g.phase!=Ready)return BadPhase;
      affected=blockAffected(g,c,def,t,victim);if(!affected)return BadArg;
      for(unsigned i=0;i<g.teams;++i)if((affected&(1u<<i))&&unsigned(g.show.blockLeft[i])+def.questions-1u>99)return Limit;
      aux=int32_t(affected);break;}
    case Multiplier:if(effect.multiplier!=1)return Locked;aux=effect.multiplier;break;
    case Shield:if(effect.shield)return Locked;aux=effect.shield;break;
    case ExtraAttempt:if(!isBuzzer(type)||effect.extraAttempts>=99)return BadPhase;aux=effect.extraAttempts;break;
    case ExtraTime:{const Timer &timer=g.consult.running?g.consult:g.timer;if(!timer.running||!timerLeft(timer,now)||def.value<=0||
      (g.phase==Answer&&g.player!=t)||(g.consult.running&&g.consultTeam!=t))return BadPhase;
      if(uint64_t(timer.total)+uint64_t(def.value)*1000u>86400000u)return Limit;aux=g.consult.running?1:0;break;}
    case Consult:if(def.value<=0||g.consultTeam>=0||(g.timer.total&&!timerLeft(g.timer,now))||(g.phase!=Answer&&g.phase!=Writing&&g.phase!=Bidding)||
      (g.phase==Answer&&g.player!=t))return BadPhase;break;
    case Bonus:delta=def.value;if(!canScore(c,ti,delta))return Limit;break;
    case ManualEffect:break;
  }
  // All refusal paths precede inventory, score and timer mutations.
  --card.have;++card.used;g.usedAbilities[ti]|=uint16_t(1u<<ai);g.touched=true;
  switch(def.effect){
    case Multiplier:effect.multiplier=uint8_t(def.value);break;
    case Shield:effect.shield=1;break;
    case ExtraAttempt:++effect.extraAttempts;break;
    case ExtraTime:{Timer &timer=g.consult.running?g.consult:g.timer;const uint32_t add=uint32_t(def.value)*1000u;
      timer.remaining=timerLeft(timer,now)+add;timer.total+=add;timer.anchor=now;break;}
    case Consult:g.consultTeam=int8_t(t);g.consultSuspends=g.timer.running;
      if(g.consultSuspends)timerFreeze(g.timer,now);replaceClock(g,p,uint32_t(def.value)*1000u,now,true);break;
    case Bonus:c.scores[ti]+=delta;g.questionNet[ti]+=delta;break;
    case Block:g.show.sitOut|=affected;for(unsigned i=0;i<g.teams;++i)if(affected&(1u<<i))g.show.blockLeft[i]=uint8_t(g.show.blockLeft[i]+def.questions-1u);
      boundary(c,now);break;
    case ManualEffect:break;
  }
  auto &e=append(g,AbilityUse,t,g.q,delta);e.ability=uint8_t(ai);e.count=-1;e.aux=aux;
  touch(g,c);project(g,c,now);return Accepted;
}

inline Result undo(Game &g,ControllerCore &c,const Package &p,uint32_t sequence,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  JournalEntry *target=findEntry(g,sequence);if(!target||(target->flags&Undone))return Locked;
  const JournalEntry old=*target; // append may compact the bounded tail
  if(old.team<0||old.team>=g.teams||old.kind>Grant)return Locked;
  const unsigned t=unsigned(old.team);
  const int32_t inverse=(old.flags&ScoreReversed)?0:-old.delta;
  if(!canScore(c,t,inverse)||!journalRoom(g,1))return Limit;
  Cards *card=nullptr;const Ability *def=nullptr;Timer *addedTimer=nullptr;
  if(old.kind==Purchase||old.kind==Grant||old.kind==AbilityUse){
    if(old.ability>=p.abilityCount)return Locked;card=&g.cards[t][old.ability];def=&p.abilities[old.ability];
    if(old.kind==Purchase||old.kind==Grant){if(old.count<=0||card->have<old.count)return Locked;}
    else {
      if(card->have>=99||!card->used)return Limit;
      if(def->effect!=Bonus&&(old.q!=g.q||(old.flags&Consumed)))return Locked;
      switch(def->effect){
        case Multiplier:if(g.effects[t].multiplier!=def->value)return Locked;break;
        case Shield:if(!g.effects[t].shield)return Locked;break;
        case ExtraAttempt:if(g.effects[t].extraAttempts<=spentExtraAttempts(g,t)+unsigned(answeringOnExtra(g,t)))return Locked;break;
        case ExtraTime:addedTimer=old.aux?&g.consult:&g.timer;
          if(!addedTimer->running||timerLeft(*addedTimer,now)<uint32_t(def->value)*1000u||addedTimer->total<uint32_t(def->value)*1000u||
            (old.aux&&g.consultTeam!=int(t)))return Locked;break;
        case Consult:if(g.consultTeam!=int(t)||!g.consult.running||!timerLeft(g.consult,now))return Locked;break;
        case Block:if(g.phase!=Ready)return Locked;
          for(unsigned i=0;i<g.teams;++i)if((uint32_t(old.aux)&(1u<<i))&&g.show.blockLeft[i]<def->questions-1u)return Locked;break;
        case Bonus:case ManualEffect:break;
      }
    }
  }
  if(card){
    if(old.kind==Purchase||old.kind==Grant)card->have=uint8_t(card->have-old.count);
    else {
      ++card->have;--card->used;
      switch(def->effect){
        case Multiplier:g.effects[t].multiplier=uint8_t(old.aux);break;
        case Shield:g.effects[t].shield=uint8_t(old.aux);break;
        case ExtraAttempt:--g.effects[t].extraAttempts;break;
        case ExtraTime:{const uint32_t sub=uint32_t(def->value)*1000u;addedTimer->remaining=timerLeft(*addedTimer,now)-sub;addedTimer->total-=sub;addedTimer->anchor=now;break;}
        case Consult:timerFreeze(g.consult,now);g.consultTeam=-1;
          if(g.consultSuspends){g.consultSuspends=false;timerResume(g.timer,now);}break;
        case Block:for(unsigned i=0;i<g.teams;++i)if(uint32_t(old.aux)&(1u<<i))g.show.blockLeft[i]=uint8_t(g.show.blockLeft[i]-(def->questions-1u));
          rebuildSitOut(g,p,old.seq);boundary(c,now);break;
        case Bonus:case ManualEffect:break;
      }
    }
  }
  target->flags|=Undone;c.scores[t]=int32_t(int64_t(c.scores[t])+inverse);
  if(old.q==g.q&&old.q>=0)g.questionNet[t]+=inverse;
  // Public receipts show uses that actually remain applied in this question.
  if(old.kind==AbilityUse&&old.q==g.q){bool stillUsed=false;for(unsigned i=0;i<g.journalCount;++i){const auto &e=g.journal[i];if(e.kind==AbilityUse&&e.team==old.team&&e.q==g.q&&e.ability==old.ability&&e.aux!=PreviousPlay&&!(e.flags&Undone))stillUsed=true;}
    if(!stillUsed)g.usedAbilities[t]&=uint16_t(~(1u<<old.ability));}
  auto &e=append(g,Undo,old.team,old.q,inverse,old.seq);e.ability=old.ability;e.count=int16_t(-old.count);
  // Score compensation never fabricates another physical press or reopens
  // an already resolved answer. The operator explicitly selects a replay.
  touch(g,c);project(g,c,now);return Accepted;
}
inline Result compensateQuestion(Game &g,ControllerCore &c,int q,bool reset,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;if(q!=g.q||q<0)return Stale;
  if(g.phase!=Resolved)return BadPhase;
  unsigned logs=1;
  for(unsigned t=0;t<g.teams;++t){const int64_t net=g.questionNet[t];
    if(net<int64_t(c.scores[t])-ControllerCore::ScoreMax||net>int64_t(c.scores[t])-ControllerCore::ScoreMin)return Limit;
    const int64_t d=-net;if(d)logs+=unsigned((uint64_t(d<0?-d:d)+uint64_t(INT32_MAX)-1u)/uint64_t(INT32_MAX));}
  if(!journalRoom(g,logs))return Limit;
  for(unsigned i=0;i<g.journalCount;++i){auto &e=g.journal[i];if(e.q!=q||(e.flags&Undone))continue;
    if(e.kind==Award||e.kind==Penalty||e.kind==FalseStart||e.kind==Adjust)e.flags|=Undone;
    else if(e.kind==AbilityUse&&e.delta)e.flags|=ScoreReversed; // refund inventory is a separate explicit Undo
  }
  for(unsigned t=0;t<g.teams;++t){int64_t d=-g.questionNet[t];
    while(d){const int32_t part=int32_t(d>INT32_MAX?INT32_MAX:d<-INT32_MAX?-INT32_MAX:d);
      score(g,c,reset?Reset:Void,t,q,part);d-=part;}
    g.effects[t]=EffectState();
  }
  append(g,reset?Reset:Void,-1,q);g.status[q]=reset?0:2;g.player=-1;stopTimers(g,now);g.queueCount=0;
  if(reset){g.q=-1;g.phase=Idle;g.textShown=g.answerShown=false;restoreConsumedBlocks(g);}
  boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
}
inline bool argumentInt(JsonObjectConst a,const char *key,int32_t &out,int32_t lo=INT32_MIN,int32_t hi=INT32_MAX) {
  if(!integer(a[key],lo,hi))return false;out=a[key].as<int32_t>();return true;
}
inline unsigned rankedTeams(const ControllerCore &c,const Game &g) {unsigned n=0;for(unsigned i=0;i<g.teams&&i<c.teamCount;++i)if(c.activeMask&(1u<<i))++n;return n;}
inline void sealClosedHall(Game &g,const ControllerCore &c) {
  // Reveal counts are over the active lineup, not over spare button slots.
  g.show.closedHall=stagedFinal(g)&&g.show.finalShown<rankedTeams(c,g);
}
using Random=uint32_t(*)();
inline Result command(Game &g,ControllerCore &c,const Package &p,JsonObjectConst args,uint32_t now,const int64_t *previousNet=nullptr,Random rng=nullptr) {
  const char *op=args["op"]|"";if(!*op)return BadArg;
  // Transport also binds boot and (cid,n); keep the domain guard here for
  // native callers and any future adapter using a stale command snapshot.
  if((args.containsKey("session")&&(!args["session"].is<uint32_t>()||args["session"].as<uint32_t>()!=g.sessionId))||
     (args.containsKey("expectedRev")&&(!args["expectedRev"].is<uint32_t>()||args["expectedRev"].as<uint32_t>()!=g.rev)))return Stale;
  if(!strcmp(op,"view")){
    if(!active(g))return NotRunning;
    const int v=choice(args["view"],ViewNames,LastView+1);
    if(v<0)return BadArg;int32_t t=-1,place=0;
    if((v==TeamView||v==CardView)&&!argumentInt(args,"team",t,0,int32_t(g.teams)-1))return BadArg;
    if(v==CardView&&!(c.activeMask&(uint32_t(1)<<t)))return BadArg;
    if(v==PrizeView&&args.containsKey("place")&&!argumentInt(args,"place",place,1,MaxTeams))return BadArg;
    if(v==IntroView&&!p.root().containsKey("intro"))return BadPhase;
    if(args.containsKey("publishFinal")&&(v!=AutoView||g.state!=Finished||!args["publishFinal"].is<bool>()))return BadArg;
    if(v==TeamView||v==CardView)g.show.viewTeam=int8_t(t);if(v==PrizeView)g.show.prize=int8_t(place-1);
    if(stagedFinal(g)||v==FinalView)g.show.finalMode=FinalStaged;
    if(args["publishFinal"]|false){g.show.finalMode=FinalPublished;g.show.finalShown=uint8_t(rankedTeams(c,g));}
    // A generic return-to-game command is not permission to expose the
    // remaining places. Only the finished host's explicit publish may do it.
    g.view=(g.state==Finished&&v<=BoardView&&stagedFinal(g))?uint8_t(FinalView):uint8_t(v);
    touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"dice.roll")){
    if(!active(g))return NotRunning;int32_t count=2,sides=6;
    if((args.containsKey("count")&&!argumentInt(args,"count",count,1,3))||(args.containsKey("sides")&&!argumentInt(args,"sides",sides,2,20)))return BadArg;
    if(!rng)return BadPhase;
    g.show.diceCount=uint8_t(count);g.show.diceSides=uint8_t(sides);memset(g.show.dice,0,sizeof g.show.dice);
    for(int i=0;i<count;++i)g.show.dice[i]=uint8_t(1+rng()%uint32_t(sides));
    if(stagedFinal(g))g.show.finalMode=FinalStaged;
    ++g.show.diceSeq;if(!g.show.diceSeq)++g.show.diceSeq;g.view=DiceView;touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"final.next")||!strcmp(op,"final.prev")){
    if(!active(g))return NotRunning;const unsigned n=rankedTeams(c,g);
    if(!strcmp(op,"final.next")){if(g.show.finalShown>=n)return Limit;++g.show.finalShown;}
    else {if(!g.show.finalShown)return Limit;--g.show.finalShown;}
    g.show.finalMode=FinalStaged;g.view=FinalView;touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"session.close")){
    if(g.state!=Finished)return BadPhase;sealClosedHall(g,c);restoreClassic(g,c);g.state=Off;g.paused=g.technical=false;c.question=1;c.reading(false,now,true);c.cueActive=false;touch(g,c);return Accepted;
  }
  if(g.state!=Running)return NotRunning;
  if(!strcmp(op,"session.finish")){
    // End a temporary presentation, not an intentional blackout or a final
    // already being revealed. Explicit scenes are still available afterwards.
    if(g.view>=TeamView&&g.view!=FinalView)endScene(g);
    if(g.view<=BoardView&&stagedFinal(g))g.view=FinalView;
    stopTimers(g,now);g.state=Finished;g.paused=g.technical=false;g.player=-1;g.queueCount=0;
    c.resultsAt=now;c.cueActive=false;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"session.pause")){
    if(g.paused)return Accepted;g.timerWasRunning=g.timer.running;g.consultWasRunning=g.consult.running;
    timerFreeze(g.timer,now);timerFreeze(g.consult,now);g.paused=true;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"timer.correct")){
    int32_t q;if(!argumentInt(args,"q",q,0,int32_t(g.questions)-1))return BadArg;
    if(q!=g.q)return Stale;
    const char *lane=args["clock"]|"";
    const bool consult=!strcmp(lane,"consult");
    if(!consult&&strcmp(lane,"main"))return BadArg;
    if(!args["remainingMs"].is<uint32_t>()||args["remainingMs"].is<bool>())return BadArg;
    const auto max=timerCorrectionMax(g,consult);
    if(!max)return BadPhase;
    const uint32_t ms=args["remainingMs"];
    if(ms>max)return BadArg;
    Timer &clock=consult?g.consult:g.timer;
    clock.remaining=ms;
    // Do not resume here: even a zero correction stays paused. On the next
    // explicit Resume, the existing one-shot expiry handles this clock.
    touch(g,c);return Accepted;
  }
  if(!strcmp(op,"session.resume")){
    if(!g.paused)return BadPhase;g.paused=g.technical=false;
    if(g.timerWasRunning)timerResume(g.timer,now);if(g.consultWasRunning)timerResume(g.consult,now);
    g.timerWasRunning=g.consultWasRunning=false;boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(g.paused)return Paused;
  int32_t q=-1,t=-1,value=0;
  if(!strcmp(op,"next"))return next(g,c,p,now);
  if(!strcmp(op,"select")){
    if(!argumentInt(args,"q",q,0,p.count?int32_t(p.count)-1:-1)||
      (args.containsKey("replay")&&!args["replay"].is<bool>()))return BadArg;
    return select(g,c,p,int(q),args["replay"]|false,now,previousNet);
  }
  if(!strcmp(op,"unselect")){
    if(g.phase!=Ready)return BadPhase;if(g.touched)return Locked;
    restoreConsumedBlocks(g);g.q=-1;g.phase=Idle;g.textShown=g.answerShown=false;stopTimers(g,now);boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"block")){
    if(!argumentInt(args,"block",value,0,int32_t(p.blocks)-1))return BadArg;
    if(g.phase!=Idle&&g.phase!=Resolved)return BadPhase;
    if(!blockOpen(g,p,unsigned(value)))return Locked;
    enterBlock(g,unsigned(value));g.q=-1;g.phase=Idle;g.player=-1;g.falseStartBlocked=g.falseStartSeen=0;g.textShown=g.answerShown=false;stopTimers(g,now);boundary(c,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"chooser")){
    if(!argumentInt(args,"team",t,-1,int32_t(g.teams)-1)||(t>=0&&!team(g,c,int(t))))return BadArg;
    g.chooser=int8_t(t);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"capture.close")){
    if(g.phase!=Open)return BadPhase;captureEnded(g,c,p,now);touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"clue.next"))return clueNext(g,c,p,now);
  if(!strcmp(op,"timer.add")){if(!argumentInt(args,"seconds",value,1,3600))return BadArg;return timerAdd(g,c,unsigned(value),now);}
  if(!strcmp(op,"reveal")){
    if(g.q<0||(!args.containsKey("text")&&!args.containsKey("answer")))return BadPhase;
    if(questionSealed(g,p))return BadPhase;
    if((args.containsKey("text")&&!args["text"].is<bool>())||(args.containsKey("answer")&&!args["answer"].is<bool>()))return BadArg;
    if((args["answer"]|false)&&isBuzzer(currentType(g,p))&&g.phase!=Resolved){
      retireInterruptedAttempt(g,p);resolve(g,c,-1,9,now);g.answerExpired=false;
    }
    if(args.containsKey("text"))g.textShown=args["text"];if(args.containsKey("answer"))g.answerShown=args["answer"];
    touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"judge")){
    if(!argumentInt(args,"q",q)||!argumentInt(args,"team",t,0,int32_t(g.teams)-1)||!args["ok"].is<bool>())return BadArg;
    return judge(g,c,p,int(q),int(t),args["ok"].as<bool>(),now);
  }
  if(!strcmp(op,"question.close")||!strcmp(op,"question.void")||!strcmp(op,"question.reset")){
    if(!argumentInt(args,"q",q))return BadArg;if(q!=g.q||q<0)return Stale;
    if(strcmp(op,"question.close"))return compensateQuestion(g,c,int(q),!strcmp(op,"question.reset"),now);
    if(g.phase==Resolved||g.phase==Idle)return BadPhase;
    const bool back=args.containsKey("board");
    if(back&&(!argumentInt(args,"board",value,0,int32_t(p.blocks)-1)||!blockOpen(g,p,unsigned(value))))return Locked;
    retireInterruptedAttempt(g,p);resolve(g,c,-1,9,now);g.answerExpired=false;
    if(back){
      enterBlock(g,unsigned(value));g.q=-1;g.phase=Idle;g.textShown=g.answerShown=false;
      g.falseStartBlocked=g.falseStartSeen=0;
    }
    touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"entries.commit")){if(!argumentInt(args,"q",q))return BadArg;return entriesCommit(g,c,p,int(q),now);}
  if(!strcmp(op,"bid")){
    if(!argumentInt(args,"q",q)||!argumentInt(args,"team",t,0,int32_t(g.teams)-1)||!args.containsKey("value"))return BadArg;
    const bool clear=args["value"].isNull();if(!clear&&!argumentInt(args,"value",value,0,9999))return BadArg;
    return bid(g,c,p,int(q),int(t),clear,value,now);
  }
  if(!strcmp(op,"bids.close")){
    if(!argumentInt(args,"q",q)||!argumentInt(args,"team",t,-1,int32_t(g.teams)-1))return BadArg;return bidsClose(g,c,p,int(q),int(t),now);
  }
  if(!strcmp(op,"value")||!strcmp(op,"mark")){
    if(!argumentInt(args,"q",q)||!argumentInt(args,"team",t,0,int32_t(g.teams)-1)||!team(g,c,int(t)))return BadArg;
    if(q!=g.q)return Stale;if(g.phase!=Writing&&g.phase!=Entry)return BadPhase;
    if(sittingOut(g,int(t)))return Locked;
    const Kind k=currentType(g,p);auto &entry=g.entries[t];
    if(k==Auction){ // per-bid verdict of an "each" auction
      static const char *verdicts[]={"none","correct","wrong"};const int m=choice(args["mark"],verdicts,3);
      if(strcmp(op,"mark")||!auctionEach(p,int(q))||g.entriesCommitted||m<0)return BadArg;
      if(!entry.hasBid)return BadPhase;
      entry.mark=uint8_t(m);entry.points=0;g.touched=true;touch(g,c);project(g,c,now);return Accepted;
    }
    if(!strcmp(op,"value")){
      if(k!=Numeric||!args.containsKey("value"))return BadArg;const bool clear=args["value"].isNull();
      if(!clear&&(args["value"].is<bool>()||!args["value"].is<double>()||!isfinite(args["value"].as<double>())))return BadArg;
      entry.hasValue=!clear;entry.value=clear?0:args["value"].as<double>();
    }else {
      static const char *marks[]={"none","correct","wrong","points"};const int m=choice(args["mark"],marks,4);
      if((k!=Written&&k!=Manual)||m<0||(m==PointsMark&&!argumentInt(args,"points",value,ControllerCore::ScoreMin,ControllerCore::ScoreMax)))return BadArg;
      entry.mark=uint8_t(m);entry.points=m==PointsMark?value:0;
    }
    g.touched=true;touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"score.adjust")){
    if(!argumentInt(args,"team",t,0,int32_t(g.teams)-1)||!argumentInt(args,"delta",value,ControllerCore::ScoreMin,ControllerCore::ScoreMax))return BadArg;
    q=g.q;if(args.containsKey("q")&&!argumentInt(args,"q",q,-1,int32_t(p.count)-1))return BadArg;
    // An unplayed question has no replay journal to reconstruct its net.
    // Global (q=-1) and prior played-question corrections remain supported.
    if(q>=0&&q!=g.q&&!g.status[q])return Stale;
    if(args.containsKey("reason")&&!args["reason"].is<const char*>())return BadArg;
    if(!canScore(c,unsigned(t),value)||!journalRoom(g,1))return Limit;
    if(q>=0&&q==g.q)g.touched=true;
    score(g,c,Adjust,unsigned(t),int(q),value,0,args["reason"]|"");touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"undo")){
    if(!args["seq"].is<uint32_t>()||!args["seq"].as<uint32_t>())return BadArg;return undo(g,c,p,args["seq"].as<uint32_t>(),now);
  }
  if(!strcmp(op,"ability.use")||!strcmp(op,"ability.buy")||!strcmp(op,"ability.grant")){
    if(!argumentInt(args,"team",t,0,int32_t(g.teams)-1)||!args["ability"].is<const char*>())return BadArg;
    value=1;if(!strcmp(op,"ability.grant")&&!argumentInt(args,"count",value,1,99))return BadArg;
    int32_t victim=-1;if(args.containsKey("target")&&!argumentInt(args,"target",victim,0,int32_t(g.teams)-1))return BadArg;
    return ability(g,c,p,!strcmp(op,"ability.use")?AbilityUse:!strcmp(op,"ability.buy")?Purchase:Grant,int(t),abilityIndex(p,args["ability"]),unsigned(value),now,int(victim));
  }
  if(!strcmp(op,"team.rename")||!strcmp(op,"team.color")||!strcmp(op,"team.active")){
    if(!argumentInt(args,"team",t,0,int32_t(g.teams)-1))return BadArg;
    if(!strcmp(op,"team.rename")){if(!args["name"].is<const char*>()||!validTeamName(args["name"]))return BadArg;memset(c.teamNames[t],0,sizeof c.teamNames[t]);strncpy(c.teamNames[t],args["name"],96);}
    else if(!strcmp(op,"team.color")){if(!Package::validColor(args["color"]))return BadArg;c.colors[t]=parseColor(args["color"]);}
    else {if(!args["on"].is<bool>())return BadArg;
      // Closing an "each" auction commits the participants to the journal.
      // A roster toggle must not drop or introduce a bid during judging.
      if(g.phase==Open||g.phase==Answer||g.phase==Writing||(g.phase==Entry&&g.bidsClosed))return BadPhase;
      const uint32_t bit=1u<<t;const bool on=args["on"];if(!on&&!(c.activeMask&~bit))return BadArg;c.activeMask=on?c.activeMask|bit:c.activeMask&~bit;}
    touch(g,c);project(g,c,now);return Accepted;
  }
  if(!strcmp(op,"team.count"))return BadPhase; // structural removal waits until this session is closed
  if(!strcmp(op,"team.add")){
    if(g.phase!=Idle&&g.phase!=Ready&&g.phase!=Resolved)return BadPhase;
    if(g.teams>=MaxTeams)return Limit;if(!args["name"].is<const char*>()||!validTeamName(args["name"]))return BadArg;
    const unsigned n=g.teams;if(!c.resizeTeams(n+1))return BadPhase;++g.teams;
    memset(c.teamNames[n],0,sizeof c.teamNames[n]);strncpy(c.teamNames[n],args["name"],96);
    for(unsigned i=0;i<p.abilityCount;++i)g.cards[n][i].have=p.abilities[i].grant;
    touch(g,c);project(g,c,now);return Accepted;
  }
  return BadArg;
}
inline Result host(Game &g,ControllerCore &c,const Package &p,bool hold,uint32_t now) {
  if(g.state!=Running)return NotRunning;if(g.paused)return Paused;
  if(g.phase==Answer)return judge(g,c,p,g.q,g.player,!hold,now);
  if(!hold)return next(g,c,p,now);
  if(g.phase==Open){captureEnded(g,c,p,now);touch(g,c);project(g,c,now);return Accepted;}
  if(g.q<0||g.phase==Idle||g.phase==Resolved)return BadPhase;
  resolve(g,c,-1,9,now);touch(g,c);project(g,c,now);return Accepted;
}

} // namespace Scenario
