// Full Bible Arena tournament on the lamp's real code (ControllerCore +
// OperatorApi + ArenaTournament), from preparation to the final result.
//   g++ -std=c++11 -O1 -I src/runtime tests/arena_tournament_test.cpp -o arena_test && ./arena_test
#include "OperatorApi.h"
#include <stdio.h>
#include <stdlib.h>
#include <string>

using namespace OperatorApi;
static int failures = 0;
#define CHECK(x) do { if (!(x)) { printf("FAIL %s:%d %s\n", __FILE__, __LINE__, #x); ++failures; } } while (0)

static uint32_t seed = 12345;
static uint32_t rnd() { seed = seed * 1103515245u + 12345u; return seed >> 8; }
static uint32_t clock_ = 1000;
static ControllerCore core;
static State st;

struct Console { std::string cid; uint32_t n; Console(const char *c) : cid(c), n(0) {} };
static Console pc{"pc-chrome"}, phone{"android-1"};
static std::string lastBody;

static std::string view(const Console &c, uint32_t n) {
  char b[160];
  snprintf(b, sizeof b, "cid=%s&n=%u&g=%u&q=%u&ph=%u&tm=%u&tk=%u&ar=%u", c.cid.c_str(), n, core.generation,
           core.question, core.live.phase, core.live.team, core.live.roundToken, st.arena.rev);
  return b;
}
static Result send(Console &c, const char *op, const std::string &extra = "") {
  lastBody = view(c, ++c.n) + "&op=" + op + (extra.empty() ? "" : "&" + extra);
  return request(st, core, lastBody.c_str(), true, clock_, rnd).result;
}
static Result resend(const std::string &body) { return request(st, core, body.c_str(), true, clock_, rnd).result; }
static void tick(uint32_t ms) {
  for (uint32_t i = 0; i < ms; i += 100) { clock_ += 100; core.tick(clock_); arenaSync(st, core, clock_); }
}
static int press(unsigned team1) { const int r = core.press(int(team1) - 1, clock_); arenaSync(st, core, clock_); return r; }
static std::string publicJson() { static char b[16384]; Out o(b, sizeof b); Flags f; publicState(o, st, core, clock_, f); return o.overflow ? "" : b; }
static std::string privateJson() { static char b[16384]; Out o(b, sizeof b); Flags f; operatorState(o, st, core, clock_, f); return o.overflow ? "" : b; }
static int score(unsigned team1) { return core.scores[team1 - 1]; }
static std::string pick(int cat, int cell) { char b[32]; snprintf(b, sizeof b, "cat=%d&cell=%d", cat, cell); return b; }
static std::string team(unsigned t) { return "team=" + std::to_string(t); }
static bool ok(Result r) { return r == Result::Accepted; }

// Buzzer question: reading -> "Час" -> first press answers.
static void buzz(int cat, int cell, unsigned answering, bool correct) {
  CHECK(ok(send(pc, "a_pick", pick(cat, cell))));
  CHECK(st.arena.stage == Arena::Live);
  CHECK(ok(send(pc, "open")));
  tick(300);
  CHECK(press(answering) == 1);
  CHECK(ok(send(pc, correct ? "correct" : "wrong")));
}
static void next() { CHECK(ok(send(pc, "a_next"))); }

int main() {
  core.resizeTeams(4);
  // Classic game before the tournament (regression baseline).
  core.points = 1; core.answerSeconds = 20; core.waitSeconds = 0; core.autoAdvance = true; core.attemptLimit = 1;
  core.newGame(clock_, true);

  // ------------------------------------------------------------ preparation
  CHECK(ok(send(pc, "a_enter")));
  CHECK(st.arena.stage == Arena::Setup);
  CHECK(!strcmp(st.arena.cats[0].name, "Хто я") && st.arena.cats[9].kind == Arena::Auction);
  CHECK(ok(send(pc, "a_team", "team=1&name=%D0%94%D1%96%D1%82%D0%B8+%D0%B3%D1%80%D0%BE%D0%BC%D1%83&color=16766720"))); // Діти грому
  CHECK(!strcmp(core.teamNames[0], "Діти грому") && core.colors[0] == 0xffd700);
  CHECK(ok(send(pc, "a_team", "team=2&name=%D0%95%D0%BA%D0%BB%D0%B5%D0%B7%D1%96%D0%B0%D1%81%D1%82%D0%B8")));
  CHECK(ok(send(pc, "a_team", "team=3&name=5.45")));
  CHECK(ok(send(pc, "a_team", "team=4&name=%D0%A2%D0%B5%D1%82%D0%B5%D0%BB%D0%B5%D1%81%D1%82%D0%B0%D0%B9")));
  { // Forty Cyrillic letters fit both the advertised and 96-byte wire bounds.
    std::string body = "team=3&name=";
    for (int i = 0; i < 40; ++i) body += "%D0%94";
    CHECK(ok(send(pc, "a_team", body.c_str())) && strlen(core.teamNames[2]) == 80);
    body += "%D0%94";
    CHECK(send(pc, "a_team", body.c_str()) == Result::Invalid); // 41 letters: over the limit
    CHECK(ok(send(pc, "a_team", "team=3&name=5.45")));
  }
  CHECK(send(pc, "a_team", "team=4&name=%C3%28") == Result::Invalid); // invalid UTF-8
  CHECK(send(pc, "a_team", "team=1&name=") == Result::Invalid);
  CHECK(ok(send(pc, "a_rules", "cardPrice=300&deckGuard=4&deckDouble=0&deckPastor=0")));
  CHECK(send(pc, "a_rules", "cardPrice=333") == Result::Invalid);
  // Stale view: a second console acting on an old revision is refused.
  {
    const uint32_t old = st.arena.rev;
    CHECK(ok(send(phone, "a_rules", "pressSeconds=30")));
    char b[160]; snprintf(b, sizeof b, "cid=pc-chrome&n=%u&op=a_rules&pressSeconds=25&ar=%u", ++pc.n, old);
    CHECK(resend(b) == Result::Stale);
  }
  CHECK(ok(send(pc, "a_start")));
  CHECK(st.arena.stage == Arena::Board && st.arena.chooser == 0);
  CHECK(score(1) == 0 && score(4) == 0 && core.points == 0 && !core.autoAdvance);
  // Parked: a press between questions is neither a false start nor an answer.
  CHECK(press(2) == -1 && core.falseStartSeenMask == 0);

  // ------------------------------------------------------------ round 1
  buzz(4, 1, 1, true);                               // Хто це сказав 200: Діти грому
  CHECK(score(1) == 200 && st.arena.stage == Arena::Done && st.arena.result == 1);
  // Exact retry of the verdict (same cid, n, body) never scores twice.
  { const std::string again = lastBody; CHECK(resend(again) == Result::Duplicate); CHECK(score(1) == 200); }
  next();
  CHECK(st.arena.stage == Arena::Board && st.arena.chooser == 1);
  // Retry of a tournament command after it was applied.
  CHECK(ok(send(pc, "a_pick", pick(2, 1))));      // Чорний ящик 200
  { const std::string pickBody = lastBody; CHECK(resend(pickBody) == Result::Duplicate); }
  { std::string altered = lastBody; altered.replace(altered.find("cell=1"), 6, "cell=2"); CHECK(resend(altered) == Result::Conflict); }
  // False start: an early press blocks that team for this question.
  CHECK(press(2) == 0);
  CHECK(ok(send(pc, "open")));
  CHECK(press(2) == -1);
  CHECK(press(3) == 1);
  CHECK(ok(send(phone, "correct")));                 // verdict from the other console
  CHECK(score(3) == 200);
  next();
  buzz(2, 2, 1, true);                               // Чорний ящик 300
  next();
  // Everyone wrong -> second round (max two attempts per team) -> correct.
  CHECK(ok(send(pc, "a_pick", pick(2, 3))));
  CHECK(ok(send(pc, "open"))); tick(200);
  for (unsigned t = 1; t <= 4; ++t) {
    CHECK(press(t) == 1);
    CHECK(ok(send(pc, "wrong")));
    if (t < 4) CHECK(core.live.phase == 2);
  }
  CHECK(st.arena.stage == Arena::Live && st.arena.round2 && core.live.phase == 0);
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(3) == 1);
  CHECK(ok(send(pc, "correct")));
  CHECK(score(3) == 600 && st.arena.played == 4);
  next();
  CHECK(Arena::round(st.arena) == 2);

  // ------------------------------------------------------------ round 2: ladder, mentor, numbers
  CHECK(ok(send(pc, "a_pick", pick(0, 2))));      // Хто я (400 -> 100)
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(4) == 1); CHECK(ok(send(pc, "wrong")));
  tick(31000);                                       // nobody else presses within 30 s
  CHECK(st.arena.result == 4 && st.arena.stage == Arena::Live);
  CHECK(ok(send(pc, "a_hint")));
  CHECK(Arena::cellValue(st.arena) == 300 && core.attempts[3] == 0);
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(4) == 1);
  // Mentor help within 5 s after the press: 30 s to consult, once per team.
  tick(2000);
  CHECK(ok(send(pc, "a_pastor", team(4))));
  CHECK(core.answerSeconds == 30);
  tick(10000);
  CHECK(core.live.phase == 3);
  CHECK(ok(send(pc, "correct")));
  CHECK(score(4) == 300 && core.answerSeconds == 5);
  CHECK(st.arena.team[3].pastorUsed);
  next();
  CHECK(ok(send(pc, "a_pick", pick(3, 1))));      // Числа 200: written, no buttons
  CHECK(st.arena.stage == Arena::Written);
  CHECK(press(1) == -1);
  CHECK(ok(send(pc, "a_wstart")));
  CHECK(send(pc, "a_wjudge", "value=5") == Result::Invalid); // timer still running
  CHECK(ok(send(pc, "a_wentry", team(1) + "&state=1&value=42")));
  CHECK(ok(send(pc, "a_wentry", team(2) + "&state=1&value=4")));
  CHECK(ok(send(pc, "a_wentry", team(3) + "&state=1&value=6")));
  CHECK(ok(send(pc, "a_wentry", team(4) + "&state=2")));   // tablet not raised in time
  {
    const std::string pub = publicJson();
    CHECK(pub.find("\"value\":42") == std::string::npos); // answers never on the projector
  }
  tick(30500);
  CHECK(ok(send(pc, "a_wjudge", "value=5")));       // 4 and 6 are equally close: both score
  CHECK(score(2) == 200 && score(3) == 800 && score(1) == 500);
  CHECK(publicJson().find("\"answer\":5") != std::string::npos);
  next();
  CHECK(send(pc, "a_pastor", team(4)) == Result::Invalid);  // mentor used already
  buzz(1, 1, 2, true);                               // Пазл 200 -> Еклезіасти 400
  next();
  buzz(1, 0, 1, true);                               // Пазл 100
  next();
  CHECK(Arena::round(st.arena) == 3);

  // ------------------------------------------------------------ round 3 and the card shop
  buzz(4, 0, 2, true);                               // Хто це сказав 100
  next();
  buzz(4, 2, 3, true);                               // Хто це сказав 300
  next();
  buzz(1, 2, 4, true);                               // Пазл 300
  next();
  CHECK(!Arena::shopOpen(st.arena));
  buzz(2, 0, 1, true);                               // Чорний ящик 100
  next();
  CHECK(st.arena.played == 12 && Arena::shopOpen(st.arena));
  // Cards: 300 points, random and secret; the hall only learns that a card was bought.
  {
    const int before = score(1);
    CHECK(ok(send(pc, "a_buy", team(1))));
    CHECK(score(1) == before - 300 && st.arena.team[0].hand[Arena::Guard] == 1);
    CHECK(send(pc, "a_buy", team(1)) == Result::Invalid);           // one card per team
    { // Undoing the price returns the card too; the next purchase deals it again.
      const int32_t paid = score(1);
      const auto before = st.arena;
      CHECK(ok(send(pc, "undo")));
      CHECK(score(1) == paid + 300 && !st.arena.team[0].bought && st.arena.deckPos == before.deckPos - 1);
      for (unsigned c = 0; c < Arena::CardCount; ++c) CHECK(!st.arena.team[0].hand[c]);
      CHECK(ok(send(pc, "a_buy", team(1))));
      CHECK(score(1) == paid && !memcmp(st.arena.team[0].hand, before.team[0].hand, sizeof before.team[0].hand));
    }
    const std::string pub = publicJson();
    CHECK(pub.find("\"kind\":\"bought\"") != std::string::npos && pub.find("\"card\":\"\"") != std::string::npos);
    CHECK(pub.find("\"hand\"") == std::string::npos && pub.find("\"rules\"") == std::string::npos);
    CHECK(privateJson().find("\"hand\":[1,0,0]") != std::string::npos);
  }
  // ------------------------------------------------------------ round 4: Holy Guard, cancel, no answer
  CHECK(ok(send(pc, "a_use", team(1) + "&card=1&target=3")));       // Свята варта on 5.45
  CHECK(st.arena.team[2].guard == 2);
  CHECK(ok(send(pc, "a_pick", pick(4, 3))));
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(3) == -1);                             // blocked
  CHECK(press(2) == 1); CHECK(ok(send(pc, "correct")));
  next();
  CHECK(ok(send(pc, "a_pick", pick(3, 0))));      // Числа 100: still blocked
  CHECK(send(pc, "a_wentry", team(3) + "&state=1&value=7") == Result::Invalid);
  CHECK(ok(send(pc, "a_wstart"))); tick(31000);
  CHECK(ok(send(pc, "a_wentry", team(2) + "&state=1&value=7")));
  CHECK(ok(send(pc, "a_wjudge", "value=7")));
  next();
  CHECK(st.arena.team[2].guard == 0);
  CHECK(ok(send(pc, "a_pick", pick(1, 3))));      // a wrong cell: cancel while nothing happened
  CHECK(ok(send(pc, "a_cancel")));
  CHECK(st.arena.stage == Arena::Board && !Arena::used(st.arena, Arena::cellIndex(1, 3)));
  buzz(0, 0, 3, true);                               // 5.45 plays again: Хто я 400
  CHECK(st.arena.team[2].award == 400);
  next();
  CHECK(ok(send(pc, "a_pick", pick(1, 3))));
  CHECK(ok(send(pc, "open")));
  tick(31000);                                       // nobody pressed in 30 s
  CHECK(st.arena.stage == Arena::Done && st.arena.result == 2);
  next();
  // ------------------------------------------------------------ round 5: whole hint ladder, reboot
  CHECK(ok(send(pc, "a_pick", pick(0, 1))));
  for (int level = 0; level < 4; ++level) {
    CHECK(ok(send(pc, "open"))); tick(31000);
    if (level < 3) { CHECK(st.arena.result == 4); CHECK(ok(send(pc, "a_hint"))); }
  }
  CHECK(st.arena.stage == Arena::Done && st.arena.result == 2);
  next();
  buzz(0, 3, 2, true);
  next();
  CHECK(ok(send(pc, "a_pick", pick(3, 2))));      // Числа 300, lamp restarts during the timer
  CHECK(ok(send(pc, "a_wstart"))); tick(5000);
  {
    uint8_t record[Arena::RecordSize];
    Arena::capture(st.arena, core); Arena::encode(st.arena, record);
    int32_t keep[4]; memcpy(keep, core.scores, sizeof keep);
    st = State(); core.reading(false, clock_, true);
    CHECK(Arena::decode(st.arena, record, core, clock_));
    CHECK(st.arena.stage == Arena::Written && !memcmp(keep, core.scores, sizeof keep));
    CHECK(!Arena::timerRunning(st.arena, clock_) && st.arena.timerAt);
  }
  CHECK(ok(send(pc, "a_wentry", team(1) + "&state=1&value=20")));
  CHECK(ok(send(pc, "a_wjudge", "value=20")));
  next();
  CHECK(ok(send(pc, "a_pick", pick(3, 3))));
  CHECK(ok(send(pc, "a_wstart"))); tick(31000);
  CHECK(ok(send(pc, "a_wjudge", "value=1")));       // no tablet raised: nobody scores
  CHECK(st.arena.result == 2);
  next();
  // ------------------------------------------------------------ break, second shop
  CHECK(st.arena.stage == Arena::Break && st.arena.played == 20 && Arena::shopOpen(st.arena));
  CHECK(ok(send(pc, "a_buy", team(3))));
  CHECK(ok(send(pc, "a_wstart")));                   // 15-minute break timer on the screen
  CHECK(publicJson().find("\"kind\":\"break\"") != std::string::npos);
  next();
  CHECK(st.arena.stage == Arena::Board && Arena::block(st.arena) == 2);
  CHECK(send(pc, "a_pick", pick(1, 3)) == Result::Invalid);        // block 1 is over (cell used anyway)
  CHECK(send(pc, "a_pick", pick(9, 0)) == Result::Invalid);        // auction only in round 10
  // ------------------------------------------------------------ rounds 6..9
  CHECK(ok(send(pc, "a_pick", pick(5, 0))));      // Машина часу: only the exact sequence, 400
  CHECK(ok(send(pc, "a_pastor", team(1))));          // mentor on a written question
  CHECK(send(pc, "a_wentry", team(2) + "&state=1&value=3") == Result::Invalid); // sequence: right/wrong only
  CHECK(ok(send(pc, "a_wstart"))); tick(31000);
  CHECK(ok(send(pc, "a_wentry", team(1) + "&state=3")));
  CHECK(ok(send(pc, "a_wentry", team(2) + "&state=4")));
  CHECK(ok(send(pc, "a_wentry", team(3) + "&state=3")));
  {
    const int a = score(1), c = score(3);
    CHECK(ok(send(pc, "a_wjudge")));
    CHECK(score(1) == a + 400 && score(3) == c + 400);
  }
  next();
  int questions = 1;
  for (int cat = 5; cat <= 8; ++cat) for (int cell = 0; cell < 4; ++cell) {
    if (Arena::used(st.arena, Arena::cellIndex(cat, cell))) continue;
    if (cat == 5) {
      CHECK(ok(send(pc, "a_pick", pick(cat, cell))));
      CHECK(ok(send(pc, "a_wstart"))); tick(31000);
      CHECK(ok(send(pc, "a_wentry", team(4) + "&state=3")));
      CHECK(ok(send(pc, "a_wjudge")));
    } else {
      // Holy Guard bought in the break, used in round 7.
      if (questions == 5) CHECK(ok(send(pc, "a_use", team(3) + "&card=1&target=1")));
      buzz(cat, cell, unsigned(1 + questions % 4) == 1 && st.arena.team[0].guard ? 2 : unsigned(1 + questions % 4), questions % 3 != 0);
      if (core.live.phase != 4 && st.arena.stage == Arena::Live) { tick(31000); }
    }
    ++questions;
    if (st.arena.stage == Arena::Done) next();
  }
  CHECK(st.arena.played == 36);
  CHECK(send(pc, "a_pastor", team(2)) == Result::Invalid);           // no mentor in round 10
  // ------------------------------------------------------------ auction
  CHECK(st.arena.stage == Arena::Stakes && Arena::auctionTime(st.arena));
  CHECK(send(pc, "a_use", team(3) + "&card=1&target=2") == Result::Invalid); // no cards in round 10 (if any left)
  const int s4 = score(4);
  CHECK(send(pc, "a_stake", team(4) + "&value=" + std::to_string(s4 + 50)) == Result::Invalid);
  CHECK(send(pc, "a_stake", team(4) + "&value=125") == Result::Invalid);
  CHECK(send(pc, "a_stake", team(4) + "&value=-50") == Result::Invalid);
  CHECK(ok(send(pc, "a_stake", team(4) + "&value=300")));
  CHECK(ok(send(pc, "a_stake", team(2) + "&value=500")));
  CHECK(ok(send(pc, "a_bidding")));
  CHECK(ok(send(pc, "a_bid", team(2) + "&count=3")));
  CHECK(send(pc, "a_bid", team(4) + "&count=3") == Result::Invalid);   // must outbid
  CHECK(ok(send(pc, "a_bid", team(4) + "&count=5")));
  CHECK(ok(send(pc, "a_sold")));
  tick(30500);
  CHECK(ok(send(pc, "a_ajudge", "state=3")));
  CHECK(score(4) == s4 + 300);                     // stake doubled
  next();
  // Q2: lost stake; a lamp restart in the middle; the retry after it is not applied twice.
  const int s2 = score(2);
  CHECK(ok(send(pc, "a_stake", team(2) + "&value=500")));
  CHECK(ok(send(pc, "a_bidding")));
  CHECK(ok(send(pc, "a_bid", team(2) + "&count=8")));
  CHECK(ok(send(pc, "a_sold")));
  CHECK(ok(send(pc, "a_ajudge", "state=4")));
  const std::string judged = lastBody;
  CHECK(score(2) == s2 - 500);
  {
    uint8_t record[Arena::RecordSize];
    Arena::capture(st.arena, core); Arena::encode(st.arena, record);
    st = State(); core.reading(false, clock_, true);
    CHECK(Arena::decode(st.arena, record, core, clock_));
    CHECK(resend(judged) == Result::Duplicate);    // RAM ledger is gone; the saved receipt answers
    CHECK(score(2) == s2 - 500);
  }
  next();
  CHECK(ok(send(pc, "a_nobid")));                    // Q3: nobody bids
  next();
  // Q4: scores hidden in the hall until the winner is announced.
  CHECK(st.arena.hidden);
  CHECK(ok(send(pc, "show_scores")));
  {
    const std::string pub = publicJson();
    CHECK(pub.find("\"scores\":false") != std::string::npos && pub.find("\"score\":") == std::string::npos);
  }
  CHECK(ok(send(pc, "a_stake", team(1) + "&value=" + std::to_string(score(1)))));   // all in
  CHECK(publicJson().find("\"stakes\":null") != std::string::npos);
  CHECK(ok(send(pc, "a_bidding")));
  CHECK(ok(send(pc, "a_bid", team(1) + "&count=11")));
  CHECK(ok(send(pc, "a_sold")));
  const int s1 = score(1);
  CHECK(ok(send(pc, "a_ajudge", "state=3")));
  CHECK(score(1) == 2 * s1);
  CHECK(publicJson().find("\"d\":") == std::string::npos);         // even the delta stays hidden
  next();
  CHECK(st.arena.stage == Arena::Reveal);
  CHECK(ok(send(pc, "a_reveal")));
  CHECK(st.arena.stage == Arena::Final && core.live.phase == 7);
  CHECK(publicJson().find("\"score\":") != std::string::npos);
  printf("final: %d %d %d %d\n", score(1), score(2), score(3), score(4));
  // Classic game still works and has its own rules back.
  CHECK(ok(send(pc, "a_exit")));
  CHECK(core.points == 1 && core.answerSeconds == 20 && core.autoAdvance && !Arena::active(st.arena));
  CHECK(ok(send(pc, "open"))); tick(200);
  const int c2 = score(2);
  CHECK(press(2) == 1); CHECK(ok(send(pc, "correct")));
  CHECK(score(2) == c2 + 1 && core.question == 2 && core.live.phase == 0);
  CHECK(send(pc, "a_next") == Result::Invalid);
  // ------------------------------------------------------------ x2 and "Пастор на арену" cards
  CHECK(ok(send(pc, "a_enter")));
  CHECK(st.arena.cats[0].kind == Arena::Ladder && st.arena.rules.cardPrice == 300); // template kept
  CHECK(ok(send(pc, "a_start")));
  st.arena.team[1].hand[Arena::Double] = 1; st.arena.team[1].hand[Arena::Pastor] = 1; // fixture: dealt cards
  CHECK(ok(send(pc, "a_use", team(2) + "&card=2")));
  CHECK(ok(send(pc, "a_pick", pick(4, 1))));
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(2) == 1);
  CHECK(ok(send(pc, "a_pastor", team(2))));
  CHECK(ok(send(pc, "correct")));
  CHECK(score(2) == 400 && st.arena.team[1].pastorUsed);
  next();
  CHECK(ok(send(pc, "a_use", team(2) + "&card=3")));          // mentor once more
  CHECK(ok(send(pc, "a_pick", pick(4, 2))));
  CHECK(ok(send(pc, "open"))); tick(200);
  CHECK(press(2) == 1);
  CHECK(ok(send(pc, "a_pastor", team(2))));
  CHECK(send(pc, "a_pastor", team(2)) == Result::Invalid);
  CHECK(ok(send(pc, "wrong")));
  CHECK(core.answerSeconds == 5 && core.live.phase == 2);
  // Manual correction by the operator (stream 00:41: points mixed up).
  CHECK(ok(send(pc, "a_close")));
  CHECK(ok(send(pc, "a_adjust", team(2) + "&value=-100")));
  CHECK(score(2) == 300);
  CHECK(ok(send(pc, "a_exit")));
  printf(failures ? "arena_tournament_test: %d failures\n" : "arena_tournament_test: all ok\n", failures);
  return failures ? 1 : 0;
}
