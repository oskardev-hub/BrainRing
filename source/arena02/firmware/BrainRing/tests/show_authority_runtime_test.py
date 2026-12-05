"""Exercise actual boot adapter and NVS record against a deterministic NVS port."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / 'src/runtime'
source = (runtime / 'ShowAuthorityRuntime.cpp').read_text()
# The embedded source is compiled unchanged except for the platform includes.
source = '\n'.join(line for line in source.splitlines()
                   if not line.startswith('#include'))
reset_source = (runtime / 'RuntimeState.cpp').read_text()
reset_source = reset_source[reset_source.index('void resetAutonomousAfterShow('):reset_source.index('void enterQuiz(')]
reset_source = reset_source.replace('void resetAutonomousAfterShow(', 'void resetAutonomousAfterShowImpl(', 1)

nvs = r'''
#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <vector>
#include <cassert>
using esp_err_t=int;
using nvs_handle_t=int;
constexpr int ESP_OK=0, ESP_ERR_NVS_NOT_FOUND=1, ESP_ERR_NVS_INVALID_LENGTH=2,
    ESP_ERR_NVS_TYPE_MISMATCH=3, ESP_ERR_NVS_NOT_INITIALIZED=4, ESP_FAIL=5;
constexpr int NVS_READONLY=0,NVS_READWRITE=1;
namespace FakeNvs {
std::vector<uint8_t> durable,pending;
bool exists=false,keyExists=false;
esp_err_t openError=0,readError=0,setError=0;
enum Failure { None, BeforeCommit, AfterCommit } failure=None;
unsigned handles=0,commits=0;
void clear(){
 durable.clear();pending.clear();exists=keyExists=false;
 openError=readError=setError=0;failure=None;handles=commits=0;
}
}
inline esp_err_t nvs_open(const char* ns,int mode,nvs_handle_t*h){
 using namespace FakeNvs;assert(!strcmp(ns,"brshowlease"));
 if(openError)return openError;
 if(!exists&&mode==NVS_READONLY)return ESP_ERR_NVS_NOT_FOUND;
 if(mode==NVS_READWRITE)exists=true;
 *h=1;++handles;return ESP_OK;
}
inline void nvs_close(nvs_handle_t){
 using namespace FakeNvs;assert(handles);--handles;pending.clear();
}
inline esp_err_t nvs_get_blob(nvs_handle_t,const char* key,void* bytes,size_t*n){
 using namespace FakeNvs;assert(!strcmp(key,"lease1"));
 if(readError)return readError;
 if(!keyExists)return ESP_ERR_NVS_NOT_FOUND;
 if(*n<durable.size())return ESP_ERR_NVS_INVALID_LENGTH;
 *n=durable.size();if(*n)memcpy(bytes,durable.data(),*n);return ESP_OK;
}
inline esp_err_t nvs_set_blob(nvs_handle_t,const char*key,const void*bytes,size_t n){
 using namespace FakeNvs;assert(!strcmp(key,"lease1"));
 if(setError)return setError;
 auto p=static_cast<const uint8_t*>(bytes);pending.assign(p,p+n);return ESP_OK;
}
inline esp_err_t nvs_commit(nvs_handle_t){
 using namespace FakeNvs;++commits;
 if(failure==BeforeCommit)return ESP_FAIL;
 durable=pending;keyExists=true;return failure==AfterCommit?ESP_FAIL:ESP_OK;
}
'''
stub = r'''
#include "ManagedLeaseNvs.h"
#include "ManagedWire.h"
#include "ShowRecoveryGesture.h"
#include "SettingsWork.h"
#include "ControllerCore.h"
#include "ModeGate.h"
#include "AuthorityGate.h"
#include <atomic>
#include <cstdio>
uint64_t nextBoot=0xf123456789abcdefULL;
void esp_fill_random(void* out,size_t n){assert(n==8);memcpy(out,&nextBoot,n);}
void quizLog(const char*,...){}
namespace BrainRingRuntime {
int lock=1;constexpr int portMAX_DELAY=0;bool locked=false,connected=false,desktop=false,maintenance=false,workerAvailable=true,submitOk=true;
uint32_t queuedTicket=0;unsigned autonomousResets=0;
void xSemaphoreTake(int,int){assert(!locked);locked=true;}
void xSemaphoreGive(int){assert(locked);locked=false;}
bool desktopActive(){return desktop;}
bool suiteActive(){return maintenance;}
bool showLeaseWorkerAvailable(){return workerAvailable;}
bool scheduleShowLeaseWork(uint32_t ticket){assert(locked);if(!submitOk)return false;assert(!queuedTicket);queuedTicket=ticket;return true;}
ControllerCore core;
ModeGate modeGate;
std::atomic<uint32_t> inputPulses{0};
bool lampCommandPending=false,pendingAck=false,pendingReject=false;
int commandQueue=1,eventQueue=2;unsigned queueResets=0;
void xQueueReset(int queue){assert(queue==1||queue==2);++queueResets;}
void resetAutonomousAfterShowImpl(uint32_t);
void resetAutonomousAfterShow(uint32_t now){assert(locked);resetAutonomousAfterShowImpl(now);++autonomousResets;}
}

'''
main = r'''
using namespace ManagedLease;
using namespace BrainRingRuntime;
using namespace FakeNvs;
static void expect(State expected) {
 assert(showAuthorityState()==uint8_t(expected));
 assert(showAuthorityBlocksLegacy()==(expected!=State::Autonomous));
 assert(handles==0);
 uint8_t raw[ManagedWire::LeaseStatusSize];ManagedWire::LeaseStatus decoded;
 if(showControllerBoot()){
  assert(encodeShowAuthorityStatus(raw,sizeof(raw))&&ManagedWire::LeaseStatus::decode(raw,sizeof(raw),decoded));
  assert(decoded.boot==showControllerBoot()&&decoded.state==expected);
  if(expected==State::StorageFault)assert(!decoded.id.master&&!decoded.id.epoch);
 }else assert(!encodeShowAuthorityStatus(raw,sizeof(raw)));
 assert(AuthorityGate::bleCoreMutation(false,false,showAuthorityBlocksLegacy())
        ==(expected==State::Autonomous));
}
template<class B> static Result apply(Authority<B>& a,const Request& r,const Admission& f){
 auto result=a.begin(r,f);
 if(result!=Result::Pending)return result;
 assert(a.state()==State::CommitPending&&a.blocksLegacy()&&!a.permitsManagedInput());
 const auto ticket=a.ticket();assert(a.finish(ticket)==Result::Pending);
 assert(a.runCommit(ticket));
 return a.finish(ticket);
}

static uint32_t clockMs=0;
static void samples(unsigned count,bool boot=false){
 for(unsigned i=0;i<count;i++){clockMs+=20;serviceShowRecovery(clockMs,boot);}
}
static void gesture(){
 samples(5);samples(252,true);assert(showRecoveryConfirmed());
 samples(6);assert(showRecoveryConfirmed());
 samples(102,true);samples(6);assert(!showRecoveryConfirmed());
}
static void actualRecovery(){
 nextBoot=333;FakeNvs::clear();ManagedLeaseNvs disk;
 Authority<ManagedLeaseNvs> provision(disk);provision.boot(111);
 Request req;req.boot=111;req.nextMaster=0x9911;Admission allowed;
 allowed.authenticated=allowed.idle=allowed.localConsent=true;
 assert(apply(provision,req,allowed)==Result::Applied);
 initializeShowAuthority();expect(State::LinkHold);
 // Held at startup is not consent. One contact or a broken hold is not consent.
 samples(350,true);samples(8);expect(State::LinkHold);
 samples(180,true);samples(8);expect(State::LinkHold);
 samples(252,true);samples(6);assert(showRecoveryConfirmed());samples(800);expect(State::LinkHold);
 samples(5);samples(100,true);connected=true;samples(200,true);
 connected=false;samples(5,true);samples(8);expect(State::LinkHold);
 maintenance=true;samples(10);samples(300,true);samples(8);maintenance=false;
 assert(!queuedTicket&&commits==1&&autonomousResets==0);
 // Populate the actual legacy core with a prior game. Commit must not inherit it.
 core.lamp.mode=false;core.question=7;core.scores[0]=55;core.live.phase=3;core.live.team=2;
 core.attempts[0]=2;core.queue[0]=3;core.queueCount=1;
 core.falseStartSeenMask=core.falseStartBlockedMask=1;core.remoteEnabled=true;
 core.sequenceValid=true;core.cueActive=true;core.nameReceived[0]=2;core.profilePending[0]=true;
 core.colors[0]=0x123456;core.answerSeconds=42;
 lampCommandPending=pendingAck=pendingReject=true;inputPulses.store(0xff);
 // Scheduler rejection is not permission to unlock.
 submitOk=false;gesture();expect(State::LinkHold);assert(!queuedTicket&&!showLeaseWorkBusy());
 submitOk=true;gesture();expect(State::CommitPending);assert(showLeaseWorkBusy()&&queuedTicket&&commits==1);
 const uint32_t ticket=queuedTicket;queuedTicket=0;
 samples(30);expect(State::CommitPending);assert(!autonomousResets&&core.question==7&&core.scores[0]==55);
 runShowLeaseWork(ticket+1);samples(2);expect(State::CommitPending);
 runShowLeaseWork(ticket);assert(commits==2);
 // Even after flash succeeds, legacy is fenced until loop finalization.
 expect(State::CommitPending);assert(!autonomousResets&&core.question==7&&core.scores[0]==55);
 samples(1);expect(State::Autonomous);assert(autonomousResets==1&&!showLeaseWorkBusy());
 assert(core.question==1&&core.scores[0]==0&&core.live.phase==0&&core.live.team==0&&core.lamp.mode);
 assert(!core.queueCount&&!core.attempts[0]&&!core.falseStartSeenMask&&!core.falseStartBlockedMask);
 assert(!core.remoteEnabled&&!core.sequenceValid&&!core.cueActive&&!core.nameReceived[0]&&!core.profilePending[0]);
 assert(core.colors[0]==0x123456&&core.answerSeconds==42);
 assert(!lampCommandPending&&!pendingAck&&!pendingReject&&!inputPulses.load()&&queueResets==2&&modeGate.consume);

 samples(300,true);samples(8);assert(commits==2&&autonomousResets==1);
 nextBoot=334;initializeShowAuthority();expect(State::Autonomous);
 ManagedWire::LeaseStatus status;uint8_t raw[ManagedWire::LeaseStatusSize];
 assert(encodeShowAuthorityStatus(raw,sizeof(raw))&&ManagedWire::LeaseStatus::decode(raw,sizeof(raw),status));
 assert(status.id.epoch==2&&status.id.master==0);
 // Fresh lease, post-commit error must not allow legacy during this boot.
 provision.boot(222);req.boot=222;req.expected=provision.identity();req.nextMaster=0x7722;
 assert(apply(provision,req,allowed)==Result::Applied);
 initializeShowAuthority();gesture();expect(State::CommitPending);
 failure=AfterCommit;const auto uncertain=queuedTicket;queuedTicket=0;runShowLeaseWork(uncertain);
 samples(1);expect(State::StorageFault);assert(autonomousResets==1&&!showLeaseWorkBusy());
 failure=None;samples(5);samples(300,true);samples(8);expect(State::StorageFault);
 assert(!queuedTicket);
 nextBoot=335;initializeShowAuthority();expect(State::Autonomous);
 puts("PASS production local recovery: two independent local holds/releases, OTA/peer exclusion, rejected scheduling, exact worker ticket, durable tombstone, deferred game reset, ambiguous failure");
}
int main(){
 clear();initializeShowAuthority();expect(State::Autonomous);
 assert(showControllerBoot()==nextBoot&&commits==0);
 exists=true;initializeShowAuthority();expect(State::Autonomous);
 ManagedLeaseNvs nvs;Authority<ManagedLeaseNvs> a(nvs);a.boot(100);
 Request req;req.boot=100;req.nextMaster=0xfedcba9876543210ULL;
 Admission admission;admission.authenticated=admission.idle=admission.localConsent=true;
 assert(apply(a,req,admission)==Result::Applied&&commits==1);
 nextBoot=0x8000000100000001ULL;initializeShowAuthority();expect(State::LinkHold);
 assert(showControllerBoot()==nextBoot&&commits==1);
 // A boot error cannot be misclassified as an absent marker.
 const auto valid=durable;
 for(auto err:{ESP_ERR_NVS_NOT_INITIALIZED,ESP_FAIL}){
  openError=err;initializeShowAuthority();expect(State::StorageFault);openError=0;
 }
 for(auto err:{ESP_ERR_NVS_INVALID_LENGTH,ESP_ERR_NVS_TYPE_MISMATCH,ESP_FAIL}){
  readError=err;initializeShowAuthority();expect(State::StorageFault);readError=0;
 }
 for(size_t n=0;n<Record::Size+3;n++){
  if(n==Record::Size)continue;
  durable=valid;durable.resize(n);
  initializeShowAuthority();expect(State::StorageFault);
 }
 durable=valid;
 for(unsigned bit=0;bit<Record::Size*8;bit++){
  durable[bit/8]^=1u<<(bit%8);initializeShowAuthority();expect(State::StorageFault);
  durable[bit/8]^=1u<<(bit%8);
 }
 initializeShowAuthority();expect(State::LinkHold);
 // An uncertain post-commit exit is held in RAM; the next boot interprets
 // only the last atomic record, never an old ownership replica.
 Authority<ManagedLeaseNvs> owner(nvs);owner.boot(101);
 Request exit;exit.action=Action::Exit;exit.boot=101;exit.expected=owner.identity();
 admission.owner=true;
 failure=BeforeCommit;
 assert(apply(owner,exit,admission)==Result::StorageFault);
 initializeShowAuthority();expect(State::LinkHold);
 owner.boot(102);exit.boot=102;exit.expected=owner.identity();
 failure=AfterCommit;
 assert(apply(owner,exit,admission)==Result::StorageFault);
 initializeShowAuthority();expect(State::Autonomous);
 assert(commits==3&&handles==0);
 nextBoot=0;initializeShowAuthority();expect(State::StorageFault);
 assert(showControllerBoot()==0&&commits==3);
 actualRecovery();
 puts("PASS production show boot + NVS adapter: missing/active/tombstone, invalid lengths/types, 192 bit corruptions, atomic commit ambiguity, zero boot ID and closed handles");
}
'''
with tempfile.TemporaryDirectory() as tmp:
    tmp = Path(tmp)
    (tmp / 'nvs.h').write_text(nvs)
    cpp = tmp / 'test.cpp'
    cpp.write_text(stub + '\nnamespace BrainRingRuntime {\n' + reset_source + '\n}\n' + source + '\n' + main)
    binary = tmp / 'test'
    subprocess.run(['g++', '-std=c++11', '-O2', '-I' + str(tmp),
                    '-I' + str(runtime), str(cpp), '-o', str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
