#!/usr/bin/env python3
"""Actual managed checkpoint codec: frozen 530 bytes, int32 state, fail-closed recovery.

The fixture was emitted by ControllerCore at d9d01c75f7ceb5a64ffcfc534861e48c538f694d.
Only LittleFS, the desktop checkpoint and ESP partition I/O are simulated.
"""
from pathlib import Path
import base64
import gzip
import hashlib
import importlib.util
import runpy
import shutil
import struct
import subprocess
import tempfile
import managed_runtime_fixture as managed

ROOT = Path(__file__).resolve().parents[1]
TREE = ROOT / (ROOT / 'source/CURRENT').read_text().strip()  # maintained tree, see scripts/brtree.py
RUNTIME = TREE / 'firmware/BrainRing/src/runtime'
COMMON = TREE / 'firmware/WirelessCommon'
FROZEN_530 = 'H4sIAAAAAAACA+2Xq04DURCG53SLKCEBJKaBFNWkSXe21wfgEdaBW4fDVCC6D1CJQiGRTUACweJOUAgEBgHUYDHD7LblZpqQ/RNC5mtOLzOn+U6T+Tfdsj/2V/7Cj/2lP/fjzZCK5oeA0YIILWihBW20oIMWdNGCHlrQRwvCJloQogWMFkRoQQstaKMFHbSgixb00II+WMDoJDM6yYxOMqOTzOgkMzrJjE4yo5PM6CQzOskROskROslR8X+vDcMwDMMwDMMwCmJvMCBHlUatSvtnQrJ7kJeDUqLPrqk3rW41ryQ1Gs6/5PRBJCNdj0Q3W0I0FoolJolPSUTfxwLvL1d29Bwb5FZklMxOpr2U0nSNrPSnSl9JGuSyCcrmqppXDnWl7nOH0/7084luOlr/PrKSDcACFu95vZMhpbfl3wanTpXZ+bKDTgLNjL4+BfPu/ZL+CHoOprU6bb85db189K8fSqX/dzl5B/U3Wo3QHAAA'

CONTEXT = r'''
#pragma once
#include <atomic>
#include <cstdint>
#include <cstring>
#include "OtaProtocol.h"
#include "esp_ota_ops.h"
#include "fake_fs.h"
#include "ControllerCore.h"
#include "ArenaTournament.h"
inline uint32_t clockMs=5000;
inline uint32_t millis(){return clockMs;}
constexpr int portMAX_DELAY=0;
inline void xSemaphoreTake(int,int){} inline void xSemaphoreGive(int){}
namespace BrainRingRuntime {
inline int lock=0; inline ControllerCore core;
inline Arena::Game checkpointArena;
inline bool operatorArenaActive(){return Arena::active(checkpointArena);}
inline void operatorArenaCheckpointCaptureLocked(Arena::Game&out){out=checkpointArena;Arena::capture(out,core);}
inline void operatorArenaCheckpointRestoreLocked(const Arena::Game&value){checkpointArena=value;}
inline unsigned desktopCheckpointExport(uint8_t*out,unsigned n){if(n<4)return 0;memset(out,0,4);return 4;}
inline bool desktopCheckpointImport(const uint8_t*,unsigned n,uint32_t){return n==4;}
}
'''
MAIN = r'''
#include <cassert>
#include <fstream>
#include <iostream>
#include "ManagedCheckpoint.h"
using namespace BrainRingRuntime;
using namespace ManagedCheckpoint;
int main(int argc,char**argv){
 static_assert(sizeof(Header)==60,"header layout");
 std::string kind=argv[1];
 if(kind=="current"){
  core.scores[0]=200000;core.scores[1]=-1408000;core.live.phase=3;core.live.team=2;
  core.question=42;core.wonAt=4500;core.sequenceValid=true;
  core.scoreJournal.append(42,0,200000,ScoreJournal::Correct);
  assert(capture(clockMs));assert(!memcmp(fsfiles["/managed-game.bin"].data(),"BRGAME03",8));
  core=ControllerCore();held=false;assert(recover()&&restored&&held);
  assert(core.scores[0]==200000&&core.scores[1]==-1408000&&core.scoreJournal.entries[0].delta==200000);
  clockMs=25000;assert(resume(clockMs)&&clockMs-core.wonAt==500&&!core.sequenceValid);
 }else if(kind=="arena"){
  core.scores[0]=163200;core.live.phase=3;core.live.team=2;core.wonAt=4500;
  checkpointArena.stage=uint8_t(std::stoi(argv[2]));checkpointArena.teams=4;
  checkpointArena.timerAt=4000;checkpointArena.timerMs=30000;checkpointArena.timerKind=1;
  checkpointArena.pastorTeam=2;checkpointArena.pastorAt=4100;
  assert(capture(clockMs));const auto stage=checkpointArena.stage;
  core=ControllerCore();checkpointArena=Arena::Game();held=false;
  assert(recover()&&restored&&checkpointArena.stage==stage&&core.live.team==2);
  assert(Arena::timerLeft(checkpointArena,header.captured)==29000);
  clockMs=25000;assert(resume(clockMs));
  assert(checkpointArena.stage==stage&&checkpointArena.scores[0]==163200);
  assert(Arena::timerLeft(checkpointArena,clockMs)==29000&&clockMs-checkpointArena.pastorAt==900);
  assert(clockMs-core.wonAt==500);
 }else if(kind=="arena_mismatch"){
  checkpointArena.stage=Arena::Board;checkpointArena.teams=4;assert(capture(clockMs));
  auto &bytes=fsfiles["/managed-game.bin"];Header h;memcpy(&h,bytes.data(),sizeof h);
  Arena::Game arena;memcpy(&arena,bytes.data()+sizeof h+sizeof(ControllerCore),sizeof arena);arena.scores[0]=999;
  memcpy(bytes.data()+sizeof h+sizeof(ControllerCore),&arena,sizeof arena);
  h.crc=crc(&h,offsetof(Header,crc))^crc(bytes.data()+sizeof h,sizeof(ControllerCore))^
        crc(&arena,sizeof arena)^crc(bytes.data()+sizeof h+h.bytes,h.desktopBytes);
  memcpy(bytes.data(),&h,sizeof h);assert(recover()&&!restored&&held&&!resume(clockMs));
 }else if(kind=="image"){
  const char*old=LEGACY530_MARKER;memcpy(parts[0].bytes.data()+100,old,strlen(old));
  assert(!compatibleImage(&parts[0],1024));
  memcpy(parts[0].bytes.data()+100,ABI_MARKER,sizeof(ABI_MARKER));
  assert(compatibleImage(&parts[0],1024));
 }else{
  std::ifstream f(argv[2],std::ios::binary);
  fsfiles["/managed-game.bin"]={(std::istreambuf_iterator<char>(f)),{}};
  if(kind=="legacy_active")checkpointArena.stage=Arena::Live;
  assert(recover()&&held);
  if(kind=="invalid"||kind=="legacy_active"){
   assert(!restored&&!resume(clockMs)&&LittleFS.exists("/managed-game.bin"));
  }else{
   assert(restored&&core.question==42&&core.live.team==2&&core.live.phase==3);
   assert(core.scores[0]==-9999&&core.scores[1]==32767&&core.scores[2]==-32768&&core.scores[3]==1234);
   if(kind=="journal"){
    assert(core.inputRound==9&&core.inputRoundAt==4000&&core.inputRoundTimed);
    assert(core.scoreJournal.count==3&&core.scoreJournal.next==1004);
    assert(core.scoreJournal.entries[0].delta==1500&&core.scoreJournal.entries[1].delta==-1500);
    assert(core.scoreJournal.entries[1].target==1001&&core.scoreJournal.entries[2].delta==-8000);
   }else assert(core.scoreJournal.count==0&&core.scoreJournal.next==1);
   clockMs=25000;assert(resume(clockMs)&&clockMs-core.wonAt==500&&!core.sequenceValid);
   assert(core.inputRoundTimed&&core.inputRoundAt==clockMs&&!held);
  }
 }
 std::cout<<"PASS managed checkpoint "<<kind<<"\n";
}
'''

def checksum(data):
    h = 2166136261
    for byte in data:
        h = ((h ^ byte) * 16777619) & 0xffffffff
    return h


def checkpoint(raw, abi):
    desktop = bytes(4)
    h = struct.pack('<8sIII33sBHI', b'BRGAME02', len(raw), 5000, len(desktop), abi.encode(), 1, 0, 0)
    crc = checksum(h[:-4]) ^ checksum(raw) ^ checksum(desktop)
    return h[:-4] + struct.pack('<I', crc) + raw + desktop


def check_build_marker(inc):
    # Execute the actual PlatformIO pre-build step against the isolated copy.
    # A host-only marker can pass every round trip yet reject the shipped BIN.
    class BuildEnv:
        def subst(self, key):
            assert key == '$PROJECT_DIR'
            return str(inc.parents[1])

    shutil.copy2(RUNTIME / 'DesktopWifi.cpp', inc / 'DesktopWifi.cpp')
    runpy.run_path(str(TREE / 'firmware/BrainRing/tools/managed_abi.py'),
                   init_globals={'Import': lambda name: None, 'env': BuildEnv()})
    generated = (inc / 'CheckpointAbi.h').read_text()
    assert generated == (RUNTIME / 'CheckpointAbi.h').read_text(), (
        'CheckpointAbi.h differs from the PlatformIO build. Rebuild brainring_s3 '
        'and review the generated ABI before running checkpoint tests.')


def run():
    raw = gzip.decompress(base64.b64decode(FROZEN_530))
    assert len(raw) == 7376 and hashlib.sha256(raw).hexdigest() == '060fe9d3a5010045bac451ba52b7c861fababda24c830bcdf2546ed4f63e8e8c'
    spec = importlib.util.spec_from_file_location('signed_fixture', COMMON / 'tests/signed_button_runtime_test.py')
    fixture = importlib.util.module_from_spec(spec); spec.loader.exec_module(fixture)
    with tempfile.TemporaryDirectory(prefix='br-checkpoint-codec-') as tmp:
        d = Path(tmp); inc = d/'firmware/BrainRing/src/runtime'; inc.mkdir(parents=True)
        common = d/'firmware/WirelessCommon'; shutil.copytree(COMMON, common, ignore=shutil.ignore_patterns('tests'))
        for p in RUNTIME.glob('*.h'): shutil.copy2(p, inc/p.name)
        check_build_marker(inc)
        (inc/'RuntimeContext.h').write_text(CONTEXT)
        (inc/'fake_fs.h').write_text(managed.FS)
        (common/'esp_ota_ops.h').write_text(fixture.FLASH)
        cpp=d/'test.cpp';cpp.write_text(MAIN);exe=d/'test'
        subprocess.run(['g++','-std=c++17','-fsanitize=undefined','-fno-sanitize-recover=all','-I'+str(inc),'-I'+str(common),str(cpp),'-o',str(exe)],check=True)
        for case in ['current','image','arena_mismatch']:subprocess.run([str(exe),case],check=True)
        # Live buzzer, written answers, auction list, and break retain timers.
        for stage in [3,4,7,9]:subprocess.run([str(exe),'arena',str(stage)],check=True)
        cases = [
            ('journal', checkpoint(raw, 'a10ac9e64cf279fb1fcbfd6347a5eb5c')),
            ('journal', checkpoint(raw, 'f9a821cbe058278576eb9b98daffe74d')),
            ('legacy_active', checkpoint(raw, 'a10ac9e64cf279fb1fcbfd6347a5eb5c')),
            ('prefix', checkpoint(raw[:7100], 'adb9dffdc90cb224712ab5d28631595e')),
            ('prefix', checkpoint(raw[:7100], 'ee5c453aaaaa3223a127da03cf7f0ac4')),
            ('prefix', checkpoint(raw[:7112], '90581a45fe2fabcfcf4e4255d59ec8a5')),
            ('invalid', checkpoint(raw, '00000000000000000000000000000000')),
            ('invalid', checkpoint(raw[:-4], 'a10ac9e64cf279fb1fcbfd6347a5eb5c')),
        ]
        bad = bytearray(raw); bad[7112+8+13]=0
        cases.append(('invalid', checkpoint(bad, 'a10ac9e64cf279fb1fcbfd6347a5eb5c')))
        torn = bytearray(cases[0][1]);torn[-1]^=1
        cases.extend([('invalid',torn),('invalid',cases[0][1][:-1])])
        for i,(kind,data) in enumerate(cases):
            p=d/('checkpoint-'+str(i));p.write_bytes(data)
            subprocess.run([str(exe),kind,str(p)],check=True)
        print('PASS frozen 530 + historical imports, int32/Arena exact pause, incompatible/corrupt holds:',len(cases)+7,'scenarios; UBSan')

if __name__ == '__main__':run()
