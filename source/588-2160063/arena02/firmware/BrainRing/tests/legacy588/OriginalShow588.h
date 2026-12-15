// Firmware 588 (c8333166) src/runtime/OriginalShow.h, unchanged: the byte layout
// reference for tests/legacy_original_test.cpp. Not compiled into the lamp.
#pragma once
// "Покоління 12-18" mode: the original Bible Arena game, run by the lamp.
//
// The original game is one HTML page that the operator clicks on a laptop.
// Its rules are host-driven: the host opens any cell, reads, starts a 30 s
// timer, and after the answer awards 100..400 to any teams (auction: stakes,
// then right/wrong per team). The page is kept as it is; this module gives it
// what a local PC page never had:
//
//  * buttons: ControllerCore runs the real press window, first press, false
//    starts, the lamp effect and team colour;
//  * score: every change goes through ControllerCore::changeScore and its
//    journal, so Android and the lamp see the same numbers;
//  * memory: the page's own state (board, history, stakes, cards, which screen
//    is open) is stored here as one JSON document with a revision, saved with
//    the lamp state and shared with the hall screen. A rebooted laptop or a
//    second window continues from the same place.
//
// Pure C++11, no Arduino types: host tests and the PC simulator run this code.
// Callers hold the runtime lock.
#include "ControllerCore.h"
#include <stdint.h>
#include <stddef.h>
#include <string.h>
#include <stdlib.h>
#include <ctype.h>

namespace Show {

constexpr uint32_t Magic = 0x31474f42; // "BOG1"
constexpr size_t DocMax = 12 * 1024;
constexpr unsigned Teams = 8;

enum class Res : uint8_t { Ok, Stale, Invalid, Off };
inline const char *resName(Res r) {
  static const char *n[] = {"ok", "stale", "invalid", "off"};
  return n[uint8_t(r)];
}

// Classic rules active before the mode started; restored on exit.
struct Saved {
  uint8_t points, penalty, wait, attempts, wrongMode, fsPenalty, useQueue, autoAdvance, fsBlock, fsPoint;
  uint16_t answer, maxQuestions, target;
};

struct State {
  uint32_t magic = Magic;
  uint8_t active = 0;
  uint8_t blocked = 0;   // teams that may not press in the current question (cards)
  uint32_t rev = 0;      // document revision, increments on every accepted write
  uint32_t qid = 0;      // question number opened by the page (0 = none)
  Saved saved = {};
  uint32_t docLen = 0;
  char doc[DocMax + 1] = {};
};

// ---------------------------------------------------------------- JSON check
// The document is stored verbatim and embedded into state replies, so it must
// be one syntactically valid JSON object. Depth and size are bounded.
inline bool validJson(const char *s, size_t n) {
  size_t i = 0;
  auto ws = [&]() { while (i < n && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) ++i; };
  char stack[32]; int depth = 0;
  ws();
  if (i >= n || s[i] != '{') return false;
  enum { Value, AfterValue, Key, Colon } want = Value;
  while (true) {
    ws();
    if (i >= n) return false;
    const char c = s[i];
    if (want == Value || want == Key) {
      if (c == '"') {
        ++i;
        while (i < n && s[i] != '"') {
          if ((unsigned char)s[i] < 0x20) return false;
          if (s[i] == '\\') {
            if (++i >= n || !strchr("\"\\/bfnrtu",s[i])) return false;
            if (s[i]=='u') for(unsigned h=0;h<4;++h)
              if(++i>=n||!isxdigit(static_cast<unsigned char>(s[i])))return false;
          }
          ++i;
        }
        if (i >= n) return false;
        ++i;
        want = want == Key ? Colon : AfterValue;
        continue;
      }
      if (want == Key) return false;
      if (c == '{' || c == '[') {
        if (depth >= 32) return false;
        stack[depth++] = c; ++i; ws();
        if (i < n && ((c == '{' && s[i] == '}') || (c == '[' && s[i] == ']'))) { --depth; ++i; want = AfterValue; if (!depth) break; continue; }
        want = c == '{' ? Key : Value;
        continue;
      }
      if (c == '-' || (c >= '0' && c <= '9')) {
        const auto digit = [&]() { return i<n&&s[i]>='0'&&s[i]<='9'; };
        if (c=='-') ++i;
        if (!digit()) return false;
        if (s[i]=='0') ++i;
        else do { ++i; } while(digit());
        if (i<n&&s[i]=='.') {
          ++i;if(!digit())return false;do {++i;} while(digit());
        }
        if (i<n&&(s[i]=='e'||s[i]=='E')) {
          ++i;if(i<n&&(s[i]=='+'||s[i]=='-'))++i;
          if(!digit())return false;do {++i;} while(digit());
        }
        want=AfterValue;continue;
      }
      if (n - i >= 4 && !strncmp(s + i, "true", 4)) { i += 4; want = AfterValue; continue; }
      if (n - i >= 5 && !strncmp(s + i, "false", 5)) { i += 5; want = AfterValue; continue; }
      if (n - i >= 4 && !strncmp(s + i, "null", 4)) { i += 4; want = AfterValue; continue; }
      return false;
    }
    if (want == Colon) { if (c != ':') return false; ++i; want = Value; continue; }
    // AfterValue
    if (!depth) return false;
    if (c == ',') { ++i; want = stack[depth - 1] == '{' ? Key : Value; continue; }
    if ((c == '}' && stack[depth - 1] == '{') || (c == ']' && stack[depth - 1] == '[')) {
      ++i; --depth;
      if (!depth) break;
      want = AfterValue; continue;
    }
    return false;
  }
  ws();
  return i == n;
}

// ------------------------------------------------------------ rules for core
inline void enter(State &st, ControllerCore &core, uint32_t now) {
  if (st.active) return;
  Saved &s = st.saved;
  s.points = core.points; s.penalty = core.wrongPenalty; s.wait = core.waitSeconds;
  s.attempts = core.attemptLimit; s.wrongMode = core.wrongMode; s.fsPenalty = core.falseStartPenalty;
  s.useQueue = core.useQueue; s.autoAdvance = core.autoAdvance; s.fsBlock = core.falseStartBlock;
  s.fsPoint = core.falseStartPoint; s.answer = core.answerSeconds; s.maxQuestions = core.maxQuestions;
  s.target = core.targetScore;
  // The host awards points by hand, exactly as in the original page: the core
  // only finds who pressed first. A false start locks that team for this
  // question; nobody loses points automatically.
  core.points = 0; core.wrongPenalty = 0; core.falseStartPenalty = 0;
  core.falseStartBlock = true; core.falseStartPoint = false;
  core.attemptLimit = 1; core.wrongMode = 0; core.useQueue = true;
  core.autoAdvance = false; core.maxQuestions = 0; core.targetScore = 0;
  core.waitSeconds = 30; core.answerSeconds = 5;
  if (core.lamp.mode) core.setLampMode(false, now);
  core.newGame(now, true);
  st.active = 1; st.blocked = 0; st.qid = 0; st.rev = 1;
  st.docLen = 2; memcpy(st.doc, "{}", 3);
  core.dirty = true;
}

inline void exit(State &st, ControllerCore &core, uint32_t now) {
  if (!st.active) return;
  const Saved &s = st.saved;
  core.points = s.points; core.wrongPenalty = s.penalty; core.waitSeconds = s.wait;
  core.attemptLimit = s.attempts; core.wrongMode = s.wrongMode; core.falseStartPenalty = s.fsPenalty;
  core.useQueue = s.useQueue; core.autoAdvance = s.autoAdvance; core.falseStartBlock = s.fsBlock;
  core.falseStartPoint = s.fsPoint; core.answerSeconds = s.answer; core.maxQuestions = s.maxQuestions;
  core.targetScore = s.target;
  core.reading(false, now, true);
  st.active = st.blocked = 0; st.rev = st.qid = st.docLen = 0; st.doc[0] = 0; st.saved = {};
  core.dirty = true;
}

inline void applyBlocked(State &st, ControllerCore &core) {
  const unsigned n = core.teamCount < Teams ? core.teamCount : Teams;
  for (unsigned i = 0; i < n; ++i) if (st.blocked & (1u << i)) core.falseStartBlockedMask |= 1u << i;
  core.refreshMask();
}

// ------------------------------------------------------------------ commands
// Form-encoded body, op=<name>&... Values are short ASCII except "name" which
// is percent-encoded UTF-8.
inline bool arg(const char *body, const char *name, char *out, size_t cap) {
  const size_t n = strlen(name);
  for (const char *at = body; at && *at;) {
    if (!strncmp(at, name, n) && at[n] == '=') {
      at += n + 1; size_t i = 0;
      while (*at && *at != '&') {
        if (i+1>=cap) return false;
        char c = *at++;
        if (c == '+') c = ' ';
        else if (c == '%') {
          if(!isxdigit((unsigned char)at[0])||!isxdigit((unsigned char)at[1]))return false;
          char h[3] = {at[0], at[1], 0}; c = char(strtol(h, nullptr, 16)); at += 2;
          if (!c) return false;
        }
        out[i++] = c;
      }
      out[i] = 0;
      return true;
    }
    at = strchr(at, '&'); if (at) ++at;
  }
  return false;
}
inline bool intArg(const char *body, const char *name, long &v) {
  char b[16]; if (!arg(body, name, b, sizeof b) || !b[0]) return false;
  char *end = nullptr; v = strtol(b, &end, 10); return end && !*end;
}

// Validate every requested adjustment before changing any team. The same
// function serves the legacy command and a revision-checked document write.
inline Res applyScoreDeltas(ControllerCore &core, const char *fields) {
  long deltas[Teams] = {};
  unsigned seen = 0;
  for (auto at = fields; at && *at;) {
    if (at[0] == 'd') {
      if (at[1] < '1' || at[1] > '8' || at[2] != '=') return Res::Invalid;
      const unsigned team = unsigned(at[1] - '1');
      const char key[] = {'d', at[1], 0};
      if (team >= core.teamCount || (seen & (1u << team)) ||
          !intArg(at, key, deltas[team]) || deltas[team] < -100000 ||
          deltas[team] > 100000 || !core.canChangeScore(team, deltas[team])) return Res::Invalid;
      seen |= 1u << team;
    }
    at = strchr(at, '&');
    if (at) ++at;
  }
  for (unsigned i = 0; i < Teams; ++i)
    if (deltas[i]) core.changeScore(i, deltas[i], deltas[i] > 0 ? ScoreJournal::Correct : ScoreJournal::Wrong);
  return Res::Ok;
}

// Returns Ok when the command changed something that must be saved.
inline Res command(State &st, ControllerCore &core, const char *body, uint32_t now, unsigned keepSlots = 0) {
  char op[16] = {};
  if (!arg(body, "op", op, sizeof op)) return Res::Invalid;
  if (!strcmp(op, "enter")) { enter(st, core, now); return Res::Ok; }
  if (!st.active) return Res::Off;
  long team = 0, v = 0;
  const unsigned teams = core.teamCount;
  // Updated clients scope the action to the question they observed. Older
  // clients without qid retain the existing protocol.
  if (!strcmp(op, "arm") || !strcmp(op, "wrong") || !strcmp(op, "again") || !strcmp(op, "stop")) {
    char expected[16] = {};
    if (arg(body, "qid", expected, sizeof expected)) {
      uint64_t id = 0;
      if (!*expected) return Res::Invalid;
      for (const char *p = expected; *p; ++p) {
        if (*p < '0' || *p > '9') return Res::Invalid;
        id = id * 10 + unsigned(*p - '0');
        if (id > UINT32_MAX) return Res::Invalid;
      }
      if (id != st.qid) return Res::Stale;
    }
  }
  if (!strcmp(op, "exit")) { exit(st, core, now); return Res::Ok; }
  const bool hold = !strcmp(op,"hold"), resume = !strcmp(op,"resume");
  if (hold || resume || !strcmp(op,"second")) {
    long id=0;
    if(!st.qid || !intArg(body,"qid",id) || uint32_t(id)!=st.qid) return Res::Stale;
    if(hold || resume) {
      if(core.showHold==hold || core.live.phase==7) return Res::Invalid;
      if(hold) { core.holdAt=now; core.tested=0; }
      else {
        uint32_t gap=now-core.holdAt;
        core.openedAt+=gap; core.wonAt+=gap;
        long renew=0;
        if(intArg(body,"renew",renew) && renew==1 && core.live.phase==2 && !core.written && core.live.mask){core.openedAt=now;core.waitSeconds=30;}
      }
      core.showHold=hold;
      core.inputBoundary(now);
      core.cueActive=false;
    } else {
      if(core.showHold || core.written || core.live.phase!=4 || core.attemptLimit!=1 || core.live.mask) return Res::Invalid;
      core.attemptLimit=2; core.refreshMask();
      if(!core.live.mask){core.attemptLimit=1;return Res::Invalid;}
      core.live.phase=2; core.live.scene=1; core.setTeam(-1); core.openedAt=now;
      core.inputBoundary(now);
    }
    ++core.generation; ++st.rev; core.dirty=true;
    return Res::Ok;
  }
  if(core.showHold) return Res::Invalid;
  if(!strcmp(op,"mentor")){
    long id=0;
    if(!intArg(body,"qid",id) || uint32_t(id)!=st.qid || core.live.phase!=3 ||
       !intArg(body,"t",team) || team!=core.live.team || core.answerSeconds!=5 ||
       ControllerCore::elapsed(now,core.wonAt)>=5000) return Res::Invalid;
    core.wonAt=now;core.answerSeconds=30;++core.generation;
    return Res::Ok;
  }
  if (!strcmp(op, "teams")) {             // team count, names from the page
    if (!intArg(body, "n", v) || v < 2 || v > long(Teams)) return Res::Invalid;
    if (core.live.phase != 0 && core.live.phase != 4 && core.live.phase != 7) return Res::Invalid;
    // Buttons bound to higher roles keep their slots; only the first v teams play.
    long slots = keepSlots > unsigned(v) && keepSlots <= Teams ? long(keepSlots) : v;
    if (unsigned(slots) != teams && !core.resizeTeams(unsigned(slots))) return Res::Invalid;
    core.activeMask = (1u << v) - 1u;
    for (long i = 0; i < v; ++i) {
      char key[4] = {'n', char('1' + i), 0}, name[97] = {};
      if (arg(body, key, name, sizeof name) && name[0] && ControllerCore::validName(name, strlen(name)))
        snprintf(core.teamNames[i], sizeof core.teamNames[i], "%s", name);
    }
    core.dirty = true; ++core.generation;
    return Res::Ok;
  }
  if (!strcmp(op, "question")) {          // a cell was opened: fresh round for the buttons
    long id = 0, blocked = 0;
    if (!intArg(body, "q", id) || id <= 0) return Res::Invalid;
    intArg(body, "blocked", blocked);
    if (uint32_t(id) == st.qid && core.live.phase != 4) return Res::Ok; // same question, already armed for reading
    st.qid = uint32_t(id); st.blocked = uint8_t(blocked);
    core.attemptLimit=1;core.answerSeconds=5;
    core.reading(true, now, true);
    long written=0;
    core.written=intArg(body,"written",written) && written==1;
    applyBlocked(st, core);
    core.dirty = true;
    return Res::Ok;
  }
  if (!strcmp(op, "arm")) {               // "⏱ на старт": open the press window
    long s = 30; intArg(body, "s", s);
    if (s < 1 || s > 250) return Res::Invalid;
    if (core.live.phase == 4) {
      if(!core.live.mask && !core.written) return Res::Invalid;
      core.live.phase=2; core.live.scene=1; core.setTeam(-1); core.openedAt=now;
      core.waitSeconds=uint8_t(s); core.inputBoundary(now); ++core.generation;
      return Res::Ok;
    }
    if (core.live.phase != 0) return Res::Invalid;
    core.waitSeconds = uint8_t(s);
    if(core.written){core.live.phase=2;core.live.scene=1;core.openedAt=now;++core.generation;return Res::Ok;}
    return core.button(false, now) == 3 ? Res::Ok : Res::Invalid;
  }
  if (!strcmp(op, "wrong")) {             // the team answered wrong: others may press
    // New clients bind a verdict to the exact controller state they saw.
    // A replay after the first verdict must not judge the next queued team.
    char expected[16] = {};
    if (arg(body, "g", expected, sizeof expected)) {
      uint64_t generation = 0;
      if (!*expected) return Res::Invalid;
      for (const char *p = expected; *p; ++p) {
        if (*p < '0' || *p > '9') return Res::Invalid;
        generation = 10 * generation + unsigned(*p - '0');
        if (generation > UINT32_MAX) return Res::Invalid;
      }
      if (generation != core.generation) return Res::Stale;
    }
    if (core.live.phase != 3 && core.live.phase != 6) return Res::Invalid;
    core.answerSeconds=5;
    return core.wrong(now) ? Res::Ok : Res::Invalid;
  }
  if (!strcmp(op, "color")) {             // operator picked a team colour on the page
    char hex[8] = {};
    if (!intArg(body, "t", team) || team < 1 || team > long(teams) || !arg(body, "c", hex, sizeof hex) || strlen(hex) != 6) return Res::Invalid;
    uint32_t c = 0;
    for (const char *p = hex; *p; ++p) {
      const char ch = *p; unsigned d;
      if (ch >= '0' && ch <= '9') d = unsigned(ch - '0'); else if (ch >= 'a' && ch <= 'f') d = unsigned(ch - 'a' + 10);
      else if (ch >= 'A' && ch <= 'F') d = unsigned(ch - 'A' + 10); else return Res::Invalid;
      c = (c << 4) | d;
    }
    core.colors[team - 1] = c; core.dirty = true; ++core.generation;
    return Res::Ok;
  }
  if (!strcmp(op, "again")) {             // "Другий шанс": this team may press again
    if (!intArg(body, "t", team) || team < 1 || team > long(teams)) return Res::Invalid;
    if(core.written || (st.blocked & (1u<<(team-1)))) return Res::Invalid;
    core.attempts[team - 1] = 0;
    core.falseStartBlockedMask &= ~(1u << (team - 1));
    st.blocked &= uint8_t(~(1u << (team - 1)));
    core.refreshMask();
    if (core.live.phase == 4) { // window already closed: reopen it for this team
      core.live.phase = 2; core.live.scene = 1; core.setTeam(-1); core.openedAt = now;
    }
    core.dirty = true;
    return Res::Ok;
  }
  if (!strcmp(op, "stop")) {              // answer shown / back to board: buttons stop
    if (core.live.phase == 0 || core.live.phase == 2 || core.live.phase == 3 || core.live.phase == 6) {
      const int t = (core.live.phase == 3 || core.live.phase == 6) ? core.live.team - 1 : -1;
      core.complete(t >= 0 ? 3 : 9, t, now);
      if (core.live.phase != 4) { core.live.phase = 4; core.live.scene = 9; }
      core.clearQueue();
    }
    return Res::Ok;
  }
  if (!strcmp(op, "score")) return applyScoreDeltas(core, body);
  if (!strcmp(op, "set")) {               // admin: exact score
    if (!intArg(body, "t", team) || team < 1 || team > long(teams) || !intArg(body, "v", v)) return Res::Invalid;
    if (v < -1000000 || v > 1000000) return Res::Invalid;
    const int64_t delta = int64_t(v) - core.scores[team - 1];
    if (!delta) return Res::Ok;
    return core.changeScore(unsigned(team - 1), delta, delta > 0 ? ScoreJournal::Correct : ScoreJournal::Wrong) ? Res::Ok : Res::Invalid;
  }
  if (!strcmp(op, "reset")) {             // new game: scores and the document
    if (core.live.phase == 3 || core.live.phase == 6 || core.live.phase == 2) core.complete(9, -1, now);
    core.newGame(now, true);
    st.blocked = 0; st.qid = 0; ++st.rev;
    st.docLen = 2; memcpy(st.doc, "{}", 3);
    return Res::Ok;
  }
  return Res::Invalid;
}

// The page writes its document with the revision it last saw.
inline Res writeDoc(State &st, uint32_t rev, const char *data, size_t n,
                    ControllerCore *scoringCore = nullptr, const char *deltas = nullptr) {
  if (!st.active) return Res::Off;
  if (rev != st.rev) return Res::Stale;
  if (n > DocMax || !validJson(data, n)) return Res::Invalid;
  if (scoringCore && applyScoreDeltas(*scoringCore, deltas) != Res::Ok) return Res::Invalid;
  memcpy(st.doc, data, n); st.doc[n] = 0; st.docLen = uint32_t(n);
  ++st.rev;
  return Res::Ok;
}

// -------------------------------------------------------------- transactions
// R5: every observable step of the console is ONE request. The document, the
// score deltas and (optionally) one button operation are checked first and
// applied together under the caller's lock, so a second console or the hall
// never sees "lamp reads question 14, document still shows the board".
//
// Each request carries a 32-bit operation id (tx). The lamp remembers the last
// TxSlots ids with the revision they produced and keeps them in its saved
// record, so a retry of the same operation - over Wi-Fi, BLE, after a lost
// reply or a reboot - returns the earlier result instead of applying twice.
constexpr unsigned TxSlots = 16;
struct TxLog {
  uint32_t id[TxSlots] = {};
  uint32_t rev[TxSlots] = {};
  uint32_t next = 0;
};
inline bool txFind(const TxLog &log, uint32_t id, uint32_t *rev = nullptr) {
  if (!id) return false;
  for (unsigned i = 0; i < TxSlots; ++i)
    if (log.id[i] == id) { if (rev) *rev = log.rev[i]; return true; }
  return false;
}
inline void txRemember(TxLog &log, uint32_t id, uint32_t rev) {
  if (!id || txFind(log, id)) return;
  const unsigned at = log.next % TxSlots;
  log.id[at] = id; log.rev[at] = rev; log.next = (at + 1) % TxSlots;
}
inline void txClear(TxLog &log) { log = TxLog(); }
// Strict unsigned decimal, 1..UINT32_MAX.
inline bool u32Arg(const char *body, const char *name, uint32_t &v) {
  char b[16] = {};
  if (!arg(body, name, b, sizeof b) || !b[0]) return false;
  uint64_t x = 0;
  for (const char *p = b; *p; ++p) {
    if (*p < '0' || *p > '9') return false;
    x = x * 10 + unsigned(*p - '0');
    if (x > UINT32_MAX) return false;
  }
  v = uint32_t(x);
  return true;
}
// Check the score part without changing anything.
inline bool deltasValid(const ControllerCore &core, const char *fields) {
  unsigned seen = 0;
  for (auto at = fields; at && *at;) {
    if (at[0] == 'd') {
      if (at[1] < '1' || at[1] > '8' || at[2] != '=') return false;
      const unsigned team = unsigned(at[1] - '1');
      const char key[] = {'d', at[1], 0};
      long d = 0;
      if (team >= core.teamCount || (seen & (1u << team)) || !intArg(at, key, d) ||
          d < -100000 || d > 100000 || !core.canChangeScore(team, d)) return false;
      seen |= 1u << team;
    }
    at = strchr(at, '&');
    if (at) ++at;
  }
  return true;
}
// Operations that may ride on a document write. Each is validated up front so
// that, once the transaction starts changing state, it cannot fail half-way.
inline Res txOpCheck(const State &st, const ControllerCore &core, const char *q, char *op, size_t cap) {
  if (!arg(q, "op", op, cap)) { op[0] = 0; return Res::Ok; }
  long v = 0;
  if(!strcmp(op,"mentor")) return Res::Ok;
  if (!strcmp(op, "question")) return intArg(q, "q", v) && v > 0 ? Res::Ok : Res::Invalid;
  if (!strcmp(op, "stop") || !strcmp(op, "again")) {
    uint32_t qid = 0;
    char probe[16] = {};
    const bool scoped = arg(q, "qid", probe, sizeof probe);
    if (scoped && !u32Arg(q, "qid", qid)) return Res::Invalid;
    if (scoped && qid != st.qid) return Res::Stale;
    if (!strcmp(op, "again")) return st.qid && intArg(q, "t", v) && v >= 1 && v <= long(core.teamCount) ? Res::Ok : Res::Invalid;
    return Res::Ok;
  }
  return Res::Invalid;
}
struct TxResult { Res res = Res::Ok; bool dup = false; bool scored = false; char op[16] = {}; };
// query: rev=<n>&tx=<id>[&score=1&d1=..][&op=question&q=..&blocked=..|op=stop[&qid=..]|op=again&t=..[&qid=..]]
inline TxResult transact(State &st, ControllerCore &core, TxLog &log, const char *query,
                         const char *doc, size_t n, uint32_t now) {
  TxResult r;
  uint32_t rev = 0, tx = 0, score = 0;
  if (!st.active) { r.res = Res::Off; return r; }
  if (!u32Arg(query, "tx", tx) || !tx || !u32Arg(query, "rev", rev)) { r.res = Res::Invalid; return r; }
  if (txFind(log, tx)) { r.dup = true; return r; }       // already applied: report, never re-apply
  { char b[4] = {}; if (arg(query, "score", b, sizeof b) && (!u32Arg(query, "score", score) || score > 1)) { r.res = Res::Invalid; return r; } }
  if(core.showHold){r.res=Res::Invalid;return r;}
  if (rev != st.rev) { r.res = Res::Stale; return r; }
  if (n > DocMax || !validJson(doc, n)) { r.res = Res::Invalid; return r; }
  r.res = txOpCheck(st, core, query, r.op, sizeof r.op);
  if (r.res != Res::Ok) return r;
  if (score && !deltasValid(core, query)) { r.res = Res::Invalid; return r; }
  if (r.op[0] && command(st, core, query, now) != Res::Ok) { r.res = Res::Invalid; return r; } // unreachable after checks
  if (score) { applyScoreDeltas(core, query); r.scored = true; }
  memcpy(st.doc, doc, n); st.doc[n] = 0; st.docLen = uint32_t(n);
  ++st.rev;
  txRemember(log, tx, st.rev);
  return r;
}

// ------------------------------------------------------------------- replies
template <class Out>
inline void state(Out &o, const State &st, const ControllerCore &core, uint32_t now, bool withDoc = true, bool showScores = true, const char *projectedDoc = nullptr) {
  const auto &l = core.live;
  o.raw("{\"active\":"); o.boolean(st.active);
  o.raw(",\"rev\":"); o.unum(st.rev);
  if (!projectedDoc) {
    o.raw(",\"scoreDoc\":true,\"generation\":");
    o.unum(core.generation);
  }
  o.raw(",\"qid\":"); o.unum(st.qid);
  o.raw(",\"phase\":"); o.unum(l.phase);
  o.raw(",\"team\":"); o.unum(l.team);
  o.raw(",\"mask\":"); o.unum(l.mask);
  o.raw(",\"blocked\":"); o.unum(core.falseStartBlockedMask);
  o.raw(",\"falseStarts\":"); o.unum(core.falseStartSeenMask);
  o.raw(",\"cue\":"); o.num(core.cueActive && core.cueScene == 8 && ControllerCore::elapsed(now, core.cueAt) < 2000 ? core.cueTeam + 1 : 0);
  o.raw(",\"noAward\":");o.boolean(l.phase==4 && l.scene!=3);
  o.raw(",\"hold\":"); o.boolean(core.showHold);
  o.raw(",\"written\":"); o.boolean(core.written);
  o.raw(",\"pass\":"); o.unum(core.attemptLimit);
  if(!projectedDoc){o.raw(",\"tested\":");o.unum(core.tested);}
  if(core.showHold) now=core.holdAt;
  long left = -1;
  if(l.phase==3 && core.answerSeconds){
    const uint32_t age=ControllerCore::elapsed(now,core.wonAt), limit=core.answerSeconds*1000UL;
    left=age>=limit?0:long(limit-age);
  }
  if (l.phase == 2 && core.waitSeconds) {
    const uint32_t e = ControllerCore::elapsed(now, core.openedAt), total = core.waitSeconds * 1000UL;
    left = e >= total ? 0 : long(total - e);
  }
  o.raw(",\"left\":"); o.num(left);
  o.raw(",\"window\":"); o.unum(core.waitSeconds);
  o.raw(",\"teams\":[");
  for (unsigned i = 0; i < core.teamCount; ++i) {
    if (i) o.put(',');
    o.raw("{\"name\":"); o.str(core.teamNames[i], 96);
    o.raw(",\"color\":"); o.color(core.colors[i]);
    if (showScores) { o.raw(",\"score\":"); o.num(core.scores[i]); }
    o.put('}');
  }
  o.put(']');
  if (withDoc) { o.raw(",\"doc\":"); o.raw(projectedDoc ? projectedDoc : st.docLen ? st.doc : "{}"); }
  o.put('}');
}

// ------------------------------------------------------------------- record
// OGS3. An active timer always recovers frozen at the last durable event.
struct RoundSnapshot {
  uint8_t phase, team, pass, written, count, window, held, answer;
  uint8_t queue[ControllerCore::TEAMS];
  uint32_t age;
  void capture(const ControllerCore &c,uint32_t now){
    phase=c.live.phase; team=c.live.team; pass=c.attemptLimit; written=c.written;
    answer=c.answerSeconds; window=c.waitSeconds; held=c.showHold; count=c.queueCount;
    memcpy(queue,c.queue,sizeof queue);
    age=ControllerCore::elapsed(held?c.holdAt:now,phase==2?c.openedAt:c.wonAt);
  }
  void restore(ControllerCore &c,uint32_t now) const {
    if(count>c.teamCount || team>c.teamCount || pass<1 || pass>2) return;
    c.answerSeconds=answer==30?30:5; c.attemptLimit=pass; c.written=written; c.waitSeconds=window;
    c.refreshMask();
    if(phase!=2 && phase!=3 && phase!=6 && !held) return;
    if((phase==3 || phase==6) && !team) return;
    for(unsigned i=0;i<count;i++) if(queue[i]>=c.teamCount) return;
    c.live.phase=phase; c.live.scene=phase==2?1:phase==3?2:phase==6?6:c.live.scene;
    c.setTeam(int(team)-1);
    c.queueCount=count; memcpy(c.queue,queue,sizeof queue);
    if(phase==2)c.openedAt=now-age;else c.wonAt=now-age;
    c.showHold=true; c.holdAt=now; c.inputBoundary(now);
  }
};
constexpr size_t RecordSize = sizeof(State);
inline void encode(const State &st, uint8_t *out) { memcpy(out, &st, sizeof st); }
inline bool decode(State &st, const uint8_t *in) {
  uint32_t magic, length;
  memcpy(&magic, in + offsetof(State, magic), sizeof magic);
  memcpy(&length, in + offsetof(State, docLen), sizeof length);
  const char *doc = reinterpret_cast<const char *>(in + offsetof(State, doc));
  const uint8_t active = in[offsetof(State, active)];
  if (magic != Magic || active > 1 || length > DocMax || doc[length]) return false;
  if (active && !validJson(doc, length)) return false;
  memcpy(&st, in, sizeof st);
  return true;
}

} // namespace Show
