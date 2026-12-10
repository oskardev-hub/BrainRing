#pragma once
#include "OperatorWeb.h"
namespace Scenario {struct Request;struct Response;}
namespace BrainRingRuntime {
constexpr size_t OriginalCmdMax=3072, OriginalDocMax=12288;
bool originalActiveLocked();
void restoreOriginalProgress(uint32_t now);
void originalServiceLocked(uint32_t now);
bool originalWorkBusy();
bool scheduleOriginalWork();
void runOriginalWork();
Scenario::Response originalWeb(const Scenario::Request &,const char *token,bool marker,OperatorWeb::Peer,const char *origin,const char *host);
}
