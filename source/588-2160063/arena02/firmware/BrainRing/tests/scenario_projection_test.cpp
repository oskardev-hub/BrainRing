#include "../src/arena/ScenarioProjection.h"
#include <cassert>
#include <iostream>
#include <sstream>

using namespace Scenario;
static std::string json(const Document &doc){std::string out;serializeJson(doc,out);return out;}
static bool has(const std::string &text,const char *needle){return text.find(needle)!=std::string::npos;}
static const char *fixture=R"JSON({"format":"brainring.arena","version":1,"id":"privacy","title":"Public game","extension":{"secret":"SECRET_ROOT"},"abilities":[{"id":"secret-card","title":"SECRET_ABILITY","public":false},{"id":"public-card","title":"Visible card"}],"blocks":[{"id":"b1","title":"Visible block","questions":[{"id":"q1","type":"numeric","text":"PUBLIC_QUESTION","answer":"SECRET_ANSWER","notes":"SECRET_NOTES","props":"SECRET_PROPS","target":424242.5,"awards":[10,5],"extension":"SECRET_EXTENSION","media":[{"type":"image","src":"PUBLIC_MEDIA","show":"question","extra":"SECRET_MEDIA_EXTRA"},{"type":"image","src":"SECRET_ANSWER_MEDIA","show":"answer"},{"type":"audio","src":"SECRET_HOST_MEDIA","show":"host"}]},{"id":"q2","type":"auction","text":"Auction","auction":{"min":1,"max":100,"win":"bid","stake":"points"}},{"id":"q3","type":"cascade","text":"Cascade","clues":[{"text":"PUBLIC_CLUE"},{"text":"SECRET_FUTURE_CLUE"}]}]},{"id":"b2","kind":"info","title":"Future","text":"SECRET_FUTURE_INFO"}]})JSON";

static void originalPresentation(){
  const char *source=R"JSON({"format":"brainring.arena","version":1,"id":"presentation","ext":{"private":"SECRET_ROOT_EXT"},"blocks":[{"id":"board","kind":"board","columns":["Category"],"rows":[100,200,300,400,500,600,700,800],"ext":{"original_board":"SECRET_BLOCK_EXT"},"questions":[
    {"id":"plain","col":0,"row":0,"text":"Visible prompt","answer":"SECRET_ANSWER","notes":"SECRET_NOTES"},
    {"id":"both","col":0,"row":1,"ext":{"original_question":{"board_cell_label":"?","hide_points":true,"private":"SECRET_QUESTION_EXT"},"private":"SECRET_OTHER_EXT"}},
    {"id":"unsafe-label","col":0,"row":2,"ext":{"original_question":{"board_cell_label":"SECRET_LABEL","hide_points":false}}},
    {"id":"string-boolean","col":0,"row":3,"ext":{"original_question":{"board_cell_label":"?","hide_points":"true"}}},
    {"id":"number-boolean","col":0,"row":4,"ext":{"original_question":{"hide_points":1}}},
    {"id":"hide-only","col":0,"row":5,"ext":{"original_question":{"hide_points":true}}},
    {"id":"number-label","col":0,"row":6,"ext":{"original_question":{"board_cell_label":63,"hide_points":false}}},
    {"id":"native","col":0,"row":7,"price":9087,"label":"!","hidePrice":true,"ext":{"original_question":["SECRET_INVALID_EXT"]}}
  ]}]})JSON";
  Package p;assert(p.load(source,strlen(source)));ControllerCore core;assert(core.resizeTeams(2));
  Game g;g.state=Running;g.questions=p.count;g.sessionId=7;g.textShown=true;strcpy(g.scenario,p.id());
  g.status[1]=1;
  Document pub(192*1024),priv(192*1024);
  assert(privateState(priv,g,&p,core,1,1000,true,100000));
  auto questions=priv["arena"]["questions"].as<JsonArrayConst>();assert(questions.size()==8);
  const size_t privateSizes[]={5,7,5,6,5,7,5,7};
  for(unsigned i=0;i<p.count;++i){
    const auto tuple=questions[i].as<JsonArrayConst>();const auto &ref=p.questions[i];
    assert(tuple.size()==privateSizes[i]);
    assert(tuple[0]==p.question(i)["id"]&&tuple[1]==0&&tuple[2]==0&&tuple[3]==i&&tuple[4]==ref.price);
    g.q=i;g.price=ref.price;assert(publicState(pub,g,&p,core,1,1000));
    assert(pub["cells"].size()==8);
    const auto cell=pub["cells"][i].as<JsonArrayConst>();assert(cell.size()==privateSizes[i]);
    assert(cell[0]==i&&cell[1]==0&&cell[2]==i&&cell[4].as<bool>()==(i==1));
    const bool hidden=i==1||i==5||i==7;
    assert(pub["question"].containsKey("hidePrice")==hidden);
    const auto row=pub["scenario"]["blocks"][0]["rows"][i];
    if(hidden){
      assert(cell[3].isNull() && cell[6]==true && cell[5]==(i==7?"!":"?"));
      assert(row.isNull() && priv["arena"]["header"]["blocks"][0]["rows"][i]==(i+1)*100);
      assert(pub["question"]["hidePrice"]==true && !pub["question"].containsKey("price"));
    }else assert(cell[3]==ref.price && row==ref.price && pub["question"]["price"]==ref.price);
    assert(!has(json(pub),"9087"));
    if(i==1||i==3){assert(tuple[5]=="?"&&cell[5]=="?");}
    if(hidden)assert(tuple[6].is<bool>()&&tuple[6].as<bool>());
    if(i==5)assert(tuple[5].isNull()); // Keep the hidePrice position even without a label.
    assert(!has(json(pub),"SECRET_"));
  }
  assert(!has(json(priv),"SECRET_"));
}

static void numericReveal(){
  const char *source=R"JSON({"format":"brainring.arena","version":1,"id":"target","blocks":[{"id":"b","questions":[
    {"id":"micro","type":"numeric","target":0.00000002},
    {"id":"empty","type":"numeric","target":0,"answer":""},
    {"id":"named","type":"numeric","target":50,"answer":"50 км"}
  ]}]})JSON";
  Package p;assert(p.load(source,strlen(source)));
  ControllerCore core; Game g;g.state=Running;g.phase=Resolved;g.questions=p.count;
  Document pub(192*1024);
  for(int i=0;i<3;++i){
    g.q=i;g.answerShown=false;
    assert(publicState(pub,g,&p,core,1,1000)&&!pub["question"].containsKey("answer"));
    g.answerShown=true;assert(publicState(pub,g,&p,core,1,1000));
    auto answer=pub["question"]["answer"].as<const char*>();
    assert(answer&&*answer);
    if(!i)assert(strtod(answer,nullptr)==2e-8);
    else assert(!strcmp(answer,i==1?"0":"50 км"));
  }
}

int main(){
  numericReveal();
  originalPresentation();
  Package p;assert(p.load(fixture,strlen(fixture)));
  ControllerCore core;core.resizeTeams(3);core.scores[0]=70000;core.scores[1]=-70000;core.scores[2]=80000;
  Game g;g.state=Running;g.sessionId=99;g.rev=12;g.questions=p.count;strcpy(g.scenario,p.id());
  g.q=0;g.phase=Entry;g.entries[0].hasValue=true;g.entries[0].value=1234.5;
  g.usedAbilities[0]=3;g.cards[0][0].have=2;g.cards[0][1].used=3;
  Document pub(192*1024),priv(192*1024);
  assert(publicState(pub,g,&p,core,7,1000));
  auto hidden=json(pub);assert(!has(hidden,"SECRET_")&&!has(hidden,"424242.5")&&!has(hidden,"1234.5"));
  assert(!pub["question"].containsKey("answer")&&!pub["question"].containsKey("text"));
  assert(pub["question"]["media"].size()==0&&pub["used"].size()==1);
  assert(pub["used"][0]["ability"]=="public-card");
  g.textShown=true;assert(publicState(pub,g,&p,core,7,1000));
  auto question=json(pub);assert(has(question,"PUBLIC_QUESTION")&&has(question,"PUBLIC_MEDIA")&&!has(question,"SECRET_"));
  g.entriesCommitted=true;assert(publicState(pub,g,&p,core,7,1000));assert(pub["question"]["values"][0]["value"]==1234.5);
  g.answerShown=true;assert(publicState(pub,g,&p,core,7,1000));
  auto reveal=json(pub);assert(has(reveal,"SECRET_ANSWER")&&has(reveal,"SECRET_ANSWER_MEDIA"));
  for(const char *s:{"SECRET_NOTES","SECRET_PROPS","SECRET_HOST_MEDIA","SECRET_EXTENSION","SECRET_MEDIA_EXTRA","SECRET_ABILITY","SECRET_FUTURE_INFO","SECRET_FUTURE_CLUE"})assert(!has(reveal,s));
  // A different scene closes the public answer, even if the question's
  // reveal flags remain set. The pult can return to exactly the same reveal.
  const auto checkCurtain=[&](){
    assert(publicState(pub,g,&p,core,7,1000));
    const auto hidden=json(pub);
    assert(!pub.containsKey("question"));
    for(const char *token:{"PUBLIC_QUESTION","PUBLIC_MEDIA","SECRET_ANSWER","1234.5"})assert(!has(hidden,token));
    assert(privateState(priv,g,&p,core,7,1000,true,100000));
    assert(priv["arena"]["answerShown"]==true&&priv["teams"][0]["score"]==70000);
  };
  for(auto scene:{BlankView,LogoView,TeamView,BoardView,ScoresView,IntroView,DiceView,PrizeView}){
    g.view=scene;checkCurtain();
    if(scene==BoardView)assert(pub["currentCell"]==0);
    if(scene==BlankView||scene==LogoView||scene==TeamView||scene==PrizeView||scene==IntroView)
      assert(!pub["teams"][0].containsKey("score"));

  }
  g.view=AutoView;g.paused=true;checkCurtain();g.paused=false;
  g.technical=true;checkCurtain();g.technical=false;
  assert(publicState(pub,g,&p,core,7,1000)&&json(pub)==reveal);
  g.q=1;g.phase=Bidding;g.entries[1].hasBid=true;g.entries[1].bid=17;g.player=1;
  assert(publicState(pub,g,&p,core,7,1000));assert(!pub.containsKey("bid"));
  g.bidsClosed=true;assert(publicState(pub,g,&p,core,7,1000));assert(pub["bid"]["team"]==1&&pub["bid"]["value"]==17);
  g.q=2;g.clue=0;g.phase=Open;g.answerShown=false;
  assert(publicState(pub,g,&p,core,7,1000));assert(pub["question"]["clues"].size()==1&&!has(json(pub),"SECRET_FUTURE_CLUE"));
  g.clue=1;assert(publicState(pub,g,&p,core,7,1000));assert(pub["question"]["clues"].size()==2);
  assert(privateState(priv,g,&p,core,7,1000,true,100000));
  assert(priv["arena"]["session"]==99&&priv["arena"]["circle"]==0);
  assert(priv["teams"][0]["cards"][0][0]==0&&priv["teams"][0]["cards"][0][1]==2);
  assert(priv["teams"][0]["score"]==70000&&priv["teams"][1]["score"]==-70000);
  // Consultation owns a different clock. Its public visibility follows the
  // ability flag and a pause must never be projected as a running countdown.
  p.abilities[1].effect=Consult;g.consultTeam=0;timerStart(g.consult,15000,1000);g.paused=false;
  assert(publicState(pub,g,&p,core,7,2000));
  assert(pub["consult"]["left"]==14000&&pub["consult"]["total"]==15000&&pub["consult"]["running"]==true);
  timerFreeze(g.consult,2000);g.paused=true;g.rules.buzzer=false;
  assert(publicState(pub,g,&p,core,7,2500));assert(pub["consult"]["running"]==false&&pub["buzzer"]==false);
  assert(privateState(priv,g,&p,core,7,2500,true,100000));assert(priv["arena"]["consult"]["running"]==false);
  p.abilities[1].visible=false;assert(publicState(pub,g,&p,core,7,2500));assert(!pub.containsKey("consult"));
  g.paused=false;g.consultTeam=-1;
  g.state=Finished;assert(publicState(pub,g,&p,core,7,1000));
  assert(pub["view"]=="results"&&pub["ranking"][0]==2);
  core.scores[1]=90000;assert(publicState(pub,g,&p,core,7,1000));assert(pub["ranking"][0]==1);
  g.show.finalShown=1;
  for(auto scene:{BlankView,LogoView,TeamView,PrizeView}){
    g.view=scene;g.show.viewTeam=0;
    assert(publicState(pub,g,&p,core,7,1000));
    assert(!has(json(pub),"\"score\":")&&!pub.containsKey("ranking"));
  }
  g.view=AutoView;
  assert(privateState(priv,g,nullptr,core,7,1000,false,0));assert(priv["arena"]["packageMissing"]==true);
  assert(publicState(pub,g,nullptr,core,7,1000));assert(pub["view"]=="pause"&&!pub.containsKey("question"));
  assert(summary(priv,g,&p,core));assert(priv["file"]=="99"&&priv["teams"][1]["score"]==90000);

  // Every supported roster slot and question remains available within the
  // transport bound, even when all ability inventories and journal are full.
  std::ostringstream input;
  input<<"{\"format\":\"brainring.arena\",\"version\":1,\"id\":\"largest\",\"abilities\":[";
  for(unsigned a=0;a<MaxAbilities;++a){if(a)input<<',';input<<"{\"id\":\"ability-long-"<<a<<"\",\"title\":\"Visible ability\"}";}
  input<<"],\"blocks\":[{\"id\":\"b1\",\"questions\":[";
  for(unsigned q=0;q<MaxQuestions;++q){if(q)input<<',';input<<"{\"id\":\"question-id-"<<q<<"\",\"type\":\"buzzer\",\"price\":9999,\"ext\":{\"original_question\":{\"board_cell_label\":\"?\",\"hide_points\":true}}}";}
  input<<"]}]}";
  const auto source=input.str();assert(p.load(source.data(),source.size()));core.live.phase=0;assert(core.resizeTeams(32));
  g=Game();g.state=Running;g.q=0;g.questions=MaxQuestions;g.journalCount=JournalCapacity;g.nextSeq=JournalCapacity+1;
  for(unsigned t=0;t<MaxTeams;++t)for(unsigned a=0;a<MaxAbilities;++a){g.cards[t][a].have=99;g.cards[t][a].used=99;}
  for(unsigned i=0;i<JournalCapacity;++i){auto &entry=g.journal[i];entry.seq=i+1;entry.kind=Adjust;entry.team=i%MaxTeams;entry.q=i;entry.delta=INT32_MAX;strcpy(entry.reason,"UTF-8 reason");}
  assert(privateState(priv,g,&p,core,1,1000,true,100000));
  assert(priv["teams"].size()==32&&priv["arena"]["questions"].size()==300);
  assert(priv["arena"]["questions"][299].size()==7&&priv["arena"]["questions"][299][5]=="?"&&priv["arena"]["questions"][299][6]==true);
  assert(priv["arena"]["journal"].size()>0&&priv["arena"]["journal"].size()<JournalCapacity);
  assert(priv["arena"]["journal"][priv["arena"]["journal"].size()-1]["seq"]==JournalCapacity);
  assert(measureJson(priv)<=MaxProjection);assert(publicState(pub,g,&p,core,1,1000));assert(measureJson(pub)<=MaxProjection);
  Document tooSmall(128);assert(!privateState(tooSmall,g,&p,core,1,1000,true,100000));
  std::cout<<"Scenario projections: privacy, reveal, safe presentation, recovery, 32 teams/300 questions and bounded journal PASS\n";
}

