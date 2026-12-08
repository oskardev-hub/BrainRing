#include "../src/runtime/WiredPull.h"
#include <cassert>
#include <cstdio>
int main(){uint8_t current=WiredPull::Off,persisted=0,pins=0;int writes=0,applies=0;bool failStore=false,failApply=false;
 auto save=[&](uint8_t v){++writes;if(failStore&&v!=current)return false;persisted=v;return true;};
 auto apply=[&](uint8_t v){++applies;pins=v;return !(failApply&&v!=current);};
 assert(WiredPull::sanitize(255)==0);assert(!WiredPull::change(current,2,save,apply));assert(writes==0&&applies==0);
 assert(WiredPull::change(current,1,save,apply));assert(current==1&&pins==1&&persisted==1);
 assert(WiredPull::change(current,1,save,apply));assert(writes==1&&applies==1);
 failApply=true;assert(!WiredPull::change(current,0,save,apply));assert(current==1&&persisted==1&&pins==1);failApply=false;
 failStore=true;assert(!WiredPull::change(current,0,save,apply));assert(current==1&&persisted==1&&pins==1);failStore=false;
 assert(WiredPull::change(current,0,save,apply));assert(current==0&&persisted==0&&pins==0);puts("PASS wired pull on/off, invalid input, idempotency, rollback on storage and GPIO failure");}
