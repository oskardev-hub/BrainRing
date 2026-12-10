// Host-button safety regressions (BrainRing 530 audit). The documented gestures
// stay as they are; only accidental repeats are filtered:
//  - a second tap within 1.5 s of a verdict or skip must not open the next,
//    still unread question;
//  - a tap within 2 s of the results appearing must not start a new game and
//    wipe the scores.
#include "../src/runtime/HostGesture.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>

static int tap(ControllerCore &c, HostGesture &g, uint32_t at) { g.down(c, at); return g.release(c, at + 80); }
static int hold(ControllerCore &c, HostGesture &g, uint32_t at, uint32_t ms) {
  g.down(c, at);
  int last = -1;
  for (uint32_t t = at; t <= at + ms; t += 10) { int r = g.poll(c, t); if (r >= 0) last = r; }
  int r = g.release(c, at + ms);
  return r >= 0 ? r : last;
}

int main() {
  unsigned groups = 0;
  // Double tap after "correct": the next question must stay closed.
  for (uint32_t dt : {260u, 450u, 900u, 1490u}) {
    ControllerCore c; HostGesture g;
    assert(tap(c, g, 1000) == 3); assert(c.press(1, 1100) == 1);
    assert(tap(c, g, 2000) == 6 && c.live.phase == 0 && c.question == 2);
    assert(tap(c, g, 2080 + dt) == -1 && c.live.phase == 0);
    assert(tap(c, g, 2080 + 1600) == 3 && c.live.phase == 2);
    ++groups;
  }
  // Double tap after a 3 s "nobody answered" hold while presses are open.
  {
    ControllerCore c; HostGesture g;
    assert(tap(c, g, 1000) == 3);
    assert(hold(c, g, 2000, 3000) == 4 && c.live.phase == 0 && c.question == 2);
    assert(tap(c, g, 5400) == -1 && c.live.phase == 0);
    assert(tap(c, g, 6600) == 3 && c.live.phase == 2);
    ++groups;
  }
  // A 3 s hold while reading still shows the results (documented gesture), the
  // scores survive an immediate bounce/double tap, and a deliberate tap later
  // starts the new game exactly as documented.
  {
    ControllerCore c; HostGesture g;
    tap(c, g, 1000); c.press(2, 1100); assert(tap(c, g, 1500) == 6 && c.scores[2] == 1);
    assert(hold(c, g, 4000, 3200) == 11 && c.live.phase == 7 && c.scores[2] == 1);
    for (uint32_t t : {7300u, 7700u, 8900u}) assert(tap(c, g, t) == -1 && c.live.phase == 7 && c.scores[2] == 1);
    assert(tap(c, g, 9300) == 8 && c.live.phase == 0 && c.scores[2] == 0);
    ++groups;
  }
  // The guard does not delay ordinary play: open, press, verdict, open again.
  {
    ControllerCore c; HostGesture g;
    assert(tap(c, g, 1000) == 3); c.press(0, 1200);
    assert(tap(c, g, 1500) == 6);
    assert(tap(c, g, 4000) == 3 && c.live.phase == 2);
    ++groups;
  }
  printf("PASS host-button safety: double tap after verdict/skip, bounce on results keeps scores, normal play unaffected (%u groups)\n", groups);
}
