#include "OriginalProjection.h"
#include "OriginalShow.h"
#include "OperatorApi.h"
#include <cstdio>
#define CHECK(x) do{if(!(x)){printf("FAIL %d: %s\n",__LINE__,#x);return 1;}}while(0)
int main(){
  Scenario::Document in(24000),out(24000);
  CHECK(!deserializeJson(in,R"({"v":2,"screen":"question","game":"g01abc","scores":false,"bets":{"1":742,"2":0},"q":{"c":2,"i":0,"reveal":false,"answer":"hidden answer"},"hist":{"12":{"1":300,"2":-100}},"award":{"1":400},"res":{"1":-1},"fx":{"guard":{"t":2,"left":2,"by":1},"double":[1],"second":[2]},"last":{"s":1767360054321,"d":{"1":300}},"present":{"s":1767360054321,"all":true}})"));
  bool scores=false;CHECK(Show::project(in,out,scores));CHECK(!scores);
  CHECK(!strcmp(out["game"]|"","g01abc"));
  CHECK(out["bets"]["1"]==1&&out["bets"]["2"].isNull());
  CHECK(out["q"]["c"]==2&&out["q"]["answer"].isNull()&&out["q"]["reveal"]==false);
  CHECK(out["hist"]["12"]["1"]==1&&out["hist"]["12"]["2"].isNull());
  CHECK(out["award"].isNull()&&out["res"].isNull()&&out["last"].isNull());
  CHECK(out["fx"]["guard"]["t"]==2&&out["fx"]["guard"]["by"].isNull());
  CHECK(!strcmp(out["present"]["s"]|"","1767360054321"));
  char json[Show::DocMax+1]={},response[Show::DocMax+2200]={};serializeJson(out,json,sizeof json);
  ControllerCore core;Show::State st;Show::enter(st,core,1);core.scores[0]=1234;
  OperatorApi::Out reply(response,sizeof response);Show::state(reply,st,core,1,true,scores,json);
  CHECK(!strstr(response,"\"score\"")&&!strstr(response,"1234")&&!strstr(response,"742")&&!strstr(response,"hidden answer"));
  in["game"]="invalid id";CHECK(Show::project(in,out,scores)&&out["game"].isNull());
  in["screen"]="chart";CHECK(Show::project(in,out,scores)&&scores);
  in["screen"]="finale";in["finale"]["stage"]="ask";CHECK(Show::project(in,out,scores)&&!scores);
  in["finale"]["stage"]="run";CHECK(Show::project(in,out,scores)&&scores);
  in["screen"]="unrecognized";CHECK(!Show::project(in,out,scores));
  puts("PASS Original audience projection");
}
