#!/usr/bin/env python3
"""Exercises the production pack transaction with an in-memory flash model."""
from pathlib import Path
import gzip
import hashlib
import re
import subprocess
import sys
import tempfile

fw = Path(__file__).resolve().parents[1]
with tempfile.TemporaryDirectory(prefix='brainring-web-pack-') as d:
    tmp = Path(d)
    pack = tmp / 'test.pack'
    subprocess.run([sys.executable, str(fw/'tools/arena_web_build.py'), '--pack', str(pack)], check=True)
    generated = (fw/'src/arena/ArenaAssets.cpp').read_text()
    payload = pack.read_bytes()
    pin = re.search(r'WebPackDigest\[32\] = \{([^}]+)', generated)
    assert bytes(map(int,pin[1].split(','))) == hashlib.sha256(payload).digest()
    sidecars = re.findall(r'\{"([^"]+)", nullptr, (\d+), "([^"]+)", true, false, (\d+)\}',generated)
    assert len(sidecars)==6
    for route, length, _, offset in sidecars:
        offset,length = int(offset),int(length)
        content = gzip.decompress(payload[offset:offset+length])
        assert content and offset+length <= len(payload), route
    code = (fw/'src/adapters/WebAssetPack.cpp').read_text()
    body = '\n'.join(line for line in code.splitlines() if not line.startswith('#include'))
    wrapper = r'''
#include <algorithm>
#include <atomic>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <map>
#include <memory>
#include <string>
#include <vector>
#include <openssl/sha.h>
#include "WebAssetPack.h"
#include "TaskMemory.h"
struct File {
 std::vector<uint8_t> *v=nullptr; size_t at=0;
 explicit operator bool() const{return v;}
 size_t size()const{return v?v->size():0;}
 size_t read(uint8_t*p,size_t n){n=std::min(n,size()-at);memcpy(p,v->data()+at,n);at+=n;return n;}
 size_t write(const uint8_t*p,size_t n){v->insert(v->end(),p,p+n);return n;}
 void flush(){} void close(){v=nullptr;}
};
std::map<std::string,std::vector<uint8_t>> files;
bool failRename=false;
struct FakeFS {
 File open(const char *p,const char *m) {
   if(*m=='w'){auto &v=files[p];v.clear();return {&v};}
   auto it=files.find(p);return {it==files.end()?nullptr:&it->second};
 }
 bool rename(const char *a,const char *b){if(failRename)return false;files[b]=std::move(files[a]);files.erase(a);return true;}
 void remove(const char *p){files.erase(p);}
} LittleFS;
bool quizFilesystemReady(){return true;}
constexpr int MALLOC_CAP_SPIRAM=1,MALLOC_CAP_8BIT=2,pdTRUE=1;
void *heap_caps_malloc(size_t n,int){return malloc(n);}
int pdMS_TO_TICKS(int v){return v;}
bool xSemaphoreTake(int,int){return true;}
void xSemaphoreGive(int){}
int mbedtls_sha256_ret(const uint8_t *p,size_t n,uint8_t *out,int){return SHA256(p,n,out)?0:-1;}
namespace BrainRingRuntime {
 int lock=1;
 bool original=false,queued=false,worker=true;
 struct{struct{int phase=0;}live;}core;
 bool originalActiveLocked(){return original;} bool operatorArenaActive(){return false;}
 bool desktopActive(){return false;} bool managedBusy(){return false;} bool suiteActive(){return false;}
 bool sharedWorkBusy(){return false;}bool settingsWorkerAvailable(){return worker;}
 bool scheduleOriginalWork(){queued=true;return true;}
 uint32_t operatorAuthorizedDevice(const char *,OperatorWeb::Peer p){return p.cookies&&!strcmp(p.cookies,"test-owner")?11:0;}
}
'''
    test = r'''
int main(int argc,char **argv) {
 assert(argc>=2);
 std::ifstream in(argv[1],std::ios::binary);
 std::string pack((std::istreambuf_iterator<char>(in)),{});
 std::string bad(pack);bad[bad.size()/2]^=1;
 using namespace WebAssetPack;
 using namespace BrainRingRuntime;
 const auto *asset=Arena::findAsset("/arena/og/hall/");
 assert(asset&&!asset->data&&!data(*asset));
 assert(data(*Arena::findAsset("/arena/scenarios/public")));
 assert(!allowed("",false,{false,0,"test-owner"},"","lamp"));
 assert(!allowed("",true,{false,0,""},"","lamp"));
 assert(!allowed("",true,{false,0,"test-owner"},"https://elsewhere","lamp"));
 assert(!allowed("",true,{true,0,"test-owner"},"http://lamp","lamp"));
 assert(allowed("",true,{false,0,"test-owner"},"http://lamp","lamp"));
 assert(allowed("",true,{true,0,"test-owner"},"https://lamp","lamp"));
 files["/br-web-v1.pack"]={bad.begin(),bad.end()};
 begin();assert(!ready()&&!data(*asset));
 if(argc==3){
  files["/br-web-v1.pack"]={pack.begin(),pack.end()};
  begin();assert(ready()&&memcmp(data(*asset),pack.data()+asset->packOffset,asset->length)==0);
  puts("PASS verified flash cache after reboot");return 0;
 }
 assert(accept(bad.data(),bad.size())==400&&!busy()&&!queued);
 core.live.phase=2;assert(accept(pack.data(),pack.size())==409&&!busy());
 core.live.phase=0;
 assert(accept(pack.data(),pack.size())==202&&busy()&&queued&&!ready());
 assert(accept(pack.data(),pack.size())==409&&busy());
 failRename=true;
 assert(work()&&!ready()&&!busy()&&!files.count("/br-web-v1.tmp"));
 assert(files["/br-web-v1.pack"][bad.size()/2]==uint8_t(bad[bad.size()/2]));
 failRename=false;
 assert(accept(pack.data(),pack.size())==202&&work()&&ready()&&!busy());
 const uint8_t *served=data(*asset);
 assert(served && memcmp(served,pack.data()+asset->packOffset,asset->length)==0);
 assert(accept(pack.data(),pack.size())==200&&data(*asset)==served&&!work());
 char json[56]; statusJson(json,sizeof json); assert(strstr(json,"\"ready\":true"));
 assert(accept(bad.data(),bad.size())==400&&data(*asset)==served);
 puts("PASS exact digest, authorization, no writes during rounds, atomic install, idempotence");
}
'''
    (tmp/'fixture.cpp').write_text(wrapper+body+test)
    (tmp/'pgmspace.h').write_text('#define PROGMEM\n')
    binary=tmp/'fixture'
    subprocess.run(['g++','-std=c++17','-fsanitize=undefined','-fno-sanitize-recover=all',
                    '-I'+str(tmp), '-I'+str(fw/'src/adapters'),'-I'+str(fw/'src/runtime'),
                    str(tmp/'fixture.cpp'),str(fw/'src/arena/ArenaAssets.cpp'),'-lcrypto','-o',str(binary)],check=True)
    subprocess.run([str(binary),str(pack)],check=True)
    subprocess.run([str(binary),str(pack),'boot'],check=True)
