#pragma once
#include "../arena/ScenarioPackage.h"

namespace Show {
// Translate the operator document into the particular fields the hall draws.
// Never send the private document, stake amounts, draft awards, or private
// result calculations to a read-only / unauthenticated audience client.
inline void projectFields(JsonObject to, JsonObjectConst from, const char *ints, const char *flags) {
  auto copy = [&](const char *list, bool boolean) {
    for (auto at=list; *at;) {
      char key[12]={};
      size_t n=0;while(*at&&*at!=' ')key[n++]=*at++;
      if (*at) ++at;
      auto value=from[key];
      if(boolean){if(value.is<bool>())to[key]=value.as<bool>();}
      else if(!strcmp(key,"s")&&value.is<double>()) {
        // Browser millisecond timestamps exceed 32 bits. Preserve millisecond
        // precision on the wire without enabling a different ArduinoJson ABI.
        const double ms=value.as<double>();
        if(ms>=0&&ms<=9007199254740991.0){char time[20];snprintf(time,sizeof time,"%.0f",ms);to[key]=time;}
      } else if(value.is<int32_t>())to[key]=value.as<int32_t>();
    }
  };
  copy(ints,false); copy(flags,true);
}
inline bool project(const Scenario::Document &source, Scenario::Document &to, bool &scores) {
  const auto in=source.as<JsonObjectConst>();
  if (in.isNull()) return false;
  if (in.size()==0) return true;
  if (!in["v"].is<unsigned>() || in["v"].as<unsigned>()!=2) return false;
  const char *screen=in["screen"]|"title";
  static const char *screens[]={"title","board","question","stakes","chart","finale","prize","present","video"};
  bool known=false; for (const char *name:screens) if (!strcmp(screen,name)) known=true;
  if (!known) return false;
  auto out=to.to<JsonObject>();
  out["v"]=2;out["screen"]=screen;out["page"]=in["page"]|0;out["seq"]=in["seq"]|0;
  const char *game=in["game"]|"";
  const size_t gameLength=strlen(game);
  if (gameLength>1 && gameLength<=32 && game[0]=='g' &&
      strspn(game,"abcdefghijklmnopqrstuvwxyz0123456789")==gameLength) out["game"]=game;
  // R5 edition fingerprint (8 hex): the hall compares it with its own copy.
  const char *edition=in["gh"]|"";
  if(strlen(edition)==8&&strspn(edition,"0123456789abcdef")==8)out["gh"]=edition;
  out["scores"]=in["scores"]|false;out["prize"]=in["prize"]|false;
  scores=(in["scores"]|false)||!strcmp(screen,"chart")||
    (!strcmp(screen,"finale")&&!strcmp(in["finale"]["stage"]|"","run"));
  for(const char *k:{"used","revealed"}) {
    auto values=out.createNestedArray(k);
    for(auto v:in[k].as<JsonArrayConst>())if(v.is<unsigned>()&&v.as<unsigned>()<1200) values.add(v.as<unsigned>());
  }
  auto bets=out.createNestedObject("bets");
  static const char *teams[]={"1","2","3","4","5","6","7","8"};
  for(const char *t:teams)if(in["bets"][t].is<int32_t>()&&in["bets"][t].as<int32_t>()>0)bets[t]=1;
  // Past history is drawn as team-colour dots, not the actual score delta.
  auto hist=out.createNestedObject("hist");
  for(auto entry:in["hist"].as<JsonObjectConst>()){
    const char *key=entry.key().c_str();if(!*key||strspn(key,"0123456789")!=strlen(key)||strlen(key)>4)continue;
    auto v=hist.createNestedObject(key);
    for(const char *t:teams)if(entry.value()[t].is<int32_t>()&&entry.value()[t].as<int32_t>()>0)v[t]=1;
  }
  auto fx=out.createNestedObject("fx");
  for(const char *k:{"double","second"}){
    auto a=fx.createNestedArray(k);
    for(auto v:in["fx"][k].as<JsonArrayConst>())if(v.is<unsigned>()&&v.as<unsigned>()<=8)a.add(v.as<unsigned>());
  }
  fx["shield"]=in["fx"]["shield"]|0;
  fx["guard"]=nullptr;
  if(in["fx"]["guard"].is<JsonObjectConst>())
    projectFields(fx.createNestedObject("guard"),in["fx"]["guard"].as<JsonObjectConst>(),"t left","");
  auto object=[&](const char *key,const char *ints,const char *flags){
    auto from=in[key].as<JsonObjectConst>();
    if(from.isNull()){out[key]=nullptr;return;}
    projectFields(out.createNestedObject(key),from,ints,flags);
  };
  object("q","c i id clue","reveal");
  object("over","n t target s a b","");
  if(!out["over"].isNull())out["over"]["k"]=in["over"]["k"]|"";
  object("present","t s","all video");
  object("video","s","");
  if(!out["video"].isNull())out["video"]["src"]=in["video"]["src"]|"";
  object("finale","s","");
  if(!out["finale"].isNull())out["finale"]["stage"]=in["finale"]["stage"]|"";
  out["last"]=nullptr;
  if(scores&&in["last"].is<JsonObjectConst>()) {
    auto l=out.createNestedObject("last");projectFields(l,in["last"].as<JsonObjectConst>(),"s","");
    auto d=l.createNestedObject("d");
    for(const char *t:teams)if(in["last"]["d"][t].is<int32_t>())d[t]=in["last"]["d"][t].as<int32_t>();
  }
  return !to.overflowed();
}
}
