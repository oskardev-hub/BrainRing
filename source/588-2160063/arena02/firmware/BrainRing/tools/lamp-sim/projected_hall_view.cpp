// The operator's hall status is the lamp's public command, not an HDMI receipt.
#include <ScenarioProjection.h>
#include <cassert>
#include <cstdio>
#include <cstring>
using namespace Scenario;

int main() {
  const char *text=R"({"format":"brainring.arena","version":1,"id":"view606","blocks":[{"id":"b","questions":[{"id":"q","text":"Synthetic prompt","answer":"PRIVATE_SYNTH_ANSWER"}]}]})";
  Package p;assert(p.load(text,strlen(text)));
  Game g;ControllerCore core;assert(core.resizeTeams(2));
  assert(start(g,core,p,987,12345,false,1)==Accepted);
  assert(Scenario::select(g,core,p,0,false,2)==Accepted);
  const auto check=[&](const char *scene,const Package *pkg) {
    Document priv(64*1024),pub(64*1024);
    assert(privateState(priv,g,pkg,core,10,10,true,100000));
    assert(publicState(pub,g,pkg,core,10,10));
    assert(priv["arena"]["publicView"].is<const char*>() && pub["view"].is<const char*>());
    assert(!strcmp(priv["arena"]["publicView"].as<const char*>(),scene));
    assert(!strcmp(pub["view"].as<const char*>(),scene));
    assert(!pub.containsKey("publicView"));
  };
  g.view=AutoView;check("question",&p);
  g.technical=true;g.paused=true;check("pause",&p);
  g.view=BlankView;check("blank",&p);
  g.view=AutoView;check("pause",nullptr);
  g.technical=false;g.paused=false;g.view=BoardView;check("board",&p);
  g.view=LineupView;check("logo",&p);  // old projector fallback
  puts("PASS private hall cue matches the lamp public view for question, technical pause, blackout, missing package, board and legacy line-up");
}
