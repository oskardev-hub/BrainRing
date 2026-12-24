"""Exercise the production ESP-NOW roster's Android-facing readbacks.
The lamp SDK is simulated, the request handler and bounded BLE outbox are not.
"""
import ast
from pathlib import Path
import subprocess
import tempfile

common = Path(__file__).resolve().parents[1]
runtime = common.parent / 'BrainRing/src/runtime'
fixture = ast.parse((common / 'tests/current_receiver_test.py').read_text())
stub = next(ast.literal_eval(n.value) for n in fixture.body
            if isinstance(n, ast.Assign) and n.targets[0].id == 'stub')
original = 'bool notifyFrame(const uint8_t*p,size_t n,uint32_t epoch=0xffffffff){txObject.notify(p,n);return true;}'
assert stub.count(original) == 1
stub = '#include "BleOutbox.h"\n' + stub.replace(original, r'''
extern BlePeer blePeer;
BleOutbox outbox;
bool notifyFrame(const uint8_t*p,size_t n,uint32_t epoch=UINT32_MAX) {
 if(epoch!=UINT32_MAX && epoch!=blePeer.epoch)return false;
 return outbox.push(p,n,blePeer.epoch);
}
''')
source = '\n'.join(line for line in (runtime / 'WirelessRuntime.cpp').read_text().splitlines()
                   if not line.startswith('#include'))
source += r'''
namespace BrainRingRuntime {
bool statusSubscribed=true;
uint8_t cachedSnapshot[20]={0x58};
uint8_t scenarioTeamFlagsLocked(){return 0x80;}
}
'''
source += (runtime / 'TeamRuntime.cpp').read_text().replace('#include "RuntimeContext.h"', '')
loop = (runtime / 'RuntimeLoop.cpp').read_text()
periodic = loop[loop.index("  static uint32_t lastStatus ="):loop.index("  static uint8_t lastGate =")]
# Keep admission coupled to the real persistent ledger even on USB-only
# kits, where there is no approved OTA image to trigger cache maintenance.
stub = stub.replace('bool managedNewBinding(const uint8_t*){return true;}',
                    'bool managedNewBinding(const uint8_t*);')
managed = (runtime / 'ManagedOta.cpp').read_text()
source += r'''
#include "ApprovedRelease.h"
#include "OtaProtocol.h"
namespace BrainRingRuntime {
namespace {
using BrainOta::nonzero;
using BrainOta::checksum;
struct NodeStore:Preferences {
 uint32_t getUInt(const char* key,uint32_t fallback){
   uint32_t value;return getBytes(key,&value,4)==4?value:fallback;
 }
 size_t putUInt(const char* key,uint32_t value){return putBytes(key,&value,4);}
} nodes;
bool initialized=true,transferring=false;
uint8_t target[6]={};
bool managedButtonBusy(){return transferring;}
uint32_t nextCheck=0;
'''
source += managed[managed.index("struct Node{"):managed.index("QueueHandle_t replies")]
source += managed[managed.index("bool storeNodesOnce()"):managed.index("// A new verified button cache")]
source += '}\n'
source += managed[managed.index("bool managedNewBinding("):managed.index("bool managedReceive(")]
source += '}\n'
main = r'''
using namespace BrainRadio;
using namespace BrainRingRuntime;
const uint8_t mac[6]={2,2,3,4,5,6};
uint8_t rows[128]={},lastPairState=0;bool seen[128]={};unsigned optionsSeen=0,styleSeen=0;
void drain(){
 while(outbox.count){
   clockMs+=60;
   outbox.pump(clockMs,blePeer.epoch,[](const BleOutbox::Item& item){
     const auto p=item.bytes;
     if(item.size==20){
       uint8_t sum=0;for(unsigned i=0;i<20;++i)sum^=p[i];assert(!sum);
       if(p[0]==0x6b)lastPairState=p[3];
       if(p[0]==0x6b&&p[2]<128){seen[p[2]]=true;rows[p[2]]=p[6];}
       if(p[0]==0x6d&&p[2]==12)++optionsSeen;
       if(p[0]==0x6e&&p[2]==12)++styleSeen;
     }
     return true;
   },60);
 }
}
void poll(){
 uint8_t teams[128];int count=0;bool cancel=false;
 pollWireless(teams,count,cancel,clockMs);drain();
}
bool command(uint8_t op,uint8_t slot,uint8_t role=0){
 AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;
 r.packet[2]=op;r.packet[3]=slot;r.packet[4]=role;
 auto seq=uint16_t(core.lastSequence+1);r.packet[17]=seq;r.packet[18]=seq>>8;
 ControllerCore::checksum(r.packet);
 pendingAck=pendingReject=false;
 processWirelessRequest(r,clockMs);
 return pendingAck&&!pendingReject;
}
void busy(){
 // A backlog of unrelated radio/version reports; an accepted command still
 // needs its actual readback. Failing to queue is not delivery.
 for(uint8_t i=25;i<49;++i){
   uint8_t p[20]={0x72,4,i};ControllerCore::checksum(p);
   outbox.push(p,20,blePeer.epoch);
 }
}
void full(){
 // Even if all ordinary slots temporarily hold non-periodic frames,
 // a saved change must reach the current subscriber once space returns.
 for(uint8_t i=0;i<24;++i){
   uint8_t p[20]={0x47,4,i};ControllerCore::checksum(p);
   assert(outbox.push(p,20,blePeer.epoch));
 }
}
void seed(){
 assert(roster.bind(12,mac,1));assert(save(roster));
 clockMs+=150;poll();assert(seen[12]&&rows[12]==1);
}
void snapshots(uint32_t now){
''' + periodic + r'''
}
void cadence(unsigned interval,unsigned buttons,bool longNames,unsigned tick){
 assert(core.resizeTeams(32));core.dirty=false;core.remoteEnabled=true;
 if(longNames)for(unsigned i=0;i<32;++i){
   std::string label;for(unsigned j=0;j<40;++j)label+="Я";
   assert(ControllerCore::validName(label.data(),label.size()));
   strcpy(core.teamNames[i],label.c_str());
 }
 for(unsigned i=0;i<buttons;++i){
   uint8_t id[6]={2,2,3,4,5,uint8_t(i+1)};
   assert(roster.bind(i,id,i%32));
 }
 unsigned hits[256][128]={};uint32_t previous[256][128]={},worst[256]={};
 uint8_t teams[128];int count=0;bool cancel=false;
 const uint32_t end=buttons>48?180000:120000;
 for(uint32_t elapsed=1;elapsed<end;elapsed+=tick){
   const uint32_t now=longNames?elapsed-40000:elapsed+1000;
   clockMs=now;pollWireless(teams,count,cancel,now);radioSends.clear();
   teamRuntime(now);snapshots(now);
   outbox.pump(now,blePeer.epoch,[&](const BleOutbox::Item& item){
     const uint8_t op=item.bytes[0];
     if(op==0x6b||op==0x72||op==0x70||op==0x58||op==0x73){
       const unsigned n=op==0x70?32:op==0x58||op==0x73?1:buttons;
       const uint8_t slot=n==1?0:item.bytes[2];assert(slot<n);++hits[op][slot];
       uint32_t& t=previous[op][slot];if(elapsed-t>worst[op])worst[op]=elapsed-t;t=elapsed;
     }
     return true;
   },interval);
 }
 unsigned stalled=0;
 for(int op:{0x6b,0x72,0x70,0x58,0x73}){
   const unsigned n=op==0x70?32:op==0x58||op==0x73?1:buttons;
   for(unsigned i=0;i<n;++i){
     if(end-previous[op][i]>worst[op])worst[op]=end-previous[op][i];
     if(hits[op][i]<2)++stalled;
   }
 }
 printf("GAP=%ums tick=%ums buttons=%u longNames=%d: stalled=%u max slot=%u version=%u team=%u snapshot=%u score=%u ms\n",
        interval,tick,buttons,longNames,stalled,worst[0x6b],worst[0x72],worst[0x70],worst[0x58],worst[0x73]);fflush(stdout);
 // 18 s is the actual WirelessScreen row freshness limit. Large rosters
 // take longer to load all software versions and multi-frame team names.
 assert(!stalled&&worst[0x6b]<18000&&worst[0x58]<1500&&worst[0x73]<1500);
 assert(worst[0x72]<(buttons>48?85000:18000));
 assert(worst[0x70]<(longNames?85000:30000));
}
void rotation(){
 poll();
 for(unsigned i=0;i<BUTTON_CAPACITY;++i){
  uint8_t id[6]={2,3,4,5,6,uint8_t(i+1)};
  assert(managedNewBinding(id)&&roster.bind(i,id,i%2));
 }
 assert(save(roster)&&roster.freeSlot()<0);
 assert(!managedNewBinding(mac)); // no evicting a live binding
 constexpr uint8_t index=48;
 uint8_t old[6];memcpy(old,roster.entries[index],6);
 assert(command(3,index));drain();assert(roster.freeSlot()==index);
 auto claim=[](){
  assert(command(1,255,1));drain();
  Packet request=make(CLAIM,113,1,255,true,6);request.token=pairToken;seal(request);
  receive(mac,reinterpret_cast<const uint8_t*>(&request),sizeof(request));poll();
 };
 manualRelease=7;memcpy(manualMacs[0],old,6);rememberRadio(old);
 memcpy(target,old,6);transferring=true;
 assert(!managedNewBinding(mac));transferring=false;
 auto records=nodes.data;
 nodes.fail=true;claim();nodes.fail=false;
 assert(pairState==4&&roster.find(mac)<0&&nodes.data==records&&pending(old)&&!pending(mac));
 assert(manuallySelected(old)&&preferRadio(old));
 // Previously, removing a button only freed the roster slot but never
 // retired its admission entry unless a verified OTA cache was present.
 claim();
 printf("replacement after full roster: slot=%d state=%u\n",roster.find(mac),pairState);fflush(stdout);
 assert(pairState==2&&roster.find(mac)==index&&pending(mac)&&!pending(old));
 assert(!manuallySelected(old)&&!preferRadio(old)&&!manuallySelected(mac)&&!preferRadio(mac));
 memset(pendingNodes,0,sizeof(pendingNodes));nodeStorageHealthy=false;loadNodes();
 assert(nodeStorageHealthy&&!pending(old));
 for(auto& entry:roster.entries)assert(entry[6]&&pending(entry));
}
int main(int argc,char** argv){
 blePeer.connect(7);initializeWireless();core.lamp.mode=false;core.live.phase=0;
 loadNodes();assert(nodeStorageHealthy);
 if(argc>1&&!strcmp(argv[1],"rotate")){rotation();return 0;}
 if(argc>1){cadence(unsigned(atoi(argv[1])),argc>2?atoi(argv[2]):32,argc>3&&atoi(argv[3]),argc>4?atoi(argv[4]):1);return 0;}
 poll();
 // With no paired buttons there is no periodic status to correct a stale
 // “press now” prompt. Both the timeout and a failed first save need a frame.
 assert(command(1,255,1));drain();assert(lastPairState==1);
 clockMs+=30001;poll();assert(!pairToken&&pairState==3);
 const bool timedOut=lastPairState==3;
 assert(command(1,255,1));drain();assert(lastPairState==1);
 Packet failed=make(CLAIM,73,1,255,true,6);failed.token=pairToken;seal(failed);
 radioPrefs.fail=true;
 receive(mac,reinterpret_cast<const uint8_t*>(&failed),sizeof(failed));poll();
 radioPrefs.fail=false;assert(roster.find(mac)<0&&pairState==4);
 printf("empty roster: timeout=%d failure=%d\n",timedOut,lastPairState==4);fflush(stdout);
 assert(timedOut&&lastPairState==4);
 seed();
 radioPrefs.fail=true;assert(!command(3,12));drain();radioPrefs.fail=false;
 assert(rows[12]==1&&roster.find(mac)==12);
 assert(command(3,12));drain();poll();assert(roster.find(mac)<0);
 const bool detached=rows[12]==255;
 seed();busy();assert(command(3,12));drain();poll();
 const bool detachedBusy=rows[12]==255;
 seed();full();assert(command(3,12));drain();poll();assert(rows[12]==255);
 seed();full();assert(command(3,12));drain();
 assert(roster.bind(12,mac,1));poll();assert(rows[12]==1);
 full();assert(command(6,12));drain();poll();assert(optionsSeen==1);optionsSeen=0;
 full();assert(command(6,12));drain();
 assert(blePeer.disconnect(7));assert(blePeer.connect(7)==1);
 poll();assert(!optionsSeen);
 assert(command(1,9,2));drain();
 Packet claim=make(CLAIM,77,3,255,true,6);claim.token=pairToken;seal(claim);
 receive(mac,reinterpret_cast<const uint8_t*>(&claim),sizeof(claim));poll();
 assert(roster.find(mac)==9);
 const bool moved=rows[12]==255&&seen[9]&&rows[9]==2;
 assert(command(3,9));drain();poll();seed();
 busy();assert(command(6,12));drain();poll();
 busy();assert(command(12,12,Reading));drain();poll();
 printf("unbind=%d busyUnbind=%d moved=%d options=%u style=%u\n",
         detached,detachedBusy,moved,optionsSeen,styleSeen);fflush(stdout);
 assert(detached&&detachedBusy&&moved&&optionsSeen==1&&styleSeen==1);
}
'''
with tempfile.TemporaryDirectory() as directory:
    path = Path(directory) / 'roster.cpp'
    path.write_text(stub + source + main)
    binary = path.with_suffix('')
    subprocess.run(['g++', '-std=c++17', '-O1', '-I'+str(common), '-I'+str(runtime),
                    str(path), '-o', str(binary)], check=True)
    runs = [subprocess.run([str(binary)]+args).returncode
            for args in [[], ['rotate'], ['30'], ['40'], ['50'], ['60'],
                         ['60','64'], ['60','128'], ['60','128','1','7']]]
    assert not any(runs), runs
