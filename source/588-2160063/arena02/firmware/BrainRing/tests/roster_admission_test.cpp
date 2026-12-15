#include "OperatorApi.h"
#include <cassert>
#include <cstdio>
#include <string>

static unsigned minimumBoundRoster=4, admissionCalls=0;
static bool hardwareAllows(uint8_t count) { ++admissionCalls; return count>=minimumBoundRoster; }
static uint32_t randomWord() { return 7; }
static OperatorApi::Outcome send(OperatorApi::State &st, ControllerCore &core, unsigned n, const char *op, unsigned count=0) {
  char body[256];
  snprintf(body,sizeof body,"cid=operator&n=%u&op=%s&ar=%u&count=%u",n,op,st.arena.rev,count);
  return OperatorApi::request(st,core,body,true,100+n,randomWord,OperatorApi::plainQuizEntry,hardwareAllows);
}
int main() {
  ControllerCore core; OperatorApi::State state;
  assert(send(state,core,1,"a_enter").result==OperatorApi::Result::Accepted);
  const auto revision=core.generation;
  assert(send(state,core,2,"a_teams",2).result==OperatorApi::Result::RosterConflict);
  assert(admissionCalls==1 && core.teamCount==4 && state.arena.teams==4 && core.generation==revision);
  assert(!strcmp(OperatorApi::resultName(OperatorApi::Result::RosterConflict),"roster_conflict"));
  minimumBoundRoster=2;
  assert(send(state,core,3,"a_teams",2).result==OperatorApi::Result::Accepted);
  assert(admissionCalls==2 && core.teamCount==2 && state.arena.teams==2);
  // A new allowed layout is a new operator action; a denied command cannot
  // silently turn into a mutation when its identical retry arrives later.
  assert(send(state,core,2,"a_teams",2).result==OperatorApi::Result::OutOfOrder);
  state.arena.rules.cardPrice=650;
  char text[8192]; OperatorApi::Out output(text,sizeof text);
  OperatorApi::publicState(output,state,core,110,OperatorApi::Flags());
  assert(!output.overflow && strstr(text,"\"shopPrice\":650"));
  assert(!strstr(text,"\"hand\"") && !strstr(text,"\"receipts\""));
  puts("PASS web roster admission: hardware bindings veto shrink atomically; actual shop price reaches public view");
}
