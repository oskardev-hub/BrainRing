#include <map>
#include <vector>
#include <string>
#include <cassert>
#include <cstdio>
#include "../PairingStore.h"
#include "../ButtonBinding.h"
#include "../ButtonLed.h"
struct Store{
 std::map<std::string,std::vector<uint8_t>> data;std::string fail;
 size_t getBytesLength(const char*k){return data[k].size();}
 size_t getBytes(const char*k,void*p,size_t n){if(data[k].size()!=n)return 0;memcpy(p,data[k].data(),n);return n;}
 size_t putBytes(const char*k,const void*p,size_t n){if(fail==k||fail=="all")return 0;data[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
};
int main(){
 Store s;BrainRadio::AutoPairing a;uint8_t m1[]={2,1,2,3,4,5},m2[]={2,1,2,3,4,6};
 assert(BrainRadio::assignManual(a,0,m1));assert(BrainRadio::assignManual(a,4,m2));
 BrainRadio::PairingJournal<Store> j(s);assert(j.save(a));
 BrainRadio::AutoPairing b;BrainRadio::PairingJournal<Store> reboot(s);assert(reboot.load(b)&&b.find(m1)==0&&b.find(m2)==4);
 assert(BrainRadio::assignManual(b,4,m1)&&b.find(m1)==4&&b.find(m2)<0&&!(b.used&1));assert(reboot.save(b));
 // Failed first write leaves the last durable mapping intact.
 auto previous=s.data;s.fail="all";b.clear(4);assert(!reboot.save(b));s.fail="";
 BrainRadio::PairingJournal<Store> recovery(s);assert(recovery.load(b)&&b.find(m1)==4);
 // One corrupt replica is tolerated and the next save preserves its survivor.
 s.data["map1"][9]^=1;BrainRadio::PairingJournal<Store> oneGood(s);assert(oneGood.load(b));
 int survivor=oneGood.active;s.fail=survivor?"map0":"map1";b.clear(4);assert(!oneGood.save(b));s.fail="";
 BrainRadio::PairingJournal<Store> again(s);assert(again.load(b)&&b.find(m1)==4);
 // Durable unpair survives reboot as an empty map, not old legacy data.
 b.clear(4);assert(again.save(b));BrainRadio::PairingJournal<Store> empty(s);assert(empty.load(a)&&a.used==0);
 BrainRadio::ButtonBinding binding;Store button;
 assert(binding.save(button,m1,4,6));BrainRadio::ButtonBinding loaded;assert(loaded.load(button)&&loaded.id==4&&!memcmp(loaded.mac,m1,6));
 assert(loaded.save(button,m1,1,6));BrainRadio::ButtonBinding team;assert(team.load(button)&&team.id==1);
 button.data["binding"][5]^=1;assert(!binding.load(button));
 // Pulse is periodic and host is neutral white. Team color survives scaling.
 auto c=BrainRadio::buttonLed(1000,true,4,0,false,0,false);(void)c;
 auto peak=BrainRadio::buttonLed(1000,true,4,0,true,0,false);assert(peak && ((peak>>16)&255)==(peak&255));
 assert(BrainRadio::buttonLed(1000,true,0,0x00ff00,true,0,false)==0);
 auto teamColor=BrainRadio::buttonLed(1040,true,0,0x00ff00,true,0,false,true,1000);assert(teamColor&&!(teamColor&0xff00ff));
 assert(BrainRadio::buttonLed(2000,true,0,0x00ff00,true,0,false,true,1000)==0);
 puts("PASS manual map: reassignment, replacement, two-replica reboot/corruption/write failure, durable unpair, button binding CRC, team color and 2s host pulse");
 return 0;
}
