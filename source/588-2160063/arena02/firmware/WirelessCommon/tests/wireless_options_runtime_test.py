"""Run real receiver ingress/boot with cuts at every options transaction byte.

Only the SDK/Preferences adapter is replaced. Slot and MAC storage identities,
ACKs, pending replay, CLAIM/rebind and radio readback use production code.
"""
from pathlib import Path
import ast
import subprocess
import tempfile

root = Path(__file__).resolve().parents[2]
runtime = root / 'BrainRing/src/runtime'
common = root / 'WirelessCommon'
tree = ast.parse((common / 'tests/current_receiver_test.py').read_text())
stub = next(ast.literal_eval(n.value) for n in tree.body
            if isinstance(n, ast.Assign) and isinstance(n.targets[0], ast.Name)
            and n.targets[0].id == 'stub')
stub = stub.replace('struct Preferences {', r'''
struct PowerCut {};
struct Preferences {
 int budget=-1; std::string failKey; bool reportedFailure=false;
''')
stub = stub.replace(
    'size_t putBytes(const char*k,const void*p,size_t n){if(fail)return 0;data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}', r'''
 size_t putBytes(const char*k,const void*p,size_t n){
  if(fail||failKey==k)return 0;
  auto bytes=static_cast<const uint8_t*>(p);
  if(budget>=0&&size_t(budget)<n){
   // Also model a torn overwrite that keeps the prior tail, not just truncation.
   auto& old=data[k];old.resize(n);memcpy(old.data(),bytes,size_t(budget));
   budget=0;throw PowerCut();
  }
  data[k]=std::vector<uint8_t>(bytes,bytes+n);
  if(budget>=0)budget-=int(n);
  return reportedFailure?0:n;
 }
''')
source = '\n'.join(line for line in (runtime / 'WirelessRuntime.cpp').read_text().splitlines()
                   if not line.startswith('#include'))
main = r'''
using namespace BrainRingRuntime;
using namespace BrainRadio;
const uint8_t macA[6]={2,2,3,4,5,6},macB[6]={2,2,3,4,5,7};
uint8_t teams[128];int count=0;bool cancel=false;
void poll(){pollWireless(teams,count,cancel,clockMs);}
AudioRequest request(uint8_t op,uint8_t slot,uint16_t seq){
 AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;
 r.packet[2]=op;r.packet[3]=slot;r.packet[17]=seq;r.packet[18]=seq>>8;
 ControllerCore::checksum(r.packet);return r;
}
bool invoke(AudioRequest r){pendingAck=pendingReject=false;processWirelessRequest(r,clockMs);return pendingAck&&!pendingReject;}
AudioRequest optionRequest(const ButtonOptions& next,uint16_t seq=100){
 auto r=request(4,0,seq);memcpy(r.packet+4,next.p,13);ControllerCore::checksum(r.packet);return r;
}
void coldBoot(){
 delete inbox;inbox=nullptr;optionsTransaction=WirelessOptionsTransaction();
 roster=ButtonRoster();core=ControllerCore();core.lamp.mode=false;core.live.phase=0;
 pairToken=0;pairState=0;pairSlot=pairRole=255;ready=false;lastInit=0;
 optionsRetryAt=0;for(unsigned i=0;i<BUTTON_CAPACITY;i++){sessions[i]=Slot();buttonEffects[i]=ButtonEffects();clearBattery(i);}
 blePeer.connect(7);initializeWireless();poll();buttonReleases[0]=2160049;
}
void seed(bool previousJournal){
 radioPrefs=Preferences();ButtonRoster saved;assert(saved.bind(0,macA,0));
 radioPrefs.putBytes("roster",saved.entries,sizeof(saved.entries));
 ButtonOptions before;before.p[4]=35;before.p[7]=1;
 radioPrefs.putBytes("opt0",before.p,13);char key[14];pullKey(key,macA);radioPrefs.putUChar(key,1);
 optionsTransaction=WirelessOptionsTransaction();
 if(previousJournal){assert(optionsTransaction.commit(optionsJournal,0,macA,before.p));assert(flushOptionsTransaction()||!storage);}
 coldBoot();
}
void expectBasePull(uint8_t bright,uint8_t pull){
 assert(options[0].p[4]==bright&&options[0].pull()==pull);
 configReply(0,blePeer.epoch);assert(txObject.status[0]==0x6d&&txObject.status[7]==bright&&txObject.status[10]==pull);
}
int main(){
 storage=true;ButtonOptions next;next.p[4]=81;next.p[7]=2; // old apps could ask for pull-down; firmware keeps pull-upnext.p[10]=17;
 const size_t record=WirelessOptionsTransaction::Journal::SIZE;
 const size_t bytes=record+13+1+record;
 assert(record==37&&bytes==88);
 for(bool previous:{false,true}){
  seed(previous);const auto baseline=radioPrefs.data;
  for(size_t cut=0;cut<=bytes;cut++){
   radioPrefs.data=baseline;radioPrefs.budget=-1;radioPrefs.fail=false;radioPrefs.failKey.clear();coldBoot();
   radioPrefs.budget=int(cut);
   try{assert(invoke(optionRequest(next)));}catch(const PowerCut&){}
   radioPrefs.budget=-1;coldBoot();
   const bool committed=cut>=record;
   expectBasePull(committed?81:35,1);
   assert(!optionsTransaction.busy());assert(roster.find(macA)==0);
   assert(radioPrefs.data["opt0"][7]==1); // Preserve old-controller compatibility.
  }
 }
 printf("PASS production options journal: %zu byte cuts, fresh and alternating journals, coherent boot and readback\n",2*(bytes+1));

 // Durable journal succeeds while either legacy replica repeatedly fails.
 for(const char* key:{"opt0","p020203040506","op_tx1"}){
  seed(false);radioPrefs.failKey=key;
  assert(invoke(optionRequest(next)));assert(optionsTransaction.pending);
  expectBasePull(81,1);
  auto other=next;other.p[4]=42;assert(!invoke(optionRequest(other,101)));expectBasePull(81,1);
  assert(!invoke(request(1,0,102)));assert(!pairToken);
  assert(!invoke(request(3,0,103)));assert(roster.find(macA)==0);
  assert(!invoke(request(7,1,104)));assert(inputMode==2);
  assert(!canResizeTeams(4)&&!canStartScenarioRoster(2));
  assert(invoke(request(6,0,105)));expectBasePull(81,1);
  coldBoot();expectBasePull(81,1);assert(optionsTransaction.pending);
  // Even a stray pre-existing CLAIM cannot change the binding before replay.
  pairToken=123;pairEpoch=blePeer.epoch;pairAt=clockMs;pairSlot=0;pairRole=1;
  auto claim=make(CLAIM,77,1,255,true,6);claim.token=123;seal(claim);
  receive(macB,reinterpret_cast<const uint8_t*>(&claim),sizeof(claim));poll();
  assert(roster.find(macA)==0&&roster.find(macB)<0);
  pairToken=0;radioPrefs.failKey.clear();clockMs+=1001;poll();assert(!optionsTransaction.busy());
  // Rebinding keeps the slot appearance, but the new MAC keeps its own pull.
  auto pairing=request(1,0,200);pairing.packet[4]=1;ControllerCore::checksum(pairing.packet);
  assert(invoke(pairing));claim.token=pairToken;claim.sequence=2;seal(claim);
  receive(macB,reinterpret_cast<const uint8_t*>(&claim),sizeof(claim));poll();
  assert(roster.find(macB)==0&&roster.find(macA)<0);expectBasePull(81,1);
  assert(storedPull(macA)==1&&storedPull(macB)==1);
  coldBoot();expectBasePull(81,1);assert(storedPull(macA)==1);
 }
 puts("PASS durable accept despite failed replicas; retry/reboot recovery; rebind blocked then retains slot/MAC identities");

 // A legacy/external roster change before recovery must not move the MAC pull.
 seed(false);radioPrefs.failKey="opt0";assert(invoke(optionRequest(next)));
 ButtonRoster replacement;assert(replacement.bind(0,macB,1));
 radioPrefs.putBytes("roster",replacement.entries,sizeof(replacement.entries));
 coldBoot();expectBasePull(81,1);assert(storedPull(macA)==1&&storedPull(macB)==1);
 radioPrefs.failKey.clear();clockMs+=1001;poll();coldBoot();expectBasePull(81,1);assert(storedPull(macA)==1);

 // A complete journal write with a pessimistic return is accepted only after
 // exact readback, while a failure before that commit leaves old RAM/storage.
 seed(false);radioPrefs.reportedFailure=true;assert(invoke(optionRequest(next)));expectBasePull(81,1);
 radioPrefs.reportedFailure=false;coldBoot();expectBasePull(81,1);
 seed(false);radioPrefs.fail=true;assert(!invoke(optionRequest(next)));expectBasePull(35,1);
 radioPrefs.fail=false;coldBoot();expectBasePull(35,1);
 auto invalid=next;invalid.p[5]=0;assert(!invoke(optionRequest(invalid)));
 core.live.phase=3;assert(!invoke(optionRequest(next)));core.live.phase=0;
 auto pairing=request(1,1,300);pairing.packet[4]=0;ControllerCore::checksum(pairing.packet);assert(invoke(pairing));
 assert(!invoke(optionRequest(next,301)));assert(!optionsTransaction.busy());
 puts("PASS legacy fallback, external rebind recovery, commit readback failure, busy and invalid requests");
  // The reachable UI offers the same stage editor to the host. Roster stores
  // role+1, so HOST_ROLE itself is stored as 33, not 32.
  assert(invoke(request(2,0,302)));assert(roster.bind(1,macB,HOST_ROLE));assert(save(roster));
  buttonReleases[1]=2160049;
  auto style=request(11,1,303);style.packet[4]=Reading;
  const uint8_t custom[8]={1,9,60,45,12,0x12,0x34,0x56};memcpy(style.packet+5,custom,8);ControllerCore::checksum(style.packet);
  assert(invoke(style));assert(!memcmp(indicatorTable->styles[1][Reading].bytes,custom,8));
  coldBoot();assert(!memcmp(indicatorTable->styles[1][Reading].bytes,custom,8));
  auto readStyle=request(12,1,304);readStyle.packet[4]=Reading;ControllerCore::checksum(readStyle.packet);
  assert(invoke(readStyle));indicatorReply(1,Reading,blePeer.epoch);assert(txObject.status[0]==0x6e&&!memcmp(txObject.status.data()+4,custom,8));
  // A malformed duplicate must never index outside the table when replying.
  auto bad=request(12,255,304);bad.packet[4]=255;ControllerCore::checksum(bad.packet);invoke(bad);
  puts("PASS host-role stage style save/read/reboot and bounded malformed retry readback");

  // A prepared pairing role remains part of the roster contract until CLAIM
  // or cancellation; shrinking must not create a bound nonexistent team.
  seed(false);
  auto pendingPair=request(1,1,400);pendingPair.packet[4]=3;ControllerCore::checksum(pendingPair.packet);
  assert(invoke(pendingPair));assert(pairToken&&pairRole==3);
  assert(!canResizeTeams(3)&&canResizeTeams(4)&&!canStartScenarioRoster(4));
  // Revalidate at CLAIM too, in case an old/independent controller changed
  // the roster without observing the current admission guard.
  assert(core.resizeTeams(3));
  auto staleClaim=make(CLAIM,99,1,255,true,6);staleClaim.token=pairToken;seal(staleClaim);
  receive(macB,reinterpret_cast<const uint8_t*>(&staleClaim),sizeof(staleClaim));poll();
  assert(roster.find(macB)<0&&!pairToken&&pairState==4);
  puts("PASS pairing reserves its team role; stale CLAIM cannot bind a removed team");
}
'''
with tempfile.TemporaryDirectory() as directory:
    path = Path(directory)
    source_path = path / 'wireless-options.cpp'
    source_path.write_text(stub + source + main)
    binary = path / 'wireless-options'
    subprocess.run(['g++', '-std=c++17', '-O1', '-g', '-fsanitize=undefined',
                    '-fno-sanitize-recover=all', '-I' + str(common), '-I' + str(runtime),
                    str(source_path), '-o', str(binary)], check=True)
    subprocess.run([str(binary)], check=True)
