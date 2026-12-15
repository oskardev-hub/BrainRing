"""Randomized radio stress for the real button loop and the real lamp receiver.

Builds the same two translation units as full_radio_runtime_test.py (production
WirelessButtons/src/main.cpp and BrainRing/src/runtime/WirelessRuntime.cpp,
SDK mocked) and replaces the deterministic link model with a seeded lossy one:
independent loss in both directions (beacons included), reply jitter and lamp
reboots. Invariants checked for every physical tap:

  * a tap is counted by the lamp at most once (no duplicate presses);
  * the lamp never keeps a button "held" after it was released;
  * with moderate loss almost every tap is delivered, and a tap that is lost is
    lost cleanly (the next tap works);
  * after a lamp reboot the button rejoins by itself and presses work again;
  * the console's "on air" mark does not blink on an ordinary lossy link.
It also prints press->lamp arrival delay (p50/p95/max), the fairness error
between two teams is at most the difference of their delays.

This is still a model: no real RF, timing jitter of the SDK or flash.
"""
from pathlib import Path
import runpy
import subprocess
import sys
import tempfile

here = Path(__file__).resolve().parent
base = runpy.run_path(str(here / 'full_radio_runtime_test.py'))
sender, source, receiver_text = base['sender'], base['source'], base['receiver_text']
common, button, runtime = base['common'], base['button'], base['runtime']


def swap(text, old, new):
    if text.count(old) != 1:
        raise SystemExit('stress fixture is stale, cannot find: ' + old[:80])
    return text.replace(old, new)


# Seeded lossy link. Unicast TX status mirrors delivery like a missing MAC ACK.
sender = swap(sender, 'bool suppressCallbacks=false,dropAcks=false;',
              'bool suppressCallbacks=false,dropAcks=false;\n'
              'uint32_t rng=12345;unsigned lossUp=0,lossDown=0,jitter=0;unsigned long upSent=0,upLost=0,downSent=0,downLost=0;\n'
              'unsigned roll(){rng=rng*1664525u+1013904223u;return (rng>>8)%100;}\n'
              'unsigned spread(){rng=rng*1664525u+1013904223u;return jitter?(rng>>8)%(jitter+1):0;}')
sender = swap(sender,
              ' if(txCallback&&!suppressCallbacks)txCallback(dest,lampPowered&&actualChannel==lampChannel?ESP_NOW_SEND_SUCCESS:ESP_NOW_SEND_FAIL);\n'
              ' if(lampPowered&&actualChannel==lampChannel&&(!dropEvery||++sendCount%dropEvery))toReceiver(senderMac,b,len);',
              ' const bool air=lampPowered&&actualChannel==lampChannel;++upSent;\n'
              ' const bool lost=air&&roll()<lossUp;if(lost)++upLost;\n'
              ' const bool broadcastDest=!memcmp(dest,"\\xff\\xff\\xff\\xff\\xff\\xff",6);\n'
              ' if(txCallback&&!suppressCallbacks)txCallback(dest,(air&&(!lost||broadcastDest))?ESP_NOW_SEND_SUCCESS:ESP_NOW_SEND_FAIL);\n'
              ' if(air&&!lost&&(!dropEvery||++sendCount%dropEvery))toReceiver(senderMac,b,len);')
sender = swap(sender, ' replies.push_back({tick+uint32_t(ackDelay),p,lampChannel});',
              ' ++downSent;if(roll()<lossDown){++downLost;return;}\n'
              ' replies.push_back({tick+uint32_t(ackDelay)+spread(),p,lampChannel});')
sender = swap(sender, 'unsigned receiverPresses();', 'void receiverReboot(uint32_t);uint32_t receiverBootId();uint32_t receiverLastDownAt();int receiverShownLinked(uint32_t);void receiverPressAge(bool);unsigned receiverPresses();')

receiver_text = swap(receiver_text,
                     ' for(int i=0;i<n;i++){if(edges[i].id==0){if(edges[i].down)++accepted;else ++ups;}}',
                     ' for(int i=0;i<n;i++){if(edges[i].id==0){if(edges[i].down){++accepted;lastDownAt=edges[i].at;}else ++ups;}}')
receiver_text = swap(receiver_text, 'unsigned accepted=0,ups=0,cancels=0;', 'unsigned accepted=0,ups=0,cancels=0;uint32_t lastDownAt=0;')
receiver_text += r'''
// A lamp power cycle: volatile radio sessions are gone, roster stays in NVS.
void receiverReboot(uint32_t now){
 clockMs=now;for(auto&s:sessions)s=Slot();for(auto&r:releaseRequired)r=false;
 bootId=bootId*2654435761u+0x9e3779b9u;if(!bootId)bootId=1;
 ready=false;lastInit=now-1000;receiverTick(now);
}
uint32_t receiverBootId(){return bootId;}
uint32_t receiverLastDownAt(){return lastDownAt;}
void receiverPressAge(bool on){pressAgeEnabled=on;}
// What the operator console shows for slot 0: 1 on air, 0 not, -1 unknown.
int receiverShownLinked(uint32_t now){ButtonHealth h[4];unsigned n=buttonHealth(h,4,now);return n?int(h[0].linked):-1;}
'''

main = r'''
#include <algorithm>
struct Stats{unsigned taps=0,delivered=0,lost=0,duplicates=0,stuck=0,rejoinMs=0,flips=0;std::vector<unsigned> latency;};
int shownBefore=-1;unsigned shownFlips=0;uint32_t nextLook=0;
void lookAtConsole(){if(int32_t(tick-nextLook)<0)return;nextLook=tick+100;int v=receiverShownLinked(tick);if(v>=0&&shownBefore>=0&&v!=shownBefore)++shownFlips;if(v>=0)shownBefore=v;}
void runFor(unsigned ms){uint32_t until=tick+ms;while(tick<until&&!sleeping){loop();lookAtConsole();}}
bool waitJoined(unsigned limit){uint32_t start=tick;while(!(joined&&receiverBootKnown&&receiverBoot==receiverBootId())&&uint32_t(tick-start)<limit&&!sleeping)loop();return joined&&receiverBoot==receiverBootId();}
// One human tap: 40..120 ms down, then a pause long enough for a person.
int tapOnce(Stats&s){
 auto before=receiverPresses();
 const uint32_t pressedAt=tick;levels[10]=0;runFor(40+roll()%80);levels[10]=1;runFor(350+roll()%250);
 int got=int(receiverPresses()-before);++s.taps;
 if(got==1){++s.delivered;s.latency.push_back(receiverLastDownAt()-pressedAt);}else if(got==0)++s.lost;else ++s.duplicates;
 if(receiverDown())++s.stuck;
 return got;
}
void report(const char*name,const Stats&s){
 auto l=s.latency;std::sort(l.begin(),l.end());auto at=[&](unsigned q){return l.empty()?0u:l[std::min<size_t>(l.size()-1,l.size()*q/100)];};
 printf("  %-34s taps=%u delivered=%u lost=%u duplicates=%u stuck=%u console-blinks=%u press->lamp ms p50=%u p95=%u max=%u up=%lu/%lu down=%lu/%lu\n",name,s.taps,s.delivered,s.lost,s.duplicates,s.stuck,s.flips,at(50),at(95),l.empty()?0u:l.back(),upLost,upSent,downLost,downSent);
 upSent=upLost=downSent=downLost=0;
}
Stats scenario(const char*name,unsigned up,unsigned down,unsigned jit,unsigned taps){
 lossUp=up;lossDown=down;jitter=jit;Stats s;shownFlips=0;
 for(unsigned i=0;i<taps;i++){if(!joined)assert(waitJoined(6000));tapOnce(s);}
 s.flips=shownFlips;lossUp=lossDown=jitter=0;runFor(800);
 report(name,s);
 assert(s.duplicates==0);
 if(up<=15&&down<=15)assert(s.flips==0); // console must not blink on an ordinary link
 assert(s.stuck==0);
 assert(!receiverDown());
 // A lost tap must never poison the next one on a clean link.
 assert(waitJoined(6000));Stats after;tapOnce(after);assert(after.delivered==1);
 return s;
}
int main(int argc,char**argv){
 setvbuf(stdout,nullptr,_IONBF,0);
 rng=argc>1?uint32_t(strtoul(argv[1],nullptr,10)):12345u;
 receiverStart(senderMac,tick);lampChannel=6;receiverChannel(6);
 assert(binding.save(bindingPrefs,lampMac,0,6,0x00ff00));usbHost=true;setup();
 runFor(1500);assert(joined&&buttonId==0);
 printf("seed=%s\n",argc>1?argv[1]:"12345");
 auto clean=scenario("clean link",0,0,0,40);assert(clean.delivered==clean.taps);
 auto light=scenario("5% loss both ways, 3 ms jitter",5,5,3,120);
 assert(light.delivered*100>=light.taps*97);
 auto busy=scenario("15% loss both ways, 8 ms jitter",15,15,8,120);
 assert(busy.delivered*100>=busy.taps*85);
 auto uplink=scenario("30% loss lamp-bound only",30,0,0,80);
 assert(uplink.delivered*100>=uplink.taps*80);
 auto storm=scenario("40% loss both ways, 15 ms jitter",40,40,15,80);
 (void)storm; // only the safety invariants are promised here
 // Lamp-gated press age: contact time survives radio retries. Debounce is
 // 2 ms on every button, so the compensated delay must be flat at about 2 ms.
 receiverPressAge(true);runFor(300);
 for(unsigned loss:{0u,15u,40u}){
  lossUp=lossDown=loss;jitter=loss?8:0;Stats s;
  for(int i=0;i<60;i++){if(!joined)assert(waitJoined(6000));tapOnce(s);}
  lossUp=lossDown=jitter=0;runFor(500);
  char name[48];snprintf(name,sizeof name,"press age on, %u%% loss",loss);report(name,s);
  assert(s.duplicates==0&&s.stuck==0&&!s.latency.empty());
  for(unsigned v:s.latency)assert(v>=1&&v<=3);
 }
 receiverPressAge(false);runFor(300);
 // Lamp reboots mid-game: the button must notice and rejoin by itself.
 for(int round=0;round<5;round++){
  receiverReboot(tick);uint32_t start=tick;
  assert(waitJoined(6000));
  unsigned ms=tick-start;printf("  lamp reboot %d: rejoined in %u ms\n",round+1,ms);assert(ms<3000);
  Stats s;for(int i=0;i<5;i++){int got=tapOnce(s);if(got!=1)printf("    tap %d after reboot: counted %d, joined=%d recover=%lu\n",i+1,got,int(joined),(unsigned long)inputRecoveryCount);}assert(s.delivered==5&&s.duplicates==0&&s.stuck==0);
 }
 // Real power cycle: the lamp is silent for 1.5 s, may come back on another
 // channel (it follows the venue router), and the button must find it alone.
 for(int round=0;round<4;round++){
  lampPowered=false;runFor(1500);assert(!joined);
  const int channel=round%2?6:11;lampChannel=channel;receiverChannel(channel);
  receiverReboot(tick);lampPowered=true;uint32_t start=tick;
  assert(waitJoined(8000));unsigned ms=tick-start;
  printf("  lamp power cycle %d (channel %d): rejoined in %u ms\n",round+1,channel,ms);assert(ms<4000);
  Stats s;for(int i=0;i<3;i++)tapOnce(s);assert(s.delivered==3&&s.duplicates==0&&s.stuck==0);
 }
 // Press held while the lamp reboots: no phantom press after rejoin.
 levels[10]=0;runFor(100);receiverReboot(tick);auto held=receiverPresses();
 assert(waitJoined(6000));runFor(800);assert(receiverPresses()==held&&!receiverDown());
 levels[10]=1;runFor(400);Stats s;tapOnce(s);assert(s.delivered==1);
 puts("PASS radio stress: no duplicate or stuck presses under loss/jitter, clean recovery, rejoin after lamp reboot");
}
'''


def check(seeds):
    with tempfile.TemporaryDirectory() as d:
        p = Path(d)
        (p / 'Arduino.h').write_text('#pragma once\n')
        (p / 'sender.cpp').write_text(sender + source + main)
        (p / 'receiver.cpp').write_text(receiver_text)
        exe = p / 'stress'
        subprocess.run(['g++', '-std=c++17', '-O1', '-I' + str(p), '-I' + str(common), '-I' + str(button),
                        '-I' + str(runtime), str(p / 'sender.cpp'), str(p / 'receiver.cpp'), '-o', str(exe)], check=True)
        for seed in seeds:
            subprocess.run([str(exe), str(seed)], check=True)


if __name__ == '__main__':
    check([int(a) for a in sys.argv[1:]] or [12345, 777, 2026])
