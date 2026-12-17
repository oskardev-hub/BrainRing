// The private opening is a compact set of capabilities, never a second
// download of the game or a reason to disclose a question to the hall.
#include <ScenarioProjection.h>
#include <cassert>
#include <cstdio>
#include <fstream>
#include <sstream>
using namespace Scenario;

static void check(const std::string &data,const char *auction) {
  Package p;assert(p.load(data.data(),data.size()));
  ControllerCore core;assert(core.resizeTeams(4));Game g;
  assert(start(g,core,p,31,12345,false,1)==Accepted);
  Document state(192*1024),pub(192*1024);
  assert(privateState(state,g,&p,core,15,2,true,123456));
  assert(publicState(pub,g,&p,core,15,2));
  JsonObjectConst o=state["arena"]["stage"]["opening"];
  assert(!o.isNull() && !pub["stage"].containsKey("opening"));
  assert(!state["arena"]["stage"].containsKey("intro"));
  assert(!o["rules"].containsKey("x") && !o.containsKey("questions"));
  assert(o["rules"]["answerSeconds"]==5 && o["rules"]["captureSeconds"]==30);
  assert(o["rules"]["wrong"]=="none" && o["rules"]["correct"]=="price");
  assert(measureJson(o)<384);
  if(auction){
    assert(o["intro"]==true && o["introVideo"]==true && o["teamVideos"]==15);
    assert(o["auction"]==auction && o["rules"]["falseStart"]=="block");
  }else{
    assert(o["intro"]==false && o["teamVideos"]==0 && !o.containsKey("auction"));
    std::string wire;serializeJson(state,wire);
    assert(wire.find("UNPROJECTED_")==std::string::npos);
    wire.clear();serializeJson(pub,wire);
    assert(wire.find("UNPROJECTED_")==std::string::npos);
  }
  printf("Opening: %s, compact DTO %zu B, private %zu B, hall %zu B\n",
      auction?auction:"no intro",measureJson(o),measureJson(state),measureJson(pub));
  assert(next(g,core,p,4)==Accepted);
  assert(g.block==1 && privateState(state,g,&p,core,15,5,true,123456));
  assert(!state["arena"]["stage"].containsKey("opening"));
}
int main(int argc,char **argv) {
  check(R"({"format":"brainring.arena","version":1,"id":"opening606","rules":{"x":"UNPROJECTED_FIELD","captureSeconds":30,"answerSeconds":5},"blocks":[{"id":"welcome","kind":"info"},{"id":"first","questions":[{"id":"q","text":"Question","answer":"UNPROJECTED_ANSWER"}]}]})",nullptr);
  for(int i=1;i<argc;++i){
    std::ifstream file(argv[i]);assert(file);std::ostringstream bytes;bytes<<file.rdbuf();
    check(bytes.str(),i==1?"each":"highest");
  }
}
