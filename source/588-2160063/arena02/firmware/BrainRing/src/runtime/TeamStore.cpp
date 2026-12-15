#include "RuntimeContext.h"
#include <memory>
#include <new>
namespace BrainRingRuntime {
namespace {constexpr unsigned EXTRA=BrainRadio::TEAM_CAPACITY-4,SIZE=16+EXTRA*101+4;Preferences teamStore;bool opened=false;
bool open(){if(!opened)opened=teamStore.begin("br-teams381",false);return opened;}
}
bool saveExtraTeams(const ControllerCore&c){
 // Transient heap buffers instead of 2x2.8 KB permanent statics; a failed allocation is a failed save.
 std::unique_ptr<uint8_t[]>buffer(new(std::nothrow)uint8_t[2*SIZE]);if(!buffer)return false;uint8_t*data=buffer.get(),*check=data+SIZE;memset(data,0,SIZE);memcpy(data,"BRT1",4);data[4]=c.teamCount;uint32_t mask=c.activeMask&~15u;memcpy(data+8,&mask,4);
 for(unsigned i=4;i<ControllerCore::TEAMS;i++){unsigned at=16+(i-4)*101;memcpy(data+at,&c.colors[i],4);memcpy(data+at+4,c.teamNames[i],97);}
 uint32_t crc=SettingsRecord::crc(data,SIZE-4);memcpy(data+SIZE-4,&crc,4);
 if(!open())return false;
 if(teamStore.getBytes("teams",check,SIZE)==SIZE&&!memcmp(check,data,SIZE))return true;
 return teamStore.putBytes("teams",data,SIZE)==SIZE&&teamStore.getBytes("teams",check,SIZE)==SIZE&&!memcmp(check,data,SIZE);
}
void loadExtraTeams(){
 std::unique_ptr<uint8_t[]>buffer(new(std::nothrow)uint8_t[SIZE]);if(!buffer)return;uint8_t*data=buffer.get();if(!open()||teamStore.getBytes("teams",data,SIZE)!=SIZE||memcmp(data,"BRT1",4)||data[4]<1||data[4]>ControllerCore::TEAMS)return;
 uint32_t crc;memcpy(&crc,data+SIZE-4,4);if(crc!=SettingsRecord::crc(data,SIZE-4))return;
 for(unsigned i=4;i<ControllerCore::TEAMS;i++){const char*n=(const char*)data+16+(i-4)*101+4;if(!ControllerCore::validName(n,strnlen(n,97)))return;}
 uint32_t mask;memcpy(&mask,data+8,4);uint32_t allowed=data[4]==32?0xffffffffu:(1u<<data[4])-1;
 if((mask&~15u)&~allowed)return;
 core.teamCount=data[4];core.activeMask=(core.activeMask&15u&allowed)|(mask&~15u);if(!core.activeMask)core.activeMask=1;
 for(unsigned i=4;i<ControllerCore::TEAMS;i++){unsigned at=16+(i-4)*101;memcpy(&core.colors[i],data+at,4);memcpy(core.teamNames[i],data+at+4,97);}
 core.refreshMask();
}
}
