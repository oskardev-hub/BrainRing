#include <Arduino.h>
#include "Application.h"
#include "runtime/FactoryReset.h"
#include "RuntimeContext.h"
#include "Platform.h"
namespace {
void startRuntime(){BrainRingRuntime::setup();Esp32Platform::enableMarkers();}
BrainRing::Application application({Esp32Platform::begin,
 BrainRingRuntime::initializeResources,startRuntime,BrainRingRuntime::loop,
 Esp32Platform::poll,BrainRingRuntime::suiteActive});
}
void setup(){
 LampReset::Flash flash;
 if(!LampReset::resume(flash)){
   Serial.begin(115200);
   Serial.println("BrainRing: reset storage error. Check flash and restart.");
   // Never open the game or radios on partially erased storage.
   for(;;)delay(1000);
 }
 if(!application.begin())Serial.println("BrainRing: runtime allocation failed; game disabled");}
void loop(){if(application.ready())application.tick();else Esp32Platform::poll(false);delay(1);}
