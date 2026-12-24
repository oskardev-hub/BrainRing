#pragma once
#include "ControllerCore.h"

namespace ScopedBle {
// One ATT notification at the default 23-byte MTU. UUID discovery is the
// capability negotiation. Legacy clients continue using the original status UUID.
constexpr char StatusUuid[] = "91510019-19aa-4410-b503-74da6065c010";
constexpr uint8_t Snapshot = 0x58;

// Initial score read, before the first 0x70 owner notification. A parked
// checkpoint otherwise has exactly the same status bytes as a real final.
// Ordinary reads are byte-for-byte unchanged. A 602 reader ignores bytes
// 12..18 and still validates the checksum, scores and question normally.
inline void config(const ControllerCore &core,uint8_t kind,uint8_t *p,bool recoveryBlocked) {
  core.config(kind,p);
  if(kind==0x46){
    // A tournament or a PC may run a longer clock than the phone's settings
    // screen allows (120/300 s). The phone drops the link on such a read, so
    // report the nearest allowed value; the live snapshot has the real time.
    const uint16_t answer=uint16_t(p[15])|(uint16_t(p[16])<<8);
    const uint16_t shown=answer>300?300:answer&&answer<3?3:answer;
    if(p[14]<=120&&shown==answer)return;
    if(p[14]>120)p[14]=120;
    p[15]=uint8_t(shown);p[16]=uint8_t(shown>>8);
    ControllerCore::checksum(p);
    return;
  }
  if(kind!=0x53||!recoveryBlocked||core.live.phase!=7)return;
  p[12]=0xc0;p[13]=core.live.roundToken;p[14]=core.live.phase;
  for(unsigned i=0;i<4;++i)p[15+i]=uint8_t(core.generation>>(8*i));
  ControllerCore::checksum(p);
}

inline void snapshot(const ControllerCore &core, uint8_t *p, uint32_t now) {
  uint8_t legacy[20];
  core.snapshot(legacy, now);
  p[0] = Snapshot;
  p[1] = legacy[4];
  p[2] = (legacy[2] & 7) | ((legacy[19] & 1) << 3) | ((legacy[18] & 15) << 4);
  p[3] = (legacy[3] & 63) | (legacy[6] == 48 ? 64 : 0) | ((legacy[12] & 1) << 7);
  p[4] = (legacy[5] & 15) | (legacy[18] & 0xf0);
  p[5] = legacy[7];
  p[6] = legacy[8];
  p[7] = legacy[9];
  p[8] = legacy[10];
  p[9] = legacy[11];
  p[10] = legacy[13];
  uint32_t queue = 0;
  for (unsigned i = 0; i < 4; ++i)
    queue |= uint32_t(legacy[14 + i] & 63) << (6 * i);
  for (unsigned i = 0; i < 3; ++i)
    p[11 + i] = uint8_t(queue >> (8 * i));
  p[14] = uint8_t(core.question);
  p[15] = uint8_t(core.question >> 8);
  for (unsigned i = 0; i < 4; ++i)
    p[16 + i] = uint8_t(core.generation >> (8 * i));
}
}
