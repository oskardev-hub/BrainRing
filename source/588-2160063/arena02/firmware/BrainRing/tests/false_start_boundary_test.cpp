#include "../src/runtime/ControllerCore.h"
#include "../src/runtime/InputTimeline.h"
#include "../src/runtime/ButtonBank.h"
#include "../../WirelessCommon/RadioProtocol.h"
#include <cstdlib>
#include <cassert>
#include <cstdio>
using namespace BrainRadio;
static unsigned checks=0,scenarios=0;
#define C(v) do{++checks;if(!(v)){std::fprintf(stderr,"FAIL line=%d scenario=%u: %s\n",__LINE__,scenarios,#v);std::abort();}}while(0)
int main(){
 for(unsigned n=1;n<=32;n++)for(unsigned mode=0;mode<4;mode++)for(unsigned penalty=1;penalty<=20;penalty++)for(unsigned wrap=0;wrap<2;wrap++)for(unsigned manual=0;manual<2;manual++){
  ++scenarios;ControllerCore c;C(c.resizeTeams(n));c.falseStartBlock=mode&1;c.falseStartPoint=mode&2;c.falseStartPenalty=penalty;c.autoAdvance=!manual;uint32_t b=wrap?0xfffffff0u:1000u;c.reading(false,b,true);auto round=c.inputRound;unsigned team=n-1;
  C(c.press(team,b-1)==-1);C(c.scores[team]==0);C(c.falseStartSeenMask==0);C(c.press(team,b)==0);C(c.scores[team]==((mode&2)?-int(penalty):0));C(c.eligible(team)==!(mode&1));c.press(team,b+1);C(c.scores[team]==((mode&2)?-int(penalty):0));
  if(n>1){C(c.press(0,b+2)==0);C(c.scores[0]==((mode&2)?-int(penalty):0));}
  c.skipQuestion(b+10);C(c.question==2);C(c.inputRound!=round);auto before=c.scores[team];C(c.press(team,b+9)==-1);C(c.scores[team]==before);C(c.falseStartSeenMask==0);C(c.eligible(team));C(c.press(team,b+10)==0);C(c.scores[team]==before-((mode&2)?int(penalty):0));
  c.newGame(b+20,true);C(c.question==1);C(c.press(team,b+19)==-1);C(c.scores[team]==0);C(c.press(team,b+20)==0);C(c.scores[team]==((mode&2)?-int(penalty):0));
 }
 // A winner, verdict, old queued DOWN, and genuine new-round DOWN.
 for(unsigned mode=0;mode<4;mode++)for(unsigned delay=1;delay<=200;delay++)for(unsigned wrap=0;wrap<2;wrap++){
  ++scenarios;ControllerCore c;c.falseStartBlock=mode&1;c.falseStartPoint=mode&2;uint32_t b=wrap?0xfffffff0u:1000u;c.reading(false,b,true);C(c.button(false,b+1)==3);C(c.press(0,b+2)==1);InputTimeline t;t.push({1,true,b+3});C(c.button(false,b+3+delay)==6);auto e=t.take();C(c.press(e.id,e.at)==-1);C(c.scores[1]==0);C(c.falseStartSeenMask==0);C(c.press(1,b+3+delay)==0);C(c.scores[1]==((mode&2)?-1:0));
 }
 // Stale radio context must not match, even after a same-number game reset.
 for(unsigned q=0;q<65536;q++){
  ++scenarios;Packet b=make(BEACON,123,77,0,false,6,true);b.color=WAKE_BEACON_MAGIC;b.phase=0;markRoundBeacon(b,uint16_t(q));Packet copy;C(decode((uint8_t*)&b,sizeof b,copy));C(roundBeacon(copy)&&beaconRound(copy)==q);
  Packet p=make(STATE,44,1,0,true,6);markRoundState(p,b);C(decode((uint8_t*)&p,sizeof p,copy));C(roundState(copy)&&!wakeState(copy));C(roundStateMatches(copy,123,q,true));C(!roundStateMatches(copy,123,uint16_t(q+1),true));C(!roundStateMatches(copy,124,q,true));C(!roundStateMatches(copy,123,q,false));
 }
 // Timer exactly wraps at the transition, and timeout/manual/incorrect answer variants.
 {++scenarios;ControllerCore c;c.falseStartPoint=true;c.reading(false,0xfffffff0u,true);c.button(false,0xfffffff1u);c.press(0,0xfffffff2u);c.button(false,0);C(c.press(1,0xffffffffu)==-1);C(c.scores[1]==0);C(c.press(1,0)==0);C(c.scores[1]==-1);}
 {++scenarios;ControllerCore c;c.falseStartPoint=true;c.waitSeconds=1;c.reading(false,100,true);c.button(false,101);C(c.tick(1101)==4);C(c.press(1,1100)==-1);C(c.scores[1]==0);C(c.press(1,1101)==0);}
 {++scenarios;ControllerCore c;c.falseStartPoint=true;c.wrongMode=1;c.reading(false,100,true);c.button(false,101);c.press(0,102);C(c.button(true,103)==7);C(c.press(1,102)==-1);C(c.scores[1]==0);}
 {++scenarios;ControllerCore c;c.falseStartPoint=true;c.setLampMode(true,100);c.beginQuiz(101);C(c.press(1,100)==-1);C(c.scores[1]==0);C(c.press(1,101)==0);}
 {++scenarios;ButtonBank b;int pending[4];C(b.collect(1,0,1,0,pending)==0);C(b.collect(1,0,1,30,pending)==1);C(b.collect(1,2,1,40,pending)==0);C(b.collect(1,0,2,80,pending)==0);C(b.collect(0,0,2,100,pending)==0);C(b.collect(0,0,2,130,pending)==0);C(b.collect(1,0,2,150,pending)==0);C(b.collect(1,0,2,180,pending)==1);}
 printf("PASS %u distinct parameterized scenarios, %u assertions\n",scenarios,checks);
}
