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
assets = fw.parent.parent / 'android/assets'
historical = [assets / f'arena-web-216005{i}.pack' for i in (1, 2, 3)]
with tempfile.TemporaryDirectory(prefix='brainring-web-pack-') as d:
    tmp = Path(d)
    pack = tmp / 'test.pack'
    if len(sys.argv) == 3 and sys.argv[1] == '--pack':
        # An externally generated pack is accepted only after digest verification below.
        pack.write_bytes(Path(sys.argv[2]).read_bytes())
    else:
        assert len(sys.argv) == 1
        subprocess.run([sys.executable, str(fw/'tools/arena_web_build.py'), '--pack', str(pack)], check=True)
    generated = (fw/'src/arena/ArenaAssets.cpp').read_text()
    payload = pack.read_bytes()
    pin = re.search(r'WebPackDigest\[32\] = \{([^}]+)', generated)
    assert bytes(map(int,pin[1].split(','))) == hashlib.sha256(payload).digest()
    sidecars = re.findall(r'\{"([^"]+)", nullptr, (\d+), "([^"]+)", true, false, (\d+)\}',generated)
    assert [route for route, *_ in sidecars] == ["/arena/og/pack.txt"]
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
#include <zlib.h>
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
std::string readPack(const char *filename) {
 std::ifstream in(filename,std::ios::binary);
 return {(std::istreambuf_iterator<char>(in)),{}};
}
void checkAssets(const std::string &pack, bool current=true) {
 for(size_t i=0;i<Arena::assetsCount;i++){
  const auto &asset=Arena::assets[i];
  if(asset.data)continue;
  const auto item=WebAssetPack::content(asset);
  if(!current){assert(!item.bytes);continue;} // legacy pack has no marker
  assert(item.bytes&&item.length);
  assert(pack.find(std::string(reinterpret_cast<const char*>(item.bytes),item.length))!=std::string::npos);
  std::vector<unsigned char> raw(512*1024);
  z_stream stream{};
  stream.next_in=const_cast<unsigned char*>(item.bytes);
  stream.avail_in=item.length;
  stream.next_out=raw.data();
  stream.avail_out=raw.size();
  assert(inflateInit2(&stream,16+MAX_WBITS)==Z_OK);
  assert(inflate(&stream,Z_FINISH)==Z_STREAM_END&&stream.total_out&&stream.total_in==item.length);
  assert(inflateEnd(&stream)==Z_OK);
 }
}
void checkStatus(int client,const char *expected) {
 char json[WebAssetPack::StatusCapacity];
 WebAssetPack::statusJson(json,sizeof json,client);
 assert(strstr(json,expected));
}
int main(int argc,char **argv) {
 assert(argc>=2);
 std::string pack=readPack(argv[1]);
 std::string bad(pack);bad[bad.size()/2]^=1;
 using namespace WebAssetPack;
 using namespace BrainRingRuntime;
 const auto *asset=Arena::findAsset("/arena/og/pack.txt");
 assert(asset&&!asset->data&&!content(*asset).bytes);
 const auto *js=Arena::findAsset("/arena/scenarios/console.js");
 const auto *hall=Arena::findAsset("/arena/og/hall/");
 assert(js&&hall&&js->data&&hall->data);
 assert(content(*js).bytes==js->data&&content(*hall).bytes==hall->data);
 assert(!allowed("",false,{false,0,"test-owner"},"","lamp"));
 assert(!allowed("",true,{false,0,""},"","lamp"));
 assert(!allowed("",true,{false,0,"test-owner"},"https://elsewhere","lamp"));
 assert(!allowed("",true,{true,0,"test-owner"},"http://lamp","lamp"));
 assert(allowed("",true,{false,0,"test-owner"},"http://lamp","lamp"));
 assert(allowed("",true,{true,0,"test-owner"},"https://lamp","lamp"));
 files["/br-web-v1.pack"]={bad.begin(),bad.end()};
 begin();assert(!ready()&&!content(*asset).bytes);
 assert(statusClient(nullptr,nullptr)==0&&statusClient("1",nullptr)==0&&statusClient("2",nullptr)==2&&statusClient("2","3")==3&&statusClient("2","4")==2);
 checkStatus(0,"\"ready\":false,\"bytes\":60249");
 checkStatus(3,("\"bytes\":"+std::to_string(Arena::WebPackBytes)+",").c_str());
 checkStatus(2,"\"bytes\":61116,\"sha256\":\"c6b297b26734acf75ea048f3fb8edfde0867b1fa2a8c4a6829db1d4546cb41c9\"");
 if(argc>=3){
  const std::string initial=argc==3?pack:readPack(argv[2]);
  assert(!initial.empty()&&supportsSize(initial.size())&&!supportsSize(61115));
  auto corrupt=initial;corrupt[3]^=1;
  assert(accept(corrupt.data(),corrupt.size())==400&&!busy());
  if(argc==3||!strcmp(argv[3],"boot")){
   files["/br-web-v1.pack"]={initial.begin(),initial.end()};
   begin();
  }else{
   assert(accept(initial.data(),initial.size())==202&&busy()&&work());
  }
  assert(ready());
  checkAssets(initial,argc==3);
  if(argc==3){
   checkStatus(3,"\"ready\":true");checkStatus(2,"\"ready\":true");
   puts("PASS verified current flash cache after reboot");return 0;
  }
  checkStatus(0,"\"ready\":true,\"bytes\":60249");
  checkStatus(3,"\"ready\":false");
  checkStatus(2,initial.size()==61116?"\"ready\":true,\"bytes\":61116":"\"ready\":false,\"bytes\":61116");
  const auto previous=content(*js);
  const std::string inFlight(reinterpret_cast<const char*>(previous.bytes),previous.length);
  core.live.phase=3;
  assert(accept(pack.data(),pack.size())==409&&!busy());
  core.live.phase=0;
  failRename=true;
  assert(accept(pack.data(),pack.size())==202&&work()&&content(*js).bytes==previous.bytes);
  const auto &cached=files["/br-web-v1.pack"];
  assert(std::string(cached.begin(),cached.end())==initial);
  failRename=false;
  assert(accept(pack.data(),pack.size())==202&&work());
  checkAssets(pack);
  checkStatus(3,"\"ready\":true");checkStatus(2,"\"ready\":true");
  checkStatus(0,"\"ready\":true");
  const auto current=content(*js);
  // Embedded pages must never be overridden by cached historical packs.
  assert(current.bytes==previous.bytes&&!memcmp(previous.bytes,inFlight.data(),inFlight.size()));
  assert(accept(initial.data(),initial.size())==200&&!busy()&&content(*js).bytes==current.bytes);
  assert(accept(corrupt.data(),corrupt.size())==400&&content(*js).bytes==current.bytes);
  printf("PASS %zu via %s: embedded UI unchanged, atomic promotion to %zu, no downgrade\n",
      initial.size(),argv[3],pack.size());
  return 0;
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
 const uint8_t *served=content(*asset).bytes;
 assert(served && memcmp(served,pack.data()+asset->packOffset,asset->length)==0);
 assert(accept(pack.data(),pack.size())==200&&content(*asset).bytes==served&&!work());
checkStatus(3,"\"ready\":true");
 assert(accept(bad.data(),bad.size())==400&&content(*asset).bytes==served);
 puts("PASS exact digest, authorization, no writes during rounds, atomic install, idempotence");
}
'''
    (tmp/'fixture.cpp').write_text(wrapper+body+test)
    (tmp/'pgmspace.h').write_text('#define PROGMEM\n')
    binary=tmp/'fixture'
    subprocess.run(['g++','-std=c++17','-fsanitize=undefined','-fno-sanitize-recover=all',
                    '-I'+str(tmp), '-I'+str(fw/'src/adapters'),'-I'+str(fw/'src/runtime'),
                    str(tmp/'fixture.cpp'),str(fw/'src/arena/ArenaAssets.cpp'),'-lcrypto','-lz','-o',str(binary)],check=True)
    subprocess.run([str(binary),str(pack)],check=True)
    subprocess.run([str(binary),str(pack),'boot'],check=True)
    for old_pack in historical:
        for entry in ['boot', 'upload']:
            subprocess.run([str(binary),str(pack),str(old_pack),entry],check=True)
