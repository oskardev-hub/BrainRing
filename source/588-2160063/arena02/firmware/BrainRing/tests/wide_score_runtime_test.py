"""Check the production BLE team serializer and periodic score hydration."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
teams = (runtime / "TeamRuntime.cpp").read_text().replace('#include "RuntimeContext.h"', '')
loop = (runtime / "RuntimeLoop.cpp").read_text()
periodic = loop[loop.index("  static uint32_t lastStatus ="):loop.index("  static uint8_t lastGate =")]
fixture = r'''
#include "ControllerCore.h"
#include <cassert>
#include <array>
#include <vector>
namespace BrainRingRuntime {
ControllerCore core;
constexpr int lock=0,portMAX_DELAY=0;
void xSemaphoreTake(int,int) {}
void xSemaphoreGive(int) {}
bool connected=true,statusSubscribed=true,pendingAck=false;
int txStorage;int *tx=&txStorage;
struct Peer { uint32_t epoch=1; } blePeer;
std::vector<std::array<uint8_t,20>> frames;
bool reconnectOnNotify=false;
bool notifyFrame(const uint8_t *p,size_t n,uint32_t epoch=UINT32_MAX) {
  assert(n==20);
  // Same native handle, different BLE epoch after releasing the core lock.
  if(reconnectOnNotify){++blePeer.epoch;reconnectOnNotify=false;}
  if(epoch!=UINT32_MAX&&epoch!=blePeer.epoch)return false;
  std::array<uint8_t,20> frame;memcpy(frame.data(),p,n);frames.push_back(frame);return true;
}
bool managedLocalWifi() { return false; }
bool managedButtonWifi() { return false; }
uint8_t ownerFlags=0x80;
uint8_t scenarioTeamFlagsLocked(){return ownerFlags;}
uint8_t cachedSnapshot[20]={0x54};
}
''' + teams + r'''
using namespace BrainRingRuntime;
void renameTeam(unsigned team,const char *name) {
  const unsigned length=strlen(name);
  for(unsigned at=0;at<length;at+=12) {
    uint8_t packet[20]={0x4e,4,uint8_t(team),uint8_t(at),uint8_t(length)};
    const unsigned take=length-at>12?12:length-at;memcpy(packet+5,name+at,take);
    uint16_t sequence=core.sequenceValid?uint16_t(core.lastSequence+1):1;
    packet[17]=sequence;packet[18]=sequence>>8;ControllerCore::checksum(packet);
    assert(core.accept(packet,20,3000));
  }
  core.dirty=false; // The production stream waits for durable SettingsRuntime.
}
void tick(uint32_t now) {
''' + periodic + r'''
}
int main() {
  assert(core.resizeTeams(12));core.dirty=false;core.remoteEnabled=true;
  for(unsigned i=0;i<12;++i){strcpy(core.teamNames[i],"X");core.scores[i]=163200+i;}
  core.scores[7]=ControllerCore::ScoreMin;
  for(uint32_t now=100;now<=2400;now+=100)teamRuntime(now);
  unsigned seen=0;
  for(const auto &f:frames)if(f[0]==0x70) {
    const unsigned team=f[2];assert(team<12 && f[18]==1);
    assert(ScoreJournal::get(f.data()+14,4)==uint32_t(core.scores[team]));
    assert(ScoreJournal::get(f.data()+7,2)==uint16_t(ControllerCore::legacyScore(core.scores[team])));
    uint8_t checksum=0;for(auto v:f)checksum^=v;assert(!checksum);seen|=1u<<team;
  }
  assert(seen==0xfff);frames.clear();
  // A web/BLE rename after initial hydration must refresh the same connection.
  renameTeam(7,"New team seven");
  for(uint32_t now=2500;now<=5000;now+=100)teamRuntime(now);
  bool renamed=false;
  for(const auto &f:frames)if(f[0]==0x71&&f[2]==7&&f[3]==0) {
    assert(f[4]==14&&!memcmp(f.data()+5,"New team sev",12));renamed=true;
  }
  assert(renamed);frames.clear();
  // If a name changes mid-transfer, restart offset zero with the new name.
  renameTeam(7,"abcdefghijklmnopqrstuvwx");requestTeamInfo(7);
  uint32_t now=5100;
  for(;now<10000;now+=100) {
    teamRuntime(now);
    if(!frames.empty()&&frames.back()[0]==0x71&&frames.back()[2]==7&&frames.back()[3]==0)break;
  }
  assert(now<10000);renameTeam(7,"ZYXWVUTSRQPONMLKJIHGFEDC");frames.clear();
  teamRuntime(now+100);
  assert(frames.size()==1&&frames[0][0]==0x71&&frames[0][3]==0&&!memcmp(frames[0].data()+5,"ZYXWVUTSRQPO",12));
  teamRuntime(now+200);
  assert(frames.size()==2&&frames[1][3]==12&&!memcmp(frames[1].data()+5,"NMLKJIHGFEDC",12));
  frames.clear();
  tick(1);assert(frames.size()==2 && frames[0][0]==0x54 && frames[1][0]==0x73);
  assert(ScoreJournal::get(frames[1].data()+2,4)==163200);
  core.scores[0]=1408000;tick(100);assert(frames.size()==2);
  tick(501);assert(frames.size()==4 && ScoreJournal::get(frames[3].data()+2,4)==1408000);
  ++blePeer.epoch;tick(502);assert(frames.size()==6);
  statusSubscribed=false;tick(503);assert(frames.size()==6);
  statusSubscribed=true;tick(504);assert(frames.size()==8);
  // A scenario owns its eligibility, even if Classic would admit a team.
  // Alternate the two channels a phone receives on the same connection.
  core.live.phase=4;core.live.scene=5;core.live.mask=0;ownerFlags=0xf0;
  assert(core.eligible(0));frames.clear();
  for(uint32_t at=12000;at<17000;at+=100)teamRuntime(at);
  unsigned pausedTeams=0;
  for(const auto &f:frames)if(f[0]==0x70){
    uint8_t snapshot[20];core.snapshot(snapshot,12000);
    assert(f[13]==4&&snapshot[2]==4&&snapshot[5]==0);
    assert(!(f[4]&2)&&"a paused roster must not re-enable teams between snapshots");
    assert((f[4]&0xf0)==0xf0);pausedTeams|=1u<<f[2];
  }
  assert(pausedTeams==0xfff);
  core.live.phase=2;core.live.mask=1u<<11;ownerFlags=0x90;frames.clear();
  for(uint32_t at=17000;at<20000;at+=100)teamRuntime(at);
  unsigned resumed=0;
  for(const auto &f:frames)if(f[0]==0x70){
    assert((f[4]&0xf0)==0x90);
    if(f[4]&2)resumed|=1u<<f[2];
  }
  assert(resumed==1u<<11);
  for(uint8_t flags : {0x80,0xa0}){
    ownerFlags=flags;core.live.mask=0;frames.clear();
    for(uint32_t at=20000+(flags-128)*100;at<22800+(flags-128)*100;at+=100)teamRuntime(at);
    unsigned confirmed=0;
    for(const auto &f:frames)if(f[0]==0x70){
      assert((f[4]&0xf0)==flags&&bool(f[4]&2)==core.eligible(f[2]));confirmed|=1u<<f[2];
    }
    assert(confirmed==0xfff);
  }
  // A parked invalid checkpoint may announce recovery, but regular dirty
  // scores and outstanding ACKs must not escape before their save.
  frames.clear();core.dirty=true;core.live.phase=7;
  for(uint8_t flags : {0x80,0x90,0xa0,0xb0,0xf0}){
    ownerFlags=flags;teamRuntime(30000);assert(frames.empty());
  }
  ownerFlags=0xc0;pendingAck=true;teamRuntime(30100);assert(frames.empty());
  pendingAck=false;core.live.phase=4;teamRuntime(30200);assert(frames.empty());
  core.live.phase=7;teamRuntime(30300);assert(frames.size()==1);
  assert(core.resizeTeams(32));core.dirty=false;frames.clear();
  core.live.phase=2;core.live.mask=uint32_t(1)<<31;ownerFlags=0x90;
  for(uint32_t at=30400;at<50000;at+=100)teamRuntime(at);
  uint32_t full=0,allowed=0;
  for(const auto &f:frames)if(f[0]==0x70){
    assert(f[2]<32&&f[3]==32&&(f[4]&0xf0)==0x90);
    full|=uint32_t(1)<<f[2];if(f[4]&2)allowed|=uint32_t(1)<<f[2];
  }
  assert(full==UINT32_MAX&&allowed==(uint32_t(1)<<31));
  invalidateTeamNames();frames.clear();
  teamRuntime(51000);assert(frames.size()==1&&frames[0][0]==0x70);
  reconnectOnNotify=true;teamRuntime(51100);
  assert(!reconnectOnNotify&&frames.size()==1&&"old name chunk reached a new subscriber");
  teamRuntime(51200);assert(frames.size()==2&&frames.back()[0]==0x70);
  teamRuntime(51300);assert(frames.size()==3&&frames.back()[0]==0x71&&frames.back()[3]==0);
  reconnectOnNotify=true;teamRuntime(51400);
  assert(!reconnectOnNotify&&frames.size()==3&&"old roster row reached a new subscriber");
  puts("PASS team/name notifications stay scoped across reconnect between serialization and enqueue");
  puts("PASS production BLE ownership: technical pause, blocked checkpoint, 12/32-team masks, Classic and Arena tournament");
  puts("PASS production BLE wide scores: 12 team frames, exact signed range, subscribe/reconnect hydration and repeated recovery");
  puts("PASS production team names: rename refresh on existing connection and coherent restart during chunk transfer");
}
'''
with tempfile.TemporaryDirectory() as directory:
    source = Path(directory) / "wide_score.cpp"
    binary = Path(directory) / "wide_score"
    source.write_text(fixture)
    subprocess.run(["g++", "-std=c++11", "-O1", "-fsanitize=undefined", "-I" + str(runtime),
                    str(source), "-o", str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
