#pragma once
#include "ScenarioProjection.h"
#include "../runtime/LightingProjection.h"
// What the strip and the DMX fixtures show right now, for the hall screen.
// The browser draws the same effect from the same clock, so the frame around
// the picture moves together with the stage. Colours and motion only: no
// team, score or hidden phase beyond what the lights in the room already show.
namespace Scenario {
namespace HallLight {
constexpr unsigned Pixels=24;
// Two effect descriptions, the leaders' colours and one row of pixels.
constexpr size_t MaxJson=1400;
// How long a verdict or a false start covers the scene; see ControllerCore::frame.
inline uint32_t cueLeft(const ControllerCore &c,uint32_t now) {
  if(!c.cueActive)return 0;
  const uint32_t age=now-c.cueAt,span=c.cueScene==8?1500u:900u;
  return age<span?span-age:0;
}
struct Look {
  uint32_t color[3]={};
  EffectProfile profile;
  uint8_t scene=0,effect=0;
  bool on=true;
  static Look capture(const ControllerCore &c,uint32_t now) {
    const auto view=LightingProjection::capture(c,now);Look out;
    out.scene=view.scene;out.effect=view.effect;out.profile=view.profile;out.on=view.on;
    // The red pulses of a false start depend on its age. Send the steady
    // colour; the browser repeats the pulses by itself.
    const uint32_t base=out.scene==8?(uint32_t(view.frame.r)<<16)|(uint32_t(view.frame.g)<<8)|view.frame.b:view.color;
    const auto &p=out.profile;
    out.color[0]=(p.flags&1)?(uint32_t(p.r)<<16)|(uint32_t(p.g)<<8)|p.b:base&0xffffffu;
    out.color[1]=(uint32_t(p.r2)<<16)|(uint32_t(p.g2)<<8)|p.b2;
    out.color[2]=(uint32_t(p.r3)<<16)|(uint32_t(p.g3)<<8)|p.b3;
    return out;
  }
  // Leaders of a finished game fade into each other: the colour is a
  // function of time and must not count as a new look.
  bool cycles()const{return scene==7&&!(profile.flags&1);}
  void mix(uint32_t &h)const {
    const auto add=[&h](uint32_t value){for(unsigned i=0;i<4;++i){h=(h^(value&255u))*16777619u;value>>=8;}};
    uint8_t raw[EffectProfile::SIZE];profile.write(raw);for(uint8_t b:raw)add(b);
    add(scene);add(effect);add(on);add(cycles()?0:color[0]);add(color[1]);add(color[2]);
  }
  void write(JsonObject out)const {
    out["scene"]=scene;out["fx"]=effect;out["on"]=on;
    out["sp"]=profile.speed;out["in"]=profile.intensity;out["pal"]=profile.palette;
    out["br"]=profile.brightness;out["dir"]=profile.flags&6;
    auto list=out.createNestedArray("c");for(uint32_t value:color)list.add(value);
  }
};
inline uint32_t leaders(const ControllerCore &c) {return c.leadingTeams();}
inline uint32_t signature(const ControllerCore &c,uint32_t now) {
  uint32_t h=2166136261u;const uint32_t left=cueLeft(c,now);
  const auto look=Look::capture(c,now);look.mix(h);
  if(left){Look::capture(c,now+left).mix(h);h=(h^c.cueAt)*16777619u;}
  if(look.cycles()){
    const uint32_t mask=leaders(c);h=(h^mask^c.resultsAt)*16777619u;
    for(unsigned i=0;i<c.teamCount;++i)if(mask&(uint32_t(1)<<i))h=(h^c.colors[i])*16777619u;
  }
  return h?h:1;
}
inline void write(JsonObject out,const ControllerCore &c,uint32_t now,uint32_t sig) {
  const uint32_t left=cueLeft(c,now);const auto look=Look::capture(c,now);
  out["sig"]=sig;out["at"]=now;look.write(out);
  if(left){
    out["since"]=now-c.cueAt;out["left"]=left;
    Look::capture(c,now+left).write(out.createNestedObject("next"));
  }
  if(look.cycles()){
    out["since"]=now-c.resultsAt;auto cycle=out.createNestedArray("cycle");
    const uint32_t mask=leaders(c);
    for(unsigned i=0;i<c.teamCount;++i)if(mask&(uint32_t(1)<<i))cycle.add(c.colors[i]&0xffffffu);
  }
}
inline void pixels(JsonObject out,const uint32_t *colors) {
  char text[Pixels*6+1];
  for(unsigned i=0;i<Pixels;++i)snprintf(text+i*6,7,"%06lx",static_cast<unsigned long>(colors[i]&0xffffffu));
  out["px"]=std::string(text);
}
} // namespace HallLight
} // namespace Scenario
