#pragma once
#include "../../../WirelessCommon/RadioProtocol.h"
namespace BrainRingRuntime {
// Do not promote a contact captured in READING to a winning press after OPEN,
// or penalize an OPEN contact in READING. Phase is the last observed beacon;
// ambiguous transition-window contacts are discarded, never guessed.
inline bool acceptRoundInput(const BrainRadio::Packet&p,uint32_t boot,uint16_t round,uint8_t phase,bool game){
 return BrainRadio::roundStateMatches(p,boot,round,game)&&((p.phase==0)==(phase==0));
}
// A waking team's contact predates its first authenticated controller beacon.
// It has no proven reading-phase origin: never assess a false-start penalty
// for such an ambiguous contact. Host controls retain their existing policy.
inline bool acceptWakeInput(const BrainRadio::Packet&p,uint8_t role,uint32_t boot,uint32_t generation,uint8_t phase,bool game){
  return (role==BrainRadio::HOST_ROLE||phase!=0)&&BrainRadio::wakeStateMatches(p,boot,generation,phase,game);
}
}
