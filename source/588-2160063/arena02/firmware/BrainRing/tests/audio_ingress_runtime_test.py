"""Exercise legacy mode admission through the production audio BLE handler."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
source = (runtime / "AudioRuntime.cpp").read_text()
handler = source[source.index("void processAudio("):source.index("static AudioHttpResponse")]
fixture = r'''
#include "ControllerCore.h"
#include "ArenaTournament.h"
#include "CommandIngress.h"
#include "StartupGate.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
using AudioRequest=CommandIngress::Frame;
ControllerCore core;
Arena::Game arena;
BlePeer blePeer;
StartupGate startup;
constexpr int lock=0,portMAX_DELAY=0;
void xSemaphoreTake(int,int){} void xSemaphoreGive(int){}
bool pendingAck=false,pendingReject=false,audioConfigPending=false,lampCommandPending=false;
uint16_t pendingSequence=0,rejectedSequence=0;
uint32_t pendingAckEpoch=0,pendingRejectEpoch=0,audioConfigEpoch=0;
uint8_t audioConfig[20]={},requestedLampPower=0,requestedLampBrightness=0;
unsigned quizEntries=0;
bool scenarioRunning=false;
bool scenarioActiveLocked(){return scenarioRunning;}
struct Flash {size_t total=512*1024,used=0;size_t totalBytes(){return total;}size_t usedBytes(){return used;}} LittleFS;
bool operatorArenaActive(){return Arena::active(arena);}
void enterQuiz(uint32_t now){++quizEntries;core.beginQuiz(now);}
void processWirelessRequest(const AudioRequest&,uint32_t){}
void processWifiRequest(const AudioRequest&,uint32_t){}
void processArtNetRequest(const AudioRequest&,uint32_t){}
namespace BrDiag { const int CommandResult=0; }
template<class... T> void quizDiag(T...){}
namespace SoundAudio {
bool permitted=true,enabled=true;uint8_t pin=5;unsigned outputs=0;
bool output(bool,uint8_t){++outputs;return true;}
bool accept(const uint8_t*,uint32_t){return true;}
void config(uint8_t *p){memset(p,0,20);p[0]=0x61;p[1]=4;}
}
'''
cases = r'''
int main(){
 blePeer.connect(1);
 uint16_t next=0;
 auto request=[&](uint8_t mode){
  AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x62;r.packet[1]=4;
  r.packet[2]=mode;r.packet[3]=0xa5;++next;
  r.packet[17]=next;r.packet[18]=next>>8;ControllerCore::checksum(r.packet);return r;
 };
 auto send=[&](const AudioRequest&r){
  pendingAck=pendingReject=audioConfigPending=false;processAudio(r,8000);
 };
 for(const auto stage:{Arena::Setup,Arena::Board,Arena::Live,Arena::Written,Arena::Done,
                       Arena::Stakes,Arena::Bidding,Arena::Writing,Arena::Reveal,Arena::Final}){
  arena.stage=stage;core.live.phase=stage==Arena::Final?7:0;core.lamp.mode=false;
  core.scores[1]=250;core.attempts[1]=1;
  const auto generation=core.generation;
  for(uint8_t mode:{1,2}){
   send(request(mode));
   assert(pendingReject&&!pendingAck&&!core.lamp.mode&&arena.stage==stage);
   assert(core.scores[1]==250&&core.attempts[1]==1&&core.generation==generation);
   assert(quizEntries==0&&SoundAudio::outputs==0&&!lampCommandPending);
  }
  send(request(0));assert(pendingAck&&!pendingReject&&audioConfigPending);
 }
 // Classic retains the old explicit mode commands, including duplicate ACKs.
 arena.stage=Arena::Off;core.live.phase=0;
 auto lamp=request(2);send(lamp);assert(pendingAck&&core.lamp.mode&&lampCommandPending);
 const auto outputCount=SoundAudio::outputs;send(lamp);assert(pendingAck&&SoundAudio::outputs==outputCount);
 send(request(1));assert(pendingAck&&!core.lamp.mode&&quizEntries==1&&core.scores[1]==250);
 assert(core.button(false,9000)>=0&&core.press(0,9100)==1);
 for(uint8_t mode:{1,2}){send(request(mode));assert(pendingReject&&core.live.phase==3&&quizEntries==1);}
 send(request(0));assert(pendingAck&&core.live.phase==3);
 auto stale=request(0);stale.epoch++;send(stale);assert(!pendingAck&&!pendingReject);
 auto corrupt=request(0);corrupt.packet[19]^=1;send(corrupt);assert(pendingReject&&!pendingAck);
 // A new clip during a scenario may not take the room of its checkpoints.
 core.reading(false,9500,true);
 auto clip=[&]{auto r=request(1);r.packet[0]=0x60;r.packet[3]=0;r.packet[4]=0;r.packet[5]=0x40;ControllerCore::checksum(r.packet);return r;};
 LittleFS.used=LittleFS.total-60*1024;
 send(clip());assert(pendingAck&&!pendingReject);
 scenarioRunning=true;send(clip());assert(pendingReject&&!pendingAck);
 LittleFS.used=LittleFS.total-80*1024;send(clip());assert(pendingAck&&!pendingReject);
 puts("PASS production audio ingress: Arena mode ownership, all stages, read-only query, Classic modes, active-answer rejection, retry and session boundaries");
}
'''
with tempfile.TemporaryDirectory() as directory:
    src = Path(directory) / "audio_ingress.cpp"
    exe = Path(directory) / "audio_ingress"
    src.write_text(fixture + handler + cases)
    subprocess.run(["g++", "-std=c++11", "-I" + str(runtime), str(src), "-o", str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
