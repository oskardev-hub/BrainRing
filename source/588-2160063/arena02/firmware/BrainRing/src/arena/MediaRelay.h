#pragma once
#include "ScenarioService.h"

// Passes game pictures between computers through a small RAM window, because
// the lamp has no room to keep them. A screen asks for a file by SHA-256 and
// offset; a signed-in pult that has the file fills the gap; the screen checks
// the digest itself. Nothing here touches flash or the game state.
//
// GET media?sha=&offset=&r=[&bg=1]   screen: 200 bytes | 202 not here yet
// GET media-wants                    pult: what is missing right now
// PUT media?sha=&offset=&total=      pult: one piece
//
// No login is needed to read: the 256-bit digest is known only from the game
// file (pult) or from the public state, which names a file once it is shown.
// The caller serialises access.
namespace Scenario {
struct MediaRelay {
  static constexpr size_t Chunk=16384;
  static constexpr unsigned Slots=10,Screens=10,Ahead=4;
  static constexpr uint32_t MaxFile=64u*1024u*1024u;
  static constexpr uint32_t WantMs=4000,KeepMs=6000,ReleaseMs=30000;
  struct Piece {uint8_t sha[32]={};uint32_t offset=0,total=0,used=0;size_t size=0;TaskMemory::Buffer data;};
  struct Want {uint8_t sha[32]={};uint32_t screen=0,offset=0,asked=0;bool background=false,live=false;};
  Piece pieces[Slots];Want wants[Screens];
  uint32_t touched=0;

  static bool digest(const char *text,uint8_t *out) {
    if(strlen(text)!=64)return false;
    for(unsigned i=0;i<64;++i){const char c=text[i];int v=c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?c-'a'+10:-1;if(v<0)return false;out[i/2]=uint8_t(i%2?out[i/2]|v:v<<4);}
    return true;
  }
  static bool recent(uint32_t now,uint32_t at,uint32_t limit){return uint32_t(now-at)<limit;}
  Piece *find(const uint8_t *sha,uint32_t offset) {
    for(auto &p:pieces)if(p.size&&p.offset==offset&&!memcmp(p.sha,sha,32))return &p;
    return nullptr;
  }
  void expire(uint32_t now) {
    for(auto &w:wants)if(w.live&&!recent(now,w.asked,WantMs))w.live=false;
    for(auto &p:pieces)if(p.size&&!recent(now,p.used,KeepMs))p.size=0;
    // Give the memory back once no screen is copying anything.
    if(!recent(now,touched,ReleaseMs))for(auto &p:pieces){p.size=0;p.data.reset();}
  }
  unsigned ahead(bool hot)const {
    unsigned live=0;for(const auto &w:wants)live+=w.live&&!(hot&&w.background);
    if(hot||!live)return 1;
    const unsigned share=Slots/live;return share<1?1:share>Ahead?Ahead:share;
  }
  // First piece a screen lacks inside its window; false when it has them all.
  bool missing(const Want &w,unsigned window,uint32_t &offset) {
    for(unsigned i=0;i<window;++i){
      offset=w.offset+i*uint32_t(Chunk);
      const Piece *p=find(w.sha,offset);if(!p)return true;
      if(p->offset+p->size>=p->total)return false;
    }
    return false;
  }
  bool pending(uint32_t now,bool hot) {
    expire(now);const unsigned window=ahead(hot);uint32_t offset;
    for(const auto &w:wants)if(w.live&&!(hot&&w.background)&&missing(w,window,offset))return true;
    return false;
  }
  bool needed(const Piece &p,unsigned window)const {
    for(const auto &w:wants)if(w.live&&p.offset>=w.offset&&p.offset-w.offset<window*Chunk&&!memcmp(w.sha,p.sha,32))return true;
    return false;
  }
  bool remember(const uint8_t *sha,uint32_t screen,uint32_t offset,bool background,uint32_t now) {
    Want *slot=nullptr;
    for(auto &w:wants)if(w.live&&w.screen==screen){slot=&w;break;}
    if(!slot)for(auto &w:wants)if(!w.live){slot=&w;break;}
    // A picture that is on a screen now outranks one copied in advance.
    if(!slot&&!background)for(auto &w:wants)if(w.background){slot=&w;break;}
    if(!slot)return false;
    memcpy(slot->sha,sha,32);slot->screen=screen;slot->offset=offset;slot->background=background;slot->asked=now;slot->live=true;return true;
  }
  static Response waiting(bool hold) {
    Response out;out.status=202;out.length=size_t(snprintf(out.fallback,sizeof(out.fallback),"{\"ok\":true,\"wait\":true,\"hold\":%s}",hold?"true":"false"));return out;
  }
  static Response stored(bool yes) {
    Response out;out.length=size_t(snprintf(out.fallback,sizeof(out.fallback),"{\"ok\":true,\"stored\":%s}",yes?"true":"false"));return out;
  }
  // `playing`: copies made in advance stop for the whole game. `hot`: a buzzer
  // window is open, the picture on screen comes one piece at a time, so the
  // air stays free for buttons.
  Response handle(const Request &r,bool hot,bool playing) {
    const bool get=!strcmp(r.method,"GET"),put=!strcmp(r.method,"PUT");
    if(get&&!strcmp(r.route,"media-wants"))return r.device?list(r.now,hot):error("unauthorized",401);
    if(strcmp(r.route,"media")||(!get&&!put))return error("not_found",404);
    if(put&&!r.device)return error("unauthorized",401);
    char text[72]={};uint8_t sha[32];uint32_t offset=0;
    if(!queryText(r.query,"sha",text,sizeof text)||!digest(text,sha)||!queryNumber(r.query,"offset",offset)||offset%Chunk||offset>=MaxFile)return error("bad_request");
    expire(r.now);
    if(get){
      uint32_t screen=0,background=0;
      if(!queryNumber(r.query,"r",screen)||!queryNumber(r.query,"bg",background,true))return error("bad_request");
      if(playing&&background)return waiting(true);
      if(!remember(sha,screen,offset,background!=0,r.now))return error("busy",503);
      touched=r.now;
      Piece *p=find(sha,offset);if(!p)return waiting(false);
      Response out;out.body=TaskMemory::buffer(p->size);if(!out.body)return error("memory",503);
      memcpy(out.body.get(),p->data.get(),p->size);p->used=r.now;
      out.type="application/octet-stream";out.length=p->size;out.total=p->total;
      // The next piece can start travelling before this one is acknowledged.
      if(offset+p->size<p->total)remember(sha,screen,offset+uint32_t(Chunk),background!=0,r.now);
      else for(auto &w:wants)if(w.live&&w.screen==screen)w.live=false;
      return out;
    }
    uint32_t total=0;
    if(!queryNumber(r.query,"total",total)||!total||total>MaxFile||offset>=total||!r.body||r.length!=std::min(size_t(Chunk),size_t(total-offset)))return error("bad_request");
    if(find(sha,offset))return stored(false);
    const unsigned window=ahead(hot);
    Piece probe;memcpy(probe.sha,sha,32);probe.offset=offset;if(!needed(probe,window))return stored(false);
    Piece *slot=nullptr;
    for(auto &p:pieces)if(!p.size){if(!slot||(!slot->data&&p.data))slot=&p;}
    if(!slot)for(auto &p:pieces)if(!needed(p,window)&&(!slot||uint32_t(r.now-p.used)>uint32_t(r.now-slot->used)))slot=&p;
    if(slot&&!slot->data)slot->data=allocate();
    if(!slot||!slot->data)return error("busy",503);
    memcpy(slot->data.get(),r.body,r.length);memcpy(slot->sha,sha,32);slot->offset=offset;slot->total=total;slot->used=touched=r.now;slot->size=r.length;
    return stored(true);
  }
  Response list(uint32_t now,bool hot) {
    expire(now);const unsigned window=ahead(hot);
    Document d(4096);d["ok"]=true;d["slow"]=hot;d["window"]=window;auto out=d.createNestedArray("wants");
    for(const bool background:{false,true})for(const auto &w:wants){
      uint32_t offset;if(!w.live||w.background!=background||(hot&&background)||!missing(w,window,offset))continue;
      char text[65];for(unsigned i=0;i<32;++i)snprintf(text+2*i,3,"%02x",w.sha[i]);
      bool repeated=false;for(auto seen:out)if(!strcmp(seen["sha"]|"",text)&&(seen["offset"]|0u)==offset){repeated=true;break;}
      if(repeated)continue;
      auto item=out.createNestedObject();item["sha"]=text;item["offset"]=offset;
      item["end"]=w.offset+window*uint32_t(Chunk);
    }
    return response(d);
  }
  // Only spare external memory: internal RAM belongs to radio, TLS and flash.
  static TaskMemory::Buffer allocate() {
#ifdef ARDUINO
    if(heap_caps_get_free_size(MALLOC_CAP_SPIRAM)<Chunk+256u*1024u)return TaskMemory::Buffer();
    return TaskMemory::Buffer(static_cast<char*>(heap_caps_malloc(Chunk,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT)));
#else
    return TaskMemory::buffer(Chunk);
#endif
  }
};
}
