from pathlib import Path
import subprocess,tempfile,os
r=Path(__file__).resolve().parents[1]/'src/runtime'
s=(r/'ArtNetRuntime.cpp').read_text()
s='\n'.join(line for line in s.splitlines() if not line.startswith('#include'))
fixture=r'''
#include "ControllerCore.h"
#include "ArtNetModel.h"
#include "ArtNetDiscovery.h"
#include "ArtNetRgb.h"
#include "RadioCoordinator.h"
#include <algorithm>
using std::min;
#include <atomic>
#include <vector>
#include <string>
#include <cassert>
#include <cstdio>
struct IPAddress{uint8_t b[4];IPAddress(uint8_t a=0,uint8_t c=0,uint8_t d=0,uint8_t e=0):b{a,c,d,e}{}uint8_t operator[](int i)const{return b[i];}uint8_t&operator[](int i){return b[i];}bool operator==(const IPAddress&v)const{return !memcmp(b,v.b,4);}};
const int WL_CONNECTED=3,portMAX_DELAY=0;
struct Wifi {int state=3;int status(){return state;}IPAddress ip{192,168,1,2},mask{255,255,255,0};IPAddress localIP(){return ip;}IPAddress subnetMask(){return mask;}void macAddress(uint8_t*p){memset(p,0,6);p[0]=1;}}WiFi;
struct WiFiUDP {static std::vector<std::vector<uint8_t>> frames;static std::vector<uint8_t> incoming;static IPAddress remote,lastDestination;std::vector<uint8_t> buf;int parsePacket(){return incoming.size();}IPAddress remoteIP(){return remote;}int read(uint8_t*p,int n){int len=min(n,int(incoming.size()));memcpy(p,incoming.data(),len);incoming.clear();return len;}bool begin(int p){assert(p==6454);return true;}void stop(){}int beginPacket(IPAddress ip,int p){lastDestination=ip;assert(p==6454);buf.clear();return 1;}size_t write(const uint8_t*p,size_t n){buf.assign(p,p+n);return n;}static bool refuse;int endPacket(){if(refuse)return 0;frames.push_back(buf);return 1;}};
bool WiFiUDP::refuse=false;
std::vector<std::vector<uint8_t>> WiFiUDP::frames;
std::vector<uint8_t> WiFiUDP::incoming;IPAddress WiFiUDP::remote,WiFiUDP::lastDestination;
struct Preferences{static std::vector<uint8_t> saved;static bool fail;bool begin(const char*,bool){return true;}void end(){}size_t putBytes(const char*,uint8_t*p,size_t n){if(fail)return 0;saved.assign(p,p+n);return n;}size_t getBytesLength(const char*){return saved.size();}size_t getBytes(const char*,uint8_t*p,size_t n){if(saved.size()!=n)return 0;memcpy(p,saved.data(),n);return n;}};
std::vector<uint8_t> Preferences::saved;bool Preferences::fail=false;
namespace BrainRingRuntime {
bool routerTrafficAllowed(){return radioCoordinator().normalTraffic()&&WiFi.status()==WL_CONNECTED;}
void updateArtNet(const MiniState&,bool,uint32_t,bool=false);
struct AudioRequest{uint8_t packet[20];uint32_t epoch;};
int lock=0; void xSemaphoreTake(int,int){}void xSemaphoreGive(int){}
ControllerCore core;struct Peer{uint32_t epoch=1;bool current(uint32_t n){return n==epoch;}}blePeer;
bool connected=true,pendingAck=false,pendingReject=false;
uint16_t pendingSequence=0,rejectedSequence=0;uint32_t pendingAckEpoch=0,pendingRejectEpoch=0;
struct TX{std::vector<std::vector<uint8_t>> frames;void notify(uint8_t*p,size_t n){frames.emplace_back(p,p+n);}} transmitter;
TX*tx=&transmitter;
bool notifyOkay=true;unsigned sends=0;
bool notifyFrame(const uint8_t*p,size_t n,uint32_t epoch){
 if(!notifyOkay||!blePeer.current(epoch))return false;
 ++sends;
 transmitter.frames.emplace_back(p,p+n);return true;
}
}
namespace Lighting {
uint32_t fixtureColor(unsigned i){
 static unsigned frame=0;
 if(i==0)frame++;
 if(BrainRingRuntime::core.lamp.mode&&!BrainRingRuntime::core.lamp.on)return 0;
 return (frame%255<<16)|(uint32_t(BrainRingRuntime::core.live.phase)<<8)|i;
}
}
'''
main=r'''
using namespace BrainRingRuntime;
AudioRequest request(int cmd,int index,int seq){AudioRequest r={};r.epoch=1;r.packet[0]=0x64;r.packet[1]=4;r.packet[2]=cmd;r.packet[3]=index;r.packet[17]=seq;r.packet[18]=seq>>8;return r;}
void run(AudioRequest r){ControllerCore::checksum(r.packet);pendingAck=pendingReject=false;processArtNetRequest(r,100);}
int main(){
 initializeArtNet();assert(!artNetEnabled);
 auto r=request(1,1,1);uint8_t ip[4]={192,168,1,100};memcpy(r.packet+4,ip,4);r.packet[8]=64;r.packet[10]=44;r.packet[11]=1;run(r);assert(pendingAck&&artNetEnabled&&Preferences::saved.size()==84);
 auto saved=Preferences::saved;
 r=request(2,5,2);r.packet[4]=0;r.packet[5]=2;r.packet[6]=73;run(r);assert(pendingAck&&artConfig.channel[5]==512&&artConfig.value[5]==73);
 auto changed=Preferences::saved;run(r);assert(pendingAck&&Preferences::saved==changed); // duplicate is idempotent
 r.packet[4]=1;r.packet[17]=3;run(r);assert(pendingReject&&Preferences::saved==changed); // out of bounds
 r.packet[4]=0;r.packet[17]=3;Preferences::fail=true;run(r);assert(pendingReject&&Preferences::saved==changed&&artConfig.channel[5]==512);Preferences::fail=false;
 r=request(2,5,3);r.packet[4]=12;r.packet[6]=255;core.live.phase=3;run(r);assert(pendingReject&&Preferences::saved==changed);core.live.phase=0;
 r=request(0,5,3);run(r);assert(pendingAck);pendingAck=false;MiniState frame;updateArtNet(frame,false,200);assert(transmitter.frames.back()[2]==5&&transmitter.frames.back()[4]==2);
 r=request(3,5,4);run(r);assert(pendingAck);pendingAck=false;updateArtNet(frame,false,240);assert(WiFiUDP::frames.back()[529]==73);
 auto before=Preferences::saved;auto wrong=request(1,0,5);wrong.epoch=2;run(wrong);assert(!pendingAck&&!pendingReject&&Preferences::saved==before);
 WiFi.state=0;updateArtNet(frame,false,300);assert(!artOutput.active&&artOutput.count==0&&!artBound);r=request(3,5,5);run(r);assert(pendingReject);
 WiFi.state=3;updateArtNet(frame,false,400);assert(WiFiUDP::frames.back()[529]==0);
 auto lease=radioCoordinator().acquire(RadioCoordinator::PhoneOta);assert(lease);
 WiFi.ip=IPAddress(192,168,43,10);auto beforeOta=WiFiUDP::frames.size();
 updateArtNet(frame,false,405);assert(!artBound&&WiFiUDP::frames.size()==beforeOta);
 r=request(0,255,6);run(r);assert(pendingAck);pendingAck=false;updateArtNet(frame,false,410);
 auto status=transmitter.frames.back();assert(!status[12]&&!status[13]&&!status[14]&&!status[15]&&!status[16]);
 assert(radioCoordinator().finish(lease,true));updateArtNet(frame,false,420);assert(WiFiUDP::frames.size()==beforeOta);
 auto restore=radioCoordinator().acquire(RadioCoordinator::Router);assert(restore);WiFi.ip=IPAddress(192,168,1,2);
 assert(radioCoordinator().finish(restore));updateArtNet(frame,false,440);assert(WiFiUDP::frames.size()==beforeOta+1);core.sequenceValid=false;
  // no stale event on reconnect
 artConfig=ArtNetConfig();initializeArtNet();assert(artConfig.channel[5]==512&&artConfig.value[5]==73&&artNetEnabled);
 // Direct IP output never depends on ArtPollReply or broadcasts to the LAN.
 artConfig.discovery=false;artConfig.broadcast=false;
 auto prior=WiFiUDP::frames.size();updateArtNet(frame,false,500);
 assert(WiFiUDP::frames.size()==prior+1&&WiFiUDP::lastDestination==IPAddress(192,168,1,100));
 assert(WiFiUDP::frames.back()[9]==0x50);
 updateArtNet(frame,false,11000);assert(lastError==0&&WiFiUDP::lastDestination==IPAddress(192,168,1,100));
 // Stored legacy modes migrate to direct IP, preserving destination/pulse/count.
 for(int legacy: {1,2}) {
  ArtNetConfig old=artConfig;old.broadcast=legacy==1;old.discovery=legacy==2;old.fixtures=20;
  uint8_t savedLegacy[84];old.encode(savedLegacy);Preferences::saved.assign(savedLegacy,savedLegacy+84);
  initializeArtNet();assert(!artConfig.discovery&&artConfig.broadcast==(legacy==1)&&artConfig.fixtures==20);
 }
 artConfig.fixtures=12;
 // Actual runtime packets carry a continuous RGB effect alongside legacy events.
 core.lamp.mode=true;core.lamp.on=true;core.lamp.effect=2;core.lamp.brightness=100;
 updateArtNet(frame,true,12000);
 auto rgbPacket=WiFiUDP::frames.back();assert(!memcmp(rgbPacket.data()+34,artRgb.data,36));
 updateArtNet(frame,true,14000);
 assert(memcmp(rgbPacket.data()+34,WiFiUDP::frames.back().data()+34,36)!=0);
 core.lamp.on=false;updateArtNet(frame,true,14100);
 for(unsigned i=34;i<70;++i)assert(WiFiUDP::frames.back()[i]==0);
 // Save 100/500/50 ms and fixture counts during an active round without blanking RGB.
 core.lamp.mode=false;core.live.phase=3;artConfig=ArtNetConfig();artConfig.enabled=true;
 artConfig.discovery=false;core.sequenceValid=false;
 for(int pulse: {100,500,50}) {
  r=request(1,1,pulse+1000);memcpy(r.packet+4,artConfig.target,4);
  r.packet[8]=artConfig.universe;r.packet[9]=artConfig.universe>>8;
  r.packet[10]=pulse;r.packet[11]=pulse>>8;r.packet[12]=0;
  r.packet[13]=165;r.packet[14]=0xa5;core.sequenceValid=false;
  auto priorFrames=WiFiUDP::frames.size();run(r);
  assert(pendingAck&&!pendingReject&&artConfig.pulseMs==pulse&&artConfig.fixtures==165);
  assert(WiFiUDP::frames.size()==priorFrames); // no unsolicited blackout on timing/count save
  ArtNetConfig reboot;assert(ArtNetConfig::decode(Preferences::saved.data(),84,reboot)&&reboot.fixtures==165&&reboot.pulseMs==pulse);
 }
 core.sequenceValid=false;r.packet[13]=166;auto validSave=Preferences::saved;run(r);
 assert(pendingReject&&Preferences::saved==validSave&&artConfig.fixtures==165);
 core.sequenceValid=false;r.packet[13]=1;r.packet[10]=100;r.packet[11]=0;
 Preferences::fail=true;run(r);assert(pendingReject&&artConfig.fixtures==165);Preferences::fail=false;
 core.sequenceValid=false;run(r);assert(pendingAck&&artConfig.fixtures==1);
 core.sequenceValid=false;r.packet[8]++;run(r);assert(pendingAck&&!pendingReject&&artConfig.universe==65);
 r=request(0,254,2000);core.sequenceValid=false;run(r);pendingAck=false;
 updateArtNet(frame,false,15000);auto replyCount=transmitter.frames.back();
 assert(replyCount[2]==254&&replyCount[3]==1&&replyCount[4]==0xa5);
 // Actual packets cover 165 fixtures; shrink to one clears the retired RGB range.
 core.lamp.mode=true;core.lamp.on=true;core.lamp.effect=2;
 artConfig.fixtures=165;artConfig.channel[5]=6;
 updateArtNet(frame,true,15100);auto large=WiFiUDP::frames.back();
 assert(!memcmp(large.data()+34,artRgb.data,495));assert(large[529]==0);
 artConfig.fixtures=1;updateArtNet(frame,true,15200);auto small=WiFiUDP::frames.back();
 for(unsigned i=37;i<530;i++)assert(small[i]==0);
 // Even with a 1ms main loop, a 50ms pulse reaches high and zero frames at the original 40ms cadence.
 artOutput.clear();artConfig.pulseMs=50;artOutput.push(0,16000);
 for(unsigned time=16000;time<=16080;time++) {
  auto prior=WiFiUDP::frames.size();updateArtNet(frame,true,time);
  if(WiFiUDP::frames.size()!=prior) assert(WiFiUDP::frames.back()[18]==(time<16050?255:0));
 }
 // A pending response from an old Bluetooth epoch must not reach a new phone/session.
 r=request(0,255,2100);core.sequenceValid=false;run(r);pendingAck=false;
 auto repliesBefore=transmitter.frames.size();blePeer.epoch=2;updateArtNet(frame,true,17000);
 assert(transmitter.frames.size()==repliesBefore&&!replyPending);blePeer.epoch=1;
 // A zero third octet and destination changes must save in every quiz phase.
 for(unsigned phase=0;phase<8;phase++) {
  core.lamp.mode=false;core.live.phase=phase;core.live.team=(phase==3||phase==6)?2:0;
  core.scores[1]=17;const auto generation=core.generation;const auto token=core.live.roundToken;
  r=request(1,1,3000+phase);r.packet[4]=192;r.packet[5]=168;r.packet[6]=0;r.packet[7]=58;
  r.packet[8]=64;r.packet[10]=100;r.packet[13]=165;r.packet[14]=0xa5;
  artConfig.target[2]=1;artConfig.target[3]=100;core.sequenceValid=false;run(r);
  assert(pendingAck&&!pendingReject&&artConfig.target[2]==0&&artConfig.target[3]==58);
  assert(core.live.phase==phase&&core.scores[1]==17&&core.generation==generation&&core.live.roundToken==token);
  ArtNetConfig restored;assert(ArtNetConfig::decode(Preferences::saved.data(),84,restored));
  assert(restored.target[2]==0&&restored.target[3]==58&&restored.fixtures==165);
  pendingAck=false;updateArtNet(core.frame(18000+phase*100),false,18000+phase*100);
  assert(WiFiUDP::lastDestination[2]==0&&WiFiUDP::lastDestination[3]==58);
  r=request(0,255,3100+phase);core.sequenceValid=false;run(r);pendingAck=false;
  updateArtNet(core.frame(18050+phase*100),false,18050+phase*100);
  assert(transmitter.frames.back()[6]==0&&transmitter.frames.back()[7]==58);
 }
 r=request(1,1,4000);r.packet[4]=192;r.packet[5]=168;r.packet[6]=0;r.packet[7]=58;
 r.packet[8]=64;r.packet[10]=100;r.packet[12]=1;r.packet[13]=163;r.packet[14]=0xa5;
 core.sequenceValid=false;run(r);assert(pendingAck&&!pendingReject&&artConfig.broadcast);
 initializeArtNet();assert(artConfig.broadcast&&artConfig.fixtures==163);
 pendingAck=false;updateArtNet(core.frame(20000),false,20000);
 assert(WiFiUDP::lastDestination==IPAddress(192,168,1,255));
 WiFi.ip=IPAddress(192,168,0,208);updateArtNet(core.frame(20100),false,20100);
 assert(WiFiUDP::lastDestination==IPAddress(192,168,0,255));
 r.packet[12]=0;core.sequenceValid=false;run(r);assert(pendingAck&&!pendingReject&&!artConfig.broadcast);
 pendingAck=false;updateArtNet(core.frame(20200),false,20200);
 assert(WiFiUDP::lastDestination==IPAddress(192,168,0,58));
 // A real quiz transition bypasses the periodic frame deadline.
 artConfig=ArtNetConfig();artConfig.enabled=true;artConfig.fixtures=20;artObserver=ArtNetObserver();artOutput.clear();
 core=ControllerCore();core.lamp.mode=false;core.live.pin=10;core.live.count=40;
 updateArtNet(core.frame(30000),false,30000);
 auto transmitted=WiFiUDP::frames.size();core.button(false,30001);
 updateArtNet(core.frame(30001),false,30001);
 assert(WiFiUDP::frames.size()==transmitted+1&&WiFiUDP::frames.back()[19]==255);
 auto openedRgb=WiFiUDP::frames.back();transmitted=WiFiUDP::frames.size();core.press(0,30002);
 updateArtNet(core.frame(30002),false,30002);
 assert(WiFiUDP::frames.size()==transmitted+1);
 assert(memcmp(openedRgb.data()+34,WiFiUDP::frames.back().data()+34,60)!=0);
 // Ordinary animation traffic stays bounded; no 1ms UDP busy loop.
 transmitted=WiFiUDP::frames.size();for(unsigned t=30003;t<30027;t++)updateArtNet(core.frame(t),false,t);
 assert(WiFiUDP::frames.size()==transmitted);
 updateArtNet(core.frame(30027),false,30027);assert(WiFiUDP::frames.size()==transmitted+1);
 // Short event edges and a repeated mapped channel appear in actual outgoing datagrams.
 artObserver=ArtNetObserver();artOutput.clear();artConfig.pulseMs=50;
 artNetEvent(0,31000);transmitted=WiFiUDP::frames.size();
 updateArtNet(core.frame(31000),false,31000);assert(WiFiUDP::frames.back()[18]==255);
 bool zeroSeen=false,repeatSeen=false;
 for(unsigned t=31001;t<=31150;t++){
  if(t==31051)artNetEvent(0,t);
  auto beforeFrame=WiFiUDP::frames.size();updateArtNet(core.frame(t),false,t);
  if(beforeFrame!=WiFiUDP::frames.size()){
   auto level=WiFiUDP::frames.back()[18];if(t>=31050&&!level)zeroSeen=true;
   if(t>31051&&level){assert(zeroSeen);repeatSeen=true;}
  }
 }
 assert(zeroSeen&&repeatSeen);
 // A local UDP failure longer than a 50ms pulse does not consume the pulse.
 artObserver=ArtNetObserver();artOutput.clear();artConfig.pulseMs=50;
 WiFiUDP::refuse=true;auto beforeFailure=WiFiUDP::frames.size();
 artNetEvent(0,32000);updateArtNet(frame,false,32000);
 updateArtNet(frame,false,32025);updateArtNet(frame,false,32050);
 assert(WiFiUDP::frames.size()==beforeFailure&&lastError==2);
 WiFiUDP::refuse=false;updateArtNet(frame,false,32075);
 assert(WiFiUDP::frames.back()[18]==255);
 updateArtNet(frame,false,32100);assert(WiFiUDP::frames.back()[18]==255);
 updateArtNet(frame,false,32125);assert(WiFiUDP::frames.back()[18]==0);
 // Expiry applies to each queued cue. A new cue can still reach the first recovered frame.
 WiFiUDP::refuse=true;artNetEvent(0,32200);updateArtNet(frame,false,32200);
 artNetEvent(1,33175);updateArtNet(frame,false,33175);
 WiFiUDP::refuse=false;updateArtNet(frame,false,33200);
 assert(WiFiUDP::frames.back()[18]==0&&WiFiUDP::frames.back()[19]==255);
 assert(artOutput.dropped==1);
 puts("PASS local UDP recovery: short pulse replayed at full duration; stale cues discarded individually");
 // A held event must be cleared at OTA entry while the configured RGB route stays alive.
 artOutput.clear();artConfig.hold[0]=1;
 artNetEvent(0,34000);updateArtNet(frame,true,34000);
 assert(WiFiUDP::frames.back()[18]==255);
 updateArtNet(frame,true,34001,true);
 assert(!artOutput.active&&WiFiUDP::frames.back()[18]==0);
 assert(WiFiUDP::frames.back()[34]!=0);
 updateArtNet(frame,true,35000,true);
 assert(WiFiUDP::frames.back()[18]==0);
 puts("PASS maintenance clears held Art-Net cue and preserves RGB output");
 // 12 RGB fixtures occupy 17..52. Increasing to 13 would cover a saved
 // event on 53 and previously blanked *all* RGB despite a successful ACK.
 auto global=[&](int count){auto a=request(1,1,5000);memcpy(a.packet+4,artConfig.target,4);
   a.packet[8]=64;a.packet[10]=100;a.packet[13]=count;a.packet[14]=0xa5;
   core.sequenceValid=false;run(a);};
 auto map=[&](int row,int channel){auto a=request(2,row,5000);a.packet[4]=channel;a.packet[5]=channel>>8;
   a.packet[6]=255;core.sequenceValid=false;run(a);};
 core.lamp.mode=false;core.live.phase=0;artConfig=ArtNetConfig();artConfig.enabled=true;
 map(0,53);assert(pendingAck&&!pendingReject);
 const auto good=Preferences::saved;
 global(13);assert(pendingReject&&!pendingAck&&Preferences::saved==good&&artConfig.fixtures==12);
 updateArtNet(frame,false,35500);assert(lastError==0&&WiFiUDP::frames.back()[34]!=0);
 map(1,52);assert(pendingReject&&Preferences::saved==good); // inclusive last RGB slot
 map(0,512);assert(pendingAck);global(165);assert(pendingAck&&artConfig.fixtures==165);
 // An existing collision still loads and can be repaired a row at a time.
 // Unrelated routing changes work; moving a clash to a new RGB channel does not.
 ArtNetConfig oldMap=artConfig;oldMap.channel[0]=17;oldMap.channel[1]=18;
 uint8_t legacyMap[ArtNetConfig::SIZE];oldMap.encode(legacyMap);
 Preferences::saved.assign(legacyMap,legacyMap+sizeof legacyMap);initializeArtNet();
 assert(artConfig.channel[0]==17&&artConfig.channel[1]==18);
 global(165);assert(pendingAck);
 map(1,19);assert(pendingReject&&artConfig.channel[1]==18);
 map(0,512);assert(pendingAck);map(1,0);assert(pendingAck);
 initializeArtNet();assert(artConfig.channel[0]==512&&artConfig.channel[1]==0&&ArtNetRgb::compatible(artConfig));
 puts("PASS incompatible fixture expansion rejected before flash, live RGB retained, legacy conflicts repairable");
 // Every supported team has the same four cyclic cues as the Android sound
 // and Art-Net event selectors. Assert the production UDP output, not just IDs.
 core=ControllerCore();assert(core.resizeTeams(32));core.live.pin=10;core.live.count=40;
 artConfig=ArtNetConfig();artConfig.enabled=true;artConfig.pulseMs=50;
 artObserver=ArtNetObserver();artOutput.clear();
 for(unsigned team=0;team<32;++team){
  const unsigned t=40000+team*500;
  core.reading(false,t,true);updateArtNet(core.frame(t),false,t);
  assert(core.button(false,t+70)>=0);updateArtNet(core.frame(t+70),false,t+70);
  assert(core.press(team,t+140)==1);updateArtNet(core.frame(t+140),false,t+140);
  assert(core.live.team==team+1 && WiFiUDP::frames.back()[18+2+team%4]==255);
  uint8_t renamed[20]={0x4e,4,uint8_t(team),0,1,uint8_t('A'+team%26)};
  renamed[17]=team+1;ControllerCore::checksum(renamed);
  assert(core.accept(renamed,20,t+150));const auto beforeRename=WiFiUDP::frames.size();
  updateArtNet(core.frame(t+150),false,t+150);
  assert(WiFiUDP::frames.size()==beforeRename&&artOutput.count==0);
 }
 puts("PASS all32 teams emit their configured cyclic winner cue on actual Art-Net datagrams");
 puts("PASS production low-latency output: immediate open/team RGB on 1ms-separated transitions, bounded 40Hz animation, short/repeated pulses visible on UDP");
 puts("PASS broadcast saved across reload, subnet-derived destination, and switch back to direct 192.168.0.58");
 puts("PASS destination 192.168.0.58: save/readback/reboot and actual UDP target in all 8 game phases, scores/token preserved");
 puts("PASS live 100/500/50ms saves, 1..165 count persistence/readback, invalid/storage failure rollback, live routing update, max/shrink UDP frames and short pulse on wire");
 puts("PASS production runtime: persistent legacy configuration and UDP events, direct IP/legacy migration/offline guards, continuous animated RGB packets and lamp blackout");
}
'''
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)/'test.cpp';p.write_text(fixture+s+main);exe=Path(tmp)/'test'
 compiler=os.environ.get('CXX','g++')
 if Path(compiler).name.lower() in ('cl','cl.exe'):
  exe=exe.with_suffix('.exe')
  command=[compiler,'/nologo','/EHsc','/std:c++14','/I'+str(r),str(p),'/Fe:'+str(exe),'/Fo:'+str(Path(tmp)/'test.obj')]
 else:
  command=[compiler,'-std=c++11','-I',str(r),str(p),'-o',str(exe)]
 subprocess.run(command,check=True);subprocess.run([str(exe)],check=True)
