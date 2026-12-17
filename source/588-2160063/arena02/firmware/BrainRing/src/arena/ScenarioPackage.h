#pragma once
// The editable scenario is data, never executable script. This parser is shared
// by the device and native integration tests. Unknown fields remain in `doc`;
// public projection must explicitly select fields, never serialize this object.
#include "../../backends/wled/src/dependencies/json/ArduinoJson-v6.h"
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <memory>
#include <string>
#ifdef ARDUINO_ARCH_ESP32
#include <esp_heap_caps.h>
#endif

namespace Scenario {
constexpr unsigned MaxBlocks=24, MaxQuestions=300, MaxTeams=32, MaxAbilities=12;
constexpr size_t MaxPackage=96*1024, MaxHeader=12*1024, MaxQuestion=8*1024;
struct Allocator {
  void *allocate(size_t n) {
#ifdef ARDUINO_ARCH_ESP32
    return heap_caps_malloc(n,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
#else
    return malloc(n);
#endif
  }
  void deallocate(void *p) { free(p); }
  void *reallocate(void *p,size_t n) {
#ifdef ARDUINO_ARCH_ESP32
    return heap_caps_realloc(p,n,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT);
#else
    return realloc(p,n);
#endif
  }
};
using Document=BasicJsonDocument<Allocator>;
enum Kind : uint8_t { Buzzer, Cascade, Written, Numeric, Auction, Manual, Info };
enum Effect : uint8_t { ManualEffect, Multiplier, Shield, ExtraAttempt, ExtraTime, Consult, Bonus, Block };
enum BlockTarget : uint8_t { BlockOthers, BlockChosen };
inline const char *kindName(Kind k) { static const char *names[]={"buzzer","cascade","written","numeric","auction","manual","info"}; return names[unsigned(k)<7?unsigned(k):0]; }
inline int choice(JsonVariantConst v,const char *const *values,unsigned n,int fallback=-1) {
  if(v.isNull())return fallback;
  if(!v.is<const char*>())return -1;
  for(unsigned i=0;i<n;++i)if(!strcmp(v.as<const char*>(),values[i]))return int(i);
  return -1;
}
inline int kind(JsonVariantConst v) { static const char *names[]={"buzzer","cascade","written","numeric","auction","manual","info"}; return choice(v,names,7,0); }
inline bool identifier(const char *s) {
  if(!s||!*s||strlen(s)>15)return false;
  for(;*s;++s)if(!((*s>='a'&&*s<='z')||(*s>='A'&&*s<='Z')||(*s>='0'&&*s<='9')||*s=='_'||*s=='.'||*s=='-'))return false;
  return true;
}
inline bool integer(JsonVariantConst v,int32_t lo,int32_t hi) {
  return v.is<int32_t>()&&!v.is<bool>()&&v.as<int32_t>()>=lo&&v.as<int32_t>()<=hi;
}
inline bool optionalInt(JsonObjectConst o,const char *key,int32_t lo,int32_t hi) { return !o.containsKey(key)||integer(o[key],lo,hi); }
inline bool optionalText(JsonObjectConst o,const char *key) { return !o.containsKey(key)||o[key].is<const char*>(); }
inline bool utf8(const char *s,size_t n) {
  for(size_t i=0;i<n;) {
    uint32_t c=uint8_t(s[i++]); if(c<0x80){if(!c)return false;continue;}
    unsigned more=0;uint32_t minimum=0;
    if(c>=0xc2&&c<=0xdf){c&=31;more=1;minimum=0x80;}
    else if(c>=0xe0&&c<=0xef){c&=15;more=2;minimum=0x800;}
    else if(c>=0xf0&&c<=0xf4){c&=7;more=3;minimum=0x10000;}else return false;
    if(i+more>n)return false;
    while(more--){uint8_t b=uint8_t(s[i++]);if((b&0xc0)!=0x80)return false;c=(c<<6)|(b&63);}
    if(c<minimum||c>0x10ffff||(c>=0xd800&&c<=0xdfff))return false;
  }
  return true;
}
inline bool whitespace(char c){return c==' '||c=='\t'||c=='\r'||c=='\n';}
inline bool validStrings(JsonVariantConst value) {
  if(value.is<const char*>()) {
    const char *s=value.as<const char*>();
    return s&&utf8(s,strlen(s));
  }
  if(value.is<JsonArrayConst>()) {
    for(JsonVariantConst child:value.as<JsonArrayConst>())if(!validStrings(child))return false;
  }else if(value.is<JsonObjectConst>()) {
    for(JsonPairConst child:value.as<JsonObjectConst>()) {
      if(!utf8(child.key().c_str(),strlen(child.key().c_str()))||!validStrings(child.value()))return false;
    }
  }
  return true;
}
inline int hexDigit(char c){return c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?c-'a'+10:c>='A'&&c<='F'?c-'A'+10:-1;}
// This ArduinoJson version uses NUL-terminated strings. Reject escapes which
// would truncate an identifier/text, and unpaired UTF-16 surrogates, before it
// decodes the strings. A literal escaped backslash is not a Unicode escape.
inline bool validEscapes(const char *raw,size_t size) {
  bool quoted=false;
  for(size_t i=0;i<size;++i){char c=raw[i];
    if(c=='"'){quoted=!quoted;continue;}
    if(!quoted)continue;
    if(uint8_t(c)<32)return false;
    if(c!='\\')continue;
    if(++i==size)return false;c=raw[i];
    if(c!='u'){if(c!='"'&&c!='\\'&&c!='/'&&c!='b'&&c!='f'&&c!='n'&&c!='r'&&c!='t')return false;continue;}
    if(i+4>=size)return false;unsigned cp=0;
    for(unsigned j=0;j<4;++j){int h=hexDigit(raw[++i]);if(h<0)return false;cp=(cp<<4)|unsigned(h);}
    if(!cp||(cp>=0xdc00&&cp<=0xdfff))return false;
    if(cp>=0xd800&&cp<=0xdbff){
      if(i+6>=size||raw[++i]!='\\'||raw[++i]!='u')return false;unsigned low=0;
      for(unsigned j=0;j<4;++j){int h=hexDigit(raw[++i]);if(h<0)return false;low=(low<<4)|unsigned(h);}
      if(low<0xdc00||low>0xdfff)return false;
    }
  }
  return !quoted;
}
// ArduinoJson deliberately permits trailing input. A package file does not:
// find the complete root value before calling it and reject trailing garbage.
inline size_t objectEnd(const char *s,size_t n) {
  size_t at=0;while(at<n&&whitespace(s[at]))++at;if(at==n||s[at]!='{')return 0;
  unsigned depth=0;bool quoted=false,escape=false;
  for(;at<n;++at){const char c=s[at];if(quoted){if(escape)escape=false;else if(c=='\\')escape=true;else if(c=='"')quoted=false;continue;}
    if(c=='"')quoted=true;else if(c=='{'||c=='[')++depth;else if(c=='}'||c==']'){if(!depth)return 0;if(!--depth)return at+1;}}
  return 0;
}
struct Rules {
  uint16_t answerSeconds=0,writeSeconds=60;
  uint8_t captureSeconds=0,attempts=1,circles=1,falseStart=0,chooser=0,reveal=0;
  uint16_t falseStartPenalty=0,wrong=0,correct=0;
  bool buzzer=true,queue=false,wrongPrice=false,correctPrice=true,cascadeResetAttempts=true,cascadeRestartTimer=true,numericTieAll=true,wrongEndsQuestion=false;
};
inline bool equalRules(const Rules &a,const Rules &b) {
  return a.answerSeconds==b.answerSeconds&&a.writeSeconds==b.writeSeconds&&a.captureSeconds==b.captureSeconds&&
    a.attempts==b.attempts&&a.circles==b.circles&&a.falseStart==b.falseStart&&a.chooser==b.chooser&&a.reveal==b.reveal&&
    a.falseStartPenalty==b.falseStartPenalty&&a.wrong==b.wrong&&a.correct==b.correct&&a.buzzer==b.buzzer&&a.queue==b.queue&&
    a.wrongPrice==b.wrongPrice&&a.correctPrice==b.correctPrice&&a.cascadeResetAttempts==b.cascadeResetAttempts&&
    a.cascadeRestartTimer==b.cascadeRestartTimer&&a.numericTieAll==b.numericTieAll&&a.wrongEndsQuestion==b.wrongEndsQuestion;
}
inline bool applyRules(JsonVariantConst value,Rules &r) {
  if(value.isNull())return true;if(!value.is<JsonObjectConst>())return false;const auto o=value.as<JsonObjectConst>();
  struct Bound{const char *key;int lo,hi;};
  for(const Bound &b:{Bound{"falseStartPenalty",0,9999},{"captureSeconds",0,255},{"answerSeconds",0,3600},{"writeSeconds",0,3600},{"attempts",0,20},{"circles",1,10}})
    if(!optionalInt(o,b.key,b.lo,b.hi))return false;
  for(const char *k:{"buzzer","queue","cascadeResetAttempts","cascadeRestartTimer","wrongEndsQuestion"})if(o.containsKey(k)&&!o[k].is<bool>())return false;
  static const char *fs[]={"ignore","block","penalty","block+penalty"},*cho[]={"host","lastCorrect","rotate"},*rev[]={"onSelect","onOpen","manual"},*tie[]={"all","none"};
  int v=choice(o["falseStart"],fs,4,r.falseStart);if(v<0)return false;r.falseStart=uint8_t(v);
  v=choice(o["chooser"],cho,3,r.chooser);if(v<0)return false;r.chooser=uint8_t(v);
  v=choice(o["reveal"],rev,3,r.reveal);if(v<0)return false;r.reveal=uint8_t(v);
  v=choice(o["numericTie"],tie,2,r.numericTieAll?0:1);if(v<0)return false;r.numericTieAll=v==0;
  if(o.containsKey("wrong")){const auto w=o["wrong"];if(integer(w,0,9999)){r.wrong=w.as<uint16_t>();r.wrongPrice=false;}else if(w.is<const char*>()&&!strcmp(w.as<const char*>(),"price")){r.wrongPrice=true;}else if(w.is<const char*>()&&!strcmp(w.as<const char*>(),"none")){r.wrong=0;r.wrongPrice=false;}else return false;}
  if(o.containsKey("correct")){const auto w=o["correct"];if(integer(w,0,9999)){r.correct=w.as<uint16_t>();r.correctPrice=false;}else if(w.is<const char*>()&&!strcmp(w.as<const char*>(),"price"))r.correctPrice=true;else return false;}
  if(o.containsKey("falseStartPenalty"))r.falseStartPenalty=o["falseStartPenalty"];
  if(o.containsKey("captureSeconds"))r.captureSeconds=o["captureSeconds"];
  if(o.containsKey("answerSeconds"))r.answerSeconds=o["answerSeconds"];
  if(o.containsKey("writeSeconds"))r.writeSeconds=o["writeSeconds"];
  if(o.containsKey("attempts"))r.attempts=o["attempts"];
  if(o.containsKey("circles"))r.circles=o["circles"];
  if(o.containsKey("buzzer"))r.buzzer=o["buzzer"];
  if(o.containsKey("queue"))r.queue=o["queue"];
  if(o.containsKey("cascadeResetAttempts"))r.cascadeResetAttempts=o["cascadeResetAttempts"];
  if(o.containsKey("cascadeRestartTimer"))r.cascadeRestartTimer=o["cascadeRestartTimer"];
  if(o.containsKey("wrongEndsQuestion"))r.wrongEndsQuestion=o["wrongEndsQuestion"];
  return true;
}
struct QuestionRef { uint8_t block=0;uint16_t index=0;int8_t col=-1,row=-1;Kind type=Buzzer;int32_t price=0;Rules rules; };
// Block: the user's opponents ("others") or one chosen opponent cannot answer
// the current question and the following `questions-1` questions.
struct Ability { Effect effect=ManualEffect;int32_t value=0;uint16_t cost=0;uint8_t limit=0,grant=0,types=127;bool visible=true;uint8_t target=BlockOthers,questions=1; };
// Package-level presentation media: same shape as question media, without
// `show`. Bytes are never on the lamp; `sha256` is the cross-device key.
inline bool mediaRef(JsonVariantConst value,bool question=false) {
  auto m=value.as<JsonObjectConst>();static const char *types[]={"image","audio","video","text"},*shows[]={"question","answer","host"};
  if(m.isNull()||choice(m["type"],types,4)<0||(question?choice(m["show"],shows,3,0)<0:m.containsKey("show"))||!optionalText(m,"src")||!optionalText(m,"alt"))return false;
  const char *src=m["src"]|"",*sha=m["sha256"]|"";if(!*src&&!*sha)return false;
  if(m.containsKey("sha256")){if(!m["sha256"].is<const char*>()||strlen(sha)!=64)return false;for(unsigned j=0;j<64;++j)if(!((sha[j]>='0'&&sha[j]<='9')||(sha[j]>='a'&&sha[j]<='f')))return false;}
  return true;
}
inline bool optionalMedia(JsonObjectConst o,const char *key){return !o.containsKey(key)||mediaRef(o[key]);}
inline bool shortText(JsonObjectConst o,const char *key,size_t limit){return !o.containsKey(key)||(o[key].is<const char*>()&&strlen(o[key].as<const char*>())<=limit);}
inline bool person(JsonVariantConst v){auto o=v.as<JsonObjectConst>();return !o.isNull()&&shortText(o,"name",96)&&optionalMedia(o,"photo");}

class Package {
public:
  Document doc;
  QuestionRef questions[MaxQuestions];
  Ability abilities[MaxAbilities];
  uint16_t count=0;
  uint8_t blocks=0,abilityCount=0;
  std::string error;
  Package():doc(512*1024){}
  const char *id()const{return doc["id"]|"";}
  const char *title()const{return doc["title"]|id();}
  JsonObjectConst root()const{return doc.as<JsonObjectConst>();}
  JsonObjectConst block(unsigned i)const{return doc["blocks"][i].as<JsonObjectConst>();}
  JsonObjectConst question(unsigned i)const {if(i>=count)return JsonObjectConst();const auto &q=questions[i];return doc["blocks"][q.block]["questions"][q.index].as<JsonObjectConst>();}
  JsonObjectConst ability(unsigned i)const{return doc["abilities"][i].as<JsonObjectConst>();}
  bool header(Document &out)const {
    out.clear();auto result=out.to<JsonObject>();
    for(JsonPairConst field:root())if(strcmp(field.key().c_str(),"blocks"))result[field.key()]=field.value();
    auto list=result.createNestedArray("blocks");
    for(unsigned i=0;i<blocks;++i){auto row=list.createNestedObject();
      for(JsonPairConst field:block(i))if(strcmp(field.key().c_str(),"questions"))row[field.key()]=field.value();
      row["n"]=block(i)["questions"].size();
    }
    return !out.overflowed();
  }
  bool fail(const std::string &why){error=why;return false;}
  bool load(const char *raw,size_t size) {
    error.clear();count=blocks=abilityCount=0;doc.clear();
    if(!raw||!size||size>MaxPackage||!utf8(raw,size)||!validEscapes(raw,size))return fail("invalid UTF-8 or package size");
    size_t begin=(size>=3&&uint8_t(raw[0])==0xef&&uint8_t(raw[1])==0xbb&&uint8_t(raw[2])==0xbf)?3:0;
    const size_t end=objectEnd(raw+begin,size-begin);if(!end)return fail("invalid package JSON");
    size_t next=begin+end;while(next<size&&whitespace(raw[next]))++next;
    auto parsed=deserializeJson(doc,raw+begin,end,DeserializationOption::NestingLimit(20));
    if(parsed)return fail(std::string("invalid package: ")+parsed.c_str());
    if(next<size){
      if(end>MaxHeader||!doc["blocks"].is<JsonArray>())return fail("invalid JSONL header");
      Document item(64*1024);
      for(JsonObject b:doc["blocks"].as<JsonArray>()){
        if(!integer(b["n"],0,MaxQuestions)||b.containsKey("questions"))return fail("invalid JSONL block count");
        unsigned total=b["n"].as<unsigned>();b.remove("n");auto array=b.createNestedArray("questions");
        for(unsigned i=0;i<total;++i){
          while(next<size&&(raw[next]=='\r'||raw[next]=='\n'))++next;
          size_t limit=next;while(limit<size&&raw[limit]!='\n')++limit;
          const size_t bytes=limit-next;if(!bytes||bytes>MaxQuestion)return fail("missing or oversized question line");
          const size_t stop=objectEnd(raw+next,bytes);if(!stop)return fail("invalid question JSON");
          for(size_t j=stop;j<bytes;++j)if(!whitespace(raw[next+j]))return fail("trailing question data");
          item.clear();if(deserializeJson(item,raw+next,bytes,DeserializationOption::NestingLimit(20)))return fail("invalid question JSON");
          if(!array.add(item.as<JsonVariantConst>()))return fail("scenario memory exhausted");
          next=limit;
        }
      }
      while(next<size&&whitespace(raw[next]))++next;if(next!=size)return fail("extra JSONL questions");
    }else if(doc["blocks"].is<JsonArray>()){
      // A JSONL file containing only info blocks has no question lines.
      for(JsonObject b:doc["blocks"].as<JsonArray>())if(b.containsKey("n")){
        if(!integer(b["n"],0,0)||b.containsKey("questions"))return fail("missing JSONL questions");
        b.remove("n");b.createNestedArray("questions");
      }
    }
    if(doc.overflowed())return fail("scenario memory exhausted");
    return validate();
  }
  bool validate() {
    auto p=doc.as<JsonObjectConst>();
    if(!validStrings(p))return fail("invalid text encoding or embedded NUL");
    if(p.isNull()||!p["format"].is<const char*>()||strcmp(p["format"],"brainring.arena")||!integer(p["version"],1,1)||!identifier(p["id"]|""))return fail("format, version or id invalid");
    for(const char *k:{"title","language","author","description","subtitle"})if(!optionalText(p,k))return fail("package text field invalid");
    if(!optionalMedia(p,"logo")||!optionalMedia(p,"intro"))return fail("invalid logo or intro media");
    if(p.containsKey("final")){
      auto f=p["final"].as<JsonObjectConst>();if(f.isNull()||!shortText(f,"title",240))return fail("invalid final");
      if(f.containsKey("prizes")){if(!f["prizes"].is<JsonArrayConst>()||f["prizes"].size()>MaxTeams)return fail("at most 32 prizes");
        for(JsonVariantConst v:f["prizes"].as<JsonArrayConst>()){auto prize=v.as<JsonObjectConst>();
          if(prize.isNull()||!integer(prize["place"],1,MaxTeams)||!shortText(prize,"title",240)||!optionalMedia(prize,"image"))return fail("invalid prize");}}
    }
    Rules defaults;if(!applyRules(p["rules"],defaults))return fail("package rules invalid");
    if(p.containsKey("teams")){
      if(!p["teams"].is<JsonArrayConst>()||p["teams"].size()>MaxTeams)return fail("teams must be a list of at most 32");
      for(JsonVariantConst t:p["teams"].as<JsonArrayConst>()){
        if(!t.is<JsonObjectConst>())return fail("invalid team");
        if(t.containsKey("name")){if(!t["name"].is<const char*>())return fail("team name must be text");const char *name=t["name"];size_t n=strlen(name);if(!n||n>96)return fail("team name must contain 1..96 UTF-8 bytes");unsigned characters=0;for(size_t i=0;i<n;++i)if((uint8_t(name[i])&0xc0)!=0x80)++characters;if(characters>40)return fail("team name too long");}
        if(t.containsKey("color")&&!validColor(t["color"]))return fail("invalid team color");
        if(!optionalMedia(t,"photo")||!optionalMedia(t,"video")||!shortText(t,"captain",96)||(t.containsKey("mentor")&&!person(t["mentor"])))return fail("invalid team presentation");
        if(t.containsKey("members")){if(!t["members"].is<JsonArrayConst>()||t["members"].size()>16)return fail("at most 16 team members");
          for(JsonVariantConst m:t["members"].as<JsonArrayConst>())if(!person(m))return fail("invalid team member");}
      }
    }
    abilityCount=0;
    if(p.containsKey("abilities")){
      if(!p["abilities"].is<JsonArrayConst>()||p["abilities"].size()>MaxAbilities)return fail("too many abilities");
      for(JsonVariantConst v:p["abilities"].as<JsonArrayConst>()){
        if(!v.is<JsonObjectConst>())return fail("ability must be an object");auto a=v.as<JsonObjectConst>();
        if(!identifier(a["id"]|""))return fail("invalid ability id");
        for(unsigned i=0;i<abilityCount;++i)if(!strcmp(ability(i)["id"]|"",a["id"]|""))return fail("duplicate ability id");
        static const char *effects[]={"manual","multiplier","shield","extraAttempt","extraTime","consult","bonus","block"};
        int effect=choice(a["effect"],effects,8,0);if(effect<0)return fail("invalid ability effect");
        if(!optionalInt(a,"value",-9999,9999)||!optionalInt(a,"cost",0,9999)||!optionalInt(a,"limit",0,99)||!optionalInt(a,"grant",0,99)||!optionalText(a,"title"))return fail("invalid ability values");
        Ability &out=abilities[abilityCount];out=Ability();out.effect=Effect(effect);out.value=a["value"]|0;out.cost=a["cost"]|0;out.limit=a["limit"]|0;out.grant=a["grant"]|0;
        if(out.effect==Multiplier&&(out.value<2||out.value>10))return fail("multiplier must be 2..10");
        if((out.effect==ExtraTime||out.effect==Consult)&&out.value<0)return fail("time must be nonnegative");
        if(out.effect==Block){static const char *targets[]={"others","chosen"};const int target=choice(a["target"],targets,2,0);
          if(target<0||!optionalInt(a,"questions",1,9))return fail("invalid block card");out.target=uint8_t(target);out.questions=uint8_t(a["questions"]|1);}
        else if(a.containsKey("target")||a.containsKey("questions"))return fail("target/questions only apply to block cards");
        if(a.containsKey("public")){if(!a["public"].is<bool>())return fail("invalid ability public flag");out.visible=a["public"];}
        if(a.containsKey("types")){if(!a["types"].is<JsonArrayConst>())return fail("ability types must be a list");out.types=0;for(JsonVariantConst t:a["types"].as<JsonArrayConst>()){int k=kind(t);if(k<0)return fail("invalid ability type");out.types|=uint8_t(1u<<k);}}
        ++abilityCount;
      }
    }
    if(!p["blocks"].is<JsonArrayConst>()||!p["blocks"].size()||p["blocks"].size()>MaxBlocks)return fail("blocks must contain 1..24 entries");
    blocks=uint8_t(p["blocks"].size());count=0;unsigned auxiliary=0;
    Rules variants[48];unsigned variantsCount=0;
    for(unsigned bi=0;bi<blocks;++bi){
      auto b=block(bi);if(b.isNull()||!identifier(b["id"]|""))return fail("invalid block id");
      for(unsigned i=0;i<bi;++i)if(!strcmp(block(i)["id"]|"",b["id"]|""))return fail("duplicate block id");
      static const char *kinds[]={"sequence","board","info"};int bk=choice(b["kind"],kinds,3,0);if(bk<0)return fail("invalid block kind");
      for(const char *k:{"title","text"})if(!optionalText(b,k))return fail("block text field invalid");
      if(!optionalInt(b,"requires",0,MaxQuestions)||(b.containsKey("hidden")&&!b["hidden"].is<bool>()))return fail("invalid block requires/hidden");
      Rules br=defaults;if(!applyRules(b["rules"],br))return fail("block rules invalid");
      auto qs=b["questions"].as<JsonArrayConst>();if(b.containsKey("questions")&&qs.isNull())return fail("questions must be a list");
      if(bk==2&&qs.size())return fail("info block cannot contain questions");
      if(bk==1){
        if(!b["columns"].is<JsonArrayConst>()||!b["columns"].size()||b["columns"].size()>12||!b["rows"].is<JsonArrayConst>()||!b["rows"].size()||b["rows"].size()>16)return fail("invalid board dimensions");
        for(JsonVariantConst c:b["columns"].as<JsonArrayConst>())if(!c.is<const char*>())return fail("board column must be text");
        for(JsonVariantConst r:b["rows"].as<JsonArrayConst>())if(!integer(r,-9999,9999))return fail("invalid board price");
      }
      uint8_t occupied[192]={};
      for(unsigned qi=0;qi<qs.size();++qi){
        if(count>=MaxQuestions)return fail("too many questions");auto q=qs[qi].as<JsonObjectConst>();if(q.isNull()||!identifier(q["id"]|""))return fail("invalid question id");
        for(unsigned old=0;old<count;++old)if(!strcmp(question(old)["id"]|"",q["id"]|""))return fail("duplicate question id");
        QuestionRef &out=questions[count];out=QuestionRef();out.block=uint8_t(bi);out.index=uint16_t(qi);out.rules=br;
        int kt=kind(q["type"]);if(kt<0)return fail("invalid question type");out.type=Kind(kt);
        if(!applyRules(q["rules"],out.rules))return fail("question rules invalid");
        bool known=false;for(unsigned i=0;i<variantsCount;++i)known|=equalRules(variants[i],out.rules);
        if(!known){if(variantsCount==48)return fail("too many distinct rule sets");variants[variantsCount++]=out.rules;}
        if(!optionalInt(q,"price",-9999,9999))return fail("invalid question price");
        if(bk==1){
          if(kt==Info||!integer(q["col"],0,int32_t(b["columns"].size())-1)||!integer(q["row"],0,int32_t(b["rows"].size())-1))return fail("question outside board");
          out.col=q["col"];out.row=q["row"];unsigned cell=unsigned(out.row)*12+unsigned(out.col);if(occupied[cell])return fail("duplicate board cell");occupied[cell]=1;
          out.price=q.containsKey("price")?q["price"].as<int32_t>():b["rows"][unsigned(out.row)].as<int32_t>();
        }else out.price=q["price"]|0;
        for(const char *k:{"title","text","answer","notes","props","category"})if(!optionalText(q,k))return fail("question text field invalid");
        if(!shortText(q,"label",8)||(q.containsKey("hidePrice")&&!q["hidePrice"].is<bool>()))return fail("invalid question label/hidePrice");
        if(measureJson(q)>MaxQuestion)return fail("question exceeds 8 KiB");
        if(q.containsKey("media")){
          if(!q["media"].is<JsonArrayConst>()||q["media"].size()>16)return fail("too many media references");
          for(JsonVariantConst value:q["media"].as<JsonArrayConst>())if(!mediaRef(value,true))return fail("invalid media reference");
        }
        if(kt==Cascade){
          ++auxiliary;if(!q["clues"].is<JsonArrayConst>()||q["clues"].size()<2||q["clues"].size()>8)return fail("cascade needs 2..8 clues");
          for(JsonVariantConst c:q["clues"].as<JsonArrayConst>())if(!c.is<JsonObjectConst>()||!optionalText(c.as<JsonObjectConst>(),"text")||!optionalInt(c.as<JsonObjectConst>(),"price",-9999,9999))return fail("invalid clue");
        }else if(kt==Numeric){
          ++auxiliary;if(q["target"].is<bool>()||!q["target"].is<double>()||!isfinite(q["target"].as<double>()))return fail("numeric target must be finite");
          if(q.containsKey("awards")){if(!q["awards"].is<JsonArrayConst>()||q["awards"].size()>4)return fail("at most four numeric prizes");for(JsonVariantConst a:q["awards"].as<JsonArrayConst>())if(!integer(a,-9999,9999))return fail("invalid numeric prize");}
        }else if(kt==Auction){
          ++auxiliary;auto a=q["auction"].as<JsonObjectConst>();if(q.containsKey("auction")&&a.isNull())return fail("auction must be an object");
          static const char *stakes[]={"points","count"},*wins[]={"bid","price","price+bid"},*judges[]={"best","each"};
          if(choice(a["stake"],stakes,2,0)<0||choice(a["win"],wins,3,0)<0||choice(a["judge"],judges,2,0)<0||!optionalInt(a,"min",0,9999)||!optionalInt(a,"max",0,9999)||!optionalInt(a,"lose",0,9999)||!optionalInt(a,"step",0,9999))return fail("invalid auction rules");
          if(a.containsKey("blind")&&!a["blind"].is<bool>())return fail("invalid auction blind setting");
          if((a["max"]|0)>0&&(a["min"]|0)>(a["max"]|0))return fail("auction min exceeds max");
        }
        ++count;
      }
    }
    if(auxiliary>96)return fail("too many cascade/numeric/auction questions");
    Document head(96*1024);
    if(!header(head)||measureJson(head)>MaxHeader)return fail("header exceeds 12 KiB");
    return true;
  }
  static bool validColor(JsonVariantConst v){if(!v.is<const char*>())return false;const char *s=v;if(strlen(s)!=7||s[0]!='#')return false;for(unsigned i=1;i<7;++i)if(!((s[i]>='0'&&s[i]<='9')||(s[i]>='a'&&s[i]<='f')||(s[i]>='A'&&s[i]<='F')))return false;return true;}
};
} // namespace Scenario
