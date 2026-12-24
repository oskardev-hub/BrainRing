#!/usr/bin/env python3
"""Compile actual OTA headers with real SHA/ECDSA and simulated flash/NVS.

Trust keys and signed firmware fixtures exist only in a TemporaryDirectory.
No production approval is created by these tests.
"""
from pathlib import Path
import json
import re
import shutil
import subprocess
import sys
import tempfile
sys.path.insert(0,str(Path(__file__).resolve().parents[1]/'tools'))
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
import release_gate as gate

ROOT=Path(__file__).resolve().parents[1]
TREE=ROOT/(ROOT/'source/CURRENT').read_text().strip()  # maintained tree, see scripts/brtree.py
COMMON=TREE/'firmware/WirelessCommon'

SHA=r'''
#pragma once
#include <openssl/sha.h>
typedef SHA256_CTX mbedtls_sha256_context;
inline void mbedtls_sha256_init(mbedtls_sha256_context*){}
inline void mbedtls_sha256_free(mbedtls_sha256_context*){}
inline int mbedtls_sha256_starts_ret(mbedtls_sha256_context*c,int){return SHA256_Init(c)==1?0:-1;}
inline int mbedtls_sha256_update_ret(mbedtls_sha256_context*c,const unsigned char*b,size_t n){return SHA256_Update(c,b,n)==1?0:-1;}
inline int mbedtls_sha256_finish_ret(mbedtls_sha256_context*c,unsigned char*out){return SHA256_Final(out,c)==1?0:-1;}
inline int mbedtls_sha256_ret(const unsigned char*b,size_t n,unsigned char*out,int){return SHA256(b,n,out)?0:-1;}
'''
PK=r'''
#pragma once
#include <openssl/evp.h>
#include <openssl/pem.h>
constexpr int MBEDTLS_PK_ECDSA=1,MBEDTLS_MD_SHA256=2;
struct mbedtls_pk_context {EVP_PKEY*key=nullptr;};
inline void mbedtls_pk_init(mbedtls_pk_context*){}
inline void mbedtls_pk_free(mbedtls_pk_context*c){EVP_PKEY_free(c->key);}
inline int mbedtls_pk_parse_public_key(mbedtls_pk_context*c,const unsigned char*b,size_t n){BIO*m=BIO_new_mem_buf(b,n);c->key=PEM_read_bio_PUBKEY(m,nullptr,nullptr,nullptr);BIO_free(m);return c->key?0:-1;}
inline bool mbedtls_pk_can_do(mbedtls_pk_context*c,int){return EVP_PKEY_base_id(c->key)==EVP_PKEY_EC;}
inline int mbedtls_pk_verify(mbedtls_pk_context*c,int,const unsigned char*h,size_t hn,const unsigned char*s,size_t sn){auto*p=EVP_PKEY_CTX_new(c->key,nullptr);int ok=p&&EVP_PKEY_verify_init(p)==1&&EVP_PKEY_CTX_set_signature_md(p,EVP_sha256())==1&&EVP_PKEY_verify(p,s,sn,h,hn)==1;EVP_PKEY_CTX_free(p);return ok?0:-1;}
'''
FLASH=r'''
#pragma once
#include <vector>
#include <cstdint>
#include <cstring>
#include <cassert>
constexpr int ESP_OK=0,ESP_PARTITION_TYPE_APP=0,ESP_PARTITION_SUBTYPE_ANY=0;
struct esp_partition_t{uint32_t address,size;std::vector<uint8_t>bytes;};
inline esp_partition_t parts[2]={{0x10000,0x1b0000,std::vector<uint8_t>(0x1b0000,0xff)},{0x1c0000,0x1b0000,std::vector<uint8_t>(0x1b0000,0xff)}};
inline int running=0,selected=0,otaEnds=0,otaCommits=0;inline bool failWrite=false,failSelect=false;
inline uint32_t openOffset=0,openSize=0;
using esp_ota_handle_t=uint32_t;using esp_err_t=int;using esp_partition_iterator_t=int;
inline const esp_partition_t*esp_ota_get_running_partition(){return &parts[running];}
inline const esp_partition_t*esp_ota_get_next_update_partition(const void*){return &parts[1-running];}
inline int esp_partition_read(const esp_partition_t*p,uint32_t at,void*out,size_t n){if(!p||at>p->size||n>p->size-at)return -1;memcpy(out,p->bytes.data()+at,n);return 0;}
inline int esp_ota_begin(const esp_partition_t*p,uint32_t size,esp_ota_handle_t*h){if(size>p->size)return -1;*h=p==&parts[0]?1:2;auto&v=parts[*h-1];std::fill(v.bytes.begin(),v.bytes.end(),0xff);openOffset=0;openSize=size;return 0;}
inline int esp_ota_write(esp_ota_handle_t h,const void*b,size_t n){if(failWrite||openOffset+n>openSize)return -1;memcpy(parts[h-1].bytes.data()+openOffset,b,n);openOffset+=n;return 0;}
inline int esp_ota_end(esp_ota_handle_t){++otaEnds;return openOffset==openSize?0:-1;}
inline int esp_ota_abort(esp_ota_handle_t){return 0;}
inline int esp_ota_set_boot_partition(const esp_partition_t*p){if(failSelect)return -1;selected=p==&parts[0]?0:1;++otaCommits;return 0;}
inline esp_partition_iterator_t esp_partition_find(int,int,const char*){return 1;}
inline const esp_partition_t*esp_partition_get(int it){return &parts[it-1];}
inline int esp_partition_next(int it){return it==1?2:0;}
inline void esp_partition_iterator_release(int){}
inline void delay(int){}
'''
PREFS=r'''
#pragma once
#include <map>
#include <string>
#include <vector>
#include <cstring>
inline std::map<std::string,std::vector<uint8_t>>nv;
inline int writesLeft=-1;inline bool readbackBad=false;
struct Preferences{
 std::string ns;bool begin(const char*n,bool){ns=n;return true;}
 size_t putBytes(const char*k,const void*p,size_t n){if(writesLeft==0)return 0;if(writesLeft>0)--writesLeft;nv[ns+k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}
 size_t getBytes(const char*k,void*p,size_t n){auto i=nv.find(ns+k);if(i==nv.end()||i->second.size()!=n)return 0;memcpy(p,i->second.data(),n);if(readbackBad&&n)((uint8_t*)p)[0]^=1;return n;}
 uint32_t getUInt(const char*k,uint32_t fallback){uint32_t v;return getBytes(k,&v,4)==4?v:fallback;}
 size_t putUInt(const char*k,uint32_t v){return putBytes(k,&v,4);}
 size_t getBytesLength(const char*k){auto i=nv.find(ns+k);return i==nv.end()?0:i->second.size();}
};
'''
MAIN=r'''
#include <fstream>
#include <iostream>
#include <deque>
#include <atomic>
#include "StagedOta.h"
#include "ManagedAdmission.h"
using namespace BrainOta;
std::vector<uint8_t>load(const char*name){std::ifstream f(name,std::ios::binary);return {(std::istreambuf_iterator<char>(f)),{}};}
ApprovedRelease approval;std::vector<uint8_t>image;
void stage(StagedOta&s){assert(s.open("stage"));assert(s.begin(approval,2));assert(selected==running);for(size_t at=0;at<image.size();){size_t n=std::min<size_t>(128,image.size()-at);assert(s.write(at,image.data()+at,n));at+=n;}assert(s.finish());assert(s.verify());assert(selected==running);}

struct IncomingQueue{size_t size;std::deque<std::vector<uint8_t>>items;};using QueueHandle_t=IncomingQueue*;
constexpr int pdTRUE=1;
inline IncomingQueue*xQueueCreate(int,size_t n){return new IncomingQueue{n,{}};}
inline int xQueueSend(IncomingQueue*q,const void*p,int){q->items.emplace_back((const uint8_t*)p,(const uint8_t*)p+q->size);return 1;}
inline int xQueueReceive(IncomingQueue*q,void*p,int){if(q->items.empty())return 0;memcpy(p,q->items.front().data(),q->size);q->items.pop_front();return 1;}
uint32_t clockMs=5000;uint32_t millis(){return clockMs;}
struct {bool valid=true;uint8_t id=0,mac[6]={2,1,2,3,4,5};}binding;
struct {bool ready=true;}bootHealth;
bool otaBootReady(uint32_t){return true;}
bool game=false,question=false,criticalBattery=false;uint16_t batteryMv=4200;
bool playing(){return game;}bool activeQuestion(){return question;}
struct {bool active=false;}pending;
int head=0,edgeCount=0;bool suppressHeld=false;
unsigned suspensions=0;void suspendGameInput(uint32_t){++suspensions;}
struct {bool visible(){return false;}}chargeIndicator;
void writeButtonLeds(uint32_t){}
void dropLink(uint32_t,const char*){}
struct {void println(const char*){}}Serial;
namespace BrainRadio{constexpr uint8_t HOST_ROLE=32;inline int batteryPercent(uint16_t v){return v>=3600?80:10;}}
bool radioTxBusy(){return false;}
std::atomic<bool>txBusy{false};std::vector<Packet>acks;
bool peer(const uint8_t*){return true;}
bool submitRaw(const uint8_t*,const void*b,size_t n,uint32_t){assert(n==sizeof(Packet));acks.push_back(*(const Packet*)b);return true;}
struct {bool restarted=false;void restart(){restarted=true;selected==running?void():void();}}ESP;
#include "ButtonOta.h"
#include "LegacyButtonOta.h"

ButtonOta::Incoming incoming(uint8_t type){ButtonOta::Incoming r;r.sourceEpoch=ButtonOta::sourceEpoch.load();memcpy(r.mac,binding.mac,6);r.packet=Packet();r.packet.type=type;r.packet.session=123;r.packet.total=approval.manifest.buttonSize;memcpy(r.packet.digest,approval.manifest.buttonHash,32);return r;}
Packet dispatch(ButtonOta::Incoming r){size_t n=acks.size();seal(r.packet);assert(ButtonOta::receive(r.mac,reinterpret_cast<const uint8_t*>(&r.packet),sizeof(r.packet)));ButtonOta::loop(++clockMs);assert(acks.size()==n+1);return acks.back();}
void authorize(bool onboarding=false){for(unsigned at=0;at<sizeof(approval);){auto r=incoming(AUTHORIZE);r.packet.offset=at;r.packet.status=onboarding;r.packet.length=std::min<unsigned>(192,sizeof(approval)-at);memcpy(r.packet.data,(const uint8_t*)&approval+at,r.packet.length);auto a=dispatch(r);assert(a.status==0&&a.offset==at+r.packet.length);at+=r.packet.length;}assert(ButtonOta::authorized);}

int main(int argc,char**argv){
 auto raw=load(argv[2]);assert(raw.size()==sizeof(approval));memcpy(&approval,raw.data(),sizeof(approval));image=load(argv[3]);assert(approvedRelease(approval));std::string test=argv[1];
 if(test=="stage"){StagedOta s;stage(s);assert(s.status().state==1&&otaCommits==0);assert(!s.activate(1));assert(otaCommits==0);assert(s.activate(2));assert(selected!=running&&otaCommits==1);}
 else if(test=="restore_stage"){ {StagedOta s;stage(s);}StagedOta reboot;assert(reboot.open("stage")&&reboot.verify());assert(reboot.status().state==1&&selected==running);}
 else if(test=="cancel"){ {StagedOta s;stage(s);assert(s.discard());}StagedOta reboot;assert(reboot.open("stage")&&reboot.status().state==0);assert(selected==running);}
 else if(test=="cancel_activation"){ {StagedOta s;stage(s);assert(s.activate(2));assert(s.discard());}StagedOta reboot;assert(reboot.open("stage")&&reboot.status().state==0&&selected==running);}
 else if(test=="cancel_power_cut"){StagedOta s;stage(s);writesLeft=0;assert(!s.discard());writesLeft=-1;StagedOta reboot;assert(reboot.open("stage")&&reboot.verify()&&reboot.status().state==1&&selected==running);}
 else if(test=="torn_stage_record"){StagedOta s;assert(s.open("stage")&&s.begin(approval,2));assert(s.write(0,image.data(),image.size()));writesLeft=0;assert(!s.finish());writesLeft=-1;StagedOta reboot;assert(reboot.open("stage")&&reboot.status().state==0&&selected==running);}
 else if(test=="bad_readback"){StagedOta s;assert(s.open("stage")&&s.begin(approval,2));assert(s.write(0,image.data(),image.size()));readbackBad=true;assert(!s.finish());assert(selected==running);}
 else if(test=="bad_signature"){approval.signature[5]^=1;StagedOta s;assert(s.open("stage")&&!s.begin(approval,2)&&selected==running);}
 else if(test=="post_stage_corruption"){StagedOta s;stage(s);parts[1-running].bytes[100]^=1;assert(!s.verify()&&!s.activate(2)&&selected==running);}
 else if(test=="incomplete_transfer"){StagedOta s;assert(s.open("stage")&&s.begin(approval,2));assert(s.write(0,image.data(),100));assert(!s.finish()&&!s.activate(2)&&selected==running);}
 else if(test=="wrong_offset"){StagedOta s;assert(s.open("stage")&&s.begin(approval,2));assert(!s.write(128,image.data(),128)&&s.offset()==0&&selected==running);}
 else if(test=="boot_accept"){StagedOta s;stage(s);assert(s.activate(2));running=selected;StagedOta reboot;assert(reboot.open("stage"));assert(!reboot.acceptRunning(false));assert(reboot.acceptRunning(true)&&reboot.status().state==0);StagedOta again;assert(again.open("stage")&&again.status().state==0);}
 // Lamps up to 2160071 can start a verified stage by a plain slot switch: no activation was recorded.
 else if(test=="slot_switch_accept"){StagedOta s;stage(s);assert(s.status().state==1);running=selected=1-running;StagedOta reboot;assert(reboot.open("stage")&&!reboot.verify());assert(reboot.acceptRunning(true)&&reboot.status().state==0&&selected==running);Preferences p;p.begin("stage",false);assert(p.getUInt("floor",0)==approval.manifest.release);}
 else if(test=="rollback_floor"){Preferences p;p.begin("stage",false);p.putUInt("floor",approval.manifest.release+1);StagedOta s;assert(s.open("stage")&&!s.begin(approval,2)&&selected==running);}
 else if(test=="usb_floor"){StagedOta s;assert(s.open("stage",approval.manifest.release+1,2));assert(!s.begin(approval,2)&&selected==running);}
 else if(test=="usb_equal_release"){StagedOta s;assert(s.open("stage",approval.manifest.release,2)&&s.begin(approval,2));assert(selected==running);}
 else if(test=="other_role_cache"){StagedOta s;assert(s.open("stage",approval.manifest.release+1,1)&&s.begin(approval,2));assert(selected==running);}
 else if(test=="staged_before_usb"){StagedOta s;stage(s);StagedOta reboot;assert(reboot.open("stage",approval.manifest.release+1,2)&&reboot.verify());assert(!reboot.activate(2)&&selected==running);}
 else if(test=="button_usb_floor"){assert(BRAINRING_BUTTON_RELEASE>approval.manifest.release);ButtonOta::setup();ButtonOta::setSource(binding.mac);authorize();assert(dispatch(incoming(BEGIN)).status!=0&&!ButtonOta::active&&selected==running);}
 else if(test=="activation_failure"){StagedOta s;stage(s);failSelect=true;assert(!s.activate(2)&&selected==running);failSelect=false;assert(s.activate(2)&&selected!=running);}
 else if(test=="admission"){ManagedAdmission n;n.state=ManagedAdmission::EXISTING;assert(n.gameplay()&&!n.begin(true,true,true,true));n.state=ManagedAdmission::NEW_NODE;assert(!n.gameplay()&&!n.begin(false,true,true,true));assert(n.begin(true,true,true,true)&&!n.gameplay());assert(n.transferred()&&!n.gameplay());assert(!n.confirmed(1,approval.manifest.buttonHash,false));assert(n.confirmed(1,approval.manifest.buttonHash,true)&&n.gameplay());}
 else if(test=="button_unsigned"){ButtonOta::setup();ButtonOta::setSource(binding.mac);assert(dispatch(incoming(BEGIN)).status==5&&selected==running);}
 else if(test=="button_wrong_binding"){ButtonOta::setup();ButtonOta::setSource(binding.mac);auto r=incoming(AUTHORIZE);r.mac[0]^=1;ButtonOta::process(r,clockMs);assert(acks.empty()&&!ButtonOta::active);}
 else if(test=="button_low_power"){ButtonOta::setup();ButtonOta::setSource(binding.mac);authorize();batteryMv=3300;assert(dispatch(incoming(BEGIN)).status==4&&!ButtonOta::active);}
 else if(test=="button_in_use"){ButtonOta::setup();ButtonOta::setSource(binding.mac);authorize();game=true;assert(dispatch(incoming(BEGIN)).status==4&&!ButtonOta::active);}
 else if(test=="button_enrollment"){ButtonOta::setup();ButtonOta::setSource(binding.mac);game=true;authorize(true);assert(dispatch(incoming(BEGIN)).status==0&&ButtonOta::active);}
 else if(test=="legacy_receiver_migration"){
  LegacyButtonOta::setup();LegacyButtonOta::Incoming r;memcpy(r.mac,binding.mac,6);r.packet=incoming(BEGIN).packet;
  LegacyButtonOta::process(r,clockMs);assert(!acks.empty()&&acks.back().status==0&&selected==running);
  for(unsigned at=0;at<image.size();){r.packet=incoming(DATA).packet;r.packet.offset=at;r.packet.length=std::min<unsigned>(192,image.size()-at);memcpy(r.packet.data,image.data()+at,r.packet.length);LegacyButtonOta::process(r,clockMs);assert(acks.back().status==0&&acks.back().offset==at+r.packet.length);at+=r.packet.length;}
  r.packet=incoming(END).packet;LegacyButtonOta::process(r,clockMs);assert(acks.back().status==0&&selected!=running);clockMs+=500;LegacyButtonOta::loop(clockMs);assert(ESP.restarted);
 }
 else if(test=="button_stage_activate"){
  ButtonOta::setup();ButtonOta::setSource(binding.mac);authorize();assert(dispatch(incoming(BEGIN)).status==0);
  for(unsigned at=0;at<image.size();){auto r=incoming(DATA);r.packet.offset=at;r.packet.length=std::min<unsigned>(192,image.size()-at);memcpy(r.packet.data,image.data()+at,r.packet.length);assert(dispatch(r).offset==at+r.packet.length);assert(dispatch(r).offset==at+r.packet.length);at+=r.packet.length;}
  assert(dispatch(incoming(END)).status==0&&!ButtonOta::active&&!ESP.restarted&&selected==running);
  assert(dispatch(incoming(END)).status==0&&selected==running); // lost END ACK
  assert(dispatch(incoming(CONFIRM)).status==6);
  assert(dispatch(incoming(INSTALL)).status==0&&selected!=running&&!ESP.restarted);
  assert(dispatch(incoming(INSTALL)).status==0); // lost activation ACK
  clockMs+=500;ButtonOta::loop(clockMs);assert(ESP.restarted);
 }

 else if(test=="auth_identity"){
  ButtonOta::setup();ButtonOta::setSource(binding.mac);
  auto r=incoming(AUTHORIZE);r.packet.length=192;memcpy(r.packet.data,&approval,192);
  assert(dispatch(r).status==0);assert(dispatch(r).status==0);
  auto last=incoming(AUTHORIZE);last.packet.offset=192;last.packet.length=sizeof(approval)-192;
  memcpy(last.packet.data,reinterpret_cast<const uint8_t*>(&approval)+192,last.packet.length);
  auto wrong=last;wrong.packet.digest[0]^=1;assert(dispatch(wrong).status==5);
  wrong=last;wrong.packet.status=1;assert(dispatch(wrong).status==5);
  assert(!ButtonOta::authorized&&dispatch(last).status==0&&ButtonOta::authorized);
  assert(dispatch(r).status==0&&ButtonOta::authorized); // delayed first fragment cannot reset completed auth
  assert(dispatch(incoming(BEGIN)).status==0&&suspensions==1);
 }
 else if(test=="auth_bad_replay"){
  ButtonOta::setup();ButtonOta::setSource(binding.mac);
  auto r=incoming(AUTHORIZE);r.packet.length=192;memcpy(r.packet.data,&approval,192);assert(dispatch(r).status==0);
  r.packet.offset=192;r.packet.length=sizeof(approval)-192;memcpy(r.packet.data,reinterpret_cast<const uint8_t*>(&approval)+192,r.packet.length);r.packet.data[10]^=1;
  assert(dispatch(r).status==5&&dispatch(r).status==5&&!ButtonOta::authorized);
  assert(dispatch(incoming(BEGIN)).status==5);
 }
 else if(test=="binding_epoch"){
  ButtonOta::setup();ButtonOta::setSource(binding.mac);authorize();
  auto r=incoming(BEGIN);seal(r.packet);
  assert(ButtonOta::receive(r.mac,reinterpret_cast<const uint8_t*>(&r.packet),sizeof(r.packet)));
  uint8_t other[6]={2,9,8,7,6,5};ButtonOta::setSource(other);ButtonOta::setSource(binding.mac);
  auto n=acks.size();ButtonOta::loop(++clockMs);assert(acks.size()==n&&!ButtonOta::active&&!ButtonOta::authorized);
  authorize();assert(dispatch(incoming(BEGIN)).status==0);
  ButtonOta::setSource(other);ButtonOta::loop(++clockMs);assert(!ButtonOta::active&&selected==running);
 }
 else return 2;
 std::cout<<"PASS "<<test<<"\n";
}
'''


def run():
    with tempfile.TemporaryDirectory(prefix='br-ota-native-') as directory:
        d=Path(directory);inc=d/'include';shutil.copytree(COMMON,inc,ignore=shutil.ignore_patterns('tests'))
        (inc/'ButtonOta.h').write_bytes((TREE/'firmware/WirelessButtons/src/ButtonOta.h').read_bytes())
        legacy=ROOT/'tests/fixtures/ButtonOta-0.2.15.20.h'
        (inc/'LegacyButtonOta.h').write_text(legacy.read_text().replace('namespace ButtonOta','namespace LegacyButtonOta'))
        (inc/'mbedtls').mkdir();(inc/'mbedtls/sha256.h').write_text(SHA);(inc/'mbedtls/pk.h').write_text(PK)
        (inc/'esp_ota_ops.h').write_text(FLASH);(inc/'Preferences.h').write_text(PREFS)
        key=ec.generate_private_key(ec.SECP256R1());private=d/'key.pem';private.write_bytes(key.private_bytes(serialization.Encoding.PEM,serialization.PrivateFormat.PKCS8,serialization.NoEncryption()));private.chmod(0o600)
        public=key.public_key().public_bytes(serialization.Encoding.PEM,serialization.PublicFormat.SubjectPublicKeyInfo)
        (inc/'TrustedReleaseKey.h').write_text('#pragma once\nnamespace BrainOta {static const char APPROVAL_PUBLIC_KEY[]=R"KEY('+public.decode()+')KEY";}\n')
        source=d/'src';source.mkdir();(source/'fixture.cpp').write_text('isolated native fixture, not a release')
        images=[]
        for role in ('LAMP','BUTTON'):
            b=bytearray(65536);b[0]=0xe9;b[12]=9;b[32:36]=bytes.fromhex('3254cdab');marker=('BRAINRING_ROLE_'+role+'_S3_V1').encode();b[1000:1000+len(marker)]=marker;p=d/(role+'.bin');
            if role=='LAMP':
                abi=re.search(r'BRAINRING_CHECKPOINT_ABI \"([^\"]+)',(TREE/'firmware/BrainRing/src/runtime/CheckpointAbi.h').read_text())[1]
                marker=('BR_CHECKPOINT_ABI:'+abi).encode();b[1100:1100+len(marker)]=marker
            p.write_bytes(b);images.append(p)
        proof=d/'proof.json';proof.write_text(json.dumps(dict(schema=1,decision='device-tested',tester='native fixture',lamp_device='SIMULATED',button_device='SIMULATED',tested_at='fixture',notes='Not hardware evidence; isolated key never enters production',checks={x:True for x in gate.REQUIRED_TESTS},**gate.inspect(source,*images))))
        envelope=d/'manifest.bin';gate.approve(source,*images,proof,private,2160045,envelope)
        gate.approve(source,*images,proof,private,2160046,d/'next-manifest.bin')
        gate.approve(source,*images,proof,private,2160044,d/'old-manifest.bin')
        shutil.copy2(images[0],d/'lamp.bin');shutil.copy2(images[1],d/'button.bin')
        cpp=d/'test.cpp';cpp.write_text(MAIN);binary=d/'native'
        subprocess.run(['g++','-std=c++17','-DBRAINRING_BUTTON_RELEASE=2160044','-Wno-deprecated-declarations','-fsanitize=undefined','-fno-sanitize-recover=all','-I'+str(inc),str(cpp),'-lcrypto','-o',str(binary)],check=True)
        scenarios=['stage','restore_stage','cancel','cancel_activation','cancel_power_cut','torn_stage_record','bad_readback','bad_signature','post_stage_corruption','incomplete_transfer','wrong_offset','boot_accept','slot_switch_accept','rollback_floor','usb_floor','usb_equal_release','other_role_cache','staged_before_usb','activation_failure','admission','button_unsigned','button_wrong_binding','button_low_power','button_in_use','button_enrollment','legacy_receiver_migration','button_stage_activate']
        for scenario in scenarios:subprocess.run([str(binary),scenario,str(envelope),str(images[1])],check=True)
        print('Actual staging/button code, real ECDSA/SHA, simulated NVS/flash, UBSan:',len(scenarios),'passed')
        # A real test signature for 2160045 must be rejected by a newer USB
        # button even when no activation floor exists in its simulated NVS.
        usb=d/'native-usb-newer'
        subprocess.run(['g++','-std=c++17','-DBRAINRING_BUTTON_RELEASE=2160046','-Wno-deprecated-declarations','-fsanitize=undefined','-fno-sanitize-recover=all','-I'+str(inc),str(cpp),'-lcrypto','-o',str(usb)],check=True)
        subprocess.run([str(usb),'button_usb_floor',str(envelope),str(images[1])],check=True)
        from managed_checkpoint_migration_test import FROZEN_530, checkpoint
        import gzip,base64
        frozen=gzip.decompress(base64.b64decode(FROZEN_530))
        for name,size,abi in [('32',7100,'adb9dffdc90cb224712ab5d28631595e'),('29',7100,'ee5c453aaaaa3223a127da03cf7f0ac4'),('pre',7112,'90581a45fe2fabcfcf4e4255d59ec8a5')]:
            (d/('managed-legacy-'+name+'.bin')).write_bytes(checkpoint(frozen[:size],abi))
        from managed_runtime_fixture import run as managed_run
        managed_run(ROOT,d,inc,MAIN)


if __name__=='__main__':run()
