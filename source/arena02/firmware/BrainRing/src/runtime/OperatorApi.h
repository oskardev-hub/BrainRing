#pragma once
// Browser operator and projector API (v2) over the controller's LAN HTTP server.
//
// The controller stays the only authority: every operator action is executed
// through ClassicOperator::apply, the same transition table used by the PC UDP
// console, and is admitted only when the client's view (revision, question,
// round token, phase, team) still matches the controller. A retried request with
// the same (cid, n) returns its recorded outcome and never mutates twice.
//
// Pure C++ (no ESP/Arduino types) so the host tests and the PC simulator run the
// exact code the lamp runs. Callers hold the runtime lock around every function
// that takes a ControllerCore.
#include "ControllerCore.h"
#include "ClassicOperator.h"
#include <stdint.h>
#include <stdio.h>
#include <string.h>

namespace OperatorApi {

constexpr unsigned MaxSessions = 4, MaxClients = 8, TokenBytes = 16;
constexpr unsigned MaxPairFailures = 5;
constexpr uint32_t PairLockMs = 60000;

// ---------------------------------------------------------------- JSON output
struct Out {
  char *p; size_t cap, len = 0; bool overflow = false;
  Out(char *buffer, size_t size) : p(buffer), cap(size) { if (cap) p[0] = 0; }
  void raw(const char *s) { while (*s) put(*s++); }
  void put(char c) {
    if (len + 1 >= cap) { overflow = true; return; }
    p[len++] = c; p[len] = 0;
  }
  void num(long v) { char b[24]; snprintf(b, sizeof b, "%ld", v); raw(b); }
  void unum(unsigned long v) { char b[24]; snprintf(b, sizeof b, "%lu", v); raw(b); }
  void boolean(bool v) { raw(v ? "true" : "false"); }
  void color(uint32_t c) { char b[10]; snprintf(b, sizeof b, "\"#%06lx\"", (unsigned long)(c & 0xffffff)); raw(b); }
  // Team names are validated UTF-8 on entry; escape JSON specials and controls.
  void str(const char *s, size_t max = 255) {
    put('"');
    for (size_t i = 0; i < max && s[i]; ++i) {
      const unsigned char c = (unsigned char)s[i];
      if (c == '"' || c == '\\') { put('\\'); put(char(c)); }
      else if (c < 0x20) { char b[8]; snprintf(b, sizeof b, "\\u%04x", c); raw(b); }
      else put(char(c));
    }
    put('"');
  }
  void key(const char *k) { put('"'); raw(k); raw("\":"); }
};

// ------------------------------------------------------------ request parsing
// Form-encoded bodies: "a=1&b=two". Values used here are short ASCII tokens.
inline bool field(const char *body, const char *name, char *out, size_t cap) {
  const size_t n = strlen(name);
  for (const char *at = body; at && *at;) {
    if (!strncmp(at, name, n) && at[n] == '=') {
      at += n + 1; size_t i = 0;
      while (*at && *at != '&' && i + 1 < cap) out[i++] = *at++;
      out[i] = 0;
      return *at == 0 || *at == '&';
    }
    at = strchr(at, '&'); if (at) ++at;
  }
  return false;
}
inline bool number(const char *body, const char *name, uint32_t &value) {
  char b[12];
  if (!field(body, name, b, sizeof b) || !b[0]) return false;
  uint32_t v = 0;
  for (const char *c = b; *c; ++c) {
    if (*c < '0' || *c > '9') return false;
    v = v * 10 + uint32_t(*c - '0');
  }
  value = v; return true;
}

// ------------------------------------------------------------- phase helpers
inline const char *phaseName(const ControllerCore &core) {
  if (core.lamp.mode) return "lamp";
  switch (core.live.phase) {
    case 0: return "reading";
    case 2: return "open";
    case 3: return "answering";
    case 4: return "result";
    case 6: return "overtime";
    case 7: return "final";
  }
  return "unknown";
}
// Remaining and total time of the running countdown, in milliseconds.
inline void timer(const ControllerCore &core, uint32_t now, uint32_t &left, uint32_t &total) {
  left = total = 0;
  if (core.lamp.mode) return;
  if (core.live.phase == 3) total = core.answerSeconds * 1000UL;
  else if (core.live.phase == 2) total = core.waitSeconds * 1000UL;
  if (!total) return;
  const uint32_t age = ControllerCore::elapsed(now, core.live.phase == 3 ? core.wonAt : core.openedAt);
  left = total > age ? total - age : 0;
}

// ------------------------------------------------------------------ access
// A short pairing code (shown in the Android app over BLE) admits a computer;
// the computer then holds a random bearer token. Codes are rate limited.
struct Session { uint8_t token[TokenBytes] = {}; uint32_t lastSeen = 0; bool used = false; };
struct Access {
  uint16_t code = 0;
  Session sessions[MaxSessions];
  uint8_t failures = 0; uint32_t lockedAt = 0; bool locked = false;

  static void hex(const uint8_t *t, char *out) {
    static const char d[] = "0123456789abcdef";
    for (unsigned i = 0; i < TokenBytes; ++i) { out[2*i] = d[t[i] >> 4]; out[2*i+1] = d[t[i] & 15]; }
    out[2 * TokenBytes] = 0;
  }
  static bool parse(const char *s, uint8_t *t) {
    if (!s || strlen(s) != 2 * TokenBytes) return false;
    for (unsigned i = 0; i < 2 * TokenBytes; ++i) {
      const char c = s[i]; int v = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : -1;
      if (v < 0) return false;
      if (i & 1) t[i / 2] |= uint8_t(v); else t[i / 2] = uint8_t(v << 4);
    }
    return true;
  }
  // Four decimal digits, never 0000.
  void rotate(uint32_t (*random)()) {
    code = uint16_t(1000 + random() % 9000);
    for (auto &s : sessions) s = Session();
    failures = 0; locked = false;
  }
  enum class Pair : uint8_t { Ok, Wrong, Locked };
  Pair pair(uint16_t supplied, uint32_t now, uint32_t (*random)(), char *tokenHex) {
    if (locked && ControllerCore::elapsed(now, lockedAt) < PairLockMs) return Pair::Locked;
    if (locked) { locked = false; failures = 0; }
    if (!code || supplied != code) {
      if (++failures >= MaxPairFailures) { locked = true; lockedAt = now; }
      return Pair::Wrong;
    }
    failures = 0;
    unsigned slot = 0;
    for (unsigned i = 0; i < MaxSessions; ++i) {
      if (!sessions[i].used) { slot = i; break; }
      if (ControllerCore::elapsed(now, sessions[i].lastSeen) > ControllerCore::elapsed(now, sessions[slot].lastSeen)) slot = i;
    }
    Session &s = sessions[slot];
    for (unsigned i = 0; i < TokenBytes; i += 4) {
      const uint32_t r = random();
      memcpy(s.token + i, &r, 4);
    }
    s.used = true; s.lastSeen = now;
    hex(s.token, tokenHex);
    return Pair::Ok;
  }
  bool authorized(const char *tokenHex, uint32_t now) {
    uint8_t t[TokenBytes];
    if (!parse(tokenHex, t)) return false;
    for (auto &s : sessions) {
      if (!s.used) continue;
      uint8_t diff = 0;
      for (unsigned i = 0; i < TokenBytes; ++i) diff |= uint8_t(s.token[i] ^ t[i]);
      if (!diff) { s.lastSeen = now; return true; }
    }
    return false;
  }
  void logout(const char *tokenHex) {
    uint8_t t[TokenBytes];
    if (!parse(tokenHex, t)) return;
    for (auto &s : sessions) if (s.used && !memcmp(s.token, t, TokenBytes)) s = Session();
  }
};

// ----------------------------------------------------------------- commands
enum class Result : uint8_t { Accepted, Duplicate, Stale, Invalid, Unavailable, OutOfOrder, Conflict };
inline const char *resultName(Result r) {
  static const char *names[] = {"accepted", "duplicate", "stale", "invalid", "unavailable", "out_of_order", "conflict"};
  return names[uint8_t(r)];
}
enum class Op : uint8_t {
  Open, Correct, Wrong, Next, Skip, Finish, Restart, Undo, // ClassicOperator actions
  Quiz, Lamp, ShowScores, HideScores, ScreenGame, ScreenSplash, CheckOn, CheckOff, None
};
inline Op parseOp(const char *s) {
  static const char *names[] = {"open", "correct", "wrong", "next", "skip", "finish", "restart", "undo",
                                "quiz", "lamp", "show_scores", "hide_scores", "screen_game", "screen_splash",
                                "check_on", "check_off"};
  for (unsigned i = 0; i < sizeof(names) / sizeof(names[0]); ++i) if (!strcmp(s, names[i])) return Op(i);
  return Op::None;
}
// The view a client acted on. A verdict is valid only for the exact answer it judged.
struct View { uint32_t g = 0; uint16_t q = 0; uint8_t ph = 0, tm = 0, tk = 0; };
inline bool sameView(const View &a, const View &b) {
  return a.g == b.g && a.q == b.q && a.ph == b.ph && a.tm == b.tm && a.tk == b.tk;
}
struct Ledger {
  struct Entry { char cid[17] = {}; uint32_t n = 0, at = 0; Op op = Op::None; View view; Result result = Result::Invalid; };
  Entry entries[MaxClients];
  Entry *find(const char *cid) {
    for (auto &e : entries) if (e.cid[0] && !strcmp(e.cid, cid)) return &e;
    return nullptr;
  }
  Entry &claim(const char *cid, uint32_t now) {
    Entry *slot = &entries[0];
    for (auto &e : entries) {
      if (!e.cid[0]) { slot = &e; break; }
      if (ControllerCore::elapsed(now, e.at) > ControllerCore::elapsed(now, slot->at)) slot = &e;
    }
    *slot = Entry();
    strncpy(slot->cid, cid, sizeof(slot->cid) - 1);
    return *slot;
  }
};

// What the audience screen shows. Only the view changes: the game underneath
// (question, timer, queue, score) keeps running exactly as before.
enum class Screen : uint8_t { Game, Scores, Splash };
inline const char *screenName(Screen s) {
  return s == Screen::Scores ? "scores" : s == Screen::Splash ? "splash" : "game";
}

// Button check in the middle of a game. While it is on, team presses are only
// recorded here and never reach ControllerCore: no false start, score, queue,
// timer or question change. It can start only between questions (reading,
// result, final), where no countdown runs, and it ends by itself as soon as the
// game leaves that phase (any controller acted) or the lamp mode is entered.
struct ButtonCheck {
  bool on = false;
  uint32_t seen = 0, lastAt = 0, startedAt = 0;
  uint8_t last = 0; // 1-based team of the latest press, 0 = none yet
  uint16_t presses = 0;
  uint32_t generation = 0;
  static bool stable(const ControllerCore &core) {
    return !core.lamp.mode && (core.live.phase == 0 || core.live.phase == 4 || core.live.phase == 7);
  }
  bool begin(const ControllerCore &core, uint32_t now) {
    if (!stable(core)) return false;
    *this = ButtonCheck();
    on = true; startedAt = now; generation = core.generation;
    return true;
  }
  void end() { on = false; }
  bool running(const ControllerCore &core) const {
    return on && stable(core) && core.generation == generation;
  }
  // The check never outlives the game state it was started in.
  bool active(const ControllerCore &core) {
    if (on && (!stable(core) || core.generation != generation)) on = false;
    return on;
  }
  // True when the press was taken by the check and must not reach the game.
  bool press(const ControllerCore &core, unsigned team, uint32_t now) {
    if (!active(core)) return false;
    if (team < core.teamCount) {
      seen |= 1u << team; last = uint8_t(team + 1); lastAt = now;
      if (presses < 65535) ++presses;
    }
    return true;
  }
  // Colour of the team that pressed within the last 1.5 s, for the lamp.
  bool flash(const ControllerCore &core, uint32_t now, uint32_t &color) {
    if (!active(core) || !last || ControllerCore::elapsed(now, lastAt) >= 1500 || last > core.teamCount) return false;
    color = core.colors[last - 1] & 0xffffff;
    return true;
  }
};

// Everything the controller keeps for the browser API. Not persisted: a reboot
// requires re-pairing and shows the game screen again (fail-closed).
struct State {
  Access access;
  Ledger ledger;
  Screen screen = Screen::Game;
  ButtonCheck check;
};

struct Outcome { Result result = Result::Invalid; int action = -1; uint8_t team = 0, token = 0; };

inline void plainQuizEntry(ControllerCore &core, uint32_t now) { core.beginQuiz(now); }
// Gameplay availability is decided by the runtime (OTA/legacy desktop/lamp mode).
// enterQuiz is the runtime's own lamp->quiz entry (it restores an interrupted
// classic game instead of starting over).
inline Outcome command(State &st, ControllerCore &core, const char *cid, uint32_t n, Op op,
                       const View &view, bool available, uint32_t now,
                       void (*enterQuiz)(ControllerCore &, uint32_t) = plainQuizEntry) {
  Outcome o;
  if (!cid[0] || strlen(cid) > 16 || !n || op == Op::None) return o;
  Ledger::Entry *e = st.ledger.find(cid);
  if (e && n == e->n) {
    o.result = e->op == op && sameView(e->view, view) ?
               (e->result == Result::Accepted ? Result::Duplicate : e->result) : Result::Conflict;
    return o;
  }
  if (e && int32_t(n - e->n) < 0) { o.result = Result::OutOfOrder; return o; }

  View current;
  current.g = core.generation; current.q = core.question; current.ph = core.live.phase;
  current.tm = core.live.team; current.tk = core.live.roundToken;
  if (op == Op::ShowScores || op == Op::HideScores || op == Op::ScreenGame || op == Op::ScreenSplash) {
    st.screen = op == Op::ShowScores ? Screen::Scores : op == Op::ScreenSplash ? Screen::Splash : Screen::Game;
    o.result = Result::Accepted;
  } else if (!available) {
    st.check.end();
    o.result = Result::Unavailable;
    return o; // transient: not recorded, the same n may be retried
  } else if (op == Op::CheckOn) {
    o.result = st.check.begin(core, now) ? Result::Accepted : Result::Invalid;
  } else if (op == Op::CheckOff) {
    st.check.end();
    o.result = Result::Accepted;
  } else if (op == Op::Quiz) {
    // Any game command from any controller ends a running button check first.
    st.check.end();
    if (!core.lamp.mode) o.result = Result::Invalid;
    else { enterQuiz(core, now); o.result = Result::Accepted; o.action = 1; }
  } else if (op == Op::Lamp) {
    st.check.end();
    if (core.lamp.mode || !sameView(view, current)) o.result = core.lamp.mode ? Result::Invalid : Result::Stale;
    else if (!core.setLampMode(true, now)) o.result = Result::Invalid;
    else { o.result = Result::Accepted; o.action = 9; }
  } else if (core.lamp.mode) {
    o.result = Result::Unavailable;
    return o;
  } else {
    st.check.end();
    // Verdicts may cross the answer deadline for the same team (answering -> overtime).
    const bool verdict = op == Op::Correct || op == Op::Wrong;
    const bool crossed = verdict && view.ph == 3 && current.ph == 6 && view.g == current.g &&
                         view.q == current.q && view.tm == current.tm && view.tk == current.tk;
    if (op != Op::Undo && !sameView(view, current) && !crossed) o.result = Result::Stale;
    else if (op == Op::Undo && (view.g != current.g || view.q != current.q)) o.result = Result::Stale;
    else {
      o.token = core.live.roundToken; o.team = core.live.team;
      o.action = ClassicOperator::apply(core, ClassicOperator::Action(uint8_t(op)), now);
      // Game progress is saved by its own journal (ClassicProgress), exactly as for
      // the physical host and Android. core.dirty means "settings changed": setting it
      // here rewrote the whole configuration (and took a 7 KB check copy) per verdict.
      o.result = o.action < 0 ? Result::Invalid : Result::Accepted;
    }
  }
  if (!e) e = &st.ledger.claim(cid, now);
  e->n = n; e->at = now; e->op = op; e->view = view; e->result = o.result;
  return o;
}

// ---------------------------------------------------------------- snapshots
struct Flags {
  bool available = true, durable = true, maintenance = false; uint32_t boot = 0;
  // Internal heap of the lamp (bytes) for on-site measurements; 0 when unknown (simulator).
  uint32_t heapFree = 0, heapLargest = 0, heapMin = 0;
};

// Button check progress: which teams pressed since it started and the latest one.
inline void checkState(Out &o, const State &st, const ControllerCore &core, uint32_t now) {
  o.raw(","); o.key("check");
  if (!st.check.running(core)) { o.raw("null"); return; }
  o.raw("{"); o.key("seen"); o.raw("[");
  bool first = true;
  for (unsigned i = 0; i < core.teamCount; ++i) if (st.check.seen & (1u << i)) {
    if (!first) o.put(',');
    first = false; o.unum(i + 1);
  }
  o.raw("],"); o.key("last"); o.unum(st.check.last);
  o.raw(","); o.key("age"); o.unum(st.check.last ? ControllerCore::elapsed(now, st.check.lastAt) : 0);
  o.raw(","); o.key("presses"); o.unum(st.check.presses);
  o.raw("}");
}

// Private operator view. Contains everything the operator may act on.
inline void operatorState(Out &o, const State &st, const ControllerCore &core, uint32_t now, const Flags &f) {
  uint32_t left, total; timer(core, now, left, total);
  o.raw("{\"v\":2,"); o.key("boot"); o.unum(f.boot);
  o.raw(","); o.key("g"); o.unum(core.generation);
  o.raw(","); o.key("q"); o.unum(core.question);
  o.raw(","); o.key("ph"); o.unum(core.live.phase);
  o.raw(","); o.key("phase"); o.str(phaseName(core));
  o.raw(","); o.key("tm"); o.unum(core.live.team);
  o.raw(","); o.key("tk"); o.unum(core.live.roundToken);
  o.raw(","); o.key("lamp"); o.boolean(core.lamp.mode);
  o.raw(","); o.key("available"); o.boolean(f.available);
  o.raw(","); o.key("maintenance"); o.boolean(f.maintenance);
  o.raw(","); o.key("durable"); o.boolean(f.durable);
  if (f.heapFree) {
    o.raw(","); o.key("heap"); o.raw("{"); o.key("free"); o.unum(f.heapFree);
    o.raw(","); o.key("largest"); o.unum(f.heapLargest); o.raw(","); o.key("min"); o.unum(f.heapMin); o.raw("}");
  }
  o.raw(","); o.key("left"); o.unum(left);
  o.raw(","); o.key("total"); o.unum(total);
  o.raw(","); o.key("screen"); o.str(screenName(st.screen));
  checkState(o, st, core, now);
  o.raw(","); o.key("undo"); o.boolean(core.scoreJournal.count > 0);
  o.raw(","); o.key("rules"); o.raw("{");
  o.key("points"); o.unum(core.points);
  o.raw(","); o.key("penalty"); o.unum(core.wrongPenalty);
  o.raw(","); o.key("answer"); o.unum(core.answerSeconds);
  o.raw(","); o.key("wait"); o.unum(core.waitSeconds);
  o.raw(","); o.key("attempts"); o.unum(core.attemptLimit);
  o.raw(","); o.key("queue"); o.boolean(core.useQueue);
  o.raw(","); o.key("auto"); o.boolean(core.autoAdvance);
  o.raw(","); o.key("maxQuestions"); o.unum(core.maxQuestions);
  o.raw(","); o.key("target"); o.unum(core.targetScore);
  o.raw("},"); o.key("queue"); o.raw("[");
  for (unsigned i = 0; i < core.queueCount && i < core.teamCount; ++i) { if (i) o.put(','); o.unum(core.queue[i] + 1); }
  o.raw("],"); o.key("falseStarts"); o.unum(core.falseStartSeenMask);
  o.raw(","); o.key("teams"); o.raw("[");
  for (unsigned i = 0; i < core.teamCount; ++i) {
    if (i) o.put(',');
    o.raw("{"); o.key("name"); o.str(core.teamNames[i], sizeof(core.teamNames[i]));
    o.raw(","); o.key("color"); o.color(core.colors[i]);
    o.raw(","); o.key("score"); o.num(core.scores[i]);
    o.raw(","); o.key("attempts"); o.unum(core.attempts[i]);
    o.raw(","); o.key("active"); o.boolean(core.activeMask & (1u << i));
    o.raw(","); o.key("eligible"); o.boolean(core.eligible(int(i)));
    o.raw("}");
  }
  o.raw("]}");
}

// Public projection for the audience screen. Never includes the queue, attempts,
// false starts, rules, revision tokens or (unless disclosed) scores. Answers and
// operator notes never exist on the lamp at all.
inline void publicState(Out &o, const State &st, const ControllerCore &core, uint32_t now, const Flags &f) {
  o.raw("{\"v\":2,"); o.key("boot"); o.unum(f.boot);
  const bool live = f.available && !f.maintenance && !core.lamp.mode;
  o.raw(","); o.key("live"); o.boolean(live);
  if (!live) { o.raw(","); o.key("phase"); o.str(core.lamp.mode ? "lamp" : "pause"); o.raw("}"); return; }
  uint32_t left, total; timer(core, now, left, total);
  const bool final = core.live.phase == 7;
  const bool scores = final || st.screen == Screen::Scores;
  o.raw(","); o.key("screen"); o.str(screenName(st.screen));
  checkState(o, st, core, now);
  o.raw(","); o.key("phase"); o.str(phaseName(core));
  o.raw(","); o.key("q"); o.unum(core.question);
  o.raw(","); o.key("left"); o.unum(left);
  o.raw(","); o.key("total"); o.unum(total);
  // The team that is answering is visible in the room (its lamp colour lights up).
  const bool showsTeam = core.live.phase == 3 || core.live.phase == 4 || core.live.phase == 6 || final;
  o.raw(","); o.key("tm"); o.unum(showsTeam && core.live.team <= core.teamCount ? core.live.team : 0);
  o.raw(","); o.key("scores"); o.boolean(scores);
  o.raw(","); o.key("teams"); o.raw("[");
  for (unsigned i = 0; i < core.teamCount; ++i) {
    if (!(core.activeMask & (1u << i))) continue;
    if (o.p[o.len - 1] != '[') o.put(',');
    o.raw("{"); o.key("i"); o.unum(i + 1);
    o.raw(","); o.key("name"); o.str(core.teamNames[i], sizeof(core.teamNames[i]));
    o.raw(","); o.key("color"); o.color(core.colors[i]);
    if (scores) { o.raw(","); o.key("score"); o.num(core.scores[i]); }
    o.raw("}");
  }
  o.raw("]}");
}

} // namespace OperatorApi
