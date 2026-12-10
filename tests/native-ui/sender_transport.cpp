// Replaces only ESP-NOW and virtual SDK delay. RadioProtocol packet generation,
// retries, real GPIO debounce, round guards and main.cpp stay production code.
#include "stdio_codec.h"
int esp_now_send(const uint8_t* destination,const uint8_t* bytes,size_t count) {
  if(txCallback)txCallback(destination,ESP_NOW_SEND_SUCCESS);
  std::cout<<"PACKET "<<frameHex(bytes,count)<<std::endl;
  std::string response;
  if(!std::getline(std::cin,response))exit(2);
  if(response=="NONE")return ESP_OK;
  std::istringstream frames(response);std::string frame;
  while(std::getline(frames,frame,'|')) {
    std::vector<uint8_t> reply;
    if(!parseFrame(frame,reply)) {std::cerr<<"invalid radio reply\n";exit(2);}
    if(callback)callback(lampMac,reply.data(),reply.size());
  }
  return ESP_OK;
}
void delay(int milliseconds) {tick+=milliseconds;}
#include "LedPowerSwitch.h"
