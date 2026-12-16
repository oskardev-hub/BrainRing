#include "wled.h"
#include "Lighting.h"
#include "StripLayout.h"
#include "BackendHooks.h"
namespace Lighting {
static constexpr unsigned VIRTUAL_FIXTURES=165;
static uint16_t artStart=0;
static uint8_t outputPin=255,outputOrder=255;static uint16_t outputCount=0;
void begin(){
 // Arena 0.2 initialized these in deserializeConfig(). The standalone
 // application skips WLED config, so it must initialize the same tables itself.
 // Both output gamma and inverse segment opacity otherwise read zeroed BSS.
 NeoGammaWLEDMethod::calcGammaTable(gammaCorrectVal);
 strip.setShowCallback([](){BackendHooks::get().beforeShow();});}
void configure(Layout s){
 if(outputPin==s.pin&&outputCount==s.count&&outputOrder==s.order&&artStart)return;
 outputPin=s.pin;outputCount=s.count;outputOrder=s.order;artStart=s.count+(s.pin==10?TEAM_LED_COUNT:0);
 busConfigs.clear();uint8_t pin=s.pin;
 busConfigs.emplace_back(TYPE_WS2812_RGB,&pin,0,s.count,s.order?COL_ORDER_RGB:COL_ORDER_GRB);
 if(s.pin==10){uint8_t teamPin=12;busConfigs.emplace_back(TYPE_WS2812_RGB,&teamPin,s.count,TEAM_LED_COUNT,s.order?COL_ORDER_RGB:COL_ORDER_GRB);}
 uint8_t unused[4]={};busConfigs.emplace_back(83,unused,artStart,VIRTUAL_FIXTURES,COL_ORDER_RGB);
 strip.finalizeInit();strip.makeAutoSegments();
 strip.getSegment(0).setGeometry(0,s.count);
 while(strip.getSegmentsNum()<3)strip.appendSegment();
 strip.getSegment(1).on=false;strip.getSegment(1).setGeometry(s.count,artStart);
 strip.getSegment(2).setGeometry(artStart,artStart+VIRTUAL_FIXTURES);
 for(unsigned i=3;i<strip.getSegmentsNum();i++)strip.getSegment(i).on=false;
 strip.setTargetFps(40);strip.setTransition(0);bri=255;briT=255;strip.setBrightness(255,true);
}

static void apply(Segment&seg,const EffectProfile&p,uint8_t fx,uint32_t base,bool on,bool reset){
 // Never let setMode advance an old preset to an unrelated animation.
 if(fx>=strip.getModeCount() || strncmp_P("RSVD",strip.getModeData(fx),4)==0) fx=FX_MODE_STATIC;
 if(seg.mode!=fx){seg.setMode(fx,true);reset=true;}
 seg.speed=p.speed;seg.intensity=p.intensity;seg.palette=p.palette;seg.custom1=p.c1;seg.custom2=p.c2;seg.custom3=p.c3;
 seg.check1=p.options&1;seg.check2=p.options&2;seg.check3=p.options&4;seg.reverse=p.flags&2;seg.mirror=p.flags&4;
 seg.colors[0]=(p.flags&1)?RGBW32(p.r,p.g,p.b,0):base;seg.colors[1]=RGBW32(p.r2,p.g2,p.b2,0);seg.colors[2]=RGBW32(p.r3,p.g3,p.b3,0);
 seg.setOpacity((p.brightness*255+50)/100);seg.on=on;if(reset)seg.markForReset();
}
void render(const Frame &f){
 if(realtimeMode)exitRealtime();bri=briT=255;strip.setBrightness(255,true);
 apply(strip.getSegment(0),f.profile,f.effect,f.color,f.on,f.reset);
 auto &art=strip.getSegment(2);
 if(art.stop!=artStart+f.fixtures)art.setGeometry(artStart,artStart+f.fixtures);
 apply(art,f.profile,f.effect,f.color,f.on,f.reset);
 strip.service();
}
void markers(const uint32_t *colors,unsigned count){
 if(outputPin!=10)return;
 strip.setPixelColor(outputCount+TEAM_LED_GAP,0);
 for(unsigned t=0;t<count&&t<4;t++)strip.setPixelColor(outputCount+teamLedOffset(t),colors[t]);
}
uint32_t fixtureColor(unsigned i){return strip.getPixelColor(artStart+i);}
}
