#pragma once
// Bible Arena tournament, owned by the lamp.
//
// The lamp is the only authority for the whole tournament: board of categories,
// choosing team, buzzer questions, written questions, the mentor (pastor) help,
// Arena cards, the auction round, hidden scores and the final result. Android
// and any browser console only send commands and draw what the lamp reports.
//
// Buzzer mechanics (false start, first press, 30 s press window, 5 s answer
// timer, queue) stay in ControllerCore, unchanged. This module sets the core's
// rules for each question and observes its result; every score change goes
// through ControllerCore::changeScore, so the classic score journal, power-loss
// recovery and Android scoreboard see the same numbers.
//
// Pure C++11, no Arduino types: the host tests and the PC simulator run exactly
// this code. Callers hold the runtime lock.
//
// Rules taken from the Bible Arena 2026 stream; where the stream was unclear
// the choice is marked "interpretation" and can be changed in the rules.
#include "ControllerCore.h"
#include <stdint.h>
#include <stddef.h>
#include <string.h>

namespace Arena {

constexpr unsigned Categories = 10, Cells = 4, MaxTeams = 12, NameBytes = 48, DeckMax = 24, Receipts = 4;
constexpr uint32_t LegacyMagic530 = 0x31414e41; // "ANA1", signed 16-bit totals
constexpr uint32_t Magic = 0x32414e41; // "ANA2", signed 32-bit totals
enum Kind : uint8_t { Buzz = 0, Ladder = 1, Closest = 2, Sequence = 3, Auction = 4, KindCount = 5 };
enum Card : uint8_t { NoCard = 0, Guard = 1, Double = 2, Pastor = 3, CardCount = 4 };
enum Stage : uint8_t {
  Off = 0,     // classic game, tournament not active
  Setup = 1,   // preparation: teams, categories, rules
  Board = 2,   // a team chooses category and value
  Live = 3,    // buzzer question (ControllerCore runs the buttons)
  Written = 4, // written answer on tablets, no buttons
  Stakes = 5,  // auction: every team writes a stake
  Bidding = 6, // auction: open bidding "how many can you list"
  Writing = 7, // auction: the winner writes the list
  Done = 8,    // question result shown
  Break = 9,   // break between blocks
  Reveal = 10, // waiting for the winner announcement (scores hidden)
  Final = 11   // results
};
// Written answer of one team.
enum Entry : uint8_t { None = 0, Value = 1, Late = 2, Right = 3, Wrong = 4 };
// Public announcements (cards are announced aloud in the hall).
enum Event : uint8_t { NoEvent = 0, Bought = 1, Used = 2, PastorHelp = 3, Adjusted = 4 };

struct Category {
  char name[NameBytes];
  uint8_t kind, block;
  uint16_t value[Cells];
};

struct Rules {
  uint8_t perRound = 4;        // questions in a round (4 teams choose once each)
  uint8_t breakAfter = 5;      // break and second block after this round
  uint8_t auctionRound = 10;   // the auction round (no cards, no mentor)
  uint8_t pastorLastRound = 9; // mentor help allowed in rounds 1..9
  uint8_t shopA = 3, shopB = 5; // Arena cards can be bought after these rounds
  uint8_t cardsPerTeam = 1;    // interpretation: one card per team in the tournament
  uint16_t cardPrice = 300;
  uint8_t deck[CardCount] = {0, 2, 2, 2}; // interpretation: deck composition
  uint8_t pressSeconds = 30, answerSeconds = 5, pastorSeconds = 30, writeSeconds = 30,
          auctionSeconds = 30, breakMinutes = 15, guardQuestions = 2;
  uint8_t secondRound = 1; // all wrong -> one more attempt for every team
  uint8_t stakeStep = 50;
  uint8_t hideLastAuction = 1; // scores hidden in the hall before the last auction question
};

struct Team {
  uint8_t hand[CardCount] = {};
  uint8_t bought = 0, guard = 0, pastorUsed = 0, entry = 0;
  int32_t value = 0;
  int32_t stake = 0, award = 0;
  uint8_t stakeSet = 0, pad[3] = {};
};

struct Receipt {
  char cid[17] = {};
  uint8_t result = 0;
  uint16_t pad = 0;
  uint32_t n = 0, hash = 0;
};

// Classic rules saved when the tournament starts and restored when it ends.
struct Classic {
  uint8_t saved = 0, points = 1, penalty = 0, wait = 0, attempts = 1, wrongMode = 0, fsPenalty = 1,
          useQueue = 1, autoAdvance = 1, fsBlock = 0, fsPoint = 0, pad = 0;
  uint16_t answer = 30, maxQuestions = 0, target = 0, pad2 = 0;
};

// Whole persisted tournament state (plain data, saved as one record).
struct Game {
  uint32_t magic = Magic, rev = 1;
  uint8_t stage = Off, teams = 0, chooser = 0, picker = 0;
  int8_t cat = -1, cell = -1;
  uint8_t level = 0, round2 = 0;
  uint16_t played = 0, eventSeq = 0;
  uint32_t used0 = 0, used1 = 0; // 40 cells
  // Timer for written answers, the auction list, the break and the mentor on
  // written questions. Never restored after a reboot.
  uint32_t timerAt = 0, timerMs = 0;
  uint8_t timerKind = 0, result = 0, answerSet = 0, breakDone = 0;
  uint32_t blockedMask = 0, doubleMask = 0, pastorMask = 0, awardMask = 0;
  int32_t answer = 0;
  uint8_t pastorTeam = 0, aq = 0, bidTeam = 0, bidCount = 0;
  uint32_t pastorAt = 0;
  uint8_t hidden = 0, revealed = 0, deckSize = 0, deckPos = 0;
  uint8_t deck[DeckMax] = {};
  uint8_t eventKind = 0, eventTeam = 0, eventTarget = 0, eventCard = 0;
  uint32_t roster = 0;
  int32_t scores[MaxTeams] = {};
  Classic classic;
  Rules rules;
  Category cats[Categories] = {};
  Team team[MaxTeams];
  Receipt receipts[Receipts];
};
constexpr size_t RecordSize = sizeof(Game);
static_assert(RecordSize <= 1400, "Arena record must stay small (flash journal, worker stack)");

// Frozen 530 record. Loading an old tournament never reinterprets its 16-bit
// score/stake arrays using the new layout. Field widths and order are immutable.
struct LegacyTeam530 {
  uint8_t hand[CardCount];
  uint8_t bought, guard, pastorUsed, entry;
  int32_t value;
  int16_t stake, award;
  uint8_t stakeSet, pad[3];
};
struct LegacyGame530 {
  uint32_t magic, rev;
  uint8_t stage, teams, chooser, picker;
  int8_t cat, cell;
  uint8_t level, round2;
  uint16_t played, eventSeq;
  uint32_t used0, used1, timerAt, timerMs;
  uint8_t timerKind, result, answerSet, breakDone;
  uint32_t blockedMask, doubleMask, pastorMask, awardMask;
  int32_t answer;
  uint8_t pastorTeam, aq, bidTeam, bidCount;
  uint32_t pastorAt;
  uint8_t hidden, revealed, deckSize, deckPos;
  uint8_t deck[DeckMax];
  uint8_t eventKind, eventTeam, eventTarget, eventCard;
  uint32_t roster;
  int16_t scores[MaxTeams];
  Classic classic;
  Rules rules;
  Category cats[Categories];
  LegacyTeam530 team[MaxTeams];
  Receipt receipts[Receipts];
};
constexpr size_t LegacyRecordSize = sizeof(LegacyGame530);
static_assert(LegacyRecordSize == 1104 && sizeof(LegacyTeam530) == 20, "530 Arena record is immutable");
static_assert(offsetof(LegacyGame530, scores) == offsetof(Game, scores), "legacy Arena prefix changed");

// ------------------------------------------------------------------ helpers
inline bool active(const Game &g) { return g.stage != Off; }
inline uint32_t allMask(unsigned n) { return n >= 32 ? 0xffffffffu : (1u << n) - 1u; }
inline unsigned cellIndex(int cat, int cell) { return unsigned(cat) * Cells + unsigned(cell); }
inline bool used(const Game &g, unsigned i) { return i < 32 ? (g.used0 >> i) & 1u : (g.used1 >> (i - 32)) & 1u; }
inline void setUsed(Game &g, unsigned i, bool on) {
  uint32_t &w = i < 32 ? g.used0 : g.used1; const uint32_t bit = 1u << (i < 32 ? i : i - 32);
  if (on) w |= bit; else w &= ~bit;
}
inline unsigned round(const Game &g) {
  const unsigned r = 1u + g.played / (g.rules.perRound ? g.rules.perRound : 1);
  return r;
}
inline bool auctionCategory(const Game &g, int c) { return c >= 0 && c < int(Categories) && g.cats[c].kind == Auction; }
inline bool hasAuction(const Game &g) {
  for (const auto &c : g.cats) if (c.kind == Auction) return true;
  return false;
}
inline unsigned boardCells(const Game &g, unsigned block = 0) {
  unsigned n = 0;
  for (const auto &c : g.cats) if (c.kind != Auction && (!block || c.block == block)) n += Cells;
  return n;
}
inline bool hasIntermission(const Game &g) { return boardCells(g,1) && boardCells(g,2); }
inline unsigned roundCount(const Game &g) {
  const unsigned per = g.rules.perRound ? g.rules.perRound : 1;
  return (boardCells(g) + per - 1) / per + (hasAuction(g) ? 1 : 0);
}
inline unsigned remaining(const Game &g, int block) {
  unsigned n = 0;
  for (unsigned c = 0; c < Categories; ++c) {
    if (g.cats[c].kind == Auction || (block && g.cats[c].block != block)) continue;
    for (unsigned k = 0; k < Cells; ++k) if (!used(g, cellIndex(int(c), int(k)))) ++n;
  }
  return n;
}
// 1, 2 = ordinary blocks; 3 = auction.
inline unsigned block(const Game &g) {
  const unsigned r = round(g);
  if (hasAuction(g) && !remaining(g, 0)) return 3;
  if (r <= g.rules.breakAfter && remaining(g, 1)) return 1;
  return remaining(g, 2) ? 2 : 1;
}
inline bool auctionTime(const Game &g) { return block(g) == 3; }
inline uint16_t cellValue(const Game &g) {
  if (g.cat < 0 || g.cell < 0) return 0;
  const Category &c = g.cats[g.cat];
  const uint16_t v = c.value[g.cell];
  if (c.kind != Ladder) return v;
  // Hint ladder: 400, 300, 200, 100 for a 400 cell.
  const uint16_t step = v / Cells;
  return uint16_t(v - step * g.level);
}
inline unsigned ladderLevels(const Game &g) { return g.cat >= 0 && g.cats[g.cat].kind == Ladder ? Cells : 1; }
inline bool teamOk(const Game &g, unsigned t) { return t < g.teams; }
inline bool playing(const Game &g, const ControllerCore &core, unsigned t) {
  return teamOk(g,t) && (core.activeMask & (1u << t));
}
inline bool validRoster(const ControllerCore &core) {
  return core.teamCount >= 2 && core.teamCount <= MaxTeams &&
         !(core.activeMask & ~allMask(core.teamCount));
}
inline bool enoughPlayers(const ControllerCore &core) {
  const uint32_t mask = core.activeMask & allMask(core.teamCount);
  return mask && (mask & (mask - 1));
}
// Stable reason codes let every operator explain a rejected setup before the
// lamp starts a match. The configured rounds must account for every board cell.
inline const char *startError(const Game &g, const ControllerCore &core) {
  if (!validRoster(core)) return "roster";
  if (!enoughPlayers(core)) return "active";
  unsigned auctions = 0;
  for (const auto &c : g.cats) if (c.kind == Auction) ++auctions;
  if (auctions > 1) return "auction-count";
  const unsigned per = g.rules.perRound;
  if (!per || (auctions && (g.rules.auctionRound < 2 ||
      boardCells(g) != unsigned(g.rules.auctionRound - 1) * per))) return "round-layout";
  if (hasIntermission(g) && boardCells(g,1) != unsigned(g.rules.breakAfter) * per) return "block-layout";
  return "";
}
inline uint32_t timerLeft(const Game &g, uint32_t now) {
  if (!g.timerAt || !g.timerMs) return 0;
  const uint32_t age = ControllerCore::elapsed(now, g.timerAt);
  return g.timerMs > age ? g.timerMs - age : 0;
}
inline bool timerRunning(const Game &g, uint32_t now) { return g.timerAt && timerLeft(g, now) > 0; }
inline bool shopOpen(const Game &g) {
  if (g.stage != Board && g.stage != Break) return false;
  const unsigned per = g.rules.perRound ? g.rules.perRound : 1;
  return g.played && (g.played == unsigned(g.rules.shopA) * per || g.played == unsigned(g.rules.shopB) * per);
}
inline bool cardsAllowed(const Game &g) { return !auctionTime(g) && (!hasAuction(g) || round(g) < g.rules.auctionRound); }
inline bool pastorAllowed(const Game &g, unsigned t) {
  return teamOk(g, t) && round(g) <= g.rules.pastorLastRound && !auctionTime(g) &&
         (!g.team[t].pastorUsed || (g.pastorMask >> t) & 1u);
}
inline uint32_t rosterId(const ControllerCore &core) {
  uint32_t hash = 2166136261u;
  for (unsigned team = 0; team < core.teamCount; ++team) {
    const char *name = core.teamNames[team];
    for (size_t i = 0; i < sizeof(core.teamNames[team]) && name[i]; ++i) { hash ^= uint8_t(name[i]); hash *= 16777619u; }
    hash ^= 0xff; hash *= 16777619u;
  }
  return hash ^ core.teamCount;
}

inline void category(Category &c, const char *name, Kind kind, uint8_t block, uint16_t a, uint16_t b, uint16_t d, uint16_t e) {
  memset(c.name, 0, sizeof c.name);
  strncpy(c.name, name, sizeof c.name - 1);
  c.kind = kind; c.block = block; c.value[0] = a; c.value[1] = b; c.value[2] = d; c.value[3] = e;
}
// Categories of Bible Arena 2026 (stream): block 1 = rounds 1..5, block 2 = rounds 6..9, round 10 = auction.
inline void defaults(Game &g) {
  g = Game();
  category(g.cats[0], "Хто я", Ladder, 1, 400, 400, 400, 400);
  category(g.cats[1], "Біблійний пазл", Buzz, 1, 100, 200, 300, 400);
  category(g.cats[2], "Чорний ящик", Buzz, 1, 100, 200, 300, 400);
  category(g.cats[3], "Числа", Closest, 1, 100, 200, 300, 400);
  category(g.cats[4], "Хто це сказав", Buzz, 1, 100, 200, 300, 400);
  category(g.cats[5], "Машина часу", Sequence, 2, 400, 400, 400, 400);
  category(g.cats[6], "Зашифрований кадр", Buzz, 2, 100, 200, 300, 400);
  category(g.cats[7], "Biblegram", Buzz, 2, 100, 200, 300, 400);
  category(g.cats[8], "Майстершеф", Buzz, 2, 100, 200, 300, 400);
  category(g.cats[9], "Аукціон", Auction, 3, 0, 0, 0, 0);
}

inline void touch(Game &g) { if (++g.rev == 0) g.rev = 1; }
inline void announce(Game &g, Event kind, unsigned team, unsigned target = 255, unsigned card = 0) {
  g.eventKind = kind; g.eventTeam = uint8_t(team + 1); g.eventTarget = uint8_t(target < MaxTeams ? target + 1 : 0);
  g.eventCard = uint8_t(card); ++g.eventSeq;
}

// ---------------------------------------------------------------- core glue
inline void saveClassic(Game &g, const ControllerCore &core) {
  Classic &c = g.classic;
  c.saved = 1; c.points = core.points; c.penalty = core.wrongPenalty; c.wait = core.waitSeconds;
  c.attempts = core.attemptLimit; c.wrongMode = core.wrongMode; c.fsPenalty = core.falseStartPenalty;
  c.useQueue = core.useQueue; c.autoAdvance = core.autoAdvance; c.fsBlock = core.falseStartBlock;
  c.fsPoint = core.falseStartPoint; c.answer = core.answerSeconds; c.maxQuestions = core.maxQuestions;
  c.target = core.targetScore;
}
// Writes the classic rules into a core (live core on exit, or a settings copy
// while the tournament runs, so the tournament never replaces saved settings).
inline void classicRules(const Game &g, ControllerCore &core) {
  const Classic &c = g.classic;
  if (!c.saved) return;
  core.points = c.points; core.wrongPenalty = c.penalty; core.waitSeconds = c.wait;
  core.attemptLimit = c.attempts; core.wrongMode = c.wrongMode; core.falseStartPenalty = c.fsPenalty;
  core.useQueue = c.useQueue; core.autoAdvance = c.autoAdvance; core.falseStartBlock = c.fsBlock;
  core.falseStartPoint = c.fsPoint; core.answerSeconds = c.answer; core.maxQuestions = c.maxQuestions;
  core.targetScore = c.target;
}
// Buzzer rules of the tournament. Points are 0 in the core: the lamp module
// awards the question value (100..400 does not fit the classic 1-byte points).
inline void arenaRules(const Game &g, ControllerCore &core) {
  core.points = 0; core.wrongPenalty = 0; core.wrongMode = 0; core.useQueue = true;
  core.autoAdvance = false; core.maxQuestions = 0; core.targetScore = 0;
  core.falseStartBlock = true; core.falseStartPoint = false;
  (void)g;
}
// Between questions the buttons must not start anything: every team is held
// out of the core (a press is ignored, no false start is recorded).
inline bool parked(const Game &g, const ControllerCore &core) {
  const uint32_t all = allMask(core.teamCount);
  return core.live.phase == 0 && (core.falseStartBlockedMask & all) == all && core.question == g.played + 1;
}
inline void park(Game &g, ControllerCore &core, uint32_t now) {
  arenaRules(g, core);
  core.question = uint16_t(g.played + 1);
  core.reading(false, now, true);
  core.falseStartBlockedMask = allMask(core.teamCount);
  core.refreshMask();
  core.cueActive = false;
}
inline void prepareBuzz(Game &g, ControllerCore &core, uint32_t now) {
  arenaRules(g, core);
  core.attemptLimit = 1;
  core.waitSeconds = g.rules.pressSeconds;
  core.answerSeconds = g.rules.answerSeconds;
  core.question = uint16_t(g.played + 1);
  core.reading(false, now, true);
  core.falseStartBlockedMask = g.blockedMask & allMask(core.teamCount);
  core.refreshMask();
  core.cueActive = false;
  g.round2 = 0;
}

inline int64_t awardValue(const Game &g, unsigned t, int32_t base) {
  return ((g.doubleMask >> t) & 1u) ? int64_t(base) * 2 : base;
}
inline bool canAward(const Game &g, const ControllerCore &core, unsigned t, int32_t base) {
  if (!playing(g, core, t)) return false;
  const int64_t value = awardValue(g, t, base);
  return core.canChangeScore(t, value) &&
         int64_t(g.team[t].award) + value >= ControllerCore::ScoreMin &&
         int64_t(g.team[t].award) + value <= ControllerCore::ScoreMax;
}
inline bool award(Game &g, ControllerCore &core, unsigned t, int32_t base) {
  if (!canAward(g, core, t, base)) return false;
  // A configured zero-point answer still has a winner; it simply adds no
  // score entry. Written judging must not turn that winner into "no answer".
  if (!base) { g.awardMask |= 1u << t; return true; }
  const int32_t value = int32_t(awardValue(g, t, base));
  if (!core.changeScore(t, value, value > 0 ? ScoreJournal::Correct : ScoreJournal::Wrong)) return false;
  g.awardMask |= 1u << t;
  g.team[t].award = int32_t(int64_t(g.team[t].award) + value);
  return true;
}
inline unsigned nextTeam(const Game &g, const ControllerCore &core, unsigned from) {
  for (unsigned i = 1; i <= g.teams; ++i) {
    const unsigned t = (from + i) % g.teams;
    if (core.activeMask & (1u << t)) return t;
  }
  return from;
}
// The question is over: count it, release Holy Guard blocks, next chooser.
inline void close(Game &g, ControllerCore &core, uint32_t now, uint8_t result) {
  if (g.stage == Writing || g.stage == Bidding || g.stage == Stakes) {
    if (g.aq < Cells) {
      for (int c = 0; c < int(Categories); ++c) if (g.cats[c].kind == Auction) { setUsed(g, cellIndex(c, g.aq), true); break; }
      ++g.aq;
    }
  } else {
    for (unsigned t = 0; t < g.teams; ++t) if (((g.blockedMask >> t) & 1u) && g.team[t].guard) --g.team[t].guard;
    g.chooser = uint8_t(nextTeam(g, core, g.picker));
  }
  ++g.played;
  g.result = result;
  g.stage = Done;
  g.timerAt = g.timerMs = 0; g.timerKind = 0;
  g.doubleMask = g.pastorMask = 0;
  g.round2 = 0;
  park(g, core, now);
}

// Follows ControllerCore after any controller acted (browser, Android, the
// physical host button, timers). Returns true when the tournament changed.
// Undoing the price of a card just bought must also return the card. Every
// controller (console, phone, UDP) undoes in the shared journal, so look there.
inline bool returnCard(Game &g, const ControllerCore &core) {
  const auto &j = core.scoreJournal;
  if (g.eventKind != Bought || j.count < 2) return false;
  const auto &undo = j.entries[j.count - 1], &price = j.entries[j.count - 2];
  if (undo.reason != ScoreJournal::Compensation || undo.target != price.id ||
      price.reason != ScoreJournal::Wrong || price.delta != -int32_t(g.rules.cardPrice) ||
      price.team + 1 != g.eventTeam || price.team >= MaxTeams || !g.deckPos) return false;
  Team &team = g.team[price.team];
  uint8_t &held = team.hand[g.deck[g.deckPos - 1]];
  if (!held || !team.bought) return false;
  --held; --team.bought; --g.deckPos;
  announce(g, Adjusted, price.team);
  return true;
}
inline bool sync(Game &g, ControllerCore &core, uint32_t now) {
  if (g.stage == Off || core.lamp.mode) return false;
  bool changed = returnCard(g, core);
  if (core.teamCount != g.teams) {
    if (g.stage != Setup || !validRoster(core)) return false;
    const unsigned n = core.teamCount;
    for (unsigned t = g.teams; t < n; ++t) g.team[t] = Team();
    g.teams = uint8_t(n);
    if (g.chooser >= g.teams) g.chooser = 0;
    changed = true;
  }
  if (g.stage == Final) {
    if (core.live.phase != 7) { core.finishGame(now); }
    return changed;
  }
  if (g.stage != Live) {
    if (!parked(g, core)) park(g, core, now);
    return changed;
  }
  // ---- buzzer question
  arenaRules(g, core);
  const uint32_t all = allMask(core.teamCount);
  if (core.question != g.played + 1) {
    // The classic Skip command advances its own question immediately. Consume
    // that completed skip once instead of reopening the selected Arena cell.
    if (core.question == g.played + 2 && core.cueActive && core.cueScene == 9) {
      close(g, core, now, 2);
      return true;
    }
    prepareBuzz(g, core, now); return true;
  }
  if (core.live.phase == 7) { // a classic "finish" from an old client ends only this question
    close(g, core, now, 2);
    return true;
  }
  if ((core.live.phase == 0 || core.live.phase == 2) && (core.falseStartBlockedMask & g.blockedMask & all) != (g.blockedMask & all)) {
    core.falseStartBlockedMask |= g.blockedMask & all;
    core.refreshMask();
  }
  // Editing the future press limit during reading applies to the next Open.
  // An already open countdown (including an explicit +15s) keeps its limit.
  if (core.live.phase == 0) core.waitSeconds = g.rules.pressSeconds;
  // A wrong verdict can transfer directly to the next queued team without
  // leaving Answer. The mentor countdown belongs to its requesting team.
  const bool answering = core.live.phase == 3 || core.live.phase == 6;
  const bool mentorEnded = g.pastorTeam && (!answering || g.pastorTeam != core.live.team);
  if (mentorEnded) {
    g.pastorTeam = 0;
    g.pastorAt = 0;
    changed = true;
  }
  if (!answering || mentorEnded) core.answerSeconds = g.rules.answerSeconds;
  if (core.live.phase != 4 || g.result) return changed;
  const uint8_t scene = core.live.scene;
  const unsigned team = core.live.team;
  if (scene == 3 && team && team <= g.teams) {
    if (!award(g, core, team - 1, cellValue(g))) return changed;
    close(g, core, now, 1);
    return true;
  }
  if (scene == 4 && g.rules.secondRound && !g.round2) {
    // Everybody answered wrong: one more attempt for every team that may play.
    g.round2 = 1;
    core.attemptLimit = 2;
    core.live.phase = 0; core.live.scene = 0;
    core.setTeam(-1); core.clearQueue();
    core.inputBoundary(now);
    core.refreshMask();
    core.cueActive = false;
    ++core.generation;
    if (core.live.mask) return true;
  }
  // Nobody scored. A hint ladder waits for the next hint (result 4); others are over.
  if (g.cats[g.cat].kind == Ladder && g.level + 1u < ladderLevels(g)) {
    g.result = 4;
    return true;
  }
  close(g, core, now, 2);
  return true;
}

// ---------------------------------------------------------------- commands
struct Args {
  int32_t team = -1, target = -1, cat = -1, cell = -1, card = -1, value = 0, state = -1, count = 0;
  bool hasValue = false, hasState = false;
  const char *name = nullptr; size_t nameLength = 0;
  int32_t kind = -1, blockNo = -1, v[Cells] = {-1, -1, -1, -1}, color = -1;
  // rules
  int32_t rule[24];
  Args() { for (auto &r : rule) r = -1; }
};
enum class Op : uint8_t {
  Enter, Exit, Start, Restart, TeamCount, TeamName, CategorySet, RulesSet, Defaults,
  Chooser, Pick, Cancel, Hint, Close, Pastor, Extend, Buy, Use, WriteStart, WriteEntry, WriteJudge,
  Stake, BiddingStart, Bid, Sold, AuctionJudge, NoBid, Next, Hide, Reveal, Adjust, None
};
inline Op parseOp(const char *s) {
  static const char *names[] = {"a_enter", "a_exit", "a_start", "a_restart", "a_teams", "a_team", "a_cat", "a_rules",
                                "a_defaults", "a_chooser", "a_pick", "a_cancel", "a_hint", "a_close", "a_pastor",
                                "a_extend", "a_buy", "a_use", "a_wstart", "a_wentry", "a_wjudge", "a_stake",
                                "a_bidding", "a_bid", "a_sold", "a_ajudge", "a_nobid", "a_next", "a_hide",
                                "a_reveal", "a_adjust"};
  for (unsigned i = 0; i < sizeof(names) / sizeof(names[0]); ++i) if (!strcmp(s, names[i])) return Op(i);
  return Op::None;
}
// Rule keys in Args::rule, in this order.
static const char *const RuleKeys[] = {"perRound", "breakAfter", "auctionRound", "pastorLastRound", "shopA", "shopB",
                                       "cardsPerTeam", "cardPrice", "deckGuard", "deckDouble", "deckPastor",
                                       "pressSeconds", "answerSeconds", "pastorSeconds", "writeSeconds",
                                       "auctionSeconds", "breakMinutes", "guardQuestions", "secondRound",
                                       "stakeStep", "hideLastAuction"};
constexpr unsigned RuleCount = sizeof(RuleKeys) / sizeof(RuleKeys[0]);

inline bool stableCore(const ControllerCore &core) {
  return !core.lamp.mode && (core.live.phase == 0 || core.live.phase == 4 || core.live.phase == 7);
}
inline void shuffle(Game &g, uint32_t (*random)()) {
  g.deckSize = 0; g.deckPos = 0;
  for (uint8_t c = 1; c < CardCount; ++c)
    for (uint8_t k = 0; k < g.rules.deck[c] && g.deckSize < DeckMax; ++k) g.deck[g.deckSize++] = c;
  for (int i = int(g.deckSize) - 1; i > 0; --i) {
    const int j = int(random() % uint32_t(i + 1));
    const uint8_t t = g.deck[i]; g.deck[i] = g.deck[j]; g.deck[j] = t;
  }
}
inline bool setRule(Rules &r, unsigned key, int32_t v) {
  auto in = [](int32_t x, int32_t lo, int32_t hi) { return x >= lo && x <= hi; };
  switch (key) {
    case 0: if (!in(v, 1, 12)) return false; r.perRound = uint8_t(v); return true;
    case 1: if (!in(v, 1, 20)) return false; r.breakAfter = uint8_t(v); return true;
    case 2: if (!in(v, 2, 20)) return false; r.auctionRound = uint8_t(v); return true;
    case 3: if (!in(v, 0, 20)) return false; r.pastorLastRound = uint8_t(v); return true;
    case 4: if (!in(v, 0, 20)) return false; r.shopA = uint8_t(v); return true;
    case 5: if (!in(v, 0, 20)) return false; r.shopB = uint8_t(v); return true;
    case 6: if (!in(v, 0, 8)) return false; r.cardsPerTeam = uint8_t(v); return true;
    case 7: if (!in(v, 0, 5000) || v % 50) return false; r.cardPrice = uint16_t(v); return true;
    case 8: case 9: case 10: if (!in(v, 0, 8)) return false; r.deck[key - 7] = uint8_t(v); return true;
    case 11: if (!in(v, 5, 120)) return false; r.pressSeconds = uint8_t(v); return true;
    case 12: if (!in(v, 3, 120)) return false; r.answerSeconds = uint8_t(v); return true;
    case 13: if (!in(v, 5, 120)) return false; r.pastorSeconds = uint8_t(v); return true;
    case 14: if (!in(v, 5, 180)) return false; r.writeSeconds = uint8_t(v); return true;
    case 15: if (!in(v, 5, 180)) return false; r.auctionSeconds = uint8_t(v); return true;
    case 16: if (!in(v, 1, 60)) return false; r.breakMinutes = uint8_t(v); return true;
    case 17: if (!in(v, 1, 5)) return false; r.guardQuestions = uint8_t(v); return true;
    case 18: if (!in(v, 0, 1)) return false; r.secondRound = uint8_t(v); return true;
    case 19: if (v != 10 && v != 50 && v != 100) return false; r.stakeStep = uint8_t(v); return true;
    case 20: if (!in(v, 0, 1)) return false; r.hideLastAuction = uint8_t(v); return true;
  }
  return false;
}
inline bool validUtf8(const char *s, size_t n) { return ControllerCore::validName(s, n); }

// Result of one command: Accepted, Stale (revision), Invalid.
enum class Res : uint8_t { Accepted, Stale, Invalid };

// Executes one tournament command. Caller has already handled idempotency.
inline Res command(Game &g, ControllerCore &core, Op op, const Args &a, uint32_t now, uint32_t (*random)()) {
  const unsigned t = a.team >= 0 ? unsigned(a.team) : 255u;
  const bool coreStable = stableCore(core);
  switch (op) {
    case Op::Enter: {
      if (g.stage != Off || !coreStable || !validRoster(core)) return Res::Invalid;
      // Categories and rules of the previous tournament are kept as a template.
      Game fresh;
      if (g.magic == Magic && g.cats[0].name[0]) { fresh.rules = g.rules; memcpy(fresh.cats, g.cats, sizeof fresh.cats); }
      else defaults(fresh);
      // Revisions fence all operator views and identify durable Arena state.
      // A new template must not reuse an earlier Setup revision in this boot.
      fresh.rev = g.rev;
      g = fresh;
      saveClassic(g, core);
      g.teams = core.teamCount;
      g.stage = Setup;
      park(g, core, now);
      return Res::Accepted;
    }
    case Op::Exit: {
      if (g.stage == Off) return Res::Invalid;
      if (g.stage == Live && !coreStable) return Res::Invalid;
      classicRules(g, core);
      g.stage = Off; g.cat = g.cell = -1;
      core.question = 1;
      core.reading(false, now, true);
      core.dirty = true; // classic settings are back; persist them as they were
      return Res::Accepted;
    }
    case Op::Defaults: {
      if (g.stage != Setup) return Res::Invalid;
      const Classic keep = g.classic; const uint8_t teams = g.teams;
      const uint32_t revision = g.rev;
      defaults(g); g.rev = revision; g.classic = keep; g.teams = teams; g.stage = Setup;
      return Res::Accepted;
    }
    case Op::TeamCount: {
      if (g.stage != Setup || a.count < 2 || a.count > int32_t(MaxTeams)) return Res::Invalid;
      if (!core.resizeTeams(unsigned(a.count))) return Res::Invalid;
      for (unsigned i = 0; i < unsigned(a.count); ++i) core.activeMask |= 1u << i;
      core.refreshMask();
      g.teams = uint8_t(a.count);
      park(g, core, now);
      return Res::Accepted;
    }
    case Op::TeamName: {
      if (g.stage != Setup || !teamOk(g, t)) return Res::Invalid;
      if (a.hasState && (a.state < 0 || a.state > 1 ||
          (!a.state && !(core.activeMask & ~(1u << t))))) return Res::Invalid;
      if (a.name) {
        if (!a.nameLength || a.nameLength > 96 || !validUtf8(a.name, a.nameLength)) return Res::Invalid;
        memset(core.teamNames[t], 0, sizeof core.teamNames[t]);
        memcpy(core.teamNames[t], a.name, a.nameLength);
      }
      if (a.color >= 0) core.colors[t] = uint32_t(a.color) & 0xffffff;
      if (a.hasState) {
        core.activeMask = a.state ? core.activeMask | (1u << t) : core.activeMask & ~(1u << t);
        core.refreshMask();
      }
      core.dirty = true; ++core.generation;
      return Res::Accepted;
    }
    case Op::CategorySet: {
      if (g.stage != Setup || a.cat < 0 || a.cat >= int32_t(Categories)) return Res::Invalid;
      Category c = g.cats[a.cat];
      if (a.name) {
        if (!a.nameLength || a.nameLength >= NameBytes || !validUtf8(a.name, a.nameLength)) return Res::Invalid;
        memset(c.name, 0, sizeof c.name); memcpy(c.name, a.name, a.nameLength);
      }
      if (a.kind >= 0) { if (a.kind >= KindCount) return Res::Invalid; c.kind = uint8_t(a.kind); }
      if (a.blockNo >= 0) { if (a.blockNo < 1 || a.blockNo > 3) return Res::Invalid; c.block = uint8_t(a.blockNo); }
      for (unsigned k = 0; k < Cells; ++k) if (a.v[k] >= 0) {
        if (a.v[k] > 2000 || a.v[k] % 10) return Res::Invalid;
        c.value[k] = uint16_t(a.v[k]);
      }
      if ((c.kind == Auction) != (c.block == 3)) return Res::Invalid;
      g.cats[a.cat] = c;
      return Res::Accepted;
    }
    case Op::RulesSet: {
      if (g.stage == Off) return Res::Invalid;
      Rules r = g.rules; bool any = false;
      for (unsigned k = 0; k < RuleCount; ++k) if (a.rule[k] >= 0) {
        // Timers may be tuned during the game; the structure only in preparation.
        const bool timing = k >= 11 && k <= 16;
        if (g.stage != Setup && !timing) return Res::Invalid;
        if (!setRule(r, k, a.rule[k])) return Res::Invalid;
        any = true;
      }
      if (!any || (hasAuction(g) && r.breakAfter >= r.auctionRound)) return Res::Invalid;
      g.rules = r;
      return Res::Accepted;
    }
    case Op::Start: {
      if (g.stage != Setup || !coreStable || *startError(g,core)) return Res::Invalid;
      g.teams = core.teamCount;
      for (auto &x : g.team) x = Team();
      g.used0 = g.used1 = 0; g.played = 0; g.aq = 0; g.breakDone = 0; g.result = 0;
      g.hidden = g.revealed = 0; g.blockedMask = g.doubleMask = g.pastorMask = g.awardMask = 0;
      g.cat = g.cell = -1; g.eventKind = 0;
      g.chooser = uint8_t(nextTeam(g, core, g.teams - 1));
      shuffle(g, random);
      core.newGame(now, true);
      g.stage = Board;
      park(g, core, now);
      return Res::Accepted;
    }
    case Op::Restart: {
      if (g.stage != Final) return Res::Invalid;
      g.stage = Setup; g.cat = g.cell = -1;
      core.newGame(now, true);
      park(g, core, now);
      return Res::Accepted;
    }
    case Op::Chooser:
      if (g.stage != Board || !playing(g, core, t)) return Res::Invalid;
      g.chooser = uint8_t(t);
      return Res::Accepted;
    case Op::Pick: {
      if (g.stage != Board || a.cat < 0 || a.cat >= int32_t(Categories) || a.cell < 0 || a.cell >= int32_t(Cells))
        return Res::Invalid;
      const Category &c = g.cats[a.cat];
      if (c.kind == Auction || auctionTime(g) || used(g, cellIndex(a.cat, a.cell))) return Res::Invalid;
      const unsigned b = block(g);
      if (c.block != b && remaining(g, int(b))) return Res::Invalid;
      g.cat = int8_t(a.cat); g.cell = int8_t(a.cell); g.level = 0; g.result = 0; g.awardMask = 0;
      g.picker = g.chooser; g.answerSet = 0; g.answer = 0; g.timerAt = g.timerMs = 0; g.timerKind = 0;
      g.pastorTeam = 0;
      for (auto &x : g.team) { x.entry = None; x.value = 0; x.award = 0; }
      g.blockedMask = allMask(g.teams) & ~core.activeMask;
      for (unsigned i = 0; i < g.teams; ++i) if (g.team[i].guard) g.blockedMask |= 1u << i;
      setUsed(g, cellIndex(a.cat, a.cell), true);
      if (c.kind == Buzz || c.kind == Ladder) { g.stage = Live; prepareBuzz(g, core, now); }
      else { g.stage = Written; park(g, core, now); }
      return Res::Accepted;
    }
    case Op::Cancel: {
      // Wrong cell chosen: back to the board while nothing happened yet.
      const bool untouched = (g.stage == Live && core.live.phase == 0 && !g.round2 && !g.level && !core.falseStartSeenMask) ||
                             (g.stage == Written && !g.timerAt && !g.answerSet);
      if (!untouched) return Res::Invalid;
      for (unsigned i = 0; i < g.teams; ++i) if (g.team[i].entry) return Res::Invalid;
      setUsed(g, cellIndex(g.cat, g.cell), false);
      g.stage = Board; g.cat = g.cell = -1;
      park(g, core, now);
      return Res::Accepted;
    }
    case Op::Hint: {
      if (g.stage != Live || g.cats[g.cat].kind != Ladder || g.level + 1u >= ladderLevels(g)) return Res::Invalid;
      if (core.live.phase != 0 && core.live.phase != 2 && core.live.phase != 4) return Res::Invalid;
      if (core.live.phase == 4 && core.live.scene == 3) return Res::Invalid;
      ++g.level; g.result = 0;
      prepareBuzz(g, core, now);
      return Res::Accepted;
    }
    case Op::Close: {
      // Nobody scored: close a buzzer question (also between ladder hints).
      if (g.stage != Live || (core.live.phase != 0 && core.live.phase != 2 && core.live.phase != 4)) return Res::Invalid;
      if (core.live.phase == 4 && core.live.scene == 3) return Res::Invalid;
      close(g, core, now, 2);
      return Res::Accepted;
    }
    case Op::Pastor: {
      if (!playing(g, core, t) || !pastorAllowed(g, t) || (g.blockedMask >> t) & 1u) return Res::Invalid;
      if (g.stage == Live) {
        if ((core.live.phase != 3 && core.live.phase != 6) || core.live.team != t + 1) return Res::Invalid;
        core.answerSeconds = g.rules.pastorSeconds;
        core.wonAt = now;
        core.live.phase = 3; core.live.scene = 2;
        ++core.generation;
      } else if (g.stage == Written) {
        if (g.answerSet) return Res::Invalid;
      } else return Res::Invalid;
      if ((g.pastorMask >> t) & 1u) g.pastorMask &= ~(1u << t);
      else g.team[t].pastorUsed = 1;
      g.pastorTeam = uint8_t(t + 1); g.pastorAt = now;
      announce(g, PastorHelp, t);
      return Res::Accepted;
    }
    case Op::Extend: {
      if (g.stage == Live && core.live.phase == 2) {
        if (core.waitSeconds > 200) return Res::Invalid;
        core.waitSeconds = uint8_t(core.waitSeconds + 15);
        ++core.generation;
        return Res::Accepted;
      }
      if ((g.stage == Written || g.stage == Writing || g.stage == Break) && g.timerAt) {
        const uint32_t more = g.stage == Break ? 60000u : 15000u;
        if (timerRunning(g, now)) g.timerMs += more;
        else { g.timerAt = now ? now : 1; g.timerMs = more; } // expired: the time starts now
        return Res::Accepted;
      }
      return Res::Invalid;
    }
    case Op::Buy: {
      if (!shopOpen(g) || !playing(g, core, t) || g.team[t].bought >= g.rules.cardsPerTeam) return Res::Invalid;
      if (g.deckPos >= g.deckSize || core.scores[t] < int(g.rules.cardPrice)) return Res::Invalid;
      const uint8_t card = g.deck[g.deckPos];
      if (!core.changeScore(t, -int(g.rules.cardPrice), ScoreJournal::Wrong)) return Res::Invalid;
      ++g.deckPos;
      ++g.team[t].hand[card]; ++g.team[t].bought;
      announce(g, Bought, t);
      return Res::Accepted;
    }
    case Op::Use: {
      if (!cardsAllowed(g) || !playing(g, core, t) || a.card <= NoCard || a.card >= CardCount) return Res::Invalid;
      const uint8_t card = uint8_t(a.card);
      if (!g.team[t].hand[card]) return Res::Invalid;
      // Announced before the question: on the board, or before "Час" / the writing timer.
      const bool before = g.stage == Board || (g.stage == Live && core.live.phase == 0 && !g.round2) ||
                          (g.stage == Written && !g.timerAt && !g.answerSet);
      if (!before) return Res::Invalid;
      if (card == Guard) {
        if (a.target < 0 || unsigned(a.target) == t || !playing(g, core, unsigned(a.target))) return Res::Invalid;
        const unsigned v = unsigned(a.target);
        if (g.team[v].guard >= g.rules.guardQuestions) return Res::Invalid;
        g.team[v].guard = g.rules.guardQuestions;
        if (g.stage == Live || g.stage == Written) {
          g.blockedMask |= 1u << v;
          if (g.stage == Live) { core.falseStartBlockedMask |= 1u << v; core.refreshMask(); }
          g.team[v].entry = None;
        }
        announce(g, Used, t, v, card);
      } else if (card == Double) {
        if (g.doubleMask & (1u << t)) return Res::Invalid;
        g.doubleMask |= 1u << t; announce(g, Used, t, 255, card);
      } else {
        if (g.pastorMask & (1u << t)) return Res::Invalid;
        g.pastorMask |= 1u << t; announce(g, Used, t, 255, card);
      }
      --g.team[t].hand[card];
      return Res::Accepted;
    }
    case Op::WriteStart: {
      if (g.stage == Written && !g.timerAt && !g.answerSet) {
        g.timerAt = now ? now : 1; g.timerMs = g.rules.writeSeconds * 1000u; g.timerKind = 1;
        return Res::Accepted;
      }
      if (g.stage == Break && !g.timerAt) {
        g.timerAt = now ? now : 1; g.timerMs = g.rules.breakMinutes * 60000u; g.timerKind = 3;
        return Res::Accepted;
      }
      return Res::Invalid;
    }
    case Op::WriteEntry: {
      if (g.stage != Written || g.answerSet || !playing(g, core, t) || !a.hasState || a.state < None || a.state > Wrong) return Res::Invalid;
      if ((g.blockedMask >> t) & 1u) return Res::Invalid;
      const Kind kind = Kind(g.cats[g.cat].kind);
      if (kind == Closest && (a.state == Right || a.state == Wrong)) return Res::Invalid;
      if (kind == Sequence && a.state == Value) return Res::Invalid;
      if (a.state == Value && !a.hasValue) return Res::Invalid;
      g.team[t].entry = uint8_t(a.state);
      g.team[t].value = a.state == Value ? a.value : 0;
      return Res::Accepted;
    }
    case Op::WriteJudge: {
      if (g.stage != Written || timerRunning(g, now)) return Res::Invalid;
      const Kind kind = Kind(g.cats[g.cat].kind);
      const int base = cellValue(g);
      if (kind == Closest) {
        if (!a.hasValue) return Res::Invalid;
        int64_t best = -1;
        for (unsigned i = 0; i < g.teams; ++i) if (g.team[i].entry == Value && !((g.blockedMask >> i) & 1u)) {
          int64_t d = int64_t(g.team[i].value) - a.value; if (d < 0) d = -d;
          if (best < 0 || d < best) best = d;
        }
        // Validate all winners before mutating any score or sealing the answer.
        for (unsigned i = 0; i < g.teams; ++i) if (best >= 0 && g.team[i].entry == Value && !((g.blockedMask >> i) & 1u)) {
          int64_t d = int64_t(g.team[i].value) - a.value; if (d < 0) d = -d;
          if (d == best && !canAward(g, core, i, base)) return Res::Invalid;
        }
        g.answer = a.value; g.answerSet = 1;
        // Closest wins; every team at the same distance scores (stream: ties all score).
        for (unsigned i = 0; i < g.teams; ++i) if (best >= 0 && g.team[i].entry == Value && !((g.blockedMask >> i) & 1u)) {
          int64_t d = int64_t(g.team[i].value) - a.value; if (d < 0) d = -d;
          if (d == best) award(g, core, i, base);
        }
      } else {
        for (unsigned i = 0; i < g.teams; ++i)
          if (g.team[i].entry == Right && !((g.blockedMask >> i) & 1u) && !canAward(g, core, i, base)) return Res::Invalid;
        g.answerSet = 1;
        for (unsigned i = 0; i < g.teams; ++i)
          if (g.team[i].entry == Right && !((g.blockedMask >> i) & 1u)) award(g, core, i, base);
      }
      close(g, core, now, g.awardMask ? 1 : 2);
      return Res::Accepted;
    }
    case Op::Stake: {
      if (g.stage != Stakes || !playing(g, core, t) || !a.hasValue) return Res::Invalid;
      const int32_t score = core.scores[t], v = a.value;
      const int32_t most = score > 0 ? score : 0;
      if (v < 0 || v > most || !g.rules.stakeStep || (v % g.rules.stakeStep && v != most) ||
          !core.canChangeScore(t, v)) return Res::Invalid;
      g.team[t].stake = v; g.team[t].stakeSet = 1;
      return Res::Accepted;
    }
    case Op::BiddingStart:
      if (g.stage != Stakes) return Res::Invalid;
      for (unsigned i = 0; i < g.teams; ++i) if (!g.team[i].stakeSet) { g.team[i].stake = 0; g.team[i].stakeSet = 1; }
      g.stage = Bidding; g.bidTeam = 0; g.bidCount = 0;
      return Res::Accepted;
    case Op::Bid:
      if (g.stage != Bidding || !teamOk(g, t) || a.count < 1 || a.count > 99 || a.count <= g.bidCount) return Res::Invalid;
      if (!(core.activeMask & (1u << t))) return Res::Invalid;
      g.bidTeam = uint8_t(t + 1); g.bidCount = uint8_t(a.count);
      return Res::Accepted;
    case Op::Sold:
      if (g.stage != Bidding || !g.bidTeam) return Res::Invalid;
      g.stage = Writing; g.timerAt = now ? now : 1; g.timerMs = g.rules.auctionSeconds * 1000u; g.timerKind = 2;
      return Res::Accepted;
    case Op::AuctionJudge: {
      if (g.stage != Writing || !a.hasState || (a.state != Right && a.state != Wrong)) return Res::Invalid;
      const unsigned w = g.bidTeam - 1u;
      if (!playing(g, core, w)) return Res::Invalid;
      const int32_t stake = g.team[w].stake;
      const int64_t delta = a.state == Right ? int64_t(stake) : -int64_t(stake);
      if (!core.canChangeScore(w, delta)) return Res::Invalid;
      g.awardMask = 0;
      for (auto &x : g.team) x.award = 0;
      if (stake) {
        // The stake is doubled (won) or burns (lost); teams that did not play keep their points.
        core.changeScore(w, delta, delta > 0 ? ScoreJournal::Correct : ScoreJournal::Wrong);
        g.team[w].award = int32_t(delta);
      }
      g.awardMask = 1u << w;
      close(g, core, now, a.state == Right ? 1 : 3);
      return Res::Accepted;
    }
    case Op::NoBid:
      if (g.stage != Bidding && g.stage != Stakes) return Res::Invalid;
      g.awardMask = 0; for (auto &x : g.team) x.award = 0;
      close(g, core, now, 2);
      return Res::Accepted;
    case Op::Next: {
      if (g.stage == Done) {
        g.cat = g.cell = -1; g.pastorTeam = 0;
        const unsigned per = g.rules.perRound ? g.rules.perRound : 1;
        if (!hasAuction(g) && !remaining(g, 0)) { g.stage = Reveal; return Res::Accepted; }
        if (g.aq >= Cells) { g.stage = Reveal; return Res::Accepted; }
        if (hasIntermission(g) && !g.breakDone && g.played == unsigned(g.rules.breakAfter) * per && !auctionTime(g)) {
          g.stage = Break; g.breakDone = 1; g.timerAt = 0; g.timerMs = 0; return Res::Accepted;
        }
      } else if (g.stage != Break) return Res::Invalid;
      g.timerAt = g.timerMs = 0; g.timerKind = 0;
      if (auctionTime(g)) {
        if (g.aq >= Cells) { g.stage = Reveal; return Res::Accepted; }
        g.stage = Stakes; g.bidTeam = g.bidCount = 0;
        for (auto &x : g.team) { x.stake = 0; x.stakeSet = 0; x.award = 0; x.guard = 0; x.entry = None; }
        g.blockedMask = 0; g.awardMask = 0; g.result = 0;
        if (g.rules.hideLastAuction && g.aq + 1u == Cells) g.hidden = 1;
      } else {
        g.stage = Board; g.awardMask = 0; g.result = 0;
      }
      return Res::Accepted;
    }
    case Op::Hide:
      if (!a.hasState || a.state < 0 || a.state > 1 || g.stage == Final) return Res::Invalid;
      g.hidden = uint8_t(a.state);
      return Res::Accepted;
    case Op::Reveal:
      if (g.stage != Reveal && !(g.stage == Done && g.aq >= Cells)) return Res::Invalid;
      g.stage = Final; g.hidden = 0; g.revealed = 1;
      core.finishGame(now);
      return Res::Accepted;
    case Op::Adjust: {
      if (g.stage == Off || g.stage == Setup || !teamOk(g, t) || !a.hasValue || !a.value)
        return Res::Invalid;
      if (!core.changeScore(t, a.value, a.value > 0 ? ScoreJournal::Correct : ScoreJournal::Wrong)) return Res::Invalid;
      if (g.stage == Final) core.setResultTeam();
      announce(g, Adjusted, t);
      return Res::Accepted;
    }
    case Op::None: break;
  }
  return Res::Invalid;
}

// The physical host only controls a buzzer question during the tournament.
inline bool hostControlsGameplay(const Game &g) { return g.stage == Off || (g.stage == Live && !g.result); }

// Which buzzer/classic operations are allowed while the tournament runs.
inline bool classicAllowed(const Game &g, uint8_t classicOp) {
  // ClassicOperator::Action: Open, Correct, Wrong, Next, Skip, Finish, Restart, UndoScore
  if (g.stage == Off) return true;
  if (classicOp == 7) return true;            // score undo (compensation)
  if (classicOp <= 2 || classicOp == 4) return g.stage == Live && !g.result;
  return false;                                // next/finish/restart belong to the tournament
}
inline bool classicAllowed(const Game &g, const ControllerCore &core, uint8_t classicOp) {
  if (!classicAllowed(g, classicOp)) return false;
  if (g.stage != Off && classicOp == 1 && core.live.team)
    return canAward(g, core, unsigned(core.live.team - 1), cellValue(g));
  return true;
}

// ---------------------------------------------------------------- persistence
inline void capture(Game &g, const ControllerCore &core) {
  g.roster = rosterId(core);
  for (unsigned i = 0; i < MaxTeams; ++i) g.scores[i] = i < core.teamCount ? core.scores[i] : 0;
}
inline void encode(const Game &g, uint8_t *out) { memcpy(out, &g, RecordSize); }
inline bool migrateLegacy(const uint8_t *in, uint8_t *out) {
  LegacyGame530 old; memcpy(&old, in, sizeof old);
  if (old.magic != LegacyMagic530 || old.stage > Final || old.teams > MaxTeams) return false;
  Game current;
  memcpy(reinterpret_cast<uint8_t *>(&current), &old, offsetof(Game, scores));
  current.magic = Magic;
  for (unsigned i = 0; i < MaxTeams; ++i) {
    current.scores[i] = old.scores[i];
    memcpy(current.team[i].hand, old.team[i].hand, sizeof old.team[i].hand);
    current.team[i].bought = old.team[i].bought; current.team[i].guard = old.team[i].guard;
    current.team[i].pastorUsed = old.team[i].pastorUsed; current.team[i].entry = old.team[i].entry;
    current.team[i].value = old.team[i].value; current.team[i].stake = old.team[i].stake;
    current.team[i].award = old.team[i].award; current.team[i].stakeSet = old.team[i].stakeSet;
  }
  current.classic = old.classic; current.rules = old.rules;
  memcpy(current.cats, old.cats, sizeof old.cats);
  memcpy(current.receipts, old.receipts, sizeof old.receipts);
  encode(current, out);
  return true;
}
// Only called after the operator explicitly replaces the retired tournament
// or a valid Original checkpoint proves that the newer mode was committed.
inline bool retireForOriginal(Game &g, ControllerCore &core, uint32_t now) {
  if (!active(g)) return true;
  if (core.lamp.mode) core.setLampMode(false, now);
  if (!stableCore(core)) core.complete(9, -1, now);
  if (command(g, core, Op::Exit, Args{}, now, nullptr) != Res::Accepted) return false;
  touch(g);
  return true;
}

// Restores after a reboot. Running timers and an unfinished buzzer attempt are
// not restored: a buzzer question restarts from "Читання"; the written timer
// stops and the operator enters answers.
inline bool decode(Game &g, const uint8_t *in, ControllerCore &core, uint32_t now) {
  Game x; memcpy(&x, in, RecordSize);
  if (x.magic != Magic || x.stage > Final || x.teams > MaxTeams) return false;
  if (x.stage != Off && (x.roster != rosterId(core) || !validRoster(core) || x.teams != core.teamCount))
    return false;
  for (unsigned i = 0; i < x.teams; ++i)
    if (x.scores[i] == INT32_MIN || x.team[i].stake < 0 || x.team[i].award == INT32_MIN) return false;
  g = x;
  if (g.stage == Off) return true;
  for (unsigned i = 0; i < g.teams; ++i) core.scores[i] = g.scores[i];
  if (g.stage == Writing) { g.timerAt = 1; g.timerMs = 1; } // expired: the operator judges the list
  else if (g.timerKind == 1) { g.timerAt = 1; g.timerMs = 1; }
  else { g.timerAt = g.timerMs = 0; g.timerKind = 0; }
  g.pastorTeam = 0;
  if (g.stage == Final) { core.finishGame(now); return true; }
  if (g.stage == Live) {
    prepareBuzz(g, core, now);
    // A completed ladder hint remains completed after reboot. It must not
    // become a fresh false-start window before the operator reveals a hint.
    if (g.result) { core.live.phase = 4; core.live.scene = 9; }
  } else park(g, core, now);
  return true;
}

} // namespace Arena
