#pragma once
#include "ControllerCore.h"
#include "FalseStartCue.h"
// Only display data crosses the boundary to the lighting backend.
// No copy of team names, protocol drafts, persistence or game queues.
struct LightingProjection {
 MiniState frame;
 EffectProfile profile;
 uint32_t color,generation;
 uint8_t scene,effect;
 bool lamp,on;
 static LightingProjection capture(const ControllerCore& c,uint32_t now,bool showHeld=false,bool confirmRecovery=false){
  LightingProjection out{};
  out.frame=c.frame(now);out.generation=c.generation;out.lamp=c.lamp.mode;
  out.scene=out.lamp?10:out.frame.scene;
  out.effect=out.lamp?c.lamp.effect:c.effects[out.scene];
  out.profile=c.profiles[out.scene];
  if(out.profile.effect!=out.effect){
   out.profile=EffectProfile();out.profile.speed=(out.lamp?c.lamp.speed:c.live.speed)*255/100;
   if(out.scene==2)out.profile.palette=2;
   if(out.lamp){out.profile.flags=1;out.profile.brightness=c.lamp.brightness;
    out.profile.r=c.lamp.primary>>16;out.profile.g=c.lamp.primary>>8;out.profile.b=c.lamp.primary;
    out.profile.r2=c.lamp.secondary>>16;out.profile.g2=c.lamp.secondary>>8;out.profile.b2=c.lamp.secondary;}
  }
  out.color=(uint32_t(out.frame.r)<<16)|(uint32_t(out.frame.g)<<8)|out.frame.b;
  out.on=!out.lamp||c.lamp.on;
  if(out.scene==8&&c.cueActive&&c.cueScene==8&&ControllerCore::elapsed(now,c.cueAt)<1500u){
   out.color=FalseStartCue::color(ControllerCore::elapsed(now,c.cueAt),out.color);out.effect=0;
   out.profile=EffectProfile();out.profile.flags=0;out.profile.brightness=100;out.profile.palette=0;
  }
  if(showHeld){
   out.lamp=false;out.on=true;out.scene=10;out.effect=0;
   out.color=confirmRecovery?0x008080:0xa06010;out.profile=EffectProfile();out.profile.effect=0;
   out.profile.flags=0;out.profile.brightness=20;
  }
  return out;
 }
};
struct MarkerProjection {
 uint32_t colors[4];
 uint8_t effect,brightness,speed;
 bool dark;
 static MarkerProjection capture(const ControllerCore& c,bool showHeld=false){
  MarkerProjection out{};for(unsigned i=0;i<4;i++)out.colors[i]=c.colors[i];
  out.effect=c.indicatorEffect;out.brightness=c.indicatorBrightness;out.speed=c.indicatorSpeed;
  out.dark=showHeld||(c.lamp.mode&&!c.lamp.on);return out;
 }
};
static_assert(sizeof(LightingProjection)<256,"Lighting projection must stay bounded");
static_assert(sizeof(MarkerProjection)<64,"Marker projection must stay bounded");
