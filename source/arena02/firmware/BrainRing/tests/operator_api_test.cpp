// Browser operator API (v2): screen views and the mid-game button check.
// g++ -std=c++17 -O2 operator_api_test.cpp && ./a.out
#include "../src/runtime/OperatorApi.h"
#include <cassert>
#include <cstdio>
#include <string>

using namespace OperatorApi;
static uint32_t n = 0;
static View view(const ControllerCore &c) {
  View v; v.g = c.generation; v.q = c.question; v.ph = c.live.phase; v.tm = c.live.team; v.tk = c.live.roundToken; return v;
}
static Result run(State &st, ControllerCore &c, const char *op, uint32_t now, bool available = true) {
  return command(st, c, "pc1", ++n, parseOp(op), view(c), available, now).result;
}
static std::string pub(const State &st, const ControllerCore &c, uint32_t now) {
  static char b[9216]; Out o(b, sizeof b); publicState(o, st, c, now, Flags()); assert(!o.overflow); return b;
}
static std::string priv(const State &st, const ControllerCore &c, uint32_t now) {
  static char b[9216]; Out o(b, sizeof b); operatorState(o, st, c, now, Flags()); assert(!o.overflow); return b;
}
static bool has(const std::string &s, const char *part) { return s.find(part) != std::string::npos; }

// Everything a button check must leave untouched.
struct Game {
  uint32_t generation, falseStarts, blocked, mask; uint16_t question; uint8_t phase, team, queueCount, token;
  int32_t scores[4]; uint8_t attempts[4];
  explicit Game(const ControllerCore &c) : generation(c.generation), falseStarts(c.falseStartSeenMask),
    blocked(c.falseStartBlockedMask), mask(c.live.mask), question(c.question), phase(c.live.phase),
    team(c.live.team), queueCount(c.queueCount), token(c.live.roundToken) {
    for (int i = 0; i < 4; ++i) { scores[i] = c.scores[i]; attempts[i] = c.attempts[i]; }
  }
  bool operator==(const Game &o) const {
    for (int i = 0; i < 4; ++i) if (scores[i] != o.scores[i] || attempts[i] != o.attempts[i]) return false;
    return generation == o.generation && falseStarts == o.falseStarts && blocked == o.blocked && mask == o.mask &&
           question == o.question && phase == o.phase && team == o.team && queueCount == o.queueCount && token == o.token;
  }
};

int main() {
  // ---------------------------------------------------------------- screens
  {
    ControllerCore c; State st; c.newGame(1, true); c.scores[1] = 7;
    assert(has(pub(st, c, 10), "\"screen\":\"game\"") && has(pub(st, c, 10), "\"scores\":false"));
    assert(!has(pub(st, c, 10), "\"score\":7")); // hidden score never leaves the lamp
    // Open the question: the timer runs.
    c.waitSeconds = 20;
    assert(run(st, c, "open", 100) == Result::Accepted && c.live.phase == 2);
    const uint32_t opened = c.openedAt; const Game before(c);
    // One press to the score board, one press back: the game underneath is untouched.
    assert(run(st, c, "show_scores", 2000) == Result::Accepted);
    std::string p = pub(st, c, 2000);
    assert(has(p, "\"screen\":\"scores\"") && has(p, "\"scores\":true") && has(p, "\"score\":7"));
    assert(has(p, "\"phase\":\"open\"") && has(p, "\"left\":18100"));
    assert(run(st, c, "screen_splash", 3000) == Result::Accepted);
    p = pub(st, c, 3000);
    assert(has(p, "\"screen\":\"splash\"") && has(p, "\"scores\":false") && has(p, "\"left\":17100"));
    assert(run(st, c, "screen_game", 4000) == Result::Accepted);
    assert(Game(c) == before && c.openedAt == opened && c.live.phase == 2);
    assert(has(pub(st, c, 4000), "\"screen\":\"game\"") && has(pub(st, c, 4000), "\"left\":16100"));
    // Views also switch while the lamp is busy (they are not game commands).
    assert(run(st, c, "show_scores", 4100, false) == Result::Accepted);
    assert(has(priv(st, c, 4100), "\"screen\":\"scores\""));
    puts("screens: ok");
  }
  {
    ControllerCore c; State st; c.newGame(1, true); c.scores[0] = 13;
    c.setLampMode(true, 1);
    assert(pub(st, c, 10) == R"({"v":2,"boot":0,"scenariosActive":false,"scenariosSession":0,"live":false,"phase":"lamp","teams":[]})");
    c.setLampMode(false, 20);
    Flags unavailable; unavailable.available = false;
    char buffer[256]; Out out(buffer, sizeof buffer);
    publicState(out, st, c, 30, unavailable);
    assert(!out.overflow);
    assert(std::string(buffer) == R"({"v":2,"boot":0,"scenariosActive":false,"scenariosSession":0,"live":false,"phase":"pause","teams":[]})");
    puts("inactive audience projection: ok");
  }
  // ------------------------------------------------------------ "waiting for signal"
  {
    ControllerCore c; State st; c.newGame(1, true); c.waitSeconds = 30; c.answerSeconds = 20;
    // Reading: no timer is shown and presses are only false starts.
    std::string p = pub(st, c, 5000);
    assert(has(p, "\"phase\":\"reading\"") && has(p, "\"left\":0,\"total\":0"));
    assert(c.press(0, 5000) == 0 && c.live.phase == 0 && (c.falseStartSeenMask & 1));
    // Timers start only on the explicit start.
    c.tick(60000); assert(c.live.phase == 0);
    assert(run(st, c, "open", 61000) == Result::Accepted && c.openedAt == 61000);
    assert(has(pub(st, c, 61000), "\"left\":30000,\"total\":30000"));
    // After a verdict the next question waits for the signal again.
    assert(c.press(1, 62000) == 1 && run(st, c, "correct", 63000) == Result::Accepted);
    assert(c.live.phase == 0 && c.question == 2 && has(pub(st, c, 63000), "\"total\":0"));
    puts("waiting for signal: ok");
  }
  // ------------------------------------------------------------ button check
  {
    ControllerCore c; State st; c.newGame(1, true); c.falseStartBlock = true; c.falseStartPoint = true;
    c.scores[0] = 3; c.scores[2] = 5;
    const Game before(c);
    assert(run(st, c, "check_on", 1000) == Result::Accepted);
    assert(has(priv(st, c, 1000), "\"check\":{\"seen\":[]"));
    // Presses are taken by the check: no false start, no penalty, no block.
    for (unsigned t = 0; t < 4; ++t) assert(st.check.press(c, t, 1100 + t));
    assert(st.check.press(c, 2, 1200));
    assert(Game(c) == before);
    std::string p = pub(st, c, 1300);
    assert(has(p, "\"check\":{\"seen\":[1,2,3,4],\"last\":3,\"age\":100,\"presses\":5}"));
    assert(!has(p, "\"score\":")); // still no hidden score on the public screen
    uint32_t color = 0;
    assert(st.check.flash(c, 1300, color) && color == (c.colors[2] & 0xffffff));
    assert(!st.check.flash(c, 2800, color));
    // Ending the check returns to the same question, exactly as it was.
    assert(run(st, c, "check_off", 3000) == Result::Accepted && !st.check.on);
    assert(Game(c) == before && has(priv(st, c, 3000), "\"check\":null"));
    // A real press after the check is a false start again (rule kept).
    assert(c.press(1, 3100) == 0 && (c.falseStartSeenMask & 2) && c.scores[1] == -1);
    puts("check in reading: ok");
  }
  {
    // Between questions (result phase, auto-advance off) the queue and answer stay.
    ControllerCore c; State st; c.newGame(1, true); c.autoAdvance = false;
    assert(run(st, c, "open", 10) == Result::Accepted && c.press(1, 20) == 1);
    assert(run(st, c, "correct", 50) == Result::Accepted && c.live.phase == 4 && c.scores[1] == 1);
    const Game before(c);
    assert(run(st, c, "check_on", 100) == Result::Accepted);
    for (unsigned t = 0; t < 4; ++t) assert(st.check.press(c, t, 110));
    assert(Game(c) == before);
    // Any game command from any controller ends the check and acts normally.
    assert(run(st, c, "next", 200) == Result::Accepted && !st.check.on && c.live.phase == 0 && c.question == 2);
    puts("check in result: ok");
  }
  {
    // Not allowed while a countdown runs: that would change the question.
    ControllerCore c; State st; c.newGame(1, true); c.waitSeconds = 10;
    assert(run(st, c, "open", 10) == Result::Accepted);
    assert(run(st, c, "check_on", 20) == Result::Invalid && !st.check.on);
    assert(c.press(0, 30) == 1 && c.live.phase == 3);
    assert(run(st, c, "check_on", 40) == Result::Invalid);
    puts("check refused while timing: ok");
  }
  {
    // A change made by another controller (Android/BLE, host button) ends it too.
    ControllerCore c; State st; c.newGame(1, true);
    assert(run(st, c, "check_on", 10) == Result::Accepted);
    c.button(false, 20); // e.g. Android "open"
    assert(!st.check.active(c) && !st.check.press(c, 0, 30));
    assert(c.press(0, 40) == 1); // the press plays normally again
    ControllerCore d; State s2; d.newGame(1, true);
    assert(run(s2, d, "check_on", 10) == Result::Accepted);
    assert(d.setLampMode(true, 20) && !s2.check.active(d));
    // Unavailable lamp (update/legacy desktop) ends it.
    ControllerCore e; State s3; e.newGame(1, true);
    assert(run(s3, e, "check_on", 10) == Result::Accepted);
    assert(run(s3, e, "open", 20, false) == Result::Unavailable && !s3.check.on);
    puts("check ends on other controllers: ok");
  }
  {
    // Game commands do not mark the settings dirty (no config rewrite per verdict);
    // the game itself is persisted by ClassicProgress like for the host button.
    ControllerCore c; State st; c.newGame(1, true); c.dirty = false;
    assert(run(st, c, "open", 10) == Result::Accepted && c.press(0, 20) == 1);
    assert(run(st, c, "correct", 30) == Result::Accepted && c.scores[0] == 1);
    assert(run(st, c, "skip", 40) == Result::Accepted && run(st, c, "check_on", 50) == Result::Accepted);
    assert(run(st, c, "show_scores", 60) == Result::Accepted);
    assert(!c.dirty);
    assert(run(st, c, "lamp", 70) == Result::Accepted && c.dirty); // lamp mode is a setting
    puts("no settings write per game command: ok");
  }
  {
    // Browser mode commands share the same ownership rule as BLE and HOST.
    // A parked buzzer core does not make an active tournament a Classic game.
    ControllerCore c; State st; Arena::defaults(st.arena);st.arena.teams=c.teamCount;
    for(const auto stage:{Arena::Setup,Arena::Board,Arena::Written,Arena::Done,Arena::Final}) {
      st.arena.stage=stage;Arena::park(st.arena,c,100);
      if(stage==Arena::Final)c.finishGame(100);
      const Game before(c);
      assert(run(st,c,"lamp",110)==Result::Invalid&&!c.lamp.mode&&Game(c)==before);
    }
    st.arena.stage=Arena::Board;Arena::park(st.arena,c,120);
    Arena::Args args;
    assert(Arena::command(st.arena,c,Arena::Op::Exit,args,130,nullptr)==Arena::Res::Accepted);
    assert(run(st,c,"lamp",140)==Result::Accepted&&c.lamp.mode);
    assert(run(st,c,"quiz",150)==Result::Accepted&&!c.lamp.mode);
    puts("Arena owns mode on browser commands until explicit exit: ok");
  }
  {
    // Reply sizes: a usual roster fits the small poll buffer (2560 B on the lamp).
    ControllerCore c; State st; c.newGame(1, true);
    assert(c.resizeTeams(8));
    for (unsigned i = 0; i < 8; ++i) snprintf(c.teamNames[i], 97, "Команда «Світло світу» %u", i + 1);
    Flags f; f.heapFree = 123456; f.heapLargest = 65536; f.heapMin = 100000; f.psramFree = 2000000; f.psramLargest = 1900000;
    static char b[9216];
    Out o1(b, sizeof b); publicState(o1, st, c, 0, f); const size_t pubLen = o1.len;
    Out o2(b, sizeof b); operatorState(o2, st, c, 0, f); const size_t opLen = o2.len;
    assert(std::string(b).find("\"heap\":{\"free\":123456,\"largest\":65536,\"min\":100000,\"psram\":2000000,\"psramLargest\":1900000}") != std::string::npos);
    printf("8 teams with long names: public %zu B, operator %zu B\n", pubLen, opLen);
    assert(pubLen < 2560 && opLen < 2560);
    assert(c.resizeTeams(32));
    for (unsigned i = 0; i < 32; ++i) memset(c.teamNames[i], 'x', 96), c.teamNames[i][96] = 0;
    Out o3(b, 2560); operatorState(o3, st, c, 0, f); assert(o3.overflow); // retried with 9216 on the lamp
    Out o4(b, sizeof b); operatorState(o4, st, c, 0, f); assert(!o4.overflow);
    printf("32 teams, 96-byte names: operator %zu B (full buffer)\n", o4.len);
    puts("reply sizes: ok");
  }
  puts("operator_api_test: all ok");
}
