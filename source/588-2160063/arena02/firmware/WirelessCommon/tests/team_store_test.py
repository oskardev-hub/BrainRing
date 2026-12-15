from pathlib import Path
import subprocess,tempfile
r=Path(__file__).resolve().parents[2];u=r/'BrainRing/src/runtime'
s=(u/'TeamStore.cpp').read_text().replace('#include "RuntimeContext.h"','')
stub=r'''
#include "ControllerCore.h"
#include "SettingsRecord.h"
#include <map>
#include <string>
#include <vector>
#include <cassert>
#include <cstdio>
struct Preferences{bool fail=false;std::map<std::string,std::vector<uint8_t>> d;bool begin(const char*,bool){return true;}size_t getBytes(const char*k,void*p,size_t n){if(d[k].size()!=n)return 0;memcpy(p,d[k].data(),n);return n;}size_t putBytes(const char*k,const void*p,size_t n){if(fail)return 0;d[k]=std::vector<uint8_t>((const uint8_t*)p,(const uint8_t*)p+n);return n;}};
namespace BrainRingRuntime{ControllerCore core;}
'''
main=r'''
int main(){using namespace BrainRingRuntime;for(unsigned n: {1u,3u,4u,5u,32u}){core=ControllerCore();assert(core.resizeTeams(n));core.activeMask=1u<<(n-1);strcpy(core.teamNames[31],"Team32");core.colors[31]=0x123456;uint8_t base[700];SettingsRecord::encode(core,base);assert(saveExtraTeams(core));core=ControllerCore();loadExtraTeams();assert(core.teamCount==n);assert(SettingsRecord::decode(base,700,core));loadExtraTeams();assert(core.teamCount==n&&core.activeMask==(1u<<(n-1))&&core.colors[31]==0x123456&&!strcmp(core.teamNames[31],"Team32"));}auto good=teamStore.d["teams"];teamStore.d["teams"][30]^=1;core=ControllerCore();loadExtraTeams();assert(core.teamCount==4);teamStore.d["teams"]=good;teamStore.fail=true;core.resizeTeams(7);assert(!saveExtraTeams(core));puts("PASS production team NVS: counts1/3/4/5/32,extra-only active mask,base settings migration,names/colors,CRC rejection,write failure");}
'''
with tempfile.TemporaryDirectory() as d:
 p=Path(d);(p/'test.cpp').write_text(stub+s+main);subprocess.run(['g++','-std=c++11','-I'+str(r/'WirelessCommon'),'-I'+str(u),str(p/'test.cpp'),'-o',str(p/'test')],check=True);subprocess.run([str(p/'test')],check=True)
