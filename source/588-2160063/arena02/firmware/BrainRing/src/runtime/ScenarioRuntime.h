#pragma once
#include <stdint.h>
#include <stddef.h>
#include "OperatorWeb.h"
struct ControllerCore;
namespace Scenario {struct Game;struct CommandLedger;struct Request;struct Response;}
namespace BrainRingRuntime {
void scenarioBegin();
uint8_t scenarioMigrateLegacyOriginal();
bool scenarioActiveLocked();
constexpr uint8_t TeamRecoveryBlocked=0xc0;
uint8_t scenarioTeamFlagsLocked();
uint32_t scenarioSessionLocked();
bool scenarioCurrentLocked();
bool scenarioRecoveryFailedLocked();
bool sessionRecoveryBlockedLocked();
void sessionRecoveryResetLocked();
void scenarioSyncLocked(uint32_t now);
int scenarioPressLocked(unsigned team,uint32_t now);
int scenarioTickLocked(uint32_t now);
int scenarioHostEdgeLocked(bool down,uint32_t now);
int scenarioHostPollLocked(uint32_t now);
int scenarioHostTapLocked(uint32_t now);
void scenarioCancelHostLocked();
void scenarioClassicRulesLocked(ControllerCore &copy);
void scenarioCaptureLocked(Scenario::Game &,Scenario::CommandLedger &,uint32_t now);
void scenarioStoredLocked(const Scenario::Game &,bool ok);
bool scenarioSave(const uint8_t *classic,const ControllerCore &captured,const Scenario::Game &,const Scenario::CommandLedger &);
bool scenarioLoad(uint8_t *record,bool &exists);
// Free settings space held by spare copies of a checkpoint proven on the filesystem.
bool scenarioReclaimStorage();
bool scenarioRestoreLocked(const Scenario::Game &,const Scenario::CommandLedger &,uint32_t now);
Scenario::Response scenarioWeb(const Scenario::Request &,const char *token,bool brHeader,OperatorWeb::Peer peer,const char *origin,const char *host);
// False when the access list is momentarily locked: not an answer about the browser.
bool operatorAuthorizedDevice(const char *token,OperatorWeb::Peer peer,uint32_t &device);
void scenarioStageLight(uint32_t now); // loop task: colours for halls that follow the stage lights
void scenarioHardware(uint32_t now); // loop task: refresh the console's button summary
bool operatorFixedArenaActive();
}
