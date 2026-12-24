#pragma once
#include "MediaRelay.h"

// Small copies of one game's pictures, kept in the firmware slot that is idle
// between updates (docs/architecture/STORAGE-STUDY.md). The update always
// wins: its first erase removes the directory below, so a half-written slot
// reads as "no pictures" and never as a damaged store. The first bytes are
// not an application header, so the bootloader skips the slot.
//
// GET  media-shelf                         pult: what is stored, how much fits
// POST media-shelf?set=&from=              pult: empty it for this game
// PUT  media-shelf?sha=&copy=&offset=&total=  pult: one piece of a copy
// GET  media-copy?sha=                     any screen: size and digest
// GET  media?copy=1&sha=&offset=&r=        any screen: one piece
namespace Scenario {
struct ShelfFlash {
  virtual ~ShelfFlash()=default;
  virtual size_t size()=0;
  virtual bool read(size_t at,void *out,size_t n)=0;
  virtual bool write(size_t at,const void *data,size_t n)=0;
  virtual bool erase(size_t at,size_t n)=0;
  virtual bool digest(size_t at,size_t n,uint8_t *sha256)=0;
};
struct MediaShelf {
  static constexpr size_t Sector=4096,Directory=2*Sector,Chunk=MediaRelay::Chunk;
  static constexpr unsigned MaxFiles=Directory/64-1;
  struct Header {char magic[8];uint32_t set,generation;uint8_t reserved[44];uint32_t crc;};
  struct Entry {uint8_t sha[32],copy[16];uint32_t at,size,reserved,crc;};
  static_assert(sizeof(Header)==64&&sizeof(Entry)==64,"one flash record");
  // Null while the slot may be used; otherwise the reason (told to the pult).
  // Asked again before every sector, so an update or a game never waits.
  using Blocked=const char *(*)(bool write);
  ShelfFlash &flash;Blocked blocked;
  Header head={};Entry entries[MaxFiles];unsigned count=0,used=0;size_t end=Directory;
  struct Upload {uint8_t sha[32]={},copy[16]={};size_t start=0,total=0,next=0;uint32_t at=0;bool live=false;} upload;
  MediaShelf(ShelfFlash &f,Blocked b):flash(f),blocked(b){}

  static uint32_t crc(const void *data,size_t n){
    uint32_t c=~0u;auto p=static_cast<const uint8_t*>(data);
    while(n--){c^=*p++;for(int i=0;i<8;++i)c=c>>1^(c&1?0xedb88320u:0);}return ~c;
  }
  static size_t sectors(size_t n){return (n+Sector-1)/Sector*Sector;}
  static bool good(const Header &h){return !memcmp(h.magic,"BRPICS01",8)&&h.generation&&h.crc==crc(&h,60);}
  void forget(){head=Header();count=used=0;end=Directory;upload.live=false;}
  // An update may have used the slot since the last request: trust only flash.
  bool mount(){
    Header now;
    if(!flash.read(0,&now,sizeof now)||!good(now)){forget();return false;}
    if(!memcmp(&now,&head,sizeof now))return true;
    forget();
    for(;used<MaxFiles;++used){
      Entry e;if(!flash.read(64*(used+1),&e,sizeof e)){forget();return false;}
      const auto *p=reinterpret_cast<const uint8_t*>(&e);bool blank=true;
      for(unsigned i=0;i<sizeof e&&blank;++i)blank=p[i]==0xff;
      if(blank)break;
      // A record cut off by a power loss is skipped; its picture is sent again.
      if(e.crc!=crc(&e,60)||e.at<Directory||e.at%Sector||!e.size||e.size>flash.size()||e.at>flash.size()-e.size)continue;
      entries[count++]=e;end=std::max(end,e.at+sectors(e.size));
    }
    head=now;return true;
  }
  const Entry *find(const uint8_t *sha)const{for(unsigned i=0;i<count;++i)if(!memcmp(entries[i].sha,sha,32))return &entries[i];return nullptr;}
  static Response refuse(const char *why){Document d(256);d["ok"]=false;d["err"]="blocked";d["why"]=why;return response(d,409);}
  static void hex(const uint8_t *in,unsigned n,char *out){for(unsigned i=0;i<n;++i)snprintf(out+2*i,3,"%02x",in[i]);}
  static bool owns(const Request &r){char text[4];return !strcmp(r.route,"media-shelf")||!strcmp(r.route,"media-copy")||(!strcmp(r.route,"media")&&queryText(r.query,"copy",text,sizeof text));}

  Response status(){
    const char *why=blocked(false);if(!why)mount();
    Document d(16384);d["ok"]=true;d["state"]=why?why:"ok";auto files=d.createNestedArray("files");
    if(!why){
      d["set"]=head.set;d["generation"]=head.generation;d["size"]=flash.size()-Directory;d["free"]=flash.size()-end;d["slots"]=MaxFiles-used;
      for(unsigned i=0;i<count;++i){char text[65];hex(entries[i].sha,32,text);files.add(text);}
    }
    return response(d);
  }
  Response reset(const Request &r){
    uint32_t set=0,from=0;if(!queryNumber(r.query,"set",set)||!set||!queryNumber(r.query,"from",from))return error("bad_request");
    if(const char *why=blocked(true))return refuse(why);
    mount();if(head.generation!=from)return error("conflict",409);
    Header next={};memcpy(next.magic,"BRPICS01",8);next.set=set;next.generation=from+1?from+1:1;next.crc=crc(&next,60);
    forget();
    // Sector 0 goes first: from here on nothing in the slot looks complete.
    if(!flash.erase(0,Sector)||!flash.erase(Sector,Sector)||!flash.write(0,&next,sizeof next)||!mount())return error("storage",500);
    return status();
  }
  Response put(const Request &r){
    char text[72]={};uint8_t sha[32],copy[32];uint32_t offset=0,total=0;
    if(!queryText(r.query,"sha",text,sizeof text)||!MediaRelay::digest(text,sha))return error("bad_request");
    if(!queryText(r.query,"copy",text,sizeof text)||!MediaRelay::digest(text,copy))return error("bad_request");
    if(!queryNumber(r.query,"offset",offset)||!queryNumber(r.query,"total",total)||!total||total>flash.size()||offset>=total||offset%Chunk||
       !r.body||r.length!=std::min(size_t(Chunk),size_t(total-offset)))return error("bad_request");
    if(const char *why=blocked(true))return refuse(why);
    if(!mount())return error("conflict",409);
    if(find(sha))return MediaRelay::stored(true);
    if(!offset){
      if(upload.live&&memcmp(upload.sha,sha,32)&&uint32_t(r.now-upload.at)<5000)return error("busy",503);
      if(used>=MaxFiles||end+sectors(total)>flash.size())return error("full",409);
      memcpy(upload.sha,sha,32);memcpy(upload.copy,copy,16);upload.start=end;upload.total=total;upload.next=0;upload.live=true;
    }
    if(!upload.live||memcmp(upload.sha,sha,32)||upload.total!=total||upload.next!=offset||memcmp(upload.copy,copy,16))return error("conflict",409);
    upload.at=r.now;
    for(size_t at=0;at<r.length;at+=Sector){
      if(const char *why=blocked(true)){upload.live=false;return refuse(why);}
      const size_t place=upload.start+offset+at;
      if(!flash.erase(place,Sector)||!flash.write(place,r.body+at,std::min(size_t(Sector),r.length-at))){upload.live=false;return error("storage",500);}
    }
    upload.next+=r.length;
    if(upload.next<total)return MediaRelay::stored(false);
    // The record appears only after the picture reads back intact.
    upload.live=false;uint8_t check[32];
    if(!flash.digest(upload.start,total,check)||memcmp(check,copy,16))return error("storage",500);
    Entry e={};memcpy(e.sha,sha,32);memcpy(e.copy,copy,16);e.at=uint32_t(upload.start);e.size=total;e.crc=crc(&e,60);
    if(blocked(true)||!flash.write(64*(used+1),&e,sizeof e)){forget();return error("storage",500);}
    ++used;entries[count++]=e;end=e.at+sectors(e.size);return MediaRelay::stored(true);
  }
  Response copy(const Request &r,bool playing){
    char text[72]={};uint8_t sha[32];uint32_t offset=0,background=0;
    if(!queryText(r.query,"sha",text,sizeof text)||!MediaRelay::digest(text,sha))return error("bad_request");
    if(!queryNumber(r.query,"offset",offset,true)||!queryNumber(r.query,"bg",background,true))return error("bad_request");
    if(playing&&background)return MediaRelay::waiting(true);
    const Entry *e=blocked(false)||!mount()?nullptr:find(sha);
    if(!e||offset>=e->size)return error("no_copy",404);
    if(!strcmp(r.route,"media-copy")){Document d(256);d["ok"]=true;d["size"]=e->size;char digest[33];hex(e->copy,16,digest);d["digest"]=digest;return response(d);}
    Response out;out.length=std::min(size_t(Chunk),size_t(e->size-offset));out.body=TaskMemory::buffer(out.length);if(!out.body)return error("memory",503);
    if(!flash.read(e->at+offset,out.body.get(),out.length))return error("storage",500);
    out.total=e->size;out.type="application/octet-stream";return out;
  }
  Response handle(const Request &r,bool playing){
    const bool get=!strcmp(r.method,"GET");
    if(strcmp(r.route,"media-shelf"))return get?copy(r,playing):error("not_found",404);
    if(!r.device)return error("unauthorized",401);
    return get?status():!strcmp(r.method,"POST")?reset(r):!strcmp(r.method,"PUT")?put(r):error("not_found",404);
  }
};
}
