#define main checkpoint_regressions_not_selected_here
#include "scenario_service_checkpoint_test.cpp"
#undef main
#include <array>
using namespace Scenario;
static uint32_t timerState(const Reply &response) {
  assert(response.status==200);
  Document projection(48*1024);
  assert(!deserializeJson(projection,response.text));
  assert(!projection["arena"].isNull());
  assert(projection["arena"]["timer"]["left"].is<uint32_t>());
  return projection["arena"]["timer"]["left"].as<uint32_t>();
}
static void setDuration(Harness &h,unsigned sec) {
  std::string json=source;
  std::string value=std::to_string(sec);
  for(const char *name:{"answerSeconds","captureSeconds"}){
    std::string key="\""+std::string(name)+"\":";
    auto pos=json.find(key);assert(pos!=std::string::npos);
    json.replace(pos+key.size(),2,value);
  }
  h.fs.files[packagePath("demo")]=json;
}
static uint32_t run(unsigned ms,bool answer,unsigned elapsed,unsigned pauseMode){
  Harness h;setDuration(h,ms/1000);
  h.begin();h.ok(R"({"op":"score.adjust","q":-1,"team":0,"delta":100})");h.ok(R"({"op":"next"})");h.ok(R"({"op":"next"})");
  if(answer)h.hit(1);
  h.svc.sync(h.now);
  assert(h.core.scores[0]==100); // a previously committed total, not the current verdict
  assert(h.persist() && h.svc.current());
  const auto id=h.svc.game->sessionId;
  const auto basePhase=answer?Answer:Open;
  assert(h.svc.game->phase==basePhase);
  const auto anchor=h.now;
  auto oldGen=h.svc.game->rev;
  h.now+=elapsed;
  const auto liveTimer=timerLeft(h.svc.game->timer,h.now);
  assert(liveTimer==ms-elapsed);
  // Read from another ordinary UI connection. No command, no new checkpoint.
  assert(timerState(h.get("state","",12))==liveTimer);
  assert(h.svc.game->rev==oldGen&&h.svc.game->sessionId==id&&h.svc.current());
  if(pauseMode){
    h.ok(R"({"op":"session.pause"})");
    if(pauseMode==1) assert(h.persist()&&h.svc.current());
    else assert(!h.svc.current()); // loss before the write confirmed
  }
  ControllerCore restored;
  ClassicProgress classic;
  Arena::Game arena;
  Game saved;CommandLedger ledger;
  std::vector<uint8_t> bytes(Checkpoint::Size);
  auto durable=h.fs;
  CheckpointStore store(durable);
  assert(store.load(bytes.data()));
  assert(Checkpoint::decode(bytes.data(),restored,classic,arena,saved,ledger,0));
  Service cold(durable,restored,901);cold.hash=digest;cold.random=randomWord;
  assert(cold.restore(saved,ledger,500000));
  assert(cold.game->technical&&cold.game->paused&&!cold.game->timer.running);
  assert(cold.game->sessionId==id&&cold.game->q==0&&cold.game->phase==basePhase);
  assert(cold.game->player==(answer?1:-1)&&restored.scores[0]==100);
  const uint32_t remaining=cold.game->timer.remaining;
  const uint32_t newCredit=remaining-liveTimer;
  assert(remaining==(pauseMode==1?liveTimer:ms));
  assert(newCredit==(pauseMode==1?0:elapsed));
  auto go=recoveredCommand(cold,"session.resume");assert(go.ok);
  assert(cold.game->timer.running&&cold.game->timer.remaining==remaining&&restored.scores[0]==100);
  assert(anchor==100);
  return newCredit;
}
int main(){
  for(unsigned ms:{5000u,10000u,15000u,30000u,120000u}){
    for(bool answer:{false,true}){
      std::array<unsigned,7> cuts={0,1,ms/8,ms/2,ms*3/4,ms-100,ms-1};
      unsigned maxCut=0,maxPause=0,maxUncommitted=0;
      for(unsigned age:cuts){
        maxCut=std::max(maxCut,run(ms,answer,age,0));
        maxPause=std::max(maxPause,run(ms,answer,age,1));
        maxUncommitted=std::max(maxUncommitted,run(ms,answer,age,2));
      }
      printf("timer=%u phase=%s duration_cases=7 reload_max_error=0 committed_pause_max_error=%u abrupt_max_extra=%u not_committed_pause_max_extra=%u\n",
        ms,answer?"answer":"capture",maxPause,maxCut,maxUncommitted);
    }
  }
  puts("PASS 210 cold restores, frozen scores/phase/owner, separate reload connection, no flash cadence changes");
}
