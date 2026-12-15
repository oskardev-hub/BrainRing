#include <cstddef>
#include "../src/runtime/ArtNetDiscovery.h"
#include <cassert>
#include <cstdio>
int main(){ArtNetDiscovery d;uint8_t b[239]={};memcpy(b,"Art-Net",7);b[9]=0x21;b[19]=4;b[173]=1;b[174]=0x40;b[186]=0;b[201]=1;b[211]=1;uint8_t ip[4]={192,168,1,10};
 assert(!d.receive(b,200,ip,64,1));assert(!d.receive(b,239,ip,65,1));assert(d.receive(b,239,ip,64,100));assert(d.peers[0].used&&d.peers[0].ip[3]==10);
 ip[3]=20;assert(d.receive(b,239,ip,64,500));assert(d.peers[0].ip[3]==20&&!d.peers[1].used); // DHCP address change of the same MAC/bind index.
 d.expire(10500);assert(d.peers[0].used);d.expire(10501);assert(!d.peers[0].used);
 for(int i=0;i<8;i++){ip[3]=i+1;b[201]=i+1;assert(d.receive(b,239,ip,64,20000));}ip[3]=30;b[201]=30;assert(!d.receive(b,239,ip,64,20000));
 d.clear();b[174]=0x80;b[190]=0;assert(d.receive(b,239,ip,64,0xfffffff0));d.expire(50);assert(d.peers[0].used);d.expire(20000);assert(!d.peers[0].used);
 b[173]=255;b[174]=0;b[175]=0;b[176]=0;b[177]=0;assert(!d.receive(b,239,ip,64,1));
 puts("PASS ArtPollReply parsing, universe and direction filters, truncated input, DHCP MAC migration, bounded subscriber table, TTL and millis rollover");}
