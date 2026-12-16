#include <Arduino.h>
#include "Application.h"
#include "runtime/FactoryReset.h"
#include "RuntimeContext.h"
#include "Platform.h"
namespace {
bool recovery=false;
void startRuntime(){BrainRingRuntime::setup();Esp32Platform::enableMarkers();}
BrainRing::Application application({Esp32Platform::begin,
 BrainRingRuntime::initializeResources,startRuntime,BrainRingRuntime::loop,
 Esp32Platform::poll,BrainRingRuntime::suiteActive});
}
void setup(){
 LampReset::Flash flash;
 if(!LampReset::resume(flash)){
   Serial.begin(115200);
   Serial.printf("BrainRing: reset failed at %s. Check flash. Type BR-RESET-RETRY to restart.\n",flash.step);
   recovery=true;
   return;
 }
 if(!flash.reserve())Serial.println("BrainRing: reset marker unavailable");
 if(!application.begin())Serial.println("BrainRing: runtime allocation failed; game disabled");}
void loop(){
 if(recovery){
   static const char retry[]="BR-RESET-RETRY";
   static unsigned pos=0;
   if(Serial.available()){
     int c=Serial.read();
     if(c=='\r'||c=='\n'){
       if(pos==sizeof(retry)-1)ESP.restart();
       pos=0;
     }else if(pos<sizeof(retry)-1&&retry[pos]==c)++pos;
     else pos=sizeof(retry);
   }
   delay(10);return;
 }
 if(application.ready())application.tick();else Esp32Platform::poll(false);delay(1);}
