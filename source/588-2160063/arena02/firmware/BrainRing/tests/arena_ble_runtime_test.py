"""Exercise Arena command admission through the real BLE runtime handler."""
from pathlib import Path
import subprocess
import tempfile

runtime = Path(__file__).resolve().parents[1] / "src/runtime"
source = (runtime / "BleServer.cpp").read_text()
command_start = source.find("static bool arenaBleAllows(")
if command_start < 0:
    command_start = source.index("void applyCoreCommand(")
command = source[command_start:source.index("void processCommands(")]
support = r'''
#include "ArenaTournament.h"
#include "ClassicOperator.h"
#include "CommandIngress.h"
#include <cassert>
#include <cstdio>
#include <initializer_list>

using AudioRequest = CommandIngress::Frame;
ControllerCore core;
BlePeer blePeer;
Arena::Game arena;
CommandIngress::Session commandSession;
bool connected=true, scopedStatusSubscribed=true, pendingAck=false, pendingReject=false;
uint16_t pendingSequence=0, rejectedSequence=0;
uint32_t pendingAckEpoch=0, pendingRejectEpoch=0;
unsigned cues=0;
constexpr int lock=0, portMAX_DELAY=0;
void xSemaphoreTake(int,int) {}
void xSemaphoreGive(int) {}
void reconcileLocked() {
  commandSession.reconcile(core,blePeer,connected,true,false,[]{core.remoteEnabled=true;});
}
bool desktopActive() { return false; }
bool suiteActive() { return false; }
bool managedHeld() { return false; }
bool recoveryBlocked=false;
bool sessionRecoveryBlockedLocked() { return recoveryBlocked; }
void sessionRecoveryResetLocked() { recoveryBlocked=false; }
bool canResizeTeams(uint8_t) { return true; }
bool canRemoveTeam(uint8_t) { return true; }
bool originalActiveLocked() { return false; }
bool operatorArenaActive() { return Arena::active(arena); }
bool operatorArenaSetupLocked() { return arena.stage==Arena::Setup; }
bool operatorClassicActionAllowedLocked(uint8_t op) { return Arena::classicAllowed(arena,core,op); }
void operatorArenaSync(uint32_t at) { Arena::sync(arena,core,at); }
void recordIndicatorPress(uint8_t,bool,uint16_t,uint32_t) {}
void invalidateTeamNames() {}
void enterQuiz(uint32_t) {}
void requestTeamInfo(uint8_t) {}
template<class... T> void quizDiag(T...) {}
namespace BrDiag { const int CommandResult=0; }
void eventForSession(uint8_t,bool,uint8_t,uint8_t,uint32_t) { ++cues; }
uint32_t millis() { return 8000; }
void wirelessTouched() {}
'''
cases = r'''
int main() {
  blePeer.connect(1);
  reconcileLocked();
  core.changeScore(1,250,ScoreJournal::Correct);
  core.finishGame(3000);
  arena.stage=Arena::Final; arena.teams=core.teamCount;
  auto packet = [&](int seq,int op) {
    AudioRequest request={};
    request.epoch=blePeer.epoch;
    request.packet[0]=0x55; request.packet[1]=4; request.packet[2]=op;
    request.packet[4]=core.live.roundToken; request.packet[5]=core.live.phase; request.packet[6]=core.live.team;
    for (int i=0;i<4;++i) request.packet[7+i]=uint8_t(core.generation>>(8*i));
    request.packet[11]=uint8_t(core.question); request.packet[12]=uint8_t(core.question>>8);
    request.packet[13]=1; request.packet[17]=seq;
    ControllerCore::checksum(request.packet);
    return request;
  };
  auto send = [&](const AudioRequest &request) {
    pendingAck=pendingReject=false;
    applyCoreCommand(request);
    assert(pendingAck!=pendingReject);
    return pendingAck;
  };
  for (int op: {3,0,1,5,6}) {
    assert(!send(packet(1,op)) && rejectedSequence==1);
    Arena::sync(arena,core,8000);
    assert(core.live.phase==7 && core.scores[1]==250 && core.scoreJournal.count==1 && cues==0);
  }
  auto transport=packet(1,4);
  transport.packet[3]=1; transport.packet[13]=0; ControllerCore::checksum(transport.packet);
  assert(send(transport)&&pendingSequence==1);
  Arena::defaults(arena);
  arena.stage=Arena::Live; arena.teams=core.teamCount; arena.cat=0; arena.cell=0;
  Arena::prepareBuzz(arena,core,7900);
  assert(send(packet(2,0)) && core.live.phase==2);
  assert(core.press(1,8200)==1);
  const auto verdict=packet(3,0);
  assert(send(verdict));
  Arena::sync(arena,core,8300);
  assert(arena.stage==Arena::Done && core.question==2);
  const unsigned acceptedCues=cues;
  const int result=core.scores[1];
  assert(send(verdict) && pendingSequence==3 && cues==acceptedCues && core.scores[1]==result);
  assert(!send(packet(4,3)));
  arena.stage=Arena::Off;
  core.finishGame(8400);
  assert(send(packet(4,3)) && core.scores[1]==0 && core.live.phase==0);
  Arena::defaults(arena);arena.stage=Arena::Board;arena.teams=4;Arena::park(arena,core,8500);
  core.changeScore(1,250,ScoreJournal::Correct);
  auto config = [&](uint8_t op,uint8_t sub=0) {
    AudioRequest request={};request.epoch=blePeer.epoch;
    core.config(op,request.packet);request.packet[2]=sub;request.packet[17]=5;
    return request;
  };
  auto resize=config(0x6e,2);resize.packet[3]=5;ControllerCore::checksum(resize.packet);
  assert(!send(resize) && core.teamCount==4);
  auto remove=config(0x6e,4);remove.packet[3]=1;remove.packet[4]=4;ControllerCore::checksum(remove.packet);
  assert(!send(remove) && core.teamCount==4);
  auto mask=config(0x6e,3);mask.packet[4]=3;ControllerCore::checksum(mask.packet);
  assert(!send(mask) && core.activeMask==15);
  auto color=config(0x6e,1);color.packet[3]=1;color.packet[4]=1;color.packet[7]=0;ControllerCore::checksum(color.packet);
  assert(!send(color) && core.activeMask==15);
  auto rules=config(0x47);rules.packet[5]=1;ControllerCore::checksum(rules.packet);
  assert(!send(rules));
  AudioRequest fx={};fx.epoch=blePeer.epoch;core.config(0x46,fx.packet);fx.packet[14]++;fx.packet[17]=5;ControllerCore::checksum(fx.packet);
  assert(!send(fx));
  // The real Android lamp editor sends this valid legacy mode packet. Arena
  // must retain ownership even while its buzzer core is parked for the board.
  AudioRequest lamp={};lamp.epoch=blePeer.epoch;core.config(0x48,lamp.packet);
  lamp.packet[2]=1;lamp.packet[17]=5;ControllerCore::checksum(lamp.packet);
  for (const auto stage: {Arena::Setup,Arena::Board,Arena::Written,Arena::Done,Arena::Final}) {
    arena.stage=stage;
    assert(!send(lamp) && !core.lamp.mode && core.scores[1]==250);
    assert(!send(rules) && !send(fx));
  }
  arena.stage=Arena::Board;
  auto rename=config(0x4e,1);rename.packet[3]=0;rename.packet[4]=3;memcpy(rename.packet+5,"New",3);ControllerCore::checksum(rename.packet);
  assert(send(rename) && !strcmp(core.teamNames[1],"New") && core.scoreJournal.count==1 && core.scores[1]==250);
  color.packet[7]=1;color.packet[17]=6;ControllerCore::checksum(color.packet);
  assert(send(color) && core.activeMask==15 && core.colors[1]==0x010000 && core.scoreJournal.count==1);
  arena.stage=Arena::Setup;
  resize.packet[3]=13;resize.packet[17]=7;ControllerCore::checksum(resize.packet);assert(!send(resize));
  resize.packet[3]=1;ControllerCore::checksum(resize.packet);assert(!send(resize));
  resize.packet[3]=5;ControllerCore::checksum(resize.packet);assert(send(resize) && core.teamCount==5 && arena.teams==5);
  arena.stage=Arena::Live;arena.cat=arena.cell=0;arena.result=4;core.live.phase=4;
  assert(!send(packet(8,0)) && arena.result==4 && core.live.phase==4);
  arena.result=0;Arena::prepareBuzz(arena,core,7900);assert(send(packet(8,0)) && core.press(0,8200)==1);
  core.scores[0]=ControllerCore::ScoreMax;const auto count=core.scoreJournal.count;
  assert(!send(packet(9,0)) && core.live.phase==3 && core.scoreJournal.count==count);
  // The dedicated presentation packet works during the answer without
  // copying zero-point Arena rules through the legacy Classic settings packet.
  AudioRequest indicator={};indicator.epoch=blePeer.epoch;core.config(0x74,indicator.packet);
  indicator.packet[3]=2;indicator.packet[4]=81;indicator.packet[17]=9;
  ControllerCore::checksum(indicator.packet);const auto beforeIndicator=core.generation;
  assert(send(indicator) && core.indicatorEffect==2 && core.indicatorSpeed==81);
  assert(core.points==0 && core.live.phase==3 && core.generation==beforeIndicator);
  assert(core.scores[0]==ControllerCore::ScoreMax && core.scoreJournal.count==count);
  indicator.packet[17]=10;indicator.packet[4]=0;ControllerCore::checksum(indicator.packet);
  assert(!send(indicator) && core.indicatorSpeed==81);
  // Editing an unused lamp preset remains presentation-only during Arena.
  core.config(0x48,lamp.packet);lamp.packet[5]=22;lamp.packet[17]=10;ControllerCore::checksum(lamp.packet);
  assert(send(lamp) && !core.lamp.mode && core.lamp.brightness==22 && core.live.phase==3);
  // A damaged complete checkpoint cannot accept an ordinary verdict. The
  // operator's explicit restart is the sole Classic recovery escape.
  // Boot parks a failed recovery exactly as restoreClassicProgress does.
  // Regression: parking between questions (phase 4) rejected Restart too, so
  // the app had no admissible action after a lamp restart.
  arena.stage=Arena::Off;core.live.phase=2;core.dirty=true;core.parkAfterFailedRecovery(8500);recoveryBlocked=true;
  assert(core.live.phase==7 && !core.dirty);
  for (int op: {0,1,5,6}) assert(!send(packet(11,op)) && recoveryBlocked && core.live.phase==7);
  assert(send(packet(11,3)) && !recoveryBlocked && core.live.phase==0);
  puts("PASS production BLE: Arena mode/final/hint and score guards, independent indicators, immediate award, retry ACK, stable roster, rename journal and setup bounds");
}
'''
with tempfile.TemporaryDirectory() as directory:
    src = Path(directory) / "arena_ble.cpp"
    test = Path(directory) / "arena_ble"
    src.write_text(support + command + cases)
    subprocess.run(["g++", "-std=c++11", "-I" + str(runtime), str(src), "-o", str(test)],
                   check=True)
    subprocess.run([str(test)], check=True)
