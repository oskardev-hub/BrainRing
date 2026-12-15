#include "OperatorApi.h"
#include "HostGesture.h"
#include "SessionProgress.h"
#include <cassert>
#include <cstdio>
#include <vector>

static OperatorApi::View view(const ControllerCore &c) {
  OperatorApi::View v; v.g=c.generation; v.q=c.question; v.ph=c.live.phase;
  v.tm=c.live.team; v.tk=c.live.roundToken; return v;
}
static void blockEveryone(ControllerCore &c, uint32_t now) {
  c.falseStartBlock=c.falseStartPoint=true;
  for (unsigned i=0;i<c.teamCount;++i) assert(c.press(i,now+i)==0);
  assert(!c.live.mask);
}
static void verifyScores(const ControllerCore &c) {
  assert(c.question==9 && c.scores[0]==99);
  for(unsigned i=1;i<c.teamCount;++i) assert(c.scores[i]==-1);
}

int main() {
  ControllerCore c; c.question=9;
  assert(c.changeScore(0,100,ScoreJournal::Correct));
  blockEveryone(c,10);
  const auto history=c.scoreJournal;
  assert(c.button(false,30)==-1 && c.live.phase==0 && c.question==9);
  assert(c.scoreJournal.matches(history)); verifyScores(c);
  HostGesture host; host.down(c,100);
  assert(host.poll(c,3099)==-1);
  const auto oldRound=c.inputRound;
  assert(host.poll(c,3100)==2 && c.live.phase==0 && c.inputRound!=oldRound);
  assert(c.live.mask==15 && !c.falseStartSeenMask && !c.falseStartBlockedMask && !c.queueCount);
  verifyScores(c); assert(c.scoreJournal.matches(history));
  assert(c.press(0,3099)==-1); // delayed contact from before the retry
  assert(host.release(c,3200)==-1 && c.live.phase==0);
  assert(c.button(false,3300)==3);
  assert(!c.retryQuestion(3400)); // cannot clear a running question

  // The first question can already have adjustments: a reading hold preserves them too.
  ControllerCore first; assert(first.changeScore(0,17,ScoreJournal::Correct));
  host=HostGesture(); host.down(first,100);
  assert(host.poll(first,3100)==2 && first.question==1 && first.scores[0]==17);
  assert(host.poll(first,7100)==9 && first.lamp.mode && first.scores[0]==17);

  // Web Retry is explicit, scoped, duplicate-safe and reports the blocked reason.
  c=ControllerCore(); c.question=9; assert(c.changeScore(0,100,ScoreJournal::Correct));
  blockEveryone(c,10);
  OperatorApi::State state;
  char output[8192]; OperatorApi::Out out(output,sizeof output);
  OperatorApi::operatorState(out,state,c,20,OperatorApi::Flags());
  assert(!out.overflow && strstr(output,"\"retry\":true"));
  assert(strstr(output,"\"openError\":\"no-eligible-teams\""));
  const auto intent=view(c);
  assert(OperatorApi::parseOp("retry")==OperatorApi::Op::Retry);
  auto result=OperatorApi::command(state,c,"host",1,OperatorApi::Op::Retry,intent,true,30);
  assert(result.result==OperatorApi::Result::Accepted && result.action==2);
  const auto generation=c.generation;
  const auto round=c.inputRound;
  assert(c.press(1,31)==0 && !c.eligible(1));
  result=OperatorApi::command(state,c,"host",1,OperatorApi::Op::Retry,intent,true,32);
  assert(result.result==OperatorApi::Result::Duplicate && c.generation==generation+1 && c.inputRound==round);
  assert(!c.eligible(1)); // replay cannot clear a new false start
  result=OperatorApi::command(state,c,"host",2,OperatorApi::Op::Retry,intent,true,33);
  assert(result.result==OperatorApi::Result::Stale && !c.eligible(1));

  // Existing scoped BLE long-reading action uses the same transition once.
  c=ControllerCore(); c.question=9; c.remoteEnabled=true;
  assert(c.changeScore(0,100,ScoreJournal::Correct)); blockEveryone(c,10);
  uint8_t p[20]={0x55,4,1}; p[4]=c.live.roundToken; p[5]=c.live.phase; p[6]=c.live.team;
  ScoreJournal::put(p+7,c.generation,4); ScoreJournal::put(p+11,c.question,2);
  p[13]=1; p[17]=1; ControllerCore::checksum(p);
  const auto savedHistory=c.scoreJournal;
  assert(c.accept(p,sizeof p,30) && c.live.mask==15);
  const auto once=c.generation;
  assert(c.accept(p,sizeof p,31) && c.generation==once && c.scoreJournal.matches(savedHistory));
  verifyScores(c);
  Arena::Game tournament; tournament.stage=Arena::Live;
  assert(!Arena::classicAllowed(tournament,c,uint8_t(ClassicOperator::Action::Retry)));

  // The appended PC action remains valid in the unchanged durable receipt codec.
  uint8_t request[64]={}; request[28]=uint8_t(ClassicOperator::Action::Retry); request[31]=1; request[32]=1;
  DurableClassicReceipt receipt; receipt.record(7,9,request);
  uint8_t bytes[DurableClassicReceipt::Size]; receipt.encode(bytes);
  DurableClassicReceipt decoded; assert(decoded.decode(bytes) && decoded.matches(receipt));
  puts("PASS Classic retry: no silent skip/reset, physical/BLE/web intent, stale and duplicate guards, wide preserved history");
}
