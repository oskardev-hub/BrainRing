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
#include "ArenaTournament.h"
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
// Text value (UTF-8 names): form encoding, %XX and '+' decoded. Returns the length or -1.
inline int text(const char *body, const char *name, char *out, size_t cap) {
  char raw[300]; // up to 96 UTF-8 bytes, each percent-encoded
  if (!cap || !field(body, name, raw, sizeof raw)) return -1;
  size_t n = 0;
  auto hex = [](char c) { return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1; };
  for (const char *c = raw; *c; ++c) {
    char v = *c;
    if (v == '+') v = ' ';
    else if (v == '%') {
      const int a = c[1] ? hex(c[1]) : -1, b = a >= 0 && c[2] ? hex(c[2]) : -1;
      if (a < 0 || b < 0) return -1;
      v = char(a * 16 + b); c += 2;
    }
    if (n + 1 >= cap) return -1;
    out[n++] = v;
  }
  out[n] = 0;
  return int(n);
}
inline bool signedNumber(const char *body, const char *name, int32_t &value) {
  char b[14];
  if (!field(body, name, b, sizeof b) || !b[0]) return false;
  const char *c = b; bool negative = false;
  if (*c == '-') { negative = true; ++c; }
  if (!*c) return false;
  int64_t v = 0;
  for (; *c; ++c) { if (*c < '0' || *c > '9') return false; v = v * 10 + (*c - '0'); if (v > ControllerCore::ScoreMax) return false; }
  value = int32_t(negative ? -v : v); return true;
}
inline bool number(const char *body, const char *name, uint32_t &value) {
  char b[12];
  if (!field(body, name, b, sizeof b) || !b[0]) return false;
  uint32_t v = 0;
  for (const char *c = b; *c; ++c) {
    if (*c < '0' || *c > '9') return false;
    if (v > (UINT32_MAX - uint32_t(*c - '0')) / 10u) return false;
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
enum class Result : uint8_t { Accepted, Duplicate, Stale, Invalid, Unavailable, OutOfOrder, Conflict, RosterConflict };
inline const char *resultName(Result r) {
  static const char *names[] = {"accepted", "duplicate", "stale", "invalid", "unavailable", "out_of_order", "conflict", "roster_conflict"};
  return names[uint8_t(r)];
}
enum class Op : uint8_t {
  Open, Correct, Wrong, Next, Skip, Finish, Restart, Undo, // ClassicOperator actions
  Quiz, Lamp, ShowScores, HideScores, ScreenGame, ScreenSplash, CheckOn, CheckOff, ScreenAudience, Arena, Retry, None
};
inline Op parseOp(const char *s) {
  static const char *names[] = {"open", "correct", "wrong", "next", "skip", "finish", "restart", "undo",
                                "quiz", "lamp", "show_scores", "hide_scores", "screen_game", "screen_splash",
                                "check_on", "check_off", "screen_audience"};
  for (unsigned i = 0; i < sizeof(names) / sizeof(names[0]); ++i) if (!strcmp(s, names[i])) return Op(i);
  if (!strcmp(s, "retry")) return Op::Retry;
  return Arena::parseOp(s) != Arena::Op::None ? Op::Arena : Op::None;
}
// The view a client acted on. A verdict is valid only for the exact answer it judged.
// ar: tournament revision (Bible Arena commands act only on the exact revision shown).
struct View { uint32_t g = 0; uint16_t q = 0; uint8_t ph = 0, tm = 0, tk = 0; uint32_t ar = 0; };
inline bool sameView(const View &a, const View &b) {
  return a.g == b.g && a.q == b.q && a.ph == b.ph && a.tm == b.tm && a.tk == b.tk;
}
struct Ledger {
  struct Entry { char cid[17] = {}; uint32_t n = 0, at = 0, hash = 0; Op op = Op::None; View view; Result result = Result::Invalid; };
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
enum class Screen : uint8_t { Game, Scores, Splash, Audience };
inline const char *screenName(Screen s) {
  return s == Screen::Scores ? "scores" : s == Screen::Splash ? "splash" : s == Screen::Audience ? "audience" : "game";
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
  Arena::Game arena; // persisted by the runtime (see Arena::encode)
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
  if (op == Op::ShowScores || op == Op::HideScores || op == Op::ScreenGame || op == Op::ScreenSplash || op == Op::ScreenAudience) {
    st.screen = op == Op::ShowScores ? Screen::Scores : op == Op::ScreenSplash ? Screen::Splash :
                op == Op::ScreenAudience ? Screen::Audience : Screen::Game;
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
  } else if (op == Op::Arena) {
    o.result = Result::Invalid; // tournament commands go through request()
  } else if (op == Op::Quiz) {
    // Any game command from any controller ends a running button check first.
    st.check.end();
    if (Arena::active(st.arena) || !core.lamp.mode) o.result = Result::Invalid;
    else { enterQuiz(core, now); o.result = Result::Accepted; o.action = 1; }
  } else if (op == Op::Lamp) {
    st.check.end();
    if (Arena::active(st.arena)) o.result = Result::Invalid;
    else if (core.lamp.mode || !sameView(view, current)) o.result = core.lamp.mode ? Result::Invalid : Result::Stale;
    else if (!core.setLampMode(true, now)) o.result = Result::Invalid;
    else { o.result = Result::Accepted; o.action = 9; }
  } else if (core.lamp.mode) {
    o.result = Result::Unavailable;
    return o;
  } else if (!Arena::classicAllowed(st.arena, core, op == Op::Retry ? uint8_t(ClassicOperator::Action::Retry) : uint8_t(op))) {
    o.result = Result::Invalid; // the tournament owns next/finish/restart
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
      o.action = ClassicOperator::apply(core, op == Op::Retry ? ClassicOperator::Action::Retry : ClassicOperator::Action(uint8_t(op)), now);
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


// ================================================================ Bible Arena
inline const char *stageName(uint8_t s) {
  static const char *n[] = {"off", "setup", "board", "live", "written", "stakes", "bidding", "writing", "done", "break", "reveal", "final"};
  return s <= Arena::Final ? n[s] : "off";
}
inline const char *kindName(uint8_t k) {
  static const char *n[] = {"buzz", "ladder", "closest", "sequence", "auction"};
  return k < Arena::KindCount ? n[k] : "buzz";
}
inline const char *cardName(uint8_t c) {
  static const char *n[] = {"", "guard", "double", "pastor"};
  return c < Arena::CardCount ? n[c] : "";
}
inline void teamList(Out &o, uint32_t mask, unsigned teams) {
  o.raw("[");
  bool first = true;
  for (unsigned i = 0; i < teams; ++i) if ((mask >> i) & 1u) { if (!first) o.put(','); first = false; o.unum(i + 1); }
  o.raw("]");
}
// Whether the hall may see totals now.
inline bool arenaScoresVisible(const State &st, const ControllerCore &core) {
  const Arena::Game &g = st.arena;
  if (!Arena::active(g)) return core.live.phase == 7 || st.screen == Screen::Scores;
  if (g.stage == Arena::Final) return true;
  return !g.hidden && st.screen == Screen::Scores;
}
// Public part of the tournament: what the hall may see. No answers, no secret
// cards, no stakes while scores are hidden, no rules or revision tokens.
inline void arenaPublic(Out &o, const State &st, const ControllerCore &core, uint32_t now, bool operatorView) {
  (void)core;
  const Arena::Game &g = st.arena;
  using namespace Arena;
  o.raw(","); o.key("arena");
  if (!active(g)) { o.raw("null"); return; }
  const unsigned teams = g.teams;
  o.raw("{"); o.key("stage"); o.str(stageName(g.stage));
  o.raw(","); o.key("round"); o.unum(round(g) > roundCount(g) ? roundCount(g) : round(g));
  o.raw(","); o.key("rounds"); o.unum(roundCount(g));
  o.raw(","); o.key("block"); o.unum(block(g));
  o.raw(","); o.key("played"); o.unum(g.played);
  o.raw(","); o.key("chooser"); o.unum(g.stage == Board ? g.chooser + 1u : 0u);
  o.raw(","); o.key("hidden"); o.boolean(g.hidden);
  o.raw(","); o.key("shop"); o.boolean(shopOpen(g));
  o.raw(","); o.key("shopPrice"); o.unum(g.rules.cardPrice);
  o.raw(","); o.key("cards"); o.boolean(cardsAllowed(g));
  o.raw(","); o.key("cats"); o.raw("[");
  for (unsigned c = 0; c < Categories; ++c) {
    if (c) o.put(',');
    o.raw("{"); o.key("name"); o.str(g.cats[c].name, NameBytes);
    o.raw(","); o.key("kind"); o.str(kindName(g.cats[c].kind));
    o.raw(","); o.key("block"); o.unum(g.cats[c].block);
    o.raw(","); o.key("cells"); o.raw("[");
    for (unsigned k = 0; k < Cells; ++k) {
      if (k) o.put(',');
      o.raw("["); o.unum(g.cats[c].value[k]); o.put(','); o.boolean(used(g, cellIndex(int(c), int(k)))); o.raw("]");
    }
    o.raw("]}");
  }
  o.raw("]");
  o.raw(","); o.key("cur");
  if (g.cat >= 0 && g.cell >= 0 && (g.stage == Live || g.stage == Written || g.stage == Done)) {
    o.raw("{"); o.key("cat"); o.unum(unsigned(g.cat)); o.raw(","); o.key("cell"); o.unum(unsigned(g.cell));
    o.raw(","); o.key("name"); o.str(g.cats[g.cat].name, NameBytes);
    o.raw(","); o.key("kind"); o.str(kindName(g.cats[g.cat].kind));
    o.raw(","); o.key("value"); o.unum(cellValue(g));
    o.raw(","); o.key("level"); o.unum(g.level); o.raw(","); o.key("levels"); o.unum(ladderLevels(g));
    o.raw(","); o.key("round2"); o.boolean(g.round2);
    o.raw(","); o.key("waiting"); o.boolean(g.result == 4);
    o.raw("}");
  } else o.raw("null");
  o.raw(","); o.key("blocked"); teamList(o, g.blockedMask, teams);
  o.raw(","); o.key("double"); teamList(o, g.doubleMask, teams);
  uint32_t guarded = 0;
  for (unsigned i = 0; i < teams; ++i) if (g.team[i].guard) guarded |= 1u << i;
  o.raw(","); o.key("guarded"); teamList(o, guarded, teams);
  // Timer of written answers, the auction list, the break or the mentor.
  uint32_t left = timerLeft(g, now), total = g.timerMs;
  const char *kind = g.timerKind == 1 ? "write" : g.timerKind == 2 ? "auction" : g.timerKind == 3 ? "break" : "";
  const bool written = g.stage == Written || g.stage == Writing || g.stage == Break;
  o.raw(","); o.key("timer");
  if (written && g.timerAt) { o.raw("{"); o.key("kind"); o.str(kind); o.raw(","); o.key("left"); o.unum(left); o.raw(","); o.key("total"); o.unum(total); o.raw("}"); }
  else o.raw("null");
  o.raw(","); o.key("pastor");
  {
    const uint32_t span = g.rules.pastorSeconds * 1000u;
    const uint32_t age = g.pastorTeam ? ControllerCore::elapsed(now, g.pastorAt) : span;
    if (g.pastorTeam && age < span && (g.stage == Live || g.stage == Written)) {
      o.raw("{"); o.key("team"); o.unum(g.pastorTeam); o.raw(","); o.key("left"); o.unum(span - age); o.raw(","); o.key("total"); o.unum(span); o.raw("}");
    } else o.raw("null");
  }
  o.raw(","); o.key("result");
  if (g.stage == Done || g.stage == Reveal || g.stage == Final) {
    o.raw("{"); o.key("code"); o.unum(g.result); o.raw(","); o.key("teams"); o.raw("[");
    bool first = true;
    for (unsigned i = 0; i < teams; ++i) if ((g.awardMask >> i) & 1u) {
      if (!first) o.put(',');
      first = false;
      o.raw("{"); o.key("i"); o.unum(i + 1);
      if (!g.hidden || operatorView) { o.raw(","); o.key("d"); o.num(g.team[i].award); }
      o.raw("}");
    }
    o.raw("]");
    if (g.answerSet && g.cat >= 0 && g.cats[g.cat].kind == Closest) { o.raw(","); o.key("answer"); o.num(g.answer); }
    o.raw("}");
  } else o.raw("null");
  o.raw(","); o.key("auction");
  if (g.stage == Stakes || g.stage == Bidding || g.stage == Writing || (g.stage == Done && g.aq && g.cat < 0)) {
    o.raw("{"); o.key("q"); o.unum(g.stage == Done ? g.aq : g.aq + 1u); o.raw(","); o.key("of"); o.unum(Cells);
    o.raw(","); o.key("bid");
    if (g.bidTeam) { o.raw("{"); o.key("team"); o.unum(g.bidTeam); o.raw(","); o.key("count"); o.unum(g.bidCount); o.raw("}"); }
    else o.raw("null");
    o.raw(","); o.key("stakes");
    if (g.hidden && !operatorView) o.raw("null");
    else {
      o.raw("[");
      for (unsigned i = 0; i < teams; ++i) { if (i) o.put(','); if (g.team[i].stakeSet) o.num(g.team[i].stake); else o.raw("null"); }
      o.raw("]");
    }
    o.raw("}");
  } else o.raw("null");
  o.raw(","); o.key("event");
  if (g.eventKind) {
    o.raw("{"); o.key("seq"); o.unum(g.eventSeq);
    o.raw(","); o.key("kind"); o.str(g.eventKind == Bought ? "bought" : g.eventKind == Used ? "used" : g.eventKind == PastorHelp ? "pastor" : "adjust");
    o.raw(","); o.key("team"); o.unum(g.eventTeam);
    o.raw(","); o.key("target"); o.unum(g.eventTarget);
    o.raw(","); o.key("card"); o.str(g.eventKind == Used ? cardName(g.eventCard) : "");
    o.raw("}");
  } else o.raw("null");
  if (operatorView) {
    o.raw(","); o.key("ar"); o.unum(g.rev);
    o.raw(","); o.key("startError"); o.str(Arena::startError(g, core));
    o.raw(","); o.key("deck"); o.unum(g.deckSize > g.deckPos ? g.deckSize - g.deckPos : 0);
    o.raw(","); o.key("level"); o.unum(g.level);
    o.raw(","); o.key("answerSet"); o.boolean(g.answerSet);
    o.raw(","); o.key("timerStarted"); o.boolean(g.timerAt != 0);
    o.raw(","); o.key("auctionLeft"); o.unum(hasAuction(g) ? Cells - (g.aq > Cells ? Cells : g.aq) : 0);
    o.raw(","); o.key("breakDone"); o.boolean(g.breakDone);
    o.raw(","); o.key("rules"); o.raw("{");
    const Rules &r = g.rules;
    const unsigned values[] = {r.perRound, r.breakAfter, r.auctionRound, r.pastorLastRound, r.shopA, r.shopB,
                               r.cardsPerTeam, r.cardPrice, r.deck[1], r.deck[2], r.deck[3], r.pressSeconds,
                               r.answerSeconds, r.pastorSeconds, r.writeSeconds, r.auctionSeconds, r.breakMinutes,
                               r.guardQuestions, r.secondRound, r.stakeStep, r.hideLastAuction};
    for (unsigned k = 0; k < RuleCount; ++k) { if (k) o.put(','); o.key(RuleKeys[k]); o.unum(values[k]); }
    o.raw("},"); o.key("teams"); o.raw("[");
    for (unsigned i = 0; i < teams; ++i) {
      const Team &x = g.team[i];
      if (i) o.put(',');
      o.raw("{"); o.key("hand"); o.raw("["); o.unum(x.hand[1]); o.put(','); o.unum(x.hand[2]); o.put(','); o.unum(x.hand[3]); o.raw("]");
      o.raw(","); o.key("bought"); o.unum(x.bought);
      o.raw(","); o.key("guard"); o.unum(x.guard);
      o.raw(","); o.key("pastor"); o.boolean(pastorAllowed(g, i));
      o.raw(","); o.key("pastorUsed"); o.boolean(x.pastorUsed);
      o.raw(","); o.key("entry"); o.unum(x.entry);
      o.raw(","); o.key("value"); o.num(x.value);
      o.raw(","); o.key("stake"); o.num(x.stake);
      o.raw(","); o.key("stakeSet"); o.boolean(x.stakeSet);
      o.raw("}");
    }
    o.raw("]");
  }
  o.raw("}");
}

inline uint32_t bodyHash(const char *body) {
  // Everything the command says, except who sent it (cid) and its number (n).
  uint32_t h = 2166136261u;
  for (const char *at = body; at && *at;) {
    const char *end = strchr(at, '&'); if (!end) end = at + strlen(at);
    const bool skip = !strncmp(at, "cid=", 4) || !strncmp(at, "n=", 2);
    if (!skip) for (const char *c = at; c < end; ++c) { h ^= uint8_t(*c); h *= 16777619u; }
    h ^= '&'; h *= 16777619u;
    at = *end ? end + 1 : nullptr;
  }
  return h;
}
// Runtime and API: follow the core and note a tournament change.
inline bool arenaSync(State &st, ControllerCore &core, uint32_t now) {
  if (!Arena::sync(st.arena, core, now)) return false;
  Arena::touch(st.arena);
  return true;
}
inline bool arenaArgs(const char *body, Arena::Args &a, char *name, size_t cap) {
  int32_t v;
  if (signedNumber(body, "team", v)) a.team = v - 1;
  if (signedNumber(body, "target", v)) a.target = v - 1;
  if (signedNumber(body, "cat", v)) a.cat = v;
  if (signedNumber(body, "cell", v)) a.cell = v;
  if (signedNumber(body, "card", v)) a.card = v;
  if (signedNumber(body, "value", v)) { a.value = v; a.hasValue = true; }
  if (signedNumber(body, "state", v)) { a.state = v; a.hasState = true; }
  if (signedNumber(body, "count", v)) a.count = v;
  if (signedNumber(body, "kind", v)) a.kind = v;
  if (signedNumber(body, "block", v)) a.blockNo = v;
  if (signedNumber(body, "color", v)) a.color = v;
  static const char *cells[] = {"v1", "v2", "v3", "v4"};
  for (unsigned k = 0; k < Arena::Cells; ++k) if (signedNumber(body, cells[k], v)) a.v[k] = v;
  for (unsigned k = 0; k < Arena::RuleCount; ++k) if (signedNumber(body, Arena::RuleKeys[k], v)) a.rule[k] = v;
  const int n = text(body, "name", name, cap);
  if (n == -1) { char probe[4]; if (field(body, "name", probe, sizeof probe)) return false; }
  else { a.name = name; a.nameLength = size_t(n); }
  return true;
}
inline void storeReceipt(Arena::Game &g, const char *cid, uint32_t n, uint32_t hash) {
  Arena::Receipt *slot = nullptr;
  for (auto &r : g.receipts) if (r.cid[0] && !strcmp(r.cid, cid)) slot = &r;
  if (!slot) for (auto &r : g.receipts) if (!r.cid[0]) { slot = &r; break; }
  if (!slot) slot = &g.receipts[g.rev % Arena::Receipts];
  *slot = Arena::Receipt();
  strncpy(slot->cid, cid, sizeof(slot->cid) - 1);
  slot->n = n; slot->hash = hash; slot->result = 1;
}

// One HTTP command: classic operator actions and tournament actions. A retry
// with the same (cid, n) never acts twice: RAM ledger for this boot, and for
// tournament actions also the persisted receipts (survive a lamp restart).
inline Outcome request(State &st, ControllerCore &core, const char *body, bool available, uint32_t now,
                       uint32_t (*random)(), void (*enterQuiz)(ControllerCore &, uint32_t) = plainQuizEntry,
                       bool (*resizeAllowed)(uint8_t) = nullptr) {
  View v; uint32_t n = 0, x = 0; char cid[24] = {}, name[24] = {};
  field(body, "cid", cid, sizeof cid); field(body, "op", name, sizeof name); number(body, "n", n);
  if (number(body, "g", x)) v.g = x;
  if (number(body, "q", x)) v.q = uint16_t(x);
  if (number(body, "ph", x)) v.ph = uint8_t(x);
  if (number(body, "tm", x)) v.tm = uint8_t(x);
  if (number(body, "tk", x)) v.tk = uint8_t(x);
  if (number(body, "ar", x)) v.ar = x;
  const Op op = parseOp(name);
  arenaSync(st, core, now);
  if (op != Op::Arena) {
    const Outcome o = command(st, core, cid, n, op, v, available, now, enterQuiz);
    arenaSync(st, core, now);
    return o;
  }
  Outcome o;
  if (!cid[0] || strlen(cid) > 16 || !n) return o;
  const uint32_t hash = bodyHash(body);
  Ledger::Entry *e = st.ledger.find(cid);
  if (e && n == e->n) {
    o.result = e->op == op && e->hash == hash ? (e->result == Result::Accepted ? Result::Duplicate : e->result) : Result::Conflict;
    return o;
  }
  if (e && int32_t(n - e->n) < 0) { o.result = Result::OutOfOrder; return o; }
  Arena::Game &g = st.arena;
  for (const auto &r : g.receipts) if (r.cid[0] && !strcmp(r.cid, cid)) {
    if (r.n == n) { o.result = r.hash == hash ? Result::Duplicate : Result::Conflict; return o; }
    if (int32_t(n - r.n) < 0) { o.result = Result::OutOfOrder; return o; }
  }
  const Arena::Op aop = Arena::parseOp(name);
  if (!available) { st.check.end(); o.result = Result::Unavailable; return o; }
  if (core.lamp.mode && aop != Arena::Op::Exit) { o.result = Result::Unavailable; return o; }
  Arena::Args a; char nameBuf[200];
  if (!arenaArgs(body, a, nameBuf, sizeof nameBuf)) o.result = Result::Invalid;
  // Entering from the classic game has no tournament revision to compare; the
  // engine still refuses it unless the classic game is between questions.
  else if (v.ar != g.rev && !(aop == Arena::Op::Enter && g.stage == Arena::Off)) o.result = Result::Stale;
  else if (aop == Arena::Op::TeamCount && resizeAllowed && a.count >= 2 && a.count <= int32_t(Arena::MaxTeams) &&
           !resizeAllowed(uint8_t(a.count))) o.result = Result::RosterConflict;
  else {
    st.check.end();
    const Arena::Res r = Arena::command(g, core, aop, a, now, random);
    o.result = r == Arena::Res::Accepted ? Result::Accepted : r == Arena::Res::Stale ? Result::Stale : Result::Invalid;
    if (o.result == Result::Accepted) {
      Arena::touch(g);
      if (aop == Arena::Op::Start || aop == Arena::Op::Exit || aop == Arena::Op::Restart) st.screen = Screen::Game;
      arenaSync(st, core, now);
      storeReceipt(g, cid, n, hash);
    }
  }
  if (!e) e = &st.ledger.claim(cid, now);
  e->n = n; e->at = now; e->op = op; e->view = v; e->hash = hash; e->result = o.result;
  return o;
}

// ---------------------------------------------------------------- snapshots
struct Flags {
  bool available = true, durable = true, maintenance = false; uint32_t boot = 0;
  bool scenariosActive = false; uint32_t scenariosSession = 0;
  bool recoveryFailed=false;
  // Internal heap of the lamp (bytes) for on-site measurements; 0 when unknown (simulator).
  uint32_t heapFree = 0, heapLargest = 0, heapMin = 0;
  // External PSRAM (0 when the board has none or it failed to start).
  uint32_t psramFree = 0, psramLargest = 0;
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
  o.raw(",\"scenariosActive\":"); o.boolean(f.scenariosActive);
  o.raw(",\"scenariosSession\":"); o.unum(f.scenariosSession);
  o.raw(",\"recoveryFailed\":"); o.boolean(f.recoveryFailed);
  o.raw(","); o.key("maintenance"); o.boolean(f.maintenance);
  o.raw(","); o.key("durable"); o.boolean(f.durable);
  o.raw(","); o.key("retry"); o.boolean(!core.lamp.mode && core.live.phase == 0 && !Arena::active(st.arena) && !f.scenariosActive);
  o.raw(","); o.key("openError"); o.str(!core.lamp.mode && core.live.phase == 0 && !core.live.mask ? "no-eligible-teams" : "");
  if (f.heapFree) {
    o.raw(","); o.key("heap"); o.raw("{"); o.key("free"); o.unum(f.heapFree);
    o.raw(","); o.key("largest"); o.unum(f.heapLargest); o.raw(","); o.key("min"); o.unum(f.heapMin);
    o.raw(","); o.key("psram"); o.unum(f.psramFree); o.raw(","); o.key("psramLargest"); o.unum(f.psramLargest); o.raw("}");
  }
  o.raw(","); o.key("left"); o.unum(left);
  o.raw(","); o.key("total"); o.unum(total);
  o.raw(","); o.key("screen"); o.str(screenName(st.screen));
  checkState(o, st, core, now);
  o.raw(","); o.key("undo"); o.boolean(core.scoreJournal.count > 0);
  arenaPublic(o, st, core, now, true);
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
  o.raw(",\"scenariosActive\":"); o.boolean(f.scenariosActive);
  o.raw(",\"scenariosSession\":"); o.unum(f.scenariosSession);
  if(f.scenariosActive){o.raw(",\"live\":false}");return;}
  if(core.hallHeld()){
    // Closing without announcing the remaining places is not an invitation
    // to publish them via the old Classic screen selection or result phase.
    o.raw(",\"live\":false,\"screen\":\"splash\",\"phase\":\"pause\",\"scores\":false,\"teams\":[]}");return;
  }
  const bool live = f.available && !f.maintenance && !core.lamp.mode;
  o.raw(","); o.key("live"); o.boolean(live);
  if (!live) {
    o.raw(","); o.key("phase"); o.str(core.lamp.mode ? "lamp" : "pause");
    // The audience page expects an array even when the projection hides teams.
    o.raw(",\"teams\":[]}"); return;
  }
  uint32_t left, total; timer(core, now, left, total);
  const bool final = core.live.phase == 7;
  const bool scores = arenaScoresVisible(st, core);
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
  arenaPublic(o, st, core, now, false);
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
