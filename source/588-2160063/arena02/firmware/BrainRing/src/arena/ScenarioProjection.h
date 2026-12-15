#pragma once
// Explicit DTOs for operator and audience. Never clone Package::root() into
// an audience response: unknown extension fields can contain host secrets.
#include "ScenarioEngine.h"
#include <algorithm>
#include <string>

namespace Scenario {
constexpr size_t MaxProjection = 32 * 1024;

inline void projectionText(JsonObject out,const char *key,const char *value,size_t limit=SIZE_MAX) {
  if(!value)return;
  size_t n=strlen(value);
  if(n>limit){n=limit;while(n&&(uint8_t(value[n])&0xc0)==0x80)--n;}
  out[key]=std::string(value,n);
}
inline void projectionField(JsonObject out,JsonObjectConst source,const char *key,size_t limit=SIZE_MAX) {
  if(source[key].is<const char*>())projectionText(out,key,source[key].as<const char*>(),limit);
}
// Presentation extensions are untrusted. Only a fixed question-mark label and
// a strict boolean may cross the projection boundary; never copy free-form ext.
inline const char *projectionBoardLabel(JsonObjectConst source) {
  if(source["label"].is<const char*>()&&*source["label"].as<const char*>())return source["label"].as<const char*>(); // validated <=8 bytes
  JsonVariantConst value=source["ext"]["original_question"]["board_cell_label"];
  return value.is<const char*>()&&!strcmp(value.as<const char*>(),"?")?"?":nullptr;
}
inline bool projectionHidePrice(JsonObjectConst source) {
  if(source["hidePrice"].is<bool>())return source["hidePrice"].as<bool>();
  JsonVariantConst value=source["ext"]["original_question"]["hide_points"];
  return value.is<bool>()&&value.as<bool>();
}
inline const char *projectionEffect(Effect e) {
  static const char *names[]={"manual","multiplier","shield","extraAttempt","extraTime","consult","bonus","block"};
  return names[unsigned(e)<8?unsigned(e):0];
}
inline const char *projectionViewName(uint8_t view) {
  static const char *names[]={"auto","scores","board","blank","logo","team","intro","dice","final","prize"};
  return names[view<=LastView?view:0];
}
inline void projectionMedia(JsonObject parent,const char *key,JsonVariantConst source) {
  auto m=source.as<JsonObjectConst>();if(m.isNull())return;auto item=parent.createNestedObject(key);
  for(const char *k:{"type","src","sha256","alt"})projectionField(item,m,k,240);
}
inline void projectionPerson(JsonObject out,JsonObjectConst source) {
  projectionField(out,source,"name",96);if(source.containsKey("photo"))projectionMedia(out,"photo",source["photo"]);
}
inline bool teamBlocked(const Game &g,unsigned t) {return sittingOut(g,int(t))&&g.q>=0&&g.phase!=Idle&&g.phase!=Resolved;}
// Competition ranking of active teams, best first: equal scores share a place.
inline unsigned projectionRanking(const ControllerCore &core,uint8_t *order,uint8_t *place) {
  unsigned count=0;
  for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i)if(core.activeMask&(uint32_t(1)<<i))order[count++]=uint8_t(i);
  std::sort(order,order+count,[&](unsigned x,unsigned y){return core.scores[x]!=core.scores[y]?core.scores[x]>core.scores[y]:x<y;});
  for(unsigned i=0;i<count;++i)place[i]=uint8_t(i&&core.scores[order[i]]==core.scores[order[i-1]]?place[i-1]:i+1);
  return count;
}
inline JsonObjectConst projectionPrize(const Package &p,unsigned place) {
  for(JsonObjectConst prize:p.root()["final"]["prizes"].as<JsonArrayConst>())if((prize["place"]|0)==int(place))return prize;
  return JsonObjectConst();
}
inline void projectionTimer(JsonObject out,const Timer &timer,uint32_t now,bool paused) {
  out["left"]=timerLeft(timer,now);out["total"]=timer.total;out["running"]=timer.running&&!paused;
}
inline void projectionTeam(JsonObject out,const ControllerCore &core,unsigned i) {
  projectionText(out,"name",core.teamNames[i]);
  char color[8];snprintf(color,sizeof color,"#%06lx",static_cast<unsigned long>(core.colors[i]&0xffffff));
  out["color"]=std::string(color);out["active"]=bool(core.activeMask&(uint32_t(1)<<i));out["score"]=core.scores[i];
}
inline void projectionBlock(JsonObject out,JsonObjectConst block,bool details,bool infoText) {
  projectionField(out,block,"id",15);projectionField(out,block,"title",160);
  out["kind"]=std::string(block["kind"]|"sequence");
  if(details){
    if(block["columns"].is<JsonArrayConst>()){
      auto columns=out.createNestedArray("columns");
      for(JsonVariantConst value:block["columns"].as<JsonArrayConst>())columns.add(std::string(value.as<const char*>()?value.as<const char*>():""));
    }
    if(block["rows"].is<JsonArrayConst>())out["rows"]=block["rows"];
  }
  if(infoText)projectionField(out,block,"text");
}

// Shared show stage for operator and hall screen. Only presentation fields
// selected here cross the boundary; host notes never do.
inline void projectionStage(JsonObject out,const Game &g,const Package &p,const ControllerCore &core,bool audience) {
  out["view"]=projectionViewName(g.view);
  if(g.view==TeamView&&g.show.viewTeam>=0&&unsigned(g.show.viewTeam)<core.teamCount){
    const unsigned t=unsigned(g.show.viewTeam);auto team=out.createNestedObject("team");team["index"]=t;projectionTeam(team,core,t);
    auto source=p.root()["teams"][t].as<JsonObjectConst>();
    if(!source.isNull()){
      for(const char *k:{"photo","video"})if(source.containsKey(k))projectionMedia(team,k,source[k]);
      projectionField(team,source,"captain",96);
      if(source["mentor"].is<JsonObjectConst>())projectionPerson(team.createNestedObject("mentor"),source["mentor"]);
      if(source["members"].is<JsonArrayConst>()){auto members=team.createNestedArray("members");
        for(JsonObjectConst m:source["members"].as<JsonArrayConst>())projectionPerson(members.createNestedObject(),m);}
    }
  }
  if(g.view==IntroView&&p.root().containsKey("intro"))projectionMedia(out,"intro",p.root()["intro"]);
  if(g.show.diceCount){auto dice=out.createNestedObject("dice");dice["seq"]=g.show.diceSeq;dice["sides"]=g.show.diceSides;
    auto values=dice.createNestedArray("values");for(unsigned i=0;i<g.show.diceCount;++i)values.add(g.show.dice[i]);}
  if(g.view!=FinalView&&g.view!=PrizeView&&g.state!=Finished)return;
  uint8_t order[MaxTeams],place[MaxTeams];const unsigned count=projectionRanking(core,order,place);
  auto final=out.createNestedObject("final");final["shown"]=g.show.finalShown;final["total"]=count;
  projectionField(final,p.root()["final"].as<JsonObjectConst>(),"title",240);
  auto ranking=final.createNestedArray("ranking");
  // The hall reveals places from last to first; hidden places are omitted.
  for(unsigned i=0;i<count;++i){if(audience&&i+g.show.finalShown<count)continue;
    auto row=ranking.createNestedObject();row["team"]=order[i];row["place"]=place[i];row["score"]=core.scores[order[i]];
    auto prize=projectionPrize(p,place[i]);if(prize["title"].is<const char*>())projectionText(row,"prize",prize["title"].as<const char*>(),240);
  }
  if(g.view==PrizeView){auto prizes=out.createNestedArray("prizes");
    for(JsonObjectConst prize:p.root()["final"]["prizes"].as<JsonArrayConst>()){
      if(g.show.prize>=0&&(prize["place"]|0)!=g.show.prize+1)continue;
      auto item=prizes.createNestedObject();item["place"]=prize["place"]|0;projectionField(item,prize,"title",240);
      if(prize.containsKey("image"))projectionMedia(item,"image",prize["image"]);}
  }
}
inline void journalEntry(JsonObject out,const JournalEntry &entry) {
  out["seq"]=entry.seq;out["kind"]=journalName(JournalKind(entry.kind));out["team"]=entry.team;
  out["delta"]=entry.delta;out["q"]=entry.q;out["undone"]=bool(entry.flags&Undone);
  out["undoable"]=!(entry.flags&(Undone|Consumed))&&entry.kind<=Grant;
  if(entry.target)out["target"]=entry.target;
  if(entry.ability!=255)out["ability"]=entry.ability;
  if(entry.count)out["count"]=entry.count;
  if(entry.reason[0])projectionText(out,"reason",entry.reason,sizeof(entry.reason)-1);
}

inline bool privateState(Document &doc,const Game &g,const Package *package,const ControllerCore &core,
                         uint32_t boot,uint32_t now,bool persisted,size_t free) {
  doc.clear();auto root=doc.to<JsonObject>();
  root["boot"]=boot;root["rev"]=g.rev;root["api"]=1;root["mode"]=active(g)?"arena":core.lamp.mode?"lamp":"classic";
  auto persist=root.createNestedObject("persist");persist["ok"]=persisted;persist["free"]=free;
  auto teams=root.createNestedArray("teams");
  for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i){
    auto team=teams.createNestedObject();projectionTeam(team,core,i);
    if(active(g)&&package){
      team["eligible"]=eligible(g,core,int(i));team["blocked"]=teamBlocked(g,i);team["blockedFor"]=g.show.blockLeft[i];
      // Index tuples avoid repeating each 15-byte ability id 32 times. The
      // header is the authoritative index-to-id/title mapping.
      auto cards=team.createNestedArray("cards");
      for(unsigned a=0;a<package->abilityCount;++a)if(g.cards[i][a].have||g.cards[i][a].used){
        auto card=cards.createNestedArray();card.add(a);card.add(g.cards[i][a].have);card.add(g.cards[i][a].used);
      }
    }
  }
  if(!active(g)){root["arena"]=nullptr;return !doc.overflowed()&&measureJson(doc)<=MaxProjection;}
  auto a=root.createNestedObject("arena");
  a["session"]=g.sessionId;projectionText(a,"scenario",g.scenario);
  projectionText(a,"title",package?package->title():g.scenario,240);
  a["state"]=g.state==Finished?"finished":"running";a["rehearsal"]=g.rehearsal;
  a["phase"]=phaseName(Phase(g.phase));a["paused"]=g.paused;a["technical"]=g.technical||!package;
  a["packageMissing"]=!package;a["block"]=g.block;a["q"]=g.q;a["player"]=g.player;a["chooser"]=g.chooser;
  a["type"]=package&&g.q>=0&&g.q<package->count?kindName(package->questions[g.q].type):"info";
  a["price"]=g.price;a["circle"]=g.circle?g.circle-1:0;a["circles"]=g.rules.circles;
  a["clue"]=g.clue;a["clues"]=g.clues;a["textShown"]=g.textShown;a["answerShown"]=g.answerShown;
  a["answerExpired"]=g.answerExpired;a["view"]=projectionViewName(g.view);
  auto rules=a.createNestedObject("rules");rules["buzzer"]=g.rules.buzzer;
  projectionTimer(a.createNestedObject("timer"),g.timer,now,g.paused||!package);
  if(g.consultTeam>=0&&g.consultTeam<core.teamCount&&timerLeft(g.consult,now)){
    auto consult=a.createNestedObject("consult");consult["team"]=g.consultTeam;consult["left"]=timerLeft(g.consult,now);
    projectionTimer(consult,g.consult,now,g.paused||!package);
  }
  auto header=a.createNestedObject("header");auto blocks=header.createNestedArray("blocks");
  auto headerAbilities=header.createNestedArray("abilities");auto abilities=a.createNestedArray("abilities");
  auto questions=a.createNestedArray("questions");auto status=a.createNestedArray("status");
  if(package){
    for(unsigned i=0;i<package->blocks;++i){auto block=blocks.createNestedObject();projectionBlock(block,package->block(i),i==g.block,i==g.block);
      const auto source=package->block(i);if(source.containsKey("requires"))block["requires"]=source["requires"].as<unsigned>();
      if(source["hidden"]|false)block["hidden"]=true;block["locked"]=!blockOpen(g,*package,i);}
    projectionStage(a.createNestedObject("stage"),g,*package,core,false);a["played"]=played(g);
    for(unsigned i=0;i<package->abilityCount;++i){
      auto source=package->ability(i);auto h=headerAbilities.createNestedObject();
      projectionField(h,source,"id");projectionField(h,source,"title",160);
      auto ability=abilities.createNestedObject();projectionField(ability,source,"id");
      const auto &value=package->abilities[i];ability["effect"]=projectionEffect(value.effect);
      ability["value"]=value.value;ability["cost"]=value.cost;ability["limit"]=value.limit;
      if(value.effect==Block){ability["target"]=value.target==BlockChosen?"chosen":"others";ability["questions"]=value.questions;}
    }
    for(unsigned i=0;i<package->count;++i){
      const auto source=package->question(i);auto q=questions.createNestedArray();q.add(std::string(source["id"]|""));
      const auto &ref=package->questions[i];q.add(ref.block);q.add(ref.col);q.add(ref.row);q.add(ref.price);status.add(g.status[i]);
      const char *label=projectionBoardLabel(source);const bool hidePrice=projectionHidePrice(source);
      if(label||hidePrice){q.add(label);if(hidePrice)q.add(true);}
    }
  }
  auto entries=a.createNestedArray("entries");
  for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i){
    const auto &value=g.entries[i];auto e=entries.createNestedObject();e["team"]=i;
    if(value.hasValue)e["value"]=value.value;if(value.hasBid)e["bid"]=value.bid;
    static const char *marks[]={"none","correct","wrong","points"};e["mark"]=marks[value.mark<4?value.mark:0];
    if(value.mark==PointsMark)e["points"]=value.points;
  }
  a["journalTotal"]=g.nextSeq?g.nextSeq-1:0;
  a["journalShown"]=0;auto journal=a.createNestedArray("journal");
  if(doc.overflowed()||measureJson(doc)>MaxProjection)return false;
  // The full append-only journal is downloadable. Select the newest tail
  // which fits the documented response bound, then emit it chronologically.
  size_t bytes=measureJson(doc)+32;unsigned take=0;Document item(2048);
  for(unsigned i=g.journalCount;i>0&&take<JournalCapacity;--i){
    item.clear();journalEntry(item.to<JsonObject>(),g.journal[i-1]);
    const size_t n=measureJson(item)+1;if(bytes+n>MaxProjection)break;bytes+=n;++take;
  }
  for(unsigned i=g.journalCount-take;i<g.journalCount;++i)journalEntry(journal.createNestedObject(),g.journal[i]);
  a["journalShown"]=take;
  return !doc.overflowed()&&measureJson(doc)<=MaxProjection;
}

inline const char *publicView(const Game &g,const Package *package) {
  if(!active(g))return "logo";
  if(!package)return "pause";
  if(g.view==BlankView)return "blank";if(g.view==LogoView)return "logo";
  if(g.view>=TeamView)return projectionViewName(g.view); // explicit show scene, also after finish
  if(g.state==Finished)return "results";
  if(g.paused||g.technical)return "pause";
  if(g.view==ScoresView)return "scores";if(g.view==BoardView)return "board";
  if(g.q>=0)return "question";
  const char *kind=package->block(g.block)["kind"]|"sequence";
  return !strcmp(kind,"board")?"board":!strcmp(kind,"info")?"intro":"logo";
}
inline bool publicState(Document &doc,const Game &g,const Package *package,const ControllerCore &core,
                        uint32_t boot,uint32_t now) {
  doc.clear();auto root=doc.to<JsonObject>();
  root["boot"]=boot;root["rev"]=g.rev;root["session"]=active(g)?g.sessionId:0;
  root["mode"]=active(g)?"arena":"lamp";root["view"]=publicView(g,package);
  root["phase"]=phaseName(Phase(g.phase));root["block"]=g.block;root["team"]=g.player;
  root["technical"]=active(g)&&(g.technical||!package);
  projectionText(root,"title",package?package->title():active(g)?g.scenario:"",240);
  auto teams=root.createNestedArray("teams");
  for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i){auto team=teams.createNestedObject();projectionTeam(team,core,i);if(active(g)&&teamBlocked(g,i))team["blocked"]=true;}
  if(!active(g)||!package)return !doc.overflowed()&&measureJson(doc)<=MaxProjection;
  projectionField(root,package->root(),"subtitle",240);if(package->root().containsKey("logo"))projectionMedia(root,"logo",package->root()["logo"]);
  projectionStage(root.createNestedObject("stage"),g,*package,core,true);
  auto scenario=root.createNestedObject("scenario");auto blocks=scenario.createNestedArray("blocks");
  for(unsigned i=0;i<package->blocks;++i){
    auto block=blocks.createNestedObject();
    if(i==g.block)projectionBlock(block,package->block(i),true,!strcmp(publicView(g,package),"intro"));
  }
  auto abilities=scenario.createNestedArray("abilities");
  for(unsigned i=0;i<package->abilityCount;++i)if(package->abilities[i].visible){
    auto ability=abilities.createNestedObject();projectionField(ability,package->ability(i),"id");projectionField(ability,package->ability(i),"title",160);
  }
  auto cells=root.createNestedArray("cells");
  for(unsigned i=0;i<package->count;++i){const auto &q=package->questions[i];if(q.block==g.block&&q.col>=0&&q.row>=0){
    auto cell=cells.createNestedArray();cell.add(i);cell.add(q.col);cell.add(q.row);cell.add(q.price);cell.add(g.status[i]!=0);
    if(const char *label=projectionBoardLabel(package->question(i)))cell.add(label);
  }}
  if(g.state==Finished){
    uint8_t order[MaxTeams];unsigned count=0;
    for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i)if(core.activeMask&(uint32_t(1)<<i))order[count++]=i;
    std::sort(order,order+count,[&](unsigned x,unsigned y){return core.scores[x]!=core.scores[y]?core.scores[x]>core.scores[y]:x<y;});
    auto ranking=root.createNestedArray("ranking");for(unsigned i=0;i<count;++i)ranking.add(order[i]);
  }
  if(g.q>=0&&g.q<package->count){
    const auto source=package->question(g.q);const auto &ref=package->questions[g.q];
    auto question=root.createNestedObject("question");question["index"]=g.q;
    projectionField(question,source,"title",240);if(ref.col>=0)question["column"]=ref.col;question["price"]=g.price;
    if(projectionHidePrice(source))question["hidePrice"]=true;
    if(g.textShown){
      projectionField(question,source,"text");
      if(ref.type==Cascade){
        auto clues=question.createNestedArray("clues");const auto sourceClues=source["clues"].as<JsonArrayConst>();
        for(unsigned i=0;i<sourceClues.size()&&i<=g.clue;++i)if(sourceClues[i]["text"].is<const char*>())clues.add(std::string(sourceClues[i]["text"].as<const char*>()));
      }
    }
    if(g.answerShown){
      projectionField(question,source,"answer");
      if(ref.type==Numeric&&!question.containsKey("answer"))question["answer"]=std::to_string(source["target"].as<double>());
    }
    auto media=question.createNestedArray("media");
    for(JsonObjectConst sourceMedia:source["media"].as<JsonArrayConst>()){
      const char *show=sourceMedia["show"]|"question";
      if(!strcmp(show,"host")||(!strcmp(show,"answer")?!g.answerShown:strcmp(show,"question")||!g.textShown))continue;
      auto item=media.createNestedObject();for(const char *key:{"type","src","sha256","alt"})projectionField(item,sourceMedia,key);
    }
    if(g.entriesCommitted&&(ref.type==Numeric||ref.type==Written||ref.type==Manual)){
      auto values=question.createNestedArray("values");
      for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i)if(g.entries[i].hasValue){auto value=values.createNestedObject();value["team"]=i;value["value"]=g.entries[i].value;}
    }
    if(ref.type==Auction&&g.bidsClosed&&auctionEach(*package,g.q)){
      // Every bid goes on screen once bidding closes; verdicts once scored.
      auto bids=root.createNestedArray("bids");
      for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i)if(g.entries[i].hasBid){
        auto bid=bids.createNestedObject();bid["team"]=i;bid["value"]=g.entries[i].bid;
        if(g.entriesCommitted)bid["ok"]=g.entries[i].mark==CorrectMark;
      }
    }else if(ref.type==Auction&&g.bidsClosed&&g.player>=0&&g.player<core.teamCount&&g.entries[g.player].hasBid){
      auto bid=root.createNestedObject("bid");bid["team"]=g.player;bid["value"]=g.entries[g.player].bid;
    }
  }
  auto used=root.createNestedArray("used");
  for(unsigned t=0;t<core.teamCount&&t<MaxTeams;++t)for(unsigned i=0;i<package->abilityCount;++i)
    if((g.usedAbilities[t]&(uint16_t(1)<<i))&&package->abilities[i].visible){auto item=used.createNestedObject();item["team"]=t;projectionField(item,package->ability(i),"id");item["ability"]=std::string(package->ability(i)["id"]|"");item.remove("id");}
  projectionTimer(root.createNestedObject("timer"),g.timer,now,g.paused);
  root["buzzer"]=g.rules.buzzer;
  bool visibleConsult=false;
  if(g.consultTeam>=0&&g.consultTeam<core.teamCount)for(unsigned i=0;i<package->abilityCount;++i)
    if(package->abilities[i].effect==Consult&&package->abilities[i].visible&&(g.usedAbilities[g.consultTeam]&(uint16_t(1)<<i)))visibleConsult=true;
  if(visibleConsult&&timerLeft(g.consult,now)){
    auto consult=root.createNestedObject("consult");consult["team"]=g.consultTeam;consult["left"]=timerLeft(g.consult,now);
    projectionTimer(consult,g.consult,now,g.paused);
  }
  return !doc.overflowed()&&measureJson(doc)<=MaxProjection;
}

inline bool summary(Document &doc,const Game &g,const Package *package,const ControllerCore &core) {
  doc.clear();auto root=doc.to<JsonObject>();root["file"]=std::to_string(g.sessionId);root["session"]=g.sessionId;
  root["epoch"]=g.epoch;projectionText(root,"title",package?package->title():g.scenario,240);projectionText(root,"scenario",g.scenario);
  unsigned played=0,cancelled=0;for(unsigned i=0;i<g.questions&&i<MaxQuestions;++i){if(g.status[i]==1)++played;else if(g.status[i]==2)++cancelled;}
  root["played"]=played;root["questions"]=g.questions;root["cancelled"]=cancelled;
  auto teams=root.createNestedArray("teams");for(unsigned i=0;i<core.teamCount&&i<MaxTeams;++i)projectionTeam(teams.createNestedObject(),core,i);
  return !doc.overflowed()&&measureJson(doc)<=MaxProjection;
}
} // namespace Scenario

