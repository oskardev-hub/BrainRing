#include "../src/runtime/CommandIngress.h"
#include "../src/runtime/SessionMode.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>
int main(){
 ControllerCore core;core.lamp.mode=true;BlePeer peer;CommandIngress::Session session;
 auto enter=[&]{SessionMode::connect(core,0);};peer.connect(1);session.reconcile(core,peer,true,true,false,enter);
 auto owned=[&]{return session.phoneOwnsGame(peer,true,true,core.lamp.mode);};
 assert(!owned()&&core.lamp.mode);assert(AuthorityGate::desktopAdmission(8,true,false,owned(),false,false)==0);
 CommandIngress::Frame f{};f.epoch=peer.epoch;f.packet[0]=0x48;f.packet[2]=0;
 SessionMode::enterQuiz(core,10,true);session.accepted(f,true,false);assert(owned());
 for(unsigned op=0;op<=13;op++)for(int needs=0;needs<2;needs++)for(int controlling=0;controlling<2;controlling++)for(int ota=0;ota<2;ota++){
  const auto result=AuthorityGate::desktopAdmission(op,needs,controlling,owned(),ota,false);
  const bool maintenanceAllowed=op==0||op==6||op==12||op==13;
  assert(result==(ota&&!maintenanceAllowed?8:needs&&!controlling?2:0));
 }
 for(unsigned op: {0x60u,0x62u,0x64u,0x66u,0x6au})for(unsigned act=0;act<16;act++){
  bool read=op==0x60?act==5:op==0x62||op==0x64?act==0:op==0x66?act==0||act==6||act==7:act==0||act==6||act==10||act==12;
  assert(AuthorityGate::auxiliaryReadOnly(op,act)==read);
 }
 assert(AuthorityGate::claimsPhoneGame(0x62,1,true,false));
 assert(!AuthorityGate::claimsPhoneGame(0x62,0,true,false));
 assert(!AuthorityGate::bleCoreMutation(true,false,false));assert(!AuthorityGate::bleCoreMutation(false,true,false));assert(AuthorityGate::bleCoreMutation(false,false,false));
 core.setLampMode(true,20);session.reconcile(core,peer,true,true,false,enter);assert(!owned());
 SessionMode::enterQuiz(core,30,true);f.packet[0]=0x55;f.packet[2]=0;session.accepted(f,false,false);assert(owned());
 peer.disconnect(1);peer.connect(1);session.reconcile(core,peer,true,true,false,enter);assert(!owned());
 session.accepted(f,false,false);assert(!owned()); // stale epoch cannot take ownership
 f.epoch=peer.epoch;session.accepted(f,false,false);assert(owned());
 const uint32_t oldEpoch=peer.epoch;assert(!peer.invalidateSubscription(2));assert(peer.invalidateSubscription(1));
 assert(peer.owner==1&&!peer.current(oldEpoch));
 session.reconcile(core,peer,true,false,false,enter);assert(!owned());
 session.reconcile(core,peer,true,true,true,enter);assert(!session.started);
 session.reconcile(core,peer,true,true,false,enter);assert(session.started&&!owned());
 // Exhaust all legacy control opcodes while durable ownership is present.
 for(unsigned op=0;op<256;op++)for(int controlling=0;controlling<2;controlling++){
  const bool read=op==0||op==6||(op==9&&!controlling);
  assert(AuthorityGate::desktopAdmission(op,op==8,controlling,false,false,true)==(read?0:8));
 }
 for(int desktop=0;desktop<2;desktop++)for(int ota=0;ota<2;ota++)
  assert(!AuthorityGate::bleCoreMutation(desktop,ota,true));
 assert(AuthorityGate::legacyReadDuringShow(0x62,0));
 assert(!AuthorityGate::legacyReadDuringShow(0x62,1));
 assert(!AuthorityGate::legacyReadDuringShow(0x55,0));
 assert(!AuthorityGate::legacyReadDuringShow(0x6e,0));
 puts("PASS legacy authority admission: neutral observe, exclusive game owner, OTA-before-acquire, stale epoch, unsubscribe and ambient release");
}
