#pragma once
#include "ChargeIndicator.h"
namespace BrainRadio {
// Charge-only boot cannot start the radio merely because the cell crosses
// the recovery threshold while a contact has been held during protection.
class ButtonChargeRuntime {
 bool held=false,window=false;
 uint32_t since=0;
public:
 static constexpr uint32_t WindowMs=10*60*1000;
 bool enter(bool critical,ChargeState reading,bool down,bool& blocked){
  if(!critical||reading==ChargeState::Off)blocked=false;
  if(!hasChargeSignal(reading)||(critical&&blocked))return false;
  held=down;window=false;return true;
 }
 bool cutoff(uint32_t now,bool critical,bool chargeOnly,bool& blocked){
  if(!critical){window=false;blocked=false;return false;}
  if(!chargeOnly)return false;
  if(!window){window=true;since=now;}
  if(uint32_t(now-since)<WindowMs)return false;
  blocked=true;return true;
 }
 bool activate(bool critical,bool down,bool usb){
  if(critical||!down)held=down;
  if(critical)return false;
  const bool pressed=down&&!held;
  if(pressed||usb){held=down;return true;}
  return false;
 }
};
}
