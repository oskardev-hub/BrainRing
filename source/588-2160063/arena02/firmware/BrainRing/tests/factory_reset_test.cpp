#include "../src/runtime/FactoryReset.h"
#include <cassert>
#include "OperatorApi.h"
#include <set>
#include <string>
using namespace LampReset;
struct Store {
  State pending=State::Pending;
  int actions=0,failAt=-1;
  std::set<std::string> cleared;
  bool nodes=false,files=false;
  State state(){return pending;}
  bool ok(){return ++actions!=failAt;}
  bool clear(const char *name){if(!ok())return false;cleared.insert(name);return true;}
  unsigned active=716495,queued=893412;
  bool retainPin(){if(!ok()||active<100000||active>999999)return false;queued=active;return true;}
  bool forgetNodes(){return nodes=ok();}
  bool resetFiles(){return files=ok();}
  bool finish(){if(!ok())return false;pending=State::Clean;return true;}
};
int main(){
  for(bool autoNext:{false,true}){
    ControllerCore core;
    core.autoAdvance=autoNext;
    assert(eligible(core));
    core.button(false,100);core.press(0,150);core.button(false,220);
    assert(core.scores[0]==1&&!eligible(core));
    core.newGame();
    assert(eligible(core));
  }
  uint8_t data[]={1,2,3,4,'B','R','F','R'};
  assert(confirmed(data,8,0x04030201));
  assert(!confirmed(data,7,0x04030201)&&!confirmed(data,9,0x04030201));
  for(auto &b:data){b^=1;assert(!confirmed(data,8,0x04030201));b^=1;}
  Store missing;missing.active=0;assert(!resume(missing)&&missing.cleared.empty());
  Store normal;
  normal.pending=State::Error;assert(!resume(normal)&&normal.actions==0);
  normal.pending=State::Clean;assert(resume(normal)&&normal.actions==0);
  const std::set<std::string> expected={"bropr","quizstrip","brconfig45",
    "brsession1","brsession2","brgame1","brarena1","brwifi367","brap",
    "brartnet","brsound","braudio45","br-teams381","br-radio375"};
  for(int step=1;step<=int(expected.size())+4;++step){
    Store s;s.failAt=step;
    assert(!resume(s)&&s.pending==State::Pending);
    assert(resume(s)&&s.pending==State::Clean&&s.cleared==expected&&s.files&&s.nodes);
    assert(s.active==716495 && s.queued==s.active && !s.cleared.count("br-pin"));
    int done=s.actions;
    assert(resume(s)&&s.actions==done);
  }
}
