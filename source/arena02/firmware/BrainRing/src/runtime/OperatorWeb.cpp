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
  f.durable = classicCheckpointCurrentLocked() && operatorArenaCurrentLocked();
  f.heapFree = heap_caps_get_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapLargest = heap_caps_get_largest_free_block(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.heapMin = heap_caps_get_minimum_free_size(MALLOC_CAP_INTERNAL | MALLOC_CAP_8BIT);
  f.psramFree = heap_caps_get_free_size(MALLOC_CAP_SPIRAM);
  f.psramLargest = heap_caps_get_largest_free_block(MALLOC_CAP_SPIRAM);
  return f;
}
bool take() { return lock && xSemaphoreTake(lock, pdMS_TO_TICKS(30)) == pdTRUE; }
// Tournament record: what is in flash now (signature of revision + scores).
uint32_t arenaCommitted = 0;
bool arenaStoredActive = false;
uint32_t arenaSignature() {
  uint32_t h = op.arena.rev * 2654435761u;
  for (unsigned i = 0; i < core.teamCount && i < Arena::MaxTeams; ++i) { h ^= uint16_t(core.scores[i]); h *= 16777619u; }
  return h ^ op.arena.stage;
}
} // namespace

// Called by the loop with the lock held, after inputs and timers.
void operatorArenaSync(uint32_t now) { OperatorApi::arenaSync(op, core, now); }
bool operatorArenaActive() { return Arena::active(op.arena); }
// The tournament never replaces the saved classic rules.
void operatorArenaClassicRules(ControllerCore &copy) { if (Arena::active(op.arena)) Arena::classicRules(op.arena, copy); }
bool operatorArenaCurrentLocked() {
  return (!Arena::active(op.arena) && !arenaStoredActive) || arenaSignature() == arenaCommitted;
}
bool operatorArenaPendingLocked(uint8_t *record, uint32_t &signature) {
  if (operatorArenaCurrentLocked()) return false;
  Arena::capture(op.arena, core);
  Arena::encode(op.arena, record);
  signature = arenaSignature();
  return true;
}
void operatorArenaStored(uint32_t signature, bool active) { arenaCommitted = signature; arenaStoredActive = active; }
bool operatorArenaRestore(const uint8_t *record, uint32_t now) {
  if (!Arena::decode(op.arena, record, core, now)) return false;
  arenaStoredActive = Arena::active(op.arena);
  arenaCommitted = arenaSignature();
  return true;
}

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
      arenaSync(op, core, now);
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
      if (route == OperatorWeb::Route::State) { arenaSync(op, core, now); operatorState(o, op, core, now, flagsLocked()); break; }
      if (route == OperatorWeb::Route::Logout) { op.access.logout(token); o.raw("{}"); break; }
      const Flags f = flagsLocked();
      const Outcome result = request(op, core, body, f.available, now, randomWord, runtimeQuizEntry);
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
