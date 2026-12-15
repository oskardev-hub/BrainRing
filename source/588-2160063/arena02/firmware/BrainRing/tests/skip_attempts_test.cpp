#include "../src/runtime/SettingsRecord.h"
#include <cassert>
#include <initializer_list>
int main() {
  for(int limit : {0,1,3,255}) {
    ControllerCore c; c.autoAdvance=false; c.attemptLimit=limit; c.activeMask=1; c.refreshMask();
    c.button(false,1);
    for(int n=1;n<=(limit?limit:300);n++) {
      assert(c.press(0,n*10)==1);
      c.button(true,n*10+1);
      assert(c.attempts[0]==(n>255?255:n));
      assert(c.eligible(0)==(!limit || n<limit));
    }
    if(limit){assert(c.press(0,4000)==-1);assert(c.live.mask==0);}
    c.reading(true);assert(c.attempts[0]==0&&c.eligible(0));
    uint8_t data[SettingsRecord::SIZE];SettingsRecord::encode(c,data);ControllerCore restored;
    assert(SettingsRecord::decode(data,sizeof(data),restored)&&restored.attemptLimit==limit);
  }
  for(int phase : {0,2,3,6}) for(bool automatic : {true,false}) {
    ControllerCore c;c.autoAdvance=automatic;c.live.phase=phase;c.setTeam(phase==3||phase==6?0:-1);c.scores[0]=7;c.attempts[0]=1;c.queueCount=1;c.queue[0]=1;
    c.skipQuestion(100);assert(c.question==2&&c.live.phase==0&&c.scores[0]==7&&c.attempts[0]==0&&c.queueCount==0);
  }
  ControllerCore final; final.maxQuestions=1;final.skipQuestion(1);assert(final.live.phase==7&&final.question==1);
  ControllerCore c;uint8_t cmd[20]={0x55,4,6};c.remoteEnabled=true;cmd[4]=c.live.roundToken;cmd[5]=0;cmd[6]=0;cmd[17]=1;ControllerCore::checksum(cmd);
  assert(c.accept(cmd,20,10)&&c.question==2);assert(c.accept(cmd,20,11)&&c.question==2);
  cmd[17]=2;ControllerCore::checksum(cmd);assert(!c.accept(cmd,20,12)&&c.question==2);
  c.reading(false);c.button(false,20);c.press(0,21);c.press(1,22);c.attemptLimit=3;c.button(true,23);assert(c.live.team==2&&c.attempts[0]==1&&c.eligible(0));
}
