#pragma once
#include <stdint.h>
#include <stddef.h>
#include <string.h>
// ArtDmx is a DMX transport, not a scene-ID API. Map channels in MagicQ once.
struct ArtNetConfig {
  static const unsigned EVENTS = 16, SIZE = 84;
  bool enabled = false, broadcast = false, discovery = false;
  uint8_t target[4] = {192,168,1,100};
  uint16_t universe = 64, pulseMs = 100; // zero-based Art-Net Port-Address: Net 0, Sub 4, Uni 0
  uint8_t fixtures = 12; // 1..165, channels 17..511
  uint16_t channel[EVENTS]; // 0 disables an event, otherwise user-facing 1..512
  uint8_t value[EVENTS], hold[EVENTS];
  ArtNetConfig() { for (unsigned i=0;i<EVENTS;i++) { channel[i]=i+1; value[i]=255; hold[i]=0; } }
  bool valid() const {
    if (universe>32767 || pulseMs<50 || pulseMs>5000 || fixtures<1 || fixtures>165 || target[0]==0 || target[0]>=224) return false;
    for(unsigned i=0;i<EVENTS;i++) if(channel[i]>512 || hold[i]>1) return false;
    return true;
  }
  static uint32_t hash(const uint8_t *p, unsigned n) { uint32_t h=2166136261u; while(n--) h=(h^*p++)*16777619u; return h; }
  void encode(uint8_t *b) const {
    memset(b,0,SIZE); b[0]='A'; b[1]='R'; b[2]=1; b[3]=discovery?2:broadcast?1:0; b[4]=enabled;
    memcpy(b+5,target,4); b[9]=universe; b[10]=universe>>8; b[11]=pulseMs; b[12]=pulseMs>>8; b[13]=fixtures; b[14]=0xa5;
    for(unsigned i=0;i<EVENTS;i++) { unsigned j=16+4*i; b[j]=channel[i]; b[j+1]=channel[i]>>8; b[j+2]=value[i]; b[j+3]=hold[i]; }
    uint32_t h=hash(b,SIZE-4); for(unsigned i=0;i<4;i++) b[SIZE-4+i]=h>>(i*8);
  }
  static bool decode(const uint8_t *b, size_t n, ArtNetConfig &out) {
    if(n!=SIZE || b[0]!='A' || b[1]!='R' || b[2]!=1 || b[3]>2 || b[4]>1) return false;
    uint32_t h=0; for(unsigned i=0;i<4;i++) h|=uint32_t(b[SIZE-4+i])<<(i*8);
    if(h!=hash(b,SIZE-4)) return false;
    ArtNetConfig c; c.discovery=b[3]==2; c.broadcast=b[3]==1; c.enabled=b[4]; memcpy(c.target,b+5,4); c.universe=b[9]|uint16_t(b[10])<<8; c.pulseMs=b[11]|uint16_t(b[12])<<8;
    if(b[14]==0xa5) c.fixtures=b[13]; // Legacy reserved bytes were zero: retain 12.
    for(unsigned i=0;i<EVENTS;i++) { unsigned j=16+4*i; c.channel[i]=b[j]|uint16_t(b[j+1])<<8; c.value[i]=b[j+2]; c.hold[i]=b[j+3]; }
    if(!c.valid()) return false; out=c; return true;
  }
};
struct ArtNetOutput {
  uint8_t data[512]={}, sequence=0;
  uint32_t until=0, gapUntil=0, started=0;
  bool active=false, held=false, gap=false;
  uint16_t activeChannel=0, gapChannel=0;
  uint8_t queue[32]={}, head=0, count=0;
  uint32_t queuedAt[32]={};
  uint32_t dropped=0;
  void clear() { memset(data,0,sizeof(data)); head=count=0; active=held=gap=false; }
  bool push(uint8_t e,uint32_t now=0) {
    if(e>=16 || count>=32) { dropped++; return false; }
    const unsigned tail=(head+count)%32;
    queue[tail]=e;queuedAt[tail]=now;count++;
    return true;
  }
  void dropStale(uint32_t now) {
    while(count && uint32_t(now-queuedAt[head])>=1000) {
      head=(head+1)%32;count--;dropped++;
    }
  }
  void tick(const ArtNetConfig &c,uint32_t now) {
    if(active && !held && int32_t(now-until)>=0) { memset(data,0,sizeof(data)); active=false; gap=true; gapChannel=activeChannel; gapUntil=now+50; }
    if(gap && (int32_t(now-gapUntil)>=0 || (count && c.channel[queue[head]]!=gapChannel))) gap=false;
    // Give repeated/channel-shared events an observable zero interval.
    if(active && count && uint32_t(now-started)>=50) {
      unsigned next=queue[head];
      bool same=c.channel[next] && data[c.channel[next]-1]!=0;
      memset(data,0,sizeof(data)); active=false; gap=same; gapChannel=activeChannel; gapUntil=now+50;
    }
    if(!active && !gap && count) {
      unsigned e=queue[head]; head=(head+1)%32; count--;
      if(c.channel[e]) { memset(data,0,sizeof(data)); data[c.channel[e]-1]=c.value[e]; activeChannel=c.channel[e]; active=true; held=c.hold[e]; started=now; until=now+c.pulseMs; }
    }
  }
  void packet(uint8_t *p,uint16_t universe) {
    memset(p,0,18); memcpy(p,"Art-Net",7); p[9]=0x50; p[11]=14;
    if(++sequence==0) sequence=1;
    p[12]=sequence; p[14]=universe&255; p[15]=(universe>>8)&127; p[16]=2; p[17]=0;
    memcpy(p+18,data,512);
  }
};
// Observe the controller's actual visual/game transitions, never raw queued team clicks.
struct ArtNetObserver {
  int mode=-1, scene=-1; uint32_t key=UINT32_MAX;
  template<class Frame> int observe(const Frame &f,bool lamp) {
    bool change=mode!=-1 && mode!=int(lamp);
    int event=-1;
    if(change) event=lamp?13:12;
    if(mode!=int(lamp)) { mode=lamp; scene=-1; }
    if(!lamp && (scene!=f.scene || key!=f.animationKey)) {
      if(!change && (scene!=-1 || key!=UINT32_MAX))
        event=f.scene==0?0:f.scene==1?1:f.scene==2?(f.team>=1 && f.team<=4?f.team+1:-1):f.scene==3?6:f.scene==4?7:f.scene==6?8:f.scene==8?9:f.scene==9?10:f.scene==7?11:-1;
      scene=f.scene; key=f.animationKey;
    }
    return event;
  }
};
