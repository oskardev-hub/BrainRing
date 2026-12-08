#pragma once
#include <stddef.h>
#include <stdint.h>

// Browser operator/projector API entry points (implemented in OperatorWeb.cpp).
namespace OperatorWeb {
enum class Route : uint8_t { Public, Pair, State, Command, Logout };
struct Reply { int status = 200; };
constexpr size_t MaxReply = 9216; // 32 teams with 96-byte names fit with margin
// Polled replies (projector 2-5 Hz, console) for a usual roster fit in this; a
// bigger roster retries with MaxReply. Commands always use MaxReply: they are
// executed once and must not be rendered twice.
constexpr size_t PollReply = 2560;
}

namespace BrainRingRuntime {
void operatorBegin();
uint16_t operatorPairingCode();
OperatorWeb::Reply operatorWeb(OperatorWeb::Route route, const char *token, bool brHeader,
                               const char *body, char *out, size_t cap);
}
