#pragma once
#include "ControllerCore.h"

namespace ClassicOperator {
constexpr uint8_t Read = 14;
constexpr uint8_t Command = 15;
constexpr uint8_t History = 16, HistoryReply = 4;
constexpr uint8_t Reply = 3;
constexpr uint8_t Version = 1;
constexpr uint8_t HistoryVersion = 2; // one complete 32-bit entry per page

enum class Result : uint8_t {
  Accepted, Stale, Unavailable, Invalid, Conflict, OutOfOrder
};
enum class Action : uint8_t {
  Open, Correct, Wrong, Next, Skip, Finish, Restart, UndoScore, Retry
};

inline uint16_t get16(const uint8_t *p) {
  return uint16_t(p[0]) | (uint16_t(p[1]) << 8);
}

inline bool matches(const ControllerCore &core, const uint8_t *p, uint32_t generation) {
  const bool verdict = p[28] == uint8_t(Action::Correct) || p[28] == uint8_t(Action::Wrong);
  return classicRevisionMatches(core, generation, get16(p + 24)) &&
         classicContextMatches(core, p[29], p[26], p[27], verdict);
}

// Caller holds the runtime lock. The physical host and BLE still invoke the
// same ControllerCore transitions; the UDP path can never replace the score.
inline int apply(ControllerCore &core, Action action, uint32_t now) {
  const auto phase = core.live.phase;
  const bool judging = (phase == 3 || phase == 6) && core.live.team != 0;
  switch (action) {
    case Action::Open:
      return phase == 0 ? core.button(false, now) : -1;
    case Action::Correct:
      return judging ? core.button(false, now) : -1;
    case Action::Wrong:
      return judging ? core.button(true, now) : -1;
    case Action::Next:
      return phase == 4 ? core.button(false, now) : -1;
    case Action::Skip:
      if (phase == 4 || phase == 7) return -1;
      core.skipQuestion(now);
      return 4;
    case Action::Finish:
      if (phase == 7) return -1;
      core.finishGame(now);
      return 11;
    case Action::Restart:
      if (phase != 7) return -1;
      core.newGame(now, true);
      return 8;
    case Action::UndoScore:
      return core.undoLastScore(now) ? 0 : -1;
    case Action::Retry:
      return core.retryQuestion(now) ? 2 : -1;
  }
  return -1;
}

struct Receipt {
  uint32_t sequence = 0;
  uint8_t body[16] = {};
  Result status = Result::Invalid;

  bool seen(uint32_t seq, const uint8_t *request, Result &result) const {
    if (!sequence || int32_t(seq - sequence) > 0) return false;
    if (seq != sequence)
      result = Result::OutOfOrder;
    else
      result = memcmp(body, request + 20, sizeof(body)) ? Result::Conflict : status;
    return true;
  }

  void record(uint32_t seq, const uint8_t *request, Result result) {
    sequence = seq;
    memcpy(body, request + 20, sizeof(body));
    status = result;
  }
};
}
