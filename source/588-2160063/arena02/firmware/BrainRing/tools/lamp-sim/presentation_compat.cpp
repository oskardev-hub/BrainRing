// Build twice, against each checkout: c++ -std=c++17 -I<src/arena>
// -I<src/runtime> presentation_compat.cpp -o candidate (or -o legacy).
// candidate seed file.brs card (or lineup); legacy legacy file.brs;
// candidate verify file.brs. The test record contains synthetic data only.
#include <ScenarioService.h>
#include <cassert>
#include <cstdio>
#include <fstream>
#include <string>
#include <vector>

using namespace Scenario;

int main(int argc,char **argv){
  assert(argc>=3);
  const std::string mode=argv[1];
  const char *source=R"({"format":"brainring.arena","version":1,"id":"probe","blocks":[{"id":"b","questions":[{"id":"question","text":"Demo","answer":"Answer"}]}]})";
  Package p;assert(p.load(source,strlen(source)));
  Game g;ControllerCore c;CommandLedger ledger;Document state(64*1024);
  std::vector<uint8_t> record(Checkpoint::Size);
  const auto scene=[&](const char *name) {
    StaticJsonDocument<256> cmd;cmd["op"]="view";cmd["view"]=name;cmd["team"]=1;
    return command(g,c,p,cmd.as<JsonObjectConst>(),20);
  };
  if(mode=="seed"){
    assert(argc==4);assert(c.resizeTeams(4));
    assert(start(g,c,p,987,12345,false,1)==Accepted);
    assert(Scenario::select(g,c,p,0,false,2)==Accepted);
    g.textShown=g.answerShown=true;c.scores[1]=350;
    assert(scene(argv[3])==Accepted);
    assert(publicState(state,g,&p,c,1,20));
    assert(state["view"]=="logo"&&state["stage"]["view"]==argv[3]&&!state.containsKey("question"));
    assert(privateState(state,g,&p,c,1,20,true,100000));
    assert(state["arena"]["stage"]["lineupSupported"]==true);
  }else{
    std::ifstream in(argv[2],std::ios::binary);
    assert(in.read(reinterpret_cast<char*>(record.data()),record.size()));
    assert(in.peek()==std::char_traits<char>::eof());
    ClassicProgress progress;Arena::Game arena;
    assert(Checkpoint::decode(record.data(),c,progress,arena,g,ledger,3));
    assert(g.view==LogoView&&g.q==0&&g.sessionId==987&&g.phase==Ready&&c.scores[1]==350);
    assert(recover(g,c,p,3)&&g.paused&&g.technical&&g.answerShown&&g.textShown);
    assert(privateState(state,g,&p,c,3,3,true,100000));
    if(mode=="legacy"){
      assert(!state["arena"]["stage"].containsKey("lineupSupported"));
      assert(scene("card")==BadArg&&scene("lineup")==BadArg&&g.view==LogoView);
    }else{
      assert(mode=="verify"&&state["arena"]["stage"]["lineupSupported"]==true);
      assert(publicState(state,g,&p,c,3,3)&&!state.containsKey("question"));
      assert(scene("auto")==Accepted);
      assert(publicState(state,g,&p,c,3,3)&&state["view"]=="pause"&&!state.containsKey("question"));
      StaticJsonDocument<128> resume;resume["op"]="session.resume";
      assert(command(g,c,p,resume.as<JsonObjectConst>(),30)==Accepted);
      assert(publicState(state,g,&p,c,3,30)&&state["question"]["answer"]=="Answer"&&state["teams"][1]["score"]==350);
      puts("PASS checkpoint -> older firmware -> new firmware: safety curtain, duplicate-free score and explicit reveal restored");
      return 0;
    }
  }
  prepareCheckpoint(g,20);
  ControllerCore settings=c;restoreClassic(g,settings);
  Arena::Game arena;uint8_t packed[Arena::RecordSize];Arena::encode(arena,packed);
  std::vector<uint8_t> core(SessionProgress::Size);
  SessionProgress::encode(settings,ClassicProgress::capture(c),packed,core.data());
  Checkpoint::encode(core.data(),g,ledger,2,record.data());
  std::ofstream out(argv[2],std::ios::binary);assert(out.write(reinterpret_cast<char*>(record.data()),record.size()));
}
