// Appended to the exact production WirelessRuntime.cpp by the native builder.
// SDK queues/storage/radio are in-memory adapters from full_radio_runtime_test.
// BLE writes exercise ControllerCore::accept, not NimBLE or durable ACK gates.
#include "stdio_codec.h"
#include "InputTimeline.h"

static std::deque<std::vector<uint8_t>> outbound[4];
void toButton(const uint8_t* destination,const uint8_t* bytes,size_t count) {
  const uint8_t broadcastMac[6]={255,255,255,255,255,255};
  for(unsigned slot=0;slot<4;slot++) {
    uint8_t mac[6];fixtureMac(slot,mac);
    if(memcmp(destination,mac,6)&&memcmp(destination,broadcastMac,6))continue;
    // A bounded virtual SDK queue. Overflow is a fixture error, never silently
    // replace a real frame with synthetic ACK/state or drop a verdict.
    if(outbound[slot].size()>=64) {std::cerr<<"receiver output overflow\n";exit(2);}
    outbound[slot].emplace_back(bytes,bytes+count);
  }
}
static void pollController() {
  receiverTick(clockMs);
  BrainRadio::InputEvent edges[64];
  const int count=wirelessEvents(edges);
  InputTimeline inputs;
  for(int i=0;i<count;i++)inputs.push(edges[i]);
  if(inputs.discardOverflow()) {std::cerr<<"input overflow\n";exit(2);}
  while(inputs.count) {
    const auto event=inputs.take();
    if(event.down&&event.id<core.teamCount)core.press(event.id,event.at);
  }
  core.tick(clockMs);
}
static std::string takeReplies(unsigned slot) {
  std::string result;
  while(!outbound[slot].empty()) {
    const auto& bytes=outbound[slot].front();
    if(!result.empty())result+='|';
    result+=frameHex(bytes.data(),bytes.size());outbound[slot].pop_front();
  }
  return result.empty()?"NONE":result;
}
int main() {
  blePeer.connect(7);initializeWiredPull();initializeWireless();inputMode=2;
  core.lamp.mode=false;core.newGame(clockMs,true);
  for(unsigned slot=0;slot<4;slot++) {
    uint8_t mac[6];fixtureMac(slot,mac);
    if(!roster.bind(slot,mac,slot))return 2;
  }
  if(!save(roster))return 2;
  pollController();
  std::string line;
  while(std::getline(std::cin,line)) {
    std::istringstream request(line);std::string operation;request>>operation;
    if(operation=="QUIT")return 0;
    if(operation=="WRITE") {
      std::string hex;std::vector<uint8_t> bytes;request>>hex;
      if(!parseFrame(hex,bytes)||bytes.size()!=20) {std::cout<<"ERROR"<<std::endl;continue;}
      const bool accepted=core.accept(bytes.data(),bytes.size(),clockMs);
      uint8_t reply[5]={uint8_t(accepted?0x41:0x45),4,bytes[17],bytes[18],3};
      // ACK here means Core accepted this command. Durability is separately
      // covered by the production SettingsRuntime and NVS fault tests.
      std::cout<<frameHex(reply,accepted?4:5)<<std::endl;
      sendWakeContext(broadcast);
    } else if(operation=="READ") {
      unsigned characteristic=0;request>>characteristic;uint8_t bytes[20];
      if(characteristic==3)core.snapshot(bytes,clockMs);
      else if(characteristic>=4&&characteristic<=8) {
        const uint8_t kinds[5]={0x43,0x46,0x47,0x53,0x48};
        core.config(kinds[characteristic-4],bytes);
      } else {std::cout<<"ERROR"<<std::endl;continue;}
      std::cout<<frameHex(bytes,sizeof(bytes))<<std::endl;
    } else if(operation=="TIME") {
      uint32_t advance=0;
      if(!(request>>advance)||advance>60000) {std::cout<<"ERROR"<<std::endl;continue;}
      clockMs+=advance;pollController();sendWakeContext(broadcast);
      std::cout<<"OK"<<std::endl;
    } else if(operation=="PACKET") {
      unsigned slot=4;std::string hex;std::vector<uint8_t> bytes;request>>slot>>hex;
      if(slot>=4||!parseFrame(hex,bytes)) {std::cout<<"ERROR"<<std::endl;continue;}
      uint8_t mac[6];fixtureMac(slot,mac);++clockMs;
      toReceiver(mac,bytes.data(),bytes.size());pollController();
      std::cout<<takeReplies(slot)<<std::endl;
    } else if(operation=="STATE") {
      std::cout<<unsigned(core.live.phase)<<' '<<unsigned(core.live.team)<<' '
               <<core.question<<' '<<core.scores[0]<<' '<<core.scores[1]<<' '
               <<unsigned(core.queueCount)<<std::endl;
    } else std::cout<<"ERROR"<<std::endl;
  }
}
