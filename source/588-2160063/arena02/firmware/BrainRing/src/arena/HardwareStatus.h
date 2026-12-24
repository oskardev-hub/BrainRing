#pragma once
#include <stdint.h>
#include "ScenarioPackage.h"
#include "../../../WirelessCommon/Capacity.h"

namespace Scenario {
// What the host needs to know about the paired buttons: one row per role (a
// team or the host), showing the best of its buttons. Display only.
struct HardwareStatus {
  static constexpr unsigned Roles=BrainRadio::HOST_ROLE+1;
  enum State:uint8_t { None,Offline,Asleep,Linked }; // ascending usefulness
  uint8_t input=0; // 1 wired, 2 wireless, 3 both; 0 = not reported
  struct Row {uint8_t state=None,percent=255;} rows[Roles]; // 255 = unknown

  void add(uint8_t role,bool linked,bool sleeping,int percent) {
    if(role>=Roles)return;
    const uint8_t state=linked?Linked:sleeping?Asleep:Offline;
    const uint8_t level=percent<0?255:uint8_t(percent>100?100:percent);
    auto &row=rows[role];
    if(state<row.state||(state==row.state&&(level==255||(row.percent!=255&&level<=row.percent))))return;
    row.state=state;row.percent=level;
  }
  // Lets a poll notice a lost button although the game revision is unchanged.
  // Charge counts in steps of five, so ordinary drift does not resend the state.
  uint32_t signature()const {
    uint32_t h=2166136261u^input;h*=16777619u;
    for(const auto &row:rows){
      h=(h^row.state)*16777619u;
      h=(h^(row.percent==255?255u:row.percent/5u))*16777619u;
    }
    return h?h:1;
  }
  void write(JsonObject out)const {
    out["input"]=input;out["sig"]=signature();
    auto list=out.createNestedArray("buttons");
    for(unsigned role=0;role<Roles;++role)if(rows[role].state){
      auto row=list.createNestedArray();row.add(role);row.add(unsigned(rows[role].state));
      if(rows[role].percent!=255)row.add(rows[role].percent);
    }
  }
  static constexpr size_t MaxJson=64+Roles*12; // worst row: [32,3,100],
};
} // namespace Scenario
