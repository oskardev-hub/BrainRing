// A line-transport adapter only. All scoring, archive, revision checks, command
// receipts and recovery are the production Scenario::Service and engine.
// Reuse the project's in-memory filesystem and deterministic test digest.
#define main checkpoint_tests_not_run_here
#include "scenario_service_checkpoint_test.cpp"
#undef main
#include <iostream>
#include <memory>
#include <fstream>
#include <cstdlib>

static const char *fixture=R"game({"format":"brainring.arena","version":1,"id":"demo","title":"Сцена","rules":{"answerSeconds":10,"captureSeconds":10},"blocks":[{"id":"main","questions":[
{"id":"one","price":100,"text":"Публічний текст","answer":"Секрет"},
{"id":"two","type":"written","price":200,"text":"Друге питання","answer":"Нотатка"},
{"id":"three","type":"auction","text":"Аукціон","answer":"Ключ","auction":{"judge":"each","stake":"points","step":1,"win":"bid"}},
{"id":"four","type":"auction","text":"Вища ставка","answer":"Ключ","auction":{"judge":"best","stake":"points","step":50,"win":"bid"}}]}]})game";

int main(){
  auto h=std::make_unique<Harness>();
  h->fs.files[packagePath("demo")]=fixture;
  h->begin();
  h->ok(R"({"op":"next"})");h->ok(R"({"op":"next"})");h->hit(0);h->now+=3000;
  assert(h->persist());
  std::string line,previousPost;
  while (std::getline(std::cin,line)){
    if(line=="QUIT")break;
    ++h->now;
    if(line=="MISHA1"||line=="MISHA2") {
      auto other=std::make_unique<Harness>();
      other->svc.boot=line=="MISHA1"?900:901;
      const char *dir=std::getenv("BR_MISHA_DIR");assert(dir);
      const std::string root=dir;
      std::ifstream sourceFile(root+(line=="MISHA1"?"/original.json":"/tournament.json"));assert(sourceFile.good());
      other->fs.files[packagePath("bible-arena")]=std::string(std::istreambuf_iterator<char>(sourceFile),{});
      other->ok(R"({"op":"session.start","scenario":"bible-arena","epoch":2000,"rehearsal":false})");
      h=std::move(other);
      assert(h->persist());
      std::cout<<"200 {}"<<std::endl;
    } else if(line=="PRESS") {
      h->hit(0);assert(h->persist());
      std::cout<<"200 {}"<<std::endl;
    } else if (line=="REBOOT") {
      auto other=std::make_unique<Harness>(); other->fs=h->fs;
      other->svc.boot=h->svc.boot+1;
      std::vector<uint8_t> record(Checkpoint::Size);CheckpointStore store(other->fs);
      Game restored;ClassicProgress classic;Arena::Game oldArena;CommandLedger receipts;
      assert(store.load(record.data()));
      assert(Checkpoint::decode(record.data(),other->core,classic,oldArena,restored,receipts,0));
      assert(other->svc.restore(restored,receipts,30));
      assert(other->svc.game->paused&&other->svc.game->technical);
      h=std::move(other);
      std::cout<<"200 {}"<<std::endl;
    } else if(line.rfind("POST ",0)==0 || line=="DUPLICATE") {
      if(line!="DUPLICATE")previousPost=line.substr(5);
      const auto r=h->raw(previousPost,123);
      if(r.ok)assert(h->persist());
      std::cout<<r.status<<' '<<r.text<<std::endl;
    } else {
      assert(line.rfind("GET ",0)==0);
      const auto uri=line.substr(4); size_t cut=uri.find('?');
      const auto resource=uri.substr(0,cut);
      const auto r=h->get(resource.c_str(),cut==std::string::npos?"":uri.substr(cut+1),resource=="public"?0:123);
      std::cout<<r.status<<' '<<r.text<<std::endl;
    }
  }
}
