#pragma once
#include <string.h>
#include "RadioProtocol.h"
namespace BrainRadio {
// The lamp stands switched on, but nobody plays: a bound button used to keep its
// radio on (about 90 mA) until the cell was empty. Now the lamp says "rest" in
// its beacon after a quiet time, and the button sleeps, looking every few
// seconds whether it is needed. A press wakes it at once, as from any sleep.
//  * Old lamps never set the bit, so with them nothing changes.
//  * Old buttons ignore the beacon id, so they simply stay awake as before.
static constexpr uint8_t BEACON_REST=2;
static constexpr uint32_t NAP_RELEASE=2160082; // first button release that naps

// Lamp side: when is "rest" allowed. `quiet` = time since the last press,
// command or opened pult; `game` = a game is on the screen, even a paused one.
struct RestPolicy {
 static constexpr uint32_t IDLE_MS=300000,GAME_MS=1800000;
 static bool allowed(bool busy,bool game,uint32_t quiet){return !busy&&quiet>=(game?GAME_MS:IDLE_MS);}
};

// Button side, awake: rest must be announced steadily, and by a lamp heard now.
struct RestWatch {
 static constexpr uint32_t STEADY_MS=10000,HEARD_MS=300,CALM_MS=20000;
 bool on=false;uint32_t since=0,heard=0;
 void reset(){on=false;}
 void beacon(bool rest,uint32_t now){if(rest&&!on)since=now;on=rest;heard=now;}
 bool ready(uint32_t now,uint32_t lastActivity)const{
  return on&&uint32_t(now-since)>=STEADY_MS&&uint32_t(now-heard)<HEARD_MS&&uint32_t(now-lastActivity)>=CALM_MS;
 }
};

// Button side, asleep. Lives in RTC memory between the short looks.
struct ButtonNap {
 enum Next:uint8_t {Again,Wake,Stop};
 static constexpr uint32_t PEEK_MS=220;           // four beacon periods
 static constexpr uint16_t QUICK=2160,LIMIT=6480; // 3 hours every 5 s, then 3 days once a minute
 static constexpr uint8_t MISSES=3;
 uint32_t mark;uint8_t lamp[6];uint16_t rounds;uint8_t misses; // no initializers: kept by deep sleep
 bool active()const{return mark==0x4e415031UL;}
 void end(){mark=0;}
 void begin(const uint8_t*mac){mark=0x4e415031UL;memcpy(lamp,mac,6);rounds=0;misses=0;}
 uint64_t periodUs()const{return (rounds<QUICK?5ULL:60ULL)*1000000ULL;}
 static bool rest(const Packet&p){return wakeBeacon(p)&&(p.id&BEACON_REST)&&!p.token;}
 bool mine(const uint8_t*mac,const Packet&p)const{return p.type==BEACON&&!memcmp(mac,lamp,6);}
 Next heard(const Packet&p){
  if(!rest(p)){end();return Wake;} // a game, a pairing, a setting or an update: join at once
  misses=0;return step();
 }
 // Silence may be one lost beacon, a lamp switched off or one that changed its
 // channel. The third one starts the usual search, which sleeps by itself.
 Next silent(){if(++misses>=MISSES){end();return Wake;}return step();}
private:
 Next step(){if(++rounds>=LIMIT){end();return Stop;}return Again;}
};
}
