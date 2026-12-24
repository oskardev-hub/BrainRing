// What the hall shows must follow the game: a show scene ends with the next
// step, the host's text choice lasts for the whole game, and the light frame
// describes the lamp's own effect and clock.
#include "../src/arena/ScenarioService.h"
#include <cassert>
#include <cstdio>
#include <map>
#include <string>
using namespace Scenario;
static const char *source=R"JSON({"format":"brainring.arena","version":1,"id":"hall","title":"Hall","teams":[{"name":"A"},{"name":"B"}],
 "rules":{"captureSeconds":0,"answerSeconds":20,"attempts":1,"correct":"price","wrong":"none","reveal":"%s"},
 "blocks":[{"id":"b","kind":"board","title":"B","columns":["X"],"rows":[1,2,3,4],"questions":[
 {"id":"q0","col":0,"row":0,"type":"buzzer","text":"T0","answer":"A0"},{"id":"q1","col":0,"row":1,"type":"buzzer","text":"T1","answer":"A1"},
 {"id":"q2","col":0,"row":2,"type":"written","text":"T2","answer":"A2"},{"id":"q3","col":0,"row":3,"type":"buzzer","text":"T3","answer":"A3"}]}]})JSON";
static uint32_t six(){return 5;}
struct World {
  Package p;Game g;ControllerCore c;uint32_t now=1000;
  explicit World(const char *reveal="onSelect"){char text[2048];snprintf(text,sizeof text,source,reveal);
    if(!p.load(text,strlen(text))){fprintf(stderr,"%s\n",p.error.c_str());abort();}
    assert(start(g,c,p,7,1,false,now)==Accepted);}
  Result run(const std::string &json){StaticJsonDocument<512> d;assert(!deserializeJson(d,json));++now;return command(g,c,p,d.as<JsonObjectConst>(),now,nullptr,six);}
  void ok(const std::string &json){const auto r=run(json);if(r!=Accepted){fprintf(stderr,"%s: %s\n",json.c_str(),resultName(r));abort();}}
  void pick(int q){ok("{\"op\":\"select\",\"q\":"+std::to_string(q)+"}");}
  void dice(){ok("{\"op\":\"dice.roll\"}");assert(g.view==DiceView);}
  bool question(){return !strcmp(publicView(g,&p),"question");}
};
static void scenes(){
  World w;w.pick(0);w.dice();
  w.ok("{\"op\":\"next\"}");assert(w.g.phase==Open&&w.question()); // reported: the dice came back here
  w.dice();w.ok("{\"op\":\"capture.close\"}");assert(w.g.phase==Resolved&&w.question());
  w.dice();w.ok("{\"op\":\"block\",\"block\":0}");assert(w.g.view==AutoView&&w.g.q==-1);
  w.pick(1);w.dice();w.ok("{\"op\":\"unselect\"}");assert(!strcmp(publicView(w.g,&w.p),"board")&&!w.g.status[1]);
  w.pick(1);w.ok("{\"op\":\"next\"}");w.dice();
  assert(press(w.g,w.c,w.p,0,++w.now)==1&&w.question()); // the team which pressed must be visible
  w.dice();w.ok("{\"op\":\"judge\",\"q\":1,\"team\":0,\"ok\":true}");assert(w.question());
  w.pick(2);w.ok("{\"op\":\"next\"}");w.dice();w.ok("{\"op\":\"next\"}");assert(w.g.phase==Entry&&w.question());
  w.dice();w.ok("{\"op\":\"question.close\",\"q\":2}");assert(w.question());
  // A timer is not the host: it leaves the scene. So does a chosen blackout.
  w.pick(3);w.ok("{\"op\":\"view\",\"view\":\"blank\"}");w.ok("{\"op\":\"next\"}");assert(w.g.view==BlankView);
  assert(press(w.g,w.c,w.p,1,++w.now)==1&&w.g.view==BlankView);
}
int main(){
  scenes();
  for(const char *rule:{"onSelect","onOpen","manual"}){
    World w(rule);w.pick(0);assert(w.g.textShown==!strcmp(rule,"onSelect"));
    w.ok("{\"op\":\"next\"}");assert(w.g.textShown==!!strcmp(rule,"manual"));
    w.ok("{\"op\":\"reveal\",\"text\":false}");w.ok("{\"op\":\"capture.close\"}");
    w.pick(1);assert(!w.g.textShown);w.ok("{\"op\":\"next\"}");assert(!w.g.textShown);
    // The answer is a separate decision for every question.
    w.ok("{\"op\":\"reveal\",\"answer\":true}");assert(!w.g.textShown&&w.g.answerShown&&w.g.phase==Resolved);
    w.pick(2);assert(!w.g.textShown&&!w.g.answerShown);
    w.ok("{\"op\":\"reveal\",\"text\":true}");w.ok("{\"op\":\"question.close\",\"q\":2}");
    w.pick(3);assert(w.g.textShown&&!w.g.answerShown);
    Game copy=w.g;prepareCheckpoint(copy,w.now);assert(valid(copy,w.p,w.c)&&copy.show.textChoice==TextOn);
    assert(start(w.g,w.c,w.p,8,1,false,w.now)==BadPhase);w.ok("{\"op\":\"session.finish\"}");
    assert(start(w.g,w.c,w.p,8,1,false,w.now)==Accepted&&w.g.show.textChoice==TextByRules);
  }
  {
    World w;w.pick(0);DynamicJsonDocument d(4096);
    const auto sig=[&]{return HallLight::signature(w.c,w.now);};
    const auto write=[&]{d.clear();HallLight::write(d.to<JsonObject>(),w.c,w.now,sig());assert(!d.overflowed()&&measureJson(d)<=HallLight::MaxJson);};
    write();assert(d["scene"]==0&&d["fx"]==10&&d["at"]==w.now&&d["c"][0]==((130u<<16)|(115u<<8)|255u)&&d["next"].isNull()); // reading: a running dot
    const uint32_t reading=sig();w.now+=5000;assert(sig()==reading); // time alone is not a change
    w.c.effects[0]=2;assert(sig()!=reading);w.c.effects[0]=10; // the phone chose another effect
    w.ok("{\"op\":\"next\"}");write();assert(d["scene"]==1&&d["fx"]==9);
    assert(press(w.g,w.c,w.p,1,++w.now)==1);write();assert(d["scene"]==2&&d["c"][0]==w.c.colors[1]);
    w.ok("{\"op\":\"judge\",\"q\":0,\"team\":1,\"ok\":true}");write();
    assert(d["scene"]==3&&d["c"][0]==0x00ff3e&&d["left"]==900&&d["next"]["scene"]==3);
    const uint32_t flash=sig();w.now+=899;assert(sig()==flash);w.now+=2;project(w.g,w.c,w.now);assert(sig()!=flash);write();assert(d["next"].isNull());
    w.ok("{\"op\":\"session.finish\"}");w.c.colors[0]=1;w.c.scores[0]=w.c.scores[1];
    write();assert(d["scene"]==7&&d["cycle"].size()==2);const uint32_t end=sig();w.now+=1700;assert(sig()==end);
    uint32_t row[HallLight::Pixels]={0x0102ff};HallLight::pixels(d.to<JsonObject>(),row);
    assert(!strncmp(d["px"]|"","0102ff000000",12)&&strlen(d["px"]|"")==HallLight::Pixels*6);
  }
  puts("PASS hall follows the game: dice end with the next step, text choice for the whole game, light frame from the lamp's effect and clock");
}
