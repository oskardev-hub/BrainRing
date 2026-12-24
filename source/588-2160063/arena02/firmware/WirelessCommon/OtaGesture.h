#pragma once
#include <stdint.h>
namespace BrainRadio {
// Consume debounced edges only. Connection at ANY point cancels the gesture.
struct OtaGesture {
 // Includes the 20 ms release debounce, so a contact spike is not a tap.
 static constexpr uint32_t TapMinMs=40;
 bool down=false,armed=false,second=false,eligible=false;uint32_t pressed=0,released=0;
 void reset(bool level=false){down=level;armed=second=eligible=false;}
 bool pending()const{return armed||second;}
 bool poll(uint32_t now,bool level,bool connected){
  if(connected){reset(level);return false;}
  if(armed&&!second&&uint32_t(now-released)>2000)armed=false;
  if(level!=down){
   down=level;
   if(level){pressed=now;eligible=true;second=armed;armed=false;}
   else if(second){second=false;armed=false;}
   else if(eligible&&uint32_t(now-pressed)>=TapMinMs&&uint32_t(now-pressed)<=600){armed=true;released=now;}
  }
  if(down&&second&&uint32_t(now-pressed)>=5000){reset(true);return true;}
  return false;
 }
};
}
