#pragma once
#include <stdint.h>
// R1/M1: compatibility gate for existing transports. This is not the future
// durable MANAGED_SHOW lease; no new on-wire commands are advertised here.
namespace AuthorityGate {
inline bool bleCoreMutation(bool legacyDesktop, bool otaBusy, bool showHeld) {
  return !legacyDesktop && !otaBusy && !showHeld;
}
inline bool claimsPhoneGame(uint8_t opcode, uint8_t action, bool wasLamp, bool lamp) {
  return !lamp && ((opcode == 0x55 && action != 4) ||
                   (opcode == 0x48 && wasLamp) || (opcode == 0x62 && action == 1));
}
// The auxiliary lane includes actual mutations (startup enters quiz, radio
// binding, router changes and sound/light output). During legacy PC control
// permit only the audited observation commands, not tests or configuration.
inline bool auxiliaryReadOnly(uint8_t op, uint8_t action) {
  switch (op) {
    case 0x60: return action==5;
    case 0x62: case 0x64: return action==0;
    case 0x66: return action==0 || action==6 || action==7;
    case 0x6a: return action==0 || action==6 || action==10 || action==12;
    default: return false;
  }
}
// Only audited diagnostics can enter the legacy lane while show ownership
// is held. Core packet 0x6e mixes reads and writes; keep it closed for now.
inline bool legacyReadDuringShow(uint8_t op,uint8_t action) {
  return auxiliaryReadOnly(op,action);
}
// Existing BRTST002 response codes: 2 = busy, 8 = maintenance hold.
// Admission MUST happen before beginControl(), which can reset the game.
inline uint8_t desktopAdmission(uint8_t op, bool needsControl, bool controlling,
                                bool phoneOwnsGame, bool otaBusy, bool showHeld) {
  // Durable show ownership cannot be bypassed by legacy maintenance/resume
  // opcodes. Allow discovery/status and retiring a passive observer only.
  if (showHeld && op!=0 && op!=6 && !(op==9&&!controlling)) return 8;
  if (otaBusy && op != 0 && op != 6 && op != 12 && op != 13) return 8;
  if (needsControl && !controlling && phoneOwnsGame) return 2;
  return 0;
}
}
