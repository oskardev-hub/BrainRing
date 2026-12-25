#pragma once
#include <stdint.h>
#include <string.h>
// The phone that owns the Bluetooth link ends the open game before an update
// and edits its teams, without a computer or Wi-Fi. SuiteUpdate operation 42,
// payload: action, session u32 LE, team, on. Lamps up to 2160077 answer 5.
namespace PhoneGame {
constexpr uint8_t Operation=42,Payload=7;
enum Action:uint8_t {Report,Finish,Close,TeamActive,TeamAdd};
// Reply byte 19, with Working while an accepted action is still running.
enum State:uint8_t {None,Running,Saving,Finished,Unavailable};
constexpr uint8_t Working=0x80;
// Reply byte 8: what became of the last action.
enum Result:uint8_t {Done,Refused,Failed};
struct Ask {uint8_t action=Report,team=0,on=0;uint32_t session=0;};
inline bool decode(const uint8_t *b,unsigned n,Ask &out){
  if(n!=Payload||b[0]>TeamAdd||b[6]>1||(b[0]!=TeamActive&&(b[5]||b[6])))return false;
  out.action=b[0];memcpy(&out.session,b+1,4);out.team=b[5];out.on=b[6];
  return out.action==Report||out.session;
}
}
namespace BrainRingRuntime {
bool phoneWorkBusy();
bool schedulePhoneWork();
void runPhoneWork();
uint8_t phoneGame(const uint8_t *payload,unsigned length);
void phoneGameStatus(uint8_t *reply);
}
