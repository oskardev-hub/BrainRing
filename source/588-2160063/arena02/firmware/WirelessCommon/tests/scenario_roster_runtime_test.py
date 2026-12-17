"""One paired kit, different shows. Exercise the real receiver and Scenario service.

Only SDK/flash/digest primitives are stand-ins; the service admission callback
and the full wireless input path are read from the controller under test.
"""
import ast
from pathlib import Path
import subprocess
import tempfile

here = Path(__file__).resolve().parent
lamp = here.parents[1] / "BrainRing"
runtime = lamp / "src/runtime"
tree = ast.parse((here / "current_receiver_test.py").read_text())
stub = next(ast.literal_eval(node.value) for node in tree.body if isinstance(node, ast.Assign)
            and any(isinstance(t, ast.Name) and t.id == "stub" for t in node.targets))
wireless = "\n".join(line for line in (runtime / "WirelessRuntime.cpp").read_text().splitlines()
                     if not line.startswith("#include"))
adapter = (runtime / "ScenarioRuntime.cpp").read_text()
admission = adapter[adapter.index("bool resizeAllowed("):adapter.index("bool sha(")]
storage = (lamp / "tests/scenario_service_checkpoint_test.cpp").read_text()
storage = storage[:storage.index("struct Harness {")]

cases = r'''
#include "ButtonBank.h"
using namespace BrainRingRuntime;
using namespace BrainRadio;
uint8_t addresses[][6]={{2,2,3,4,5,6},{2,2,3,4,5,7},{2,2,3,4,5,8},{2,2,3,4,5,9},{2,2,3,4,5,10}};
uint8_t roles[]={0,1,2,3,HOST_ROLE};
uint8_t teams[128];int count;bool cancel;
uint8_t poll(){return pollWireless(teams,count,cancel,clockMs);}
void packet(unsigned i,Packet p){seal(p);cb(addresses[i],(const uint8_t*)&p,sizeof p);}
Packet state(unsigned i,unsigned n,bool down){return make(STATE,60+i,n,roles[i],down,6);}
void contact(unsigned i,unsigned n,bool down){packet(i,state(i,n,down));}
void linkAll(){
  for(unsigned i=0;i<5;++i)packet(i,make(HELLO,60+i,0,roles[i],false,6));
  assert(!poll()&&!count);for(unsigned i=0;i<5;++i)assert(sessions[i].bound);
}
Packet lastSent(){
  Packet out;assert(decode(radioSends.back().data(),radioSends.back().size(),out));return out;
}
int main(){
  blePeer.connect(7);initializeWireless();inputMode=2;poll();assert(cb);
  for(unsigned i=0;i<5;++i)assert(roster.bind(i,addresses[i],roles[i]));
  assert(save(roster));const auto paired=radioPrefs.data.at("roster");linkAll();
  MemoryFiles fs;fs.files[packagePath("demo")]=source;
  Service svc(fs,core,700);svc.hash=digest;svc.random=randomWord;svc.teamsAllowed=resizeAllowed;
  unsigned seq=0;
  auto cmd=[&](const char *text){
    Document d(2048);assert(!deserializeJson(d,text));d["cid"]="show";d["n"]=++seq;d["boot"]=svc.boot;
    d["session"]=svc.active()?svc.game->sessionId:0;d["expectedRev"]=svc.game->rev;
    std::string body;serializeJson(d,body);
    Request r;r.method="POST";r.route="cmd";r.body=body.data();r.length=body.size();r.device=11;r.now=++clockMs;
    return reply(svc.handle(r));
  };
  auto persist=[&]{
    Game checkpoint=*svc.game;prepareCheckpoint(checkpoint,clockMs);auto settings=classicBytes(core,checkpoint);
    assert(svc.save(settings.data(),core,checkpoint,svc.ledger));svc.stored(checkpoint,true);
  };
  const char *small=R"({"op":"session.start","scenario":"demo","epoch":10,"rehearsal":false,"teams":[{},{}]})";
  const char *full=R"({"op":"session.start","scenario":"demo","epoch":20,"rehearsal":false,"replace":true,"teams":[{},{},{},{}]})";
  // A permanent shrink is still rejected. Temporary show roles aren't a
  // request to reassign a physical button, or a reason to cancel a pairing.
  assert(cmd(R"({"op":"team.count","count":2})").error=="locked"&&core.teamCount==4);
  pairToken=999;pairRole=3;assert(cmd(small).error=="locked");pairToken=0;
  assert(cmd(small).ok&&core.teamCount==2&&core.activeMask==3);persist();
  // Same NVS roster still decodes after a receiver restart with fewer teams.
  roster=ButtonRoster();for(auto &s:sessions)s=Slot();initializeWireless();poll();linkAll();
  assert(radioPrefs.data.at("roster")==paired&&!memcmp(roster.entries,paired.data(),paired.size()));
  assert(cmd(R"({"op":"next"})").ok);
  assert(Scenario::press(*svc.game,core,*svc.package,2,clockMs)<0&&!svc.game->falseStartSeen);
  contact(2,1,true);assert(!poll()&&!count&&!releaseRequired[0]&&releaseRequired[2]);
  InputEvent events[64];assert(!wirelessEvents(events)&&!inputPulses.load());
  feedback(addresses[2],2);const auto inactive=lastSent();
  assert(inactive.id==2&&!inactive.quiz&&!(inactive.flags&128));
  buttonReleases[2]=indicatorRelease;sendIndicatorState(2,clockMs);assert(lastSent().phase==Standby);
  assert(cmd(R"({"op":"next"})").ok);
  // Wired input has an independent per-contact release gate. Holding
  // spare #3 (wired and wireless) must not delay the first fresh #1.
  ButtonBank pads;int ids[4];const auto t=clockMs;
  pads.collect(4,0,1,t,ids);pads.collect(4,0,1,t+31,ids);
  assert(!pads.collect(4,2,1,t+32,ids)&&pads.blockedMask()==4);
  assert(!pads.collect(5,2,1,t+33,ids));
  assert(pads.collect(5,2,1,t+63,ids)==1&&ids[0]==0);
  Game same=*svc.game;ControllerCore projected=core;
  assert(Scenario::press(same,projected,*svc.package,ids[0],t+33)==1&&same.player==0);
  sendWakeContext(addresses[0]);auto open=lastSent();assert(open.quiz&&roundBeacon(open));
  auto spare=state(3,1,true);markRoundState(spare,open);
  auto valid=state(1,1,true);markRoundState(valid,open);
  packet(3,spare);packet(1,valid);
  assert(poll()==2&&count==1&&teams[0]==1&&releaseRequired[3]);
  assert(wirelessEvents(events)==1&&events[0].id==1&&events[0].down);
  assert(Scenario::press(*svc.game,core,*svc.package,events[0].id,events[0].at)==1);
  assert(svc.game->player==1&&!svc.game->queueCount);
  contact(1,2,false);poll();assert(wirelessEvents(events)==1&&!events[0].down);
  assert(cmd(R"({"op":"judge","q":0,"team":1,"ok":true})").ok&&core.scores[1]==100);
  contact(4,1,true);assert(poll()==16&&wirelessEvents(events)==1&&events[0].id==HOST_ROLE);
  contact(4,2,false);assert(!poll()&&wirelessEvents(events)==1&&events[0].id==HOST_ROLE);
  assert(cmd(R"({"op":"session.finish"})").ok);persist();const auto old=svc.game->sessionId;
  assert(cmd(R"({"op":"session.close"})").ok);persist();assert(core.scores[1]==100);
  assert(fs.files.at(summaryPath(old)).find("\"score\":100")!=std::string::npos);
  assert(canResizeTeams(3)); // already parked slots cannot trap a step-by-step expansion
  assert(cmd(full).ok&&core.teamCount==4&&core.activeMask==15&&core.scores[1]==0);
  assert(cmd(R"({"op":"next"})").ok&&cmd(R"({"op":"next"})").ok);
  contact(2,1,true);packet(3,spare);assert(!poll()&&!count&&!wirelessEvents(events));
  contact(2,2,false);contact(3,2,false);assert(!poll()&&!count&&!wirelessEvents(events));
  assert(!releaseRequired[2]&&!releaseRequired[3]);
  auto late=state(3,3,true);markRoundState(late,open);packet(3,late);
  assert(!poll()&&!count&&!wirelessEvents(events));contact(3,4,false);poll();
  sendWakeContext(addresses[3]);auto fresh=state(3,5,true);markRoundState(fresh,lastSent());packet(3,fresh);
  assert(poll()==8&&count==1&&teams[0]==3&&wirelessEvents(events)==1&&events[0].id==3);
  assert(Scenario::press(*svc.game,core,*svc.package,events[0].id,events[0].at)==1&&svc.game->player==3);
  assert(radioPrefs.data.at("roster")==paired&&!memcmp(roster.entries,paired.data(),paired.size()));
  // A tagged packet sent before the host promoted a parked team must
  // not become a false start in the same reading phase after promotion.
  assert(cmd(R"({"op":"session.start","scenario":"demo","epoch":30,"rehearsal":true,"replace":true,"teams":[{},{}]})").ok);
  contact(3,6,false);poll();
  assert(cmd(R"({"op":"next"})").ok);
  sendWakeContext(addresses[0]);const auto previous=lastSent();assert(previous.phase==0&&previous.quiz);
  assert(cmd(R"({"op":"team.add","name":"Третя"})").ok&&core.teamCount==3);
  auto expectNoFalseStart=[&]{
    const auto held=poll();const int n=wirelessEvents(events);
    for(int i=0;i<n;++i)if(events[i].down)
      Scenario::press(*svc.game,core,*svc.package,events[i].id,events[i].at);
    assert(!svc.game->falseStartSeen&&!held&&!count&&!n);
  };
  auto promoted=state(2,3,true);markRoundState(promoted,previous);packet(2,promoted);
  expectNoFalseStart();
  contact(2,4,false);poll();
  assert(cmd(R"({"op":"team.active","team":2,"on":false})").ok);
  sendWakeContext(addresses[0]);const auto disabled=lastSent();
  assert(cmd(R"({"op":"team.active","team":2,"on":true})").ok);
  auto inactiveEdge=state(2,5,true);markRoundState(inactiveEdge,disabled);packet(2,inactiveEdge);
  expectNoFalseStart();
  contact(2,6,false);poll();
  assert(cmd(R"({"op":"next"})").ok);
  sendWakeContext(addresses[2]);auto current=state(2,7,true);markRoundState(current,lastSent());packet(2,current);
  assert(poll()==4&&count==1&&wirelessEvents(events)==1&&events[0].id==2);
  assert(Scenario::press(*svc.game,core,*svc.package,events[0].id,events[0].at)==1&&svc.game->player==2);
  assert(radioPrefs.data.at("roster")==paired);
  puts("PASS same-phase promotion and reactivation: old contacts cannot cause a false start, fresh DOWN wins");
  puts("PASS one paired kit: 4->2->4, NVS reload, spare DOWN/held/late/neutral, host, score archive, same role wins again");
}
'''
with tempfile.TemporaryDirectory() as folder:
    source = Path(folder) / "scenario_roster.cpp"
    source.write_text(stub + "\n" + wireless + "\nnamespace BrainRingRuntime {\n" + admission +
                      "}\n" + storage + cases)
    binary = source.with_suffix("")
    subprocess.run(["g++", "-std=c++17", "-O1", "-fsanitize=undefined", "-fno-sanitize-recover=all",
                    "-I" + str(here.parent), "-I" + str(runtime), "-I" + str(lamp / "tests"),
                    str(source), "-o", str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
