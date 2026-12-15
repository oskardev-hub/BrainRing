#pragma once
// No Arduino, WLED or global singleton dependencies: the application owns order.
namespace BrainRing {
struct Services {
 void (*startPlatform)();
 bool (*allocateRuntime)();
 void (*startRuntime)();
 void (*tickRuntime)();
 void (*tickPlatform)(bool updating);
 bool (*updating)();
};
class Application {
 Services services;
 bool started=false, attempted=false;
public:
 explicit Application(Services value):services(value){}
 bool begin(){
  if(attempted)return started;
  attempted=true;
  services.startPlatform();
  if(!services.allocateRuntime())return false;
  services.startRuntime();
  started=true;
  return true;
 }
 void tick(){
  if(!started)return;
  // Input arbitration, desktop packets and game deadlines precede maintenance.
  services.tickRuntime();
  services.tickPlatform(services.updating());
 }
 bool ready()const{return started;}
};
}
