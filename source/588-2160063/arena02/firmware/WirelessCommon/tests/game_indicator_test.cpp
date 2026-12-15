#include "GameIndicator.h"
#include <cassert>
using namespace BrainRadio;

int main() {
  auto statePacket=make(BUTTON_CONFIG,12,20,1,false,6);
  statePacket.flags=indicatorStatePacket;
  statePacket.color=0x3400aabb;
  statePacket.brightness=0xfe;
  statePacket.down=1;
  statePacket.quiz=1;
  statePacket.phase=Reading;
  statePacket.pressBrightness=Early;
  statePacket.token=500;
  seal(statePacket);
  Packet decoded;
  assert(decode(reinterpret_cast<const uint8_t*>(&statePacket),sizeof(statePacket),decoded));
  IndicatorState state;
  assert(state.receive(decoded,1000));
  assert(state.question==0xd3fe && state.color==0x00aabb && state.cue==Early);
  assert(!state.receive(decoded,1100));
  decoded.sequence++;
  assert(state.receive(decoded,1200)&&state.eventAt==1000);
  decoded.sequence++;
  decoded.pressBrightness=StageCount;
  assert(state.receive(decoded,1300)&&state.cue==Early);
  decoded.sequence++;
  decoded.brightness++;
  decoded.phase=Open;
  assert(state.receive(decoded,1400)&&state.cue==StageCount&&state.stageAt==1400);
  decoded.sequence--;
  assert(!state.receive(decoded,1500));
  IndicatorStyle style, received;
  const uint8_t settings[]={1,9,50,40,10,0,128,255};
  memcpy(style.bytes,settings,sizeof(settings));
  style.encode(decoded,Queued);
  assert(received.decode(decoded)&&memcmp(style.bytes,received.bytes,8)==0);
  decoded.phase=StageCount;
  assert(!received.decode(decoded));
  style.bytes[3]=0;
  style.encode(decoded,Queued);
  assert(!received.decode(decoded));
}
