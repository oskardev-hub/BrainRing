// Pictures in the idle firmware slot: power cuts at every flash step, updates
// that take the slot over, and what a screen may ask for (MediaShelf.h).
#include <cassert>
#include <cstdio>
#include <functional>
#include <string>
#include <vector>
#include <openssl/sha.h>
#include "../src/arena/MediaShelf.h"
using namespace Scenario;
struct Cut {};
// NOR flash: erase sets a sector to ones, programming only clears bits, page by page.
struct Nor:ShelfFlash {
  std::vector<uint8_t> bytes;long left=-1;bool worn=false;
  explicit Nor(size_t n):bytes(n,0){for(size_t i=0;i<n;++i)bytes[i]=uint8_t(i*7);bytes[0]=0xe9;} // the previous firmware
  bool cut(){return left>=0&&left--==0;}
  size_t size()override{return bytes.size();}
  bool read(size_t at,void *out,size_t n)override{if(at+n>bytes.size())return false;memcpy(out,&bytes[at],n);return true;}
  bool write(size_t at,const void *data,size_t n)override{
    auto p=static_cast<const uint8_t*>(data);assert(at+n<=bytes.size());
    for(size_t done=0;done<n;){const size_t len=std::min<size_t>(256,n-done);const bool stop=cut();
      for(size_t i=0;i<(stop?len/3:len);++i)bytes[at+done+i]&=p[done+i];
      if(stop)throw Cut();done+=len;}
    if(worn)bytes[at]^=1;
    return true;
  }
  bool erase(size_t at,size_t n)override{assert(at%4096==0&&n%4096==0&&at+n<=bytes.size());
    for(size_t s=0;s<n;s+=4096){const bool stop=cut();std::fill_n(&bytes[at+s],stop?1500:4096,0xff);if(stop)throw Cut();}return true;}
  bool digest(size_t at,size_t n,uint8_t *out)override{SHA256(&bytes[at],n,out);return true;}
};
static const char *reason=nullptr;static int sectorsUntilGame=-1;
static const char *blocked(bool write){if(write&&sectorsUntilGame>=0&&sectorsUntilGame--==0)return "game";return reason;}
static std::string hex(const uint8_t *d){char t[65];MediaShelf::hex(d,32,t);return t;}
static std::string sha(const std::string &s){uint8_t d[32];SHA256(reinterpret_cast<const uint8_t*>(s.data()),s.size(),d);return hex(d);}
static Response ask(MediaShelf &s,const char *method,const char *route,const std::string &q,const std::string &body="",uint32_t device=7,bool playing=false){
  static uint32_t t=1000;Request r;r.method=method;r.route=route;r.query=q.c_str();r.body=body.data();r.length=body.size();r.device=device;r.now=t+=10;return s.handle(r,playing);
}
static bool has(const Response &r,const char *text){return strstr(r.text(),text)!=nullptr;}
static std::string picture(unsigned seed,size_t n){std::string s(n,0);for(size_t i=0;i<n;++i)s[i]=char(i*seed+(i>>7));return s;}
static std::string name(unsigned i){return sha("original"+std::to_string(i));}
static Response send(MediaShelf &s,unsigned i,const std::string &p){
  Response r;for(size_t at=0;at<p.size();at+=MediaShelf::Chunk){
    r=ask(s,"PUT","media-shelf","sha="+name(i)+"&copy="+sha(p)+"&offset="+std::to_string(at)+"&total="+std::to_string(p.size()),p.substr(at,MediaShelf::Chunk));
    if(r.status!=200||has(r,"\"stored\":true"))return r;}
  return r;
}
static std::string load(MediaShelf &s,unsigned i){
  std::string out;for(;;){auto r=ask(s,"GET","media","copy=1&r=1&sha="+name(i)+"&offset="+std::to_string(out.size()),"",0);
    if(r.status!=200)return out;out.append(r.text(),r.length);if(out.size()==r.total)return out;}
}
static uint32_t generation(MediaShelf &s){s.mount();return s.head.generation;}
int main(){
  constexpr size_t Slot=0x1B0000;
  const std::vector<std::string> pics={picture(3,40000),picture(5,16384),picture(9,70001)};
  { // Ordinary life: empty for this game, fill, read without a login, survive a restart.
    Nor flash(Slot);MediaShelf s(flash,blocked);
    assert(has(ask(s,"GET","media-shelf",""),"\"generation\":0")&&ask(s,"GET","media-shelf","","",0).status==401);
    assert(ask(s,"POST","media-shelf","set=5&from=0","",0).status==401&&send(s,0,pics[0]).status==409);
    assert(ask(s,"POST","media-shelf","set=5&from=0").status==200&&flash.bytes[0]!=0xe9);
    assert(ask(s,"POST","media-shelf","set=5&from=0").status==409); // a second pult must look again first
    for(unsigned i=0;i<3;++i)assert(has(send(s,i,pics[i]),"\"stored\":true"));
    MediaShelf after(flash,blocked);for(unsigned i=0;i<3;++i)assert(load(after,i)==pics[i]);
    assert(after.count==3&&has(ask(after,"GET","media-shelf",""),name(2).c_str())&&has(ask(after,"GET","media-copy","sha="+name(1),"",0),"\"size\":16384"));
    assert(ask(after,"GET","media-copy","sha="+name(8),"",0).status==404);
    // A running game: copies made in advance wait, the picture on screen does not.
    assert(ask(after,"GET","media","copy=1&bg=1&sha="+name(0)+"&offset=0","",0,true).status==202&&ask(after,"GET","media","copy=1&sha="+name(0)+"&offset=0","",0,true).status==200);
    // A game that starts between two sectors stops the writing there.
    sectorsUntilGame=3;assert(has(send(after,3,pics[2]),"\"why\":\"game\""));sectorsUntilGame=-1;
    assert(has(send(after,3,pics[2]),"\"stored\":true")&&load(after,3)==pics[2]);
    // A wrong or worn copy is never announced.
    auto r=ask(after,"PUT","media-shelf","sha="+name(4)+"&copy="+sha("other")+"&offset=0&total=5","hello");assert(r.status==500&&!after.find(reinterpret_cast<const uint8_t*>("")));
    flash.worn=true;assert(send(after,4,pics[1]).status==500);flash.worn=false;assert(load(after,4).empty());
    // Full: refused before a byte is written.
    unsigned i=10;const auto big=picture(2,400000);while(send(after,i,big).status==200)++i;
    assert(i>=13&&has(send(after,i,big),"full"));for(unsigned k=0;k<4;++k)assert(load(after,k)==pics[k<3?k:2]);
    // While the slot belongs to an update or an unconfirmed firmware there are simply no copies.
    for(const char *why:{"update","unconfirmed"}){reason=why;assert(load(after,0).empty()&&has(ask(after,"GET","media-shelf",""),why)&&has(ask(after,"POST","media-shelf","set=5&from=1"),why));}
    reason=nullptr;assert(load(after,0)==pics[0]);
  }
  // Power lost at every single flash step of emptying and filling the store.
  unsigned steps=0;
  for(long at=0;;++at){
    Nor flash(Slot);bool finished=false;
    {MediaShelf s(flash,blocked);flash.left=at;try{ask(s,"POST","media-shelf","set=5&from=0");for(unsigned i=0;i<3;++i)send(s,i,pics[i]);finished=true;}catch(Cut&){}}
    flash.left=-1;MediaShelf s(flash,blocked);s.mount();
    for(unsigned i=0;i<3;++i){const auto got=load(s,i);assert(got.empty()||got==pics[i]);}
    if(finished){assert(s.count==3);break;}
    ++steps;
    // The next visit of a pult repairs it.
    if(!generation(s))assert(ask(s,"POST","media-shelf","set=5&from=0").status==200);
    for(unsigned i=0;i<3;++i)assert(has(send(s,i,pics[i]),"\"stored\":true")&&load(s,i)==pics[i]);
  }
  // An update over stored pictures, interrupted at every step: old pictures are gone as a whole, never damaged.
  Nor filled(Slot);{MediaShelf s(filled,blocked);ask(s,"POST","media-shelf","set=5&from=0");for(unsigned i=0;i<3;++i)send(s,i,pics[i]);}
  std::string image=picture(11,150000);image[0]=char(0xe9);unsigned cuts=0;
  for(long at=0;;++at){
    Nor flash=filled;MediaShelf alive(flash,blocked);alive.mount();flash.left=at;bool finished=false;
    try{flash.erase(0,MediaShelf::sectors(image.size()));for(size_t p=0;p<image.size();p+=4096)flash.write(p,image.data()+p,std::min<size_t>(4096,image.size()-p));finished=true;}catch(Cut&){}
    flash.left=-1;
    for(unsigned i=0;i<3;++i)assert(load(alive,i).empty()); // also for the program that never restarted
    MediaShelf s(flash,blocked);assert(!s.mount());if(finished)break;++cuts;
    if(at%40==0){assert(ask(s,"POST","media-shelf","set=6&from=0").status==200);for(unsigned i=0;i<3;++i)assert(has(send(s,i,pics[i]),"\"stored\":true"));}
  }
  printf("media shelf: ok, %u cuts while saving, %u during an update\n",steps,cuts);
}
