static void runFor(unsigned milliseconds) {
  const uint32_t until=tick+milliseconds;
  while(int32_t(until-tick)>0&&!sleeping)loop();
}
int main(int argc,char** argv) {
  if(argc!=2)return 2;
  char* end=nullptr;const long slot=strtol(argv[1],&end,10);
  if(!end||*end||slot<0||slot>=4)return 2;
  fixtureMac(unsigned(slot),senderMac);lampChannel=actualChannel=6;
  // Seed an already paired fixture via the production binding codec. HELLO,
  // session admission, options and every subsequent press remain real traffic.
  if(!binding.save(bindingPrefs,lampMac,uint8_t(slot),6,0x00ff00))return 2;
  usbHost=true;setup();runFor(1500);
  std::cout<<"READY "<<unsigned(joined)<<std::endl;
  std::string operation;
  while(std::getline(std::cin,operation)) {
    if(operation=="QUIT")return 0;
    if(operation!="PRESS") {std::cout<<"ERROR"<<std::endl;continue;}
    // Buttons run between user actions on hardware. Deliver a normal idle
    // heartbeat first, so a press captures the current real round beacon.
    runFor(300);levels[BUTTON_GPIO]=LOW;runFor(20);
    levels[BUTTON_GPIO]=HIGH;runFor(250);
    std::cout<<"DONE "<<unsigned(joined)<<std::endl;
  }
}
