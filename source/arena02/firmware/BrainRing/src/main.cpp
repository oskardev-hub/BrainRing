#include <Arduino.h>
#include "Application.h"
#include "RuntimeContext.h"
#include "Platform.h"
namespace {
void startRuntime(){BrainRingRuntime::setup();Esp32Platform::enableMarkers();}
BrainRing::Application application({Esp32Platform::begin,
 BrainRingRuntime::initializeResources,startRuntime,BrainRingRuntime::loop,
 Esp32Platform::poll,BrainRingRuntime::suiteActive});
}
void setup(){if(!application.begin())Serial.println("BrainRing: runtime allocation failed; game disabled");}
void loop(){if(application.ready())application.tick();else Esp32Platform::poll(false);delay(1);}
