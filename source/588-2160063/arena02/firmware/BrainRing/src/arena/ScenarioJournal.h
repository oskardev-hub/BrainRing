#pragma once
#include "ScenarioCheckpoint.h"

namespace Scenario {
// Full history stores public audit fields; effect rollback's `aux` remains in
// the atomic Game tail. A reason-free score record is 21 bytes, not a raw struct.
struct Journal {
  Files &files;
  static constexpr size_t Header=16,MinRecord=21,Record=36,ReadChunk=8192;
  static constexpr uint32_t MaxEntries=12000;
  TaskMemory::Buffer offsetsMemory;
  uint32_t cachedSession=0,cachedCount=0;
  size_t cachedBytes=Missing,validEnd=Header;
  bool complete=false;
  explicit Journal(Files &f):files(f){}
  uint32_t *offsets(){return reinterpret_cast<uint32_t*>(offsetsMemory.get());}
  void invalidate(){cachedSession=0;cachedBytes=Missing;cachedCount=0;complete=false;validEnd=Header;}
  static uint32_t checksum(const uint8_t *bytes,size_t n,uint32_t session,uint32_t seq) {
    uint8_t joined[Record+8];memcpy(joined,bytes,n);
    SettingsJournal<1>::putNumber(joined+n,session);SettingsJournal<1>::putNumber(joined+n+4,seq);
    return SettingsRecord::crc(joined,n+8);
  }
  static bool validEntry(const JournalEntry &e,uint32_t seq) {
    return e.seq==seq&&e.kind<=Stake&&e.team>=-1&&e.team<int(MaxTeams)&&e.q>=-1&&e.q<int(MaxQuestions)&&
      e.delta>=ControllerCore::ScoreMin&&e.flags<=7&&(e.ability==255||e.ability<MaxAbilities)&&
      e.count>=-99&&e.count<=99&&(!e.target||e.target<seq)&&memchr(e.reason,0,sizeof e.reason)&&
      utf8(e.reason,strnlen(e.reason,sizeof e.reason));
  }
  static size_t encode(const JournalEntry &e,uint32_t session,uint8_t *out) {
    const size_t reason=strnlen(e.reason,sizeof e.reason),size=MinRecord+reason;
    out[0]=uint8_t(size);ScoreJournal::put(out+1,uint32_t(e.delta),4);ScoreJournal::put(out+5,e.target,4);
    ScoreJournal::put(out+9,uint16_t(e.q),2);out[11]=uint8_t(e.team);out[12]=e.kind;
    ScoreJournal::put(out+13,uint16_t(e.count),2);out[15]=e.ability;out[16]=e.flags;
    if(reason)memcpy(out+17,e.reason,reason);
    SettingsJournal<1>::putNumber(out+size-4,checksum(out,size-4,session,e.seq));return size;
  }
  static bool decode(const uint8_t *in,size_t size,uint32_t session,uint32_t seq,JournalEntry &e) {
    if(size<MinRecord||size>Record||in[0]!=size||SettingsJournal<1>::number(in+size-4)!=checksum(in,size-4,session,seq))return false;
    e=JournalEntry();e.seq=seq;const uint32_t raw=ScoreJournal::get(in+1,4);
    e.delta=int32_t(raw<=INT32_MAX?int64_t(raw):int64_t(raw)-4294967296LL);e.target=ScoreJournal::get(in+5,4);
    e.q=int16_t(uint16_t(ScoreJournal::get(in+9,2)));e.team=int8_t(in[11]);e.kind=in[12];
    e.count=int16_t(uint16_t(ScoreJournal::get(in+13,2)));e.ability=in[15];e.flags=in[16];
    memcpy(e.reason,in+17,size-MinRecord);return validEntry(e,seq);
  }
  bool header(uint32_t session,bool create=false) {
    const auto path=journalPath(session);uint8_t h[Header]={};
    if(files.size(path)==Missing){
      if(!create)return false;memcpy(h,"BRJ2",4);SettingsJournal<1>::putNumber(h+4,session);SettingsJournal<1>::putNumber(h+8,2);
      SettingsJournal<1>::putNumber(h+12,SettingsRecord::crc(h,12));uint8_t check[Header];const auto temp=path+".tmp";
      invalidate();return files.write(temp,h,sizeof h)&&files.read(temp,0,check,sizeof check)&&!memcmp(h,check,sizeof h)&&files.replace(temp,path);
    }
    return files.size(path)>=Header&&files.read(path,0,h,sizeof h)&&!memcmp(h,"BRJ2",4)&&SettingsJournal<1>::number(h+4)==session&&
      SettingsJournal<1>::number(h+8)==2&&SettingsJournal<1>::number(h+12)==SettingsRecord::crc(h,12);
  }
  // Chunked index construction avoids opening the flash file for every small
  // record. A corrupt suffix remains visible to the checkpoint recovery gate.
  bool index(uint32_t session) {
    const auto path=journalPath(session);const size_t total=files.size(path);
    if(cachedSession==session&&cachedBytes==total)return true;
    if(!header(session)||total>Header+size_t(MaxEntries)*Record)return false;
    if(!offsetsMemory)offsetsMemory=TaskMemory::buffer((MaxEntries+1)*sizeof(uint32_t));
    auto chunk=TaskMemory::buffer(ReadChunk);if(!offsetsMemory||!chunk)return false;
    cachedSession=session;cachedBytes=total;cachedCount=0;validEnd=Header;complete=false;offsets()[0]=Header;
    size_t position=Header,base=Missing,loaded=0;JournalEntry entry;
    while(position<total&&cachedCount<MaxEntries){
      if(base==Missing||position<base||position>=base+loaded){base=position;loaded=std::min(ReadChunk,total-base);if(!files.read(path,base,chunk.get(),loaded)){invalidate();return false;}}
      const size_t length=uint8_t(chunk.get()[position-base]);
      if(length<MinRecord||length>Record||length>total-position)break;
      if(length>base+loaded-position){base=position;loaded=std::min(ReadChunk,total-base);if(!files.read(path,base,chunk.get(),loaded)){invalidate();return false;}}
      if(!decode(reinterpret_cast<uint8_t*>(chunk.get()+position-base),length,session,cachedCount+1,entry))break;
      position+=length;offsets()[++cachedCount]=uint32_t(position);
    }
    validEnd=position;complete=position==total;return true;
  }
  bool read(uint32_t session,uint32_t seq,JournalEntry &entry) {
    if(!seq||seq>MaxEntries||!index(session)||seq>cachedCount)return false;
    const size_t begin=offsets()[seq-1],size=offsets()[seq]-begin;uint8_t data[Record];
    return files.read(journalPath(session),begin,data,size)&&decode(data,size,session,seq,entry);
  }
  template<class Visitor> bool each(uint32_t session,uint32_t first,uint32_t last,Visitor visit) {
    if(first>last)return true;if(!first||!index(session)||last>cachedCount)return false;
    auto chunk=TaskMemory::buffer(ReadChunk);if(!chunk)return false;
    const auto path=journalPath(session);size_t base=Missing,loaded=0;JournalEntry entry;
    for(uint32_t seq=first;seq<=last;++seq){const size_t begin=offsets()[seq-1],size=offsets()[seq]-begin;
      if(base==Missing||begin<base||begin+size>base+loaded){base=begin;loaded=std::min(ReadChunk,validEnd-base);if(!files.read(path,base,chunk.get(),loaded))return false;}
      if(!decode(reinterpret_cast<uint8_t*>(chunk.get()+begin-base),size,session,seq,entry)||!visit(entry))return false;
    }return true;
  }
  bool truncateAt(uint32_t session,uint32_t count) {
    if(!index(session)||count>cachedCount)return false;
    const size_t size=offsets()[count];if(!files.truncate(journalPath(session),size))return false;
    cachedBytes=validEnd=size;cachedCount=count;complete=true;return true;
  }
  bool append(const Game &snapshot,uint32_t committed=0) {
    if(!active(snapshot)||!snapshot.sessionId)return true;
    if(snapshot.nextSeq>MaxEntries+1||!snapshot.nextSeq||snapshot.journalCount>JournalCapacity||snapshot.journalCount>=snapshot.nextSeq||
      !header(snapshot.sessionId,committed==0)||!index(snapshot.sessionId))return false;
    const uint32_t target=snapshot.nextSeq-1,first=snapshot.nextSeq-snapshot.journalCount;
    // Only an uncommitted tail may be discarded or reconstructed. A read
    // error or a short/corrupt committed prefix is never a fresh journal.
    if(cachedCount<committed||target<committed||cachedCount+1<first)return false;
    if(cachedCount>target||!complete){if(!truncateAt(snapshot.sessionId,std::min(cachedCount,target)))return false;}
    const uint32_t oldCount=cachedCount;if(oldCount==target)return true;size_t bytes=0;
    for(uint32_t seq=oldCount+1;seq<=target;++seq){const auto &e=snapshot.journal[seq-first];if(!validEntry(e,seq))return false;bytes+=MinRecord+strlen(e.reason);}
    if(files.free()<bytes+2*Checkpoint::Size)return false;
    auto batch=TaskMemory::internalBuffer(bytes);if(!batch)return false;size_t at=0;
    for(uint32_t seq=oldCount+1;seq<=target;++seq)at+=encode(snapshot.journal[seq-first],snapshot.sessionId,reinterpret_cast<uint8_t*>(batch.get()+at));
    if(!files.write(journalPath(snapshot.sessionId),batch.get(),bytes,true)){invalidate();return false;}
    auto verify=TaskMemory::internalBuffer(bytes);const size_t begin=validEnd;
    if(!verify||!files.read(journalPath(snapshot.sessionId),begin,verify.get(),bytes)||memcmp(batch.get(),verify.get(),bytes)){invalidate();return false;}
    at=0;for(uint32_t seq=oldCount+1;seq<=target;++seq){at+=uint8_t(batch.get()[at]);offsets()[seq]=uint32_t(begin+at);}
    cachedCount=target;cachedBytes=validEnd=begin+bytes;complete=true;return true;
  }
  bool recover(const Game &snapshot) {
    if(!active(snapshot))return true;
    if(!snapshot.nextSeq||snapshot.nextSeq>MaxEntries+1||!header(snapshot.sessionId,snapshot.nextSeq==1)||!index(snapshot.sessionId))return false;
    const uint32_t committed=snapshot.nextSeq-1;if(cachedCount<committed)return false;
    if(cachedCount>committed||!complete)return truncateAt(snapshot.sessionId,committed);return true;
  }
  bool net(const Game &g,unsigned q,int64_t *out) {
    memset(out,0,sizeof(int64_t)*MaxTeams);const uint32_t first=g.nextSeq-g.journalCount;
    auto add=[&](const JournalEntry &e){if(e.q==int(q)&&e.team>=0&&e.team<int(g.teams)){
      if((e.delta>0&&out[unsigned(e.team)]>INT64_MAX-e.delta)||(e.delta<0&&out[unsigned(e.team)]<INT64_MIN-e.delta))return false;
      out[unsigned(e.team)]+=e.delta;}return true;};
    if(first>1&&!each(g.sessionId,1,first-1,add))return false;
    for(unsigned i=0;i<g.journalCount;++i)if(!add(g.journal[i]))return false;return true;
  }
};
} // namespace Scenario
