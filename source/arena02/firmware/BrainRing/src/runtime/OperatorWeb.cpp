// Runtime glue for the browser operator/projector API (OperatorApi.h).
// HTTP callbacks run on the async TCP task: they only try the game lock for a
// short time and answer 503 rather than delay the game loop. Cues (light/sound)
// are emitted after the lock is released, exactly as the PC UDP console does.
#include "RuntimeContext.h"
#include "OperatorApi.h"
#include "OperatorWeb.h"

namespace BrainRingRuntime {
namespace {
OperatorApi::State op;
uint32_t opBoot = 0;
uint32_t randomWord() { return esp_random(); }
void runtimeQuizEntry(ControllerCore &, uint32_t now) { enterQuiz(now); }
OperatorApi::Flags flagsLocked() {
  OperatorApi::Flags f;
  f.boot = opBoot;
  f.maintenance = suiteActive();
  f.available = !f.maintenance && !desktopActive();
  f.durable = classicCheckpointCurrentLocked();
  f.heapFree = heap_caps_get_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapLargest = heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapMin = heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  return f;
}
bool take() { return lock && xSemaphoreTake(lock, pdMS_TO_TICKS(30)) == pdTRUE; }
} // namespace

void operatorBegin() {
  opBoot = esp_random() | 1;
  Preferences nvs;
  // The pairing code survives restarts so an operator can re-pair after a power
  // cut without the phone; sessions themselves are RAM-only.
  if (nvs.begin("bropr", false)) {
    const uint16_t saved = nvs.getUShort("code", 0);
    if (saved >= 1000 && saved <= 9999) op.access.code = saved;
    else { op.access.rotate(randomWord); nvs.putUShort("code", op.access.code); }
    nvs.end();
  } else {
    op.access.rotate(randomWord);
  }
}

uint16_t operatorPairingCode() { return op.access.code; }
bool operatorCheckPress(uint8_t team, uint32_t now) { return op.check.press(core, team, now); }
bool operatorCheckActive() { return op.check.active(core); }
void operatorCheckEnd() { op.check.end(); }
bool operatorCheckFlash(uint32_t now, uint32_t &color) { return op.check.flash(core, now, color); }

OperatorWeb::Reply operatorWeb(OperatorWeb::Route route, const char *token, bool brHeader,
                               const char *body, char *out, size_t cap) {
  using namespace OperatorApi;
  OperatorWeb::Reply reply;
  Out o(out, cap);
  if (route != OperatorWeb::Route::Public && route != OperatorWeb::Route::State && !brHeader) {
    reply.status = 403; o.raw("{\"res\":\"forbidden\"}"); return reply;
  }
  if (!take()) { reply.status = 503; o.raw("{\"res\":\"busy\"}"); return reply; }
  const uint32_t now = managedSnapshotTime(millis());
  int action = -1; uint8_t team = 0, roundToken = 0;
  switch (route) {
    case OperatorWeb::Route::Public:
      publicState(o, op, core, now, flagsLocked());
      break;
    case OperatorWeb::Route::Pair: {
      uint32_t code = 0; char t[2 * TokenBytes + 1] = {};
      if (!number(body, "code", code)) { reply.status = 400; o.raw("{}"); break; }
      const Access::Pair p = op.access.pair(uint16_t(code), millis(), randomWord, t);
      if (p == Access::Pair::Locked) { reply.status = 429; o.raw("{\"res\":\"locked\"}"); }
      else if (p == Access::Pair::Wrong) { reply.status = 403; o.raw("{\"res\":\"wrong_code\"}"); }
      else { o.raw("{\"res\":\"ok\",\"token\":\""); o.raw(t); o.raw("\"}"); }
      break;
    }
    default: {
      if (!op.access.authorized(token, millis())) { reply.status = 401; o.raw("{\"res\":\"auth\"}"); break; }
      if (route == OperatorWeb::Route::State) { operatorState(o, op, core, now, flagsLocked()); break; }
      if (route == OperatorWeb::Route::Logout) { op.access.logout(token); o.raw("{}"); break; }
      View v; uint32_t n = 0, x = 0; char cid[24] = {}, name[24] = {};
      field(body, "cid", cid, sizeof cid); field(body, "op", name, sizeof name); number(body, "n", n);
      if (number(body, "g", x)) v.g = x;
      if (number(body, "q", x)) v.q = uint16_t(x);
      if (number(body, "ph", x)) v.ph = uint8_t(x);
      if (number(body, "tm", x)) v.tm = uint8_t(x);
      if (number(body, "tk", x)) v.tk = uint8_t(x);
      const Flags f = flagsLocked();
      const Outcome result = command(op, core, cid, n, parseOp(name), v, f.available, now, runtimeQuizEntry);
      if (result.result == Result::Accepted) { action = result.action; team = result.team; roundToken = result.token; }
      const bool ok = result.result == Result::Accepted || result.result == Result::Duplicate;
      o.raw("{\"ok\":"); o.boolean(ok); o.raw(",\"res\":\""); o.raw(resultName(result.result)); o.raw("\",\"state\":");
      operatorState(o, op, core, now, flagsLocked());
      o.raw("}");
    }
  }
  xSemaphoreGive(lock);
  // Same cue path as the UDP operator: verdict cues carry the judged team.
  if (action > 0) event((action == 6 || action == 7) && team ? team - 1 : 255, false, roundToken, uint8_t(action));
  if (o.overflow) { reply.status = 500; out[0] = 0; }
  return reply;
}
} // namespace BrainRingRuntime
