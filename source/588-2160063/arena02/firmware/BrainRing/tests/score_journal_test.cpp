#include "../src/runtime/ControllerCore.h"
#include <cassert>
#include <cstdio>
int main() {
  ControllerCore c;
  c.falseStartPoint = true; c.falseStartPenalty = 2;
  c.wrongPenalty = 3; c.points = 5; c.autoAdvance = false;
  assert(c.press(0, 1) == 0 && c.scores[0] == -2);
  assert(c.press(0, 2) < 0);
  assert(c.scoreJournal.count == 1 && c.scoreJournal.entries[0].reason == ScoreJournal::FalseStart);
  assert(c.button(false, 3) == 3 && c.press(1, 4) == 1);
  assert(!c.undoLastScore(5));
  assert(c.button(true, 6) == 7 && c.scores[1] == -3);
  assert(c.press(2, 7) == 1 && c.button(false, 8) == 6 && c.scores[2] == 5);
  const auto q = c.question; const auto id = c.scoreJournal.entries[2].id;
  assert(c.undoLastScore(9) && c.scores[2] == 0 && c.question == q && c.live.phase == 4);
  assert(c.scoreJournal.entries[3].reason == ScoreJournal::Compensation &&
         c.scoreJournal.entries[3].target == id && !c.undoLastScore(10));
  c.scores[2] = 9998;
  c.changeScore(2, 5, ScoreJournal::Correct);
  assert(c.scores[2] == 10003 && c.scoreJournal.entries[4].delta == 5);
  assert(c.undoLastScore(11) && c.scores[2] == 9998);
  c.finishGame(12);
  c.changeScore(0, 100, ScoreJournal::Correct);
  assert(c.undoLastScore(13) && c.live.phase == 7);
  for (unsigned i=0; i<40; ++i) c.changeScore(3, 1, ScoreJournal::Correct);
  assert(c.scoreJournal.count == ScoreJournal::Capacity);
  uint8_t bytes[ScoreJournal::Size]; c.scoreJournal.encode(bytes);
  ScoreJournal j; assert(j.decode(bytes,c.teamCount) && j.matches(c.scoreJournal));
  bytes[5+14] = 99; assert(!j.decode(bytes,c.teamCount));
  assert(c.resizeTeams(3) && c.scoreJournal.count == 0 && !c.undoLastScore(14));
  c.changeScore(1, 2, ScoreJournal::Correct);
  c.newGame(15,true); assert(c.scoreJournal.count == 0 && c.scores[1] == 0);
  c.changeScore(0, ControllerCore::ScoreMax, ScoreJournal::Correct);
  const auto generation = c.generation;
  assert(!c.changeScore(0, 1, ScoreJournal::Correct) && c.generation == generation);
  assert(c.scores[0] == ControllerCore::ScoreMax && c.scoreJournal.count == 1);
  c.scoreJournal.encode(bytes);
  assert(j.decode(bytes,c.teamCount) && j.matches(c.scoreJournal));
  assert(c.undoLastScore(16) && c.scores[0] == 0);
  assert(c.scoreJournal.entries[1].delta == ControllerCore::ScoreMin);
  c.scoreJournal.encode(bytes); assert(j.decode(bytes,c.teamCount) && j.matches(c.scoreJournal));
  assert(!c.changeScore(0, INT32_MIN, ScoreJournal::Wrong));
  ScoreJournal legacy;
  uint8_t old[ScoreJournal::LegacySize];
  assert(!c.scoreJournal.encodeLegacy(old));
  legacy.append(2,1,-7,ScoreJournal::Wrong);
  assert(legacy.encodeLegacy(old) && j.decodeLegacy(old,4) && j.matches(legacy));
  c.newGame(17,true); c.changeScore(1,12,ScoreJournal::Correct);
  uint8_t rename[20]={0x4e,4,1,0,3,'N','e','w'};rename[17]=1;ControllerCore::checksum(rename);
  assert(c.accept(rename,20,18) && c.scoreJournal.count==1 && c.undoLastScore(19) && c.scores[1]==0);
  puts("PASS controller-owned score journal: actual deltas, reasons, bounded history, compensation, phase/roster guards");
}
