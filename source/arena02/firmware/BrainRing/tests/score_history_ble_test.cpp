#include "../src/runtime/ScopedBle.h"
#include <cassert>
#include <cstdio>
int main(int argc,char **argv){
 ControllerCore c;
 c.remoteEnabled=true;c.autoAdvance=false;c.points=5;c.question=9;
 c.reading(false,10,true);
 assert(c.button(false,11)==3&&c.press(1,12)==1&&c.button(false,13)==6);
 assert(c.scores[1]==5&&c.live.phase==4);
 uint8_t board[20],history[ScoreHistoryWire::Size],packet[20];
 ScopedBle::snapshot(c,board,14);
 ScoreHistoryWire::encode(history,c.scoreJournal,c.generation,true,true);
 if(argc==1){
  for(auto v:board)printf("%02x",v);for(auto v:history)printf("%02x",v);puts("");return 0;
 }
 assert(strlen(argv[1])==40);
 for(unsigned i=0;i<20;i++){unsigned v;assert(sscanf(argv[1]+i*2,"%2x",&v)==1);packet[i]=v;}
 auto stale=c;stale.changeScore(0,1,ScoreJournal::Correct);
 assert(!stale.accept(packet,20,15));
 auto legacy=c;auto legacyPacket=packet[13];packet[13]=0;ControllerCore::checksum(packet);
 assert(!legacy.accept(packet,20,15));
 packet[13]=legacyPacket;ControllerCore::checksum(packet);
 assert(c.accept(packet,20,15)&&c.scores[1]==0&&c.question==9&&c.live.phase==4);
 assert(c.scoreJournal.count==2&&c.scoreJournal.entries[1].reason==ScoreJournal::Compensation);
 assert(c.accept(packet,20,16)&&c.scoreJournal.count==2);
 ScoreHistoryWire::encode(history,c.scoreJournal,c.generation,false,false);
 for(unsigned i=3;i<ScoreHistoryWire::Size-1;i++)assert(!history[i]);
 puts("PASS Android encoded scoped score compensation, stale/legacy rejection, exact retry, unavailable history redaction");
}
