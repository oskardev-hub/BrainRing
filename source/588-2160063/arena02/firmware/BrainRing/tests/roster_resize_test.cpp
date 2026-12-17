#include "SessionProgress.h"
#include <cassert>
#include <cstdio>
#include <vector>

static ControllerCore restore(const ControllerCore &source) {
  Arena::Game off;
  Arena::capture(off, source);
  std::vector<uint8_t> arena(Arena::RecordSize), data(SessionProgress::Size);
  Arena::encode(off, arena.data());
  SessionProgress::encode(source, ClassicProgress::capture(source), arena.data(), data.data());
  ControllerCore restored; ClassicProgress progress; Arena::Game game;
  assert(SessionProgress::decode(data.data(), restored, progress, game, 100));
  return restored;
}

int main() {
  ControllerCore core;
  assert(core.resizeTeams(32));
  strcpy(core.teamNames[31], "Retained label"); core.colors[31] = 0x123456;
  assert(core.changeScore(31, 700, ScoreJournal::Correct));
  core.attempts[31] = 1;
  core.falseStartBlock = true;
  core.falseStartSeenMask = core.falseStartBlockedMask = 0x80000000u;
  core.cueActive = true; core.cueTeam = 31; core.cueScene = 8;
  assert(core.resizeTeams(4));
  ControllerCore cold = restore(core);
  assert(core.resizeTeams(32) && cold.resizeTeams(32));
  assert(core.scores[31] == 0 && core.attempts[31] == 0 && core.eligible(31));
  assert(core.scores[31] == cold.scores[31] && core.attempts[31] == cold.attempts[31]);
  assert(!core.cueActive && !core.falseStartSeenMask && !core.falseStartBlockedMask);
  assert(!strcmp(core.teamNames[31], "Retained label") && core.colors[31] == 0x123456);
  assert(core.scoreJournal.count == 0);

  // Shrinking a completed game must never keep a removed winner on the lamp.
  core = ControllerCore();
  assert(core.changeScore(0, 5, ScoreJournal::Correct));
  assert(core.changeScore(3, 10, ScoreJournal::Correct));
  core.finishGame(200);
  assert(core.live.team == 4 && core.resizeTeams(3));
  assert(core.live.phase == 7 && core.live.team == 1);
  cold = restore(core);
  assert(cold.live.team == core.live.team);

  // A no-op resize does not invalidate the journal or discard an answer.
  assert(core.changeScore(0, 3, ScoreJournal::Correct));
  const auto revision = core.generation;
  assert(core.resizeTeams(3) && core.scoreJournal.count == 1);
  assert(core.generation == revision && core.undoLastScore(201));

  // Explicit removal and participation changes obey the same final result.
  core = ControllerCore();
  assert(core.changeScore(0, 5, ScoreJournal::Correct));
  assert(core.changeScore(3, 10, ScoreJournal::Correct));
  core.finishGame(300);
  assert(core.removeTeam(3, 4) && core.live.team == 1);
  uint8_t packet[20] = {0x6e, 4, 1, 0, 0, 0, 0, 0};
  packet[17] = 1; ControllerCore::checksum(packet);
  assert(core.accept(packet, sizeof(packet), 301));
  assert(core.live.team == 0); // the two remaining active teams are tied
  assert(core.live.phase == 7 && core.scores[0] == 5);
  // A Classic contact queued while the role was parked cannot become a
  // false start for the newly activated team. A label-only edit is harmless.
  core=ControllerCore();core.lamp.mode=false;assert(core.resizeTeams(2));
  uint8_t more[20]={0x6e,4,2,3};more[17]=1;ControllerCore::checksum(more);
  const auto oldRound=core.inputRound;
  assert(core.accept(more,sizeof more,500)&&core.inputRound!=oldRound);
  assert(core.press(2,499)<0&&!core.falseStartSeenMask);
  const auto expanded=core.inputRound;
  uint8_t color[20]={0x6e,4,1,2,1,2,3,1};color[17]=2;ControllerCore::checksum(color);
  assert(core.accept(color,sizeof color,501)&&core.inputRound==expanded);
  color[7]=0;color[17]=3;ControllerCore::checksum(color);
  assert(core.accept(color,sizeof color,502)&&core.inputRound!=expanded);
  color[7]=1;color[17]=4;ControllerCore::checksum(color);
  assert(core.accept(color,sizeof color,504)&&core.press(2,503)<0&&!core.falseStartSeenMask);
  assert(core.press(2,505)>=0);
  puts("PASS roster resize: removed scores/attempts/false starts do not resurrect; final winner matches cold recovery");
}
