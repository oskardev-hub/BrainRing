#pragma once
#include <stddef.h>
#include <stdint.h>
struct ControllerCore;
namespace Arena { struct Game; }

// Browser operator/projector API entry points (implemented in OperatorWeb.cpp).
namespace OperatorWeb {
enum class Route : uint8_t { Public, Pair, State, Command, Logout };
struct Peer {
  bool tls;
  uint32_t address;
  const char *cookies;
  Peer(bool secure=false,uint32_t ip=0,const char *header=nullptr) : tls(secure),address(ip),cookies(header) {}
};
struct Reply { int status = 200; char cookie[33] = {}; bool clearCookie = false; };
constexpr size_t MaxReply = 9216; // 32 teams with 96-byte names fit with margin
// Polled replies (projector 2-5 Hz, console) for a usual roster fit in this; a
// bigger roster retries with MaxReply. Commands always use MaxReply: they are
// executed once and must not be rendered twice.
constexpr size_t PollReply = 6144; // a running tournament adds its board (about 3 KB)
}

namespace BrainRingRuntime {
void operatorBegin();
bool operatorAccessRead(uint8_t index, uint8_t *frame);
bool operatorAccessDecide(uint8_t action, uint32_t id);
void operatorAccessUpdate(uint32_t now);
// Bible Arena tournament (state in OperatorApi::State, saved by the settings worker).
void operatorArenaSync(uint32_t now);
bool operatorArenaActive();
bool operatorRetireFixedArenaLocked(uint32_t now);
bool operatorArenaSetupLocked();
bool operatorArenaHostControlLocked();
bool operatorClassicActionAllowedLocked(uint8_t action);
void operatorArenaClassicRules(ControllerCore &copy);
bool operatorArenaCurrentLocked();
bool operatorArenaPendingLocked(uint8_t *record, uint32_t &signature);
void operatorArenaCaptureLocked(uint8_t *record, uint32_t &signature);
void operatorArenaCheckpointCaptureLocked(Arena::Game &out);
void operatorArenaCheckpointRestoreLocked(const Arena::Game &value);
void operatorArenaStored(uint32_t signature, bool active);
bool operatorArenaRestore(const uint8_t *record, uint32_t now);
void restoreArenaProgress(uint32_t now); // SettingsRuntime.cpp
OperatorWeb::Reply operatorWeb(OperatorWeb::Route route, const char *token, bool brHeader,
                               const char *body, char *out, size_t cap, OperatorWeb::Peer peer = {});
}
