#pragma once
#include <stdint.h>
#include <string.h>
#include <Preferences.h>
#include <esp_system.h>
#include <Arduino.h>

// R5: the lamp can apply a new PIN by restarting itself on the owner's USB
// command, so nobody has to reach the lamp's power plug. The runtime decides
// whether a restart is safe now (no open button window) and performs it.
namespace BrainRingRuntime { bool usbRebootAllowed(); void usbRestart(); }
namespace LampPin {
// A pending rotation survives loss of power until both trust stores are cleared.
inline bool prepare() {
  Preferences n;
  if (!n.begin("br-pin",false)) return false;
  uint32_t next=n.getUInt("pending",0);
  if (!next && n.isKey("pin")) {
    const auto pin=n.getUInt("pin",0);
    return pin>=100000 && pin<=999999;
  }
  if (!next) {
    do { next=100000+esp_random()%900000; } while(next==123456);
    if(n.putUInt("pending",next)!=4) return false;
  }
  Preferences web;
  if(!web.begin("bropr",false)) return false;
  return !web.isKey("trust1") || web.remove("trust1");
}
template<class Clear> bool activate(Clear clear,uint32_t &pin) {
  Preferences n;
  if(!n.begin("br-pin",false)) return false;
  const auto next=n.getUInt("pending",0);
  if(next && (next<100000 || next>999999 || !clear() ||
      n.putUInt("pin",next)!=4 || !n.remove("pending"))) return false;
  pin=n.getUInt("pin",0);
  return pin>=100000 && pin<=999999;
}
// Called only by the USB console, outside TLS binary payloads.
inline void input(char c) {
  static char line[18]={};
  static unsigned len=0;
  static uint32_t at=0;
  if(uint32_t(millis()-at)>3000) len=0;
  at=millis();
  if(c=='\r') return;
  if(c!='\n') {
    if(len<sizeof(line)-1) line[len++]=c;
    else len=sizeof(line);
    return;
  }
  const unsigned count=len;
  len=0;
  if(count>=sizeof(line)) return;
  line[count]=0;
  if(!strcmp(line,"BR-OWNER?")) {
    Serial.println("BR-OWNER LAMP-1");
    return;
  }
  if(!strcmp(line,"BR-REBOOT")) {
    Preferences n;
    const bool pending=n.begin("br-pin",false) && n.isKey("pending");
    if(!pending) Serial.println("BR-REBOOT NONE");
    else if(!BrainRingRuntime::usbRebootAllowed()) Serial.println("BR-REBOOT BUSY");
    else { Serial.println("BR-REBOOT OK"); BrainRingRuntime::usbRestart(); }
    return;
  }
  if(strncmp(line,"BR-PIN",6)) return;
  Preferences n;
  if(!n.begin("br-pin",false)) return;
  if(!strcmp(line,"BR-PIN?")) {
    uint32_t pin=n.getUInt("pin",0);
    if(pin && !n.isKey("pending")) Serial.printf("BR-PIN %06lu\n",(unsigned long)pin);
    else Serial.println("BR-PIN REBOOT");
    return;
  }
  if(count!=13 || line[6]!=' ') return;
  uint32_t next=0;
  for(unsigned i=7;i<13;i++) {
    if(line[i]<'0'||line[i]>'9') return;
    next=next*10+line[i]-'0';
  }
  memset(line,0,sizeof(line));
  if(next<100000 || next==123456 || next%111111==0 || next==n.getUInt("pin",0) ||
     n.putUInt("pending",next)!=4) Serial.println("BR-PIN ERROR");
  else Serial.println("BR-PIN REBOOT");
}
}
