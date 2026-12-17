// Build against the new and 603 arena headers. Test data are synthetic.
// new seed FILE dice|blank SHOW_COUNT; new cold FILE dice|blank SHOW_COUNT;
// old legacy FILE dice|blank SHOW_COUNT;
// new verify FILE dice|blank SHOW_COUNT. Each writer uses the real BRS2 codec.
#include <ScenarioService.h>
#include <cassert>
#include <cstdlib>
#include <fstream>
#include <string>
#include <vector>

using namespace Scenario;
static uint32_t roll(){return 4;}

int main(int argc,char **argv){
  assert(argc==5);
  const std::string mode=argv[1], name=argv[3];
  const unsigned shown=unsigned(std::atoi(argv[4]));
  assert((name=="dice"||name=="blank")&&shown<=1);
  const bool diced=name=="dice";
  const char *source=R"({"format":"brainring.arena","version":1,"id":"awards","blocks":[{"id":"one","questions":[{"id":"q","text":"Question","answer":"Answer"}]}]})";
  Package p;assert(p.load(source,strlen(source)));
  Game g;ControllerCore c;CommandLedger ledger;Document state(64*1024);
  const int32_t points[]={111,379,845};
  std::vector<uint8_t> record(Checkpoint::Size);
  const auto cmd=[&](const char *op,const char *view=nullptr,bool publish=false) {
    StaticJsonDocument<256> req;req["op"]=op;
    if(view)req["view"]=view;if(publish)req["publishFinal"]=true;
    return command(g,c,p,req.as<JsonObjectConst>(),20,nullptr,roll);
  };
  const auto hidden=[&](const char *view,const Package *pkg) {
    assert(publicState(state,g,pkg,c,1,20)&&state["view"]==view);
    assert(!state.containsKey("ranking")&&state["teams"].size()==3);
    for(JsonObjectConst t:state["teams"].as<JsonArrayConst>())assert(!t.containsKey("score"));
    if(!strcmp(view,"final")){
      const auto final=state["stage"]["final"].as<JsonObjectConst>();
      assert(final["shown"]==shown&&final["total"]==3&&final["ranking"].size()==shown);
      if(shown){assert(final["ranking"][0]["team"]==0&&final["ranking"][0]["score"]==points[0]&&final["ranking"][0]["place"]==3);}
    }else{
      assert(state["stage"]["final"]["ranking"].size()==0);
    }
  };
  if(mode=="seed"){
    assert(c.resizeTeams(3)&&start(g,c,p,987,12345,false,1)==Accepted);
    assert(Scenario::select(g,c,p,0,false,2)==Accepted);
    for(unsigned i=0;i<3;++i)c.scores[i]=points[i];
    assert(cmd("view","final")==Accepted&&cmd("session.finish")==Accepted);
    for(unsigned i=0;i<shown;++i)assert(cmd("final.next")==Accepted);
    hidden("final",&p);
    assert((diced?cmd("dice.roll"):cmd("view","blank"))==Accepted);
    hidden(name.c_str(),&p);
    // Technical recovery may not have loaded the scenario bytes yet.
    hidden("pause",nullptr);
  }else{
    std::ifstream in(argv[2],std::ios::binary);
    assert(in.read(reinterpret_cast<char*>(record.data()),record.size()));
    assert(in.peek()==std::char_traits<char>::eof()); // identical ABI size
    ClassicProgress progress;Arena::Game arena;
    assert(Checkpoint::decode(record.data(),c,progress,arena,g,ledger,3)); // incl. full envelope CRC
    assert(g.sessionId==987&&g.q==0&&g.state==Finished&&g.show.finalShown==shown);
    assert(g.view==(mode=="cold"&&!diced?BlankView:FinalView));
    for(unsigned i=0;i<3;++i)assert(c.scores[i]==points[i]);
    assert(recover(g,c,p,3));
    hidden(g.view==BlankView?"blank":"final",&p);
    if(mode=="cold"){
      puts("PASS cold restart: intentional blackout stays closed; dice resume the staged reveal");
      return 0;
    }
    assert(cmd("view","final")==Accepted);
    hidden("final",&p);
    if(mode=="verify"){
      assert(cmd("view","logo")==Accepted&&cmd("view","auto")==Accepted);
      hidden("final",&p);
      assert(cmd("view","auto",true)==Accepted);
      assert(publicState(state,g,&p,c,1,20)&&state["view"]=="results"&&state["ranking"].size()==3);
      for(unsigned i=0;i<3;++i)assert(state["teams"][i]["score"]==points[i]);
      puts("PASS current → 603 → current, equal BRS2 size and valid CRC; no generic reveal, score and place count recover");
      return 0;
    }
    assert(mode=="legacy");
  }
  prepareCheckpoint(g,20);
  ControllerCore settings=c;restoreClassic(g,settings);
  Arena::Game arena;uint8_t packed[Arena::RecordSize];Arena::encode(arena,packed);
  std::vector<uint8_t> core(SessionProgress::Size);
  SessionProgress::encode(settings,ClassicProgress::capture(c),packed,core.data());
  Checkpoint::encode(core.data(),g,ledger,2,record.data());
  std::ofstream out(argv[2],std::ios::binary);assert(out.write(reinterpret_cast<char*>(record.data()),record.size()));
}
