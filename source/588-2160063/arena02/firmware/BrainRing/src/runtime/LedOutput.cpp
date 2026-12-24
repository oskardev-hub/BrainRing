#include "RuntimeContext.h"
#include "Lighting.h"
#include "LightingProjection.h"
#include "ScenarioRuntime.h"
namespace BrainRingRuntime {
static uint32_t lastGeneration=UINT32_MAX,lastAnimation=UINT32_MAX;static int lastScene=-1,lastMode=-1;
void configure(const MiniState&s,bool){
 if(outputPin!=s.pin||outputCount!=s.count||outputOrder!=s.order)lastGeneration=UINT32_MAX;
 outputPin=s.pin;outputCount=s.count;outputOrder=s.order;
 Lighting::configure({s.pin,s.order,s.count});
}
void adoptNativeLayout(){}
void overlay(){
 // WLED still executes serially on the Arduino loop. Capture only the
 // display model under the lock, never give the backend the mutable core.
 const uint32_t now=managedSnapshotTime(millis());
 uint32_t checkColor=0;
 xSemaphoreTake(lock,portMAX_DELAY);auto view=LightingProjection::capture(core,now);const bool check=operatorCheckFlash(now,checkColor);xSemaphoreGive(lock);
 configure(view.frame);
 // Button check: the lamp shows the colour of the team that just pressed.
 if(check){view.color=checkColor;view.effect=0;view.profile=EffectProfile();view.profile.flags=0;view.profile.brightness=100;view.profile.palette=0;view.scene=12;}
 static bool lastCheck=false;
 bool reset=lastAnimation!=view.frame.animationKey||lastGeneration!=view.generation||lastScene!=int(view.scene)||lastMode!=int(view.lamp)||lastCheck!=check;
 lastCheck=check;
 lastAnimation=view.frame.animationKey;lastGeneration=view.generation;lastScene=view.scene;lastMode=view.lamp;
 Lighting::render({view.profile,view.effect,view.color,view.on,reset,artNetFixtureCount()});
 scenarioStageLight(now);
}

void drawMarkers(){
 xSemaphoreTake(lock,portMAX_DELAY);const auto view=MarkerProjection::capture(core);xSemaphoreGive(lock);
 uint32_t colors[4];
 for(uint8_t t=0;t<4;t++){
  RGB color=teamIndicatorPixel(view.colors[t],t,view.effect,view.brightness,view.speed,millis());
  if(view.dark)color={0,0,0};
  colors[t]=(uint32_t(color.r)<<16)|(uint32_t(color.g)<<8)|color.b;
 }
 Lighting::markers(colors,4);
}
}
