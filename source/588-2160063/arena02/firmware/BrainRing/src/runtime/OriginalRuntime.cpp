#include "RuntimeContext.h"
#ifdef ARDUINO
#include <LittleFS.h>
#endif
#include "OriginalRuntime.h"
#include "ScenarioRuntime.h"
#include "../arena/ScenarioService.h"

// The hard-coded «Покоління 12–18» mode was retired in Dec 2026: Bible Arena
// is a game package on the universal engine (docs/arena/GAME-PACKAGE.md).
// This file keeps the small shared duties that lived here (USB reboot gate,
// web-pack worker dispatch) and retires an old mode checkpoint once. Its HTTP
// routes answer 410 so an old console says why it stopped instead of hanging.
// The web-pack upload of Android 588 and older is gone too (the pages are in the
// firmware since 592); its cached copy on LittleFS is deleted once on boot.
namespace BrainRingRuntime {
namespace {
bool retired=false;
}
bool originalActiveLocked(){return false;}
// USB owner command BR-REBOOT (LampPin.h): never while a button window is open
// or an answer is pending.
bool usbRebootAllowed(){
  const uint8_t phase=core.live.phase;
  return phase!=2&&phase!=3&&phase!=6&&!originalWorkBusy();
}
void usbRestart(){Serial.flush();delay(200);ESP.restart();}
bool originalWorkBusy(){return false;}
void runOriginalWork(){}
void originalServiceLocked(uint32_t){}
// While the old mode ran, the ordinary session checkpoint kept the Classic
// state from before it, so Classic resumes exactly there. The old mode's own
// files are never removed here: their team names and scores become a history
// record («Історія»), and a return to 588 still finds the game. They go only
// when the host deletes that record (arena/LegacyOriginal.h).
void restoreOriginalProgress(uint32_t){
  if(retired||!quizFilesystemReady())return;
  retired=true;
#ifdef ARDUINO
  // About 61 KB of the 512 KB game storage held pages for the old Android app.
  for(const char *old:{"/br-web-v1.pack","/br-web-v1.tmp"})if(LittleFS.exists(old)&&LittleFS.remove(old))quizLog("removed old web pack copy");
#endif
  switch(scenarioMigrateLegacyOriginal()){
    case Scenario::LegacyOriginal::Converted:quizLog("OG 588 game kept in history");break;
    case Scenario::LegacyOriginal::Unreadable:quizLog("OG 588 checkpoint unreadable; left untouched");break;
    case Scenario::LegacyOriginal::StorageFailed:retired=false;quizLog("OG 588 history record not written; retry next boot");break;
    default:break;
  }
}
Scenario::Response originalWeb(const Scenario::Request &,const char *,bool,OperatorWeb::Peer,const char *,const char *){
  Scenario::Response out;out.status=410;
  out.length=size_t(snprintf(out.fallback,sizeof out.fallback,"{\"ok\":false,\"err\":\"removed\",\"use\":\"/arena\"}"));
  return out;
}
}
