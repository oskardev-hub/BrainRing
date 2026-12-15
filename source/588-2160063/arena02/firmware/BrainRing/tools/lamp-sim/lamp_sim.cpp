// BrainRing lamp simulator for the PC.
//
// Runs the real controller rules (ControllerCore) and the real browser API
// (OperatorApi) behind a tiny HTTP server, so the operator console, the
// projector and the Android BLE command frames can be exercised end to end
// without hardware. It is a development tool: radio timing, BLE, flash and
// Wi-Fi coexistence are NOT simulated.
//
//   g++ -std=c++17 -O2 -I../../src/runtime lamp_sim.cpp -lcrypto -o lamp-sim
//   ./lamp-sim [port] [web-dir] [scenario-web-dir] [store-dir] [original-web-dir]
//
// Extra simulator endpoints (no auth, loopback only):
//   POST /sim/android      body: hex=<40 hex chars>  BLE command frame from the app
//   POST /sim/android/link body: on=0|1             BLE connect / disconnect
//   GET  /sim/board                                  what the app sees (scoped snapshot)
//   POST /sim/press        body: team=<1..N>          radio button press
//   POST /sim/reboot                                  restart: RAM API state is lost, game kept
//   POST /sim/drop         body: n=<count>             apply the next N writes, never answer them (lost reply)
//   POST /sim/storage      body: delay=<ms> [fail=1]   delay or fail the flash write after a reply
//   POST /sim/buttons  role=N [link=0|1|2] [percent=N]   set what the lamp reports for a team button
//                                                    (the tournament is restored from its saved record)
//   POST /sim/host         body: long=0|1             the physical host button
#include "ControllerCore.h"
#include "OperatorApi.h"
#include "OriginalShow.h"
#include "OriginalCopy.h"
#include "OriginalProjection.h"
#include "../../src/arena/ScenarioService.h"
#include <arpa/inet.h>
#include <chrono>
#include <fstream>
#include <filesystem>
#include <netinet/in.h>
#include <random>
#include <openssl/sha.h>
#include <signal.h>
#include <sstream>
#include <string>
#include <vector>
#include <sys/socket.h>
#include <unistd.h>

static ControllerCore core;
static OperatorApi::State api;
static bool androidLinked = true;
static uint32_t boot = 0;
static std::string web = "../../web/operator";
static std::string scenarioWeb;
static std::string originalWeb;
static Show::State show;
static std::string showRoot;
static std::string showPath(){return showRoot+"/original-show.bin";}
static std::mt19937 rng{std::random_device{}()};
static uint32_t random32() { return rng(); }
static uint32_t now() {
  using namespace std::chrono;
  static const auto start = steady_clock::now();
  return uint32_t(duration_cast<milliseconds>(steady_clock::now() - start).count()) + 1;
}

// Exercise the actual transactional library/checkpoint/journal implementation
// against ordinary files, with the same 512 KiB budget as the lamp. This does
// not model flash power loss or radio timing.
struct NativeFiles:Scenario::Files {
  std::string root;
  std::string path(const std::string &p)const {
    if(p.empty()||p[0]!='/'||p.find("..")!=std::string::npos||p.find('/',1)!=std::string::npos)return {};
    return root+p;
  }
  size_t size(const std::string &p)override {
    const auto name=path(p);if(name.empty())return Scenario::Missing;
    std::error_code ec;auto n=std::filesystem::file_size(name,ec);return ec?Scenario::Missing:size_t(n);
  }
  bool read(const std::string &p,size_t offset,void *out,size_t bytes)override {
    std::ifstream in(path(p),std::ios::binary);if(!in)return false;in.seekg(offset);in.read(static_cast<char*>(out),bytes);return size_t(in.gcount())==bytes;
  }
  bool write(const std::string &p,const void *data,size_t bytes,bool append=false)override {
    if(path(p).empty())return false;
    std::ofstream out(path(p),std::ios::binary|(append?std::ios::app:std::ios::trunc));if(!out)return false;
    out.write(static_cast<const char*>(data),bytes);out.flush();const bool good=out.good();out.close();return good&&!out.fail();
  }
  bool replace(const std::string &from,const std::string &to)override {
    if(path(from).empty()||path(to).empty())return false;std::error_code ec;std::filesystem::rename(path(from),path(to),ec);return !ec;
  }
  bool remove(const std::string &p)override {
    if(path(p).empty())return false;std::error_code ec;return std::filesystem::remove(path(p),ec)&&!ec;
  }
  bool truncate(const std::string &p,size_t bytes)override {
    if(path(p).empty())return false;std::error_code ec;std::filesystem::resize_file(path(p),bytes,ec);return !ec;
  }
  std::vector<std::string> list(const std::string &prefix)override {
    std::vector<std::string> result;std::error_code ec;
    for(const auto &entry:std::filesystem::directory_iterator(root,ec)){
      const std::string name="/"+entry.path().filename().string();if(name.rfind(prefix,0)==0)result.push_back(name);
    }
    std::sort(result.begin(),result.end());return result;
  }
  size_t free()override {size_t used=0;for(const auto &p:list("/")){const auto n=size(p);if(n!=Scenario::Missing)used+=n;}return used<512*1024?512*1024-used:0;}
};
static NativeFiles scenarioFiles;
static std::unique_ptr<Scenario::Service> scenarios;
static bool digest(const uint8_t *data,size_t n,uint8_t *out){return SHA256(data,n,out)!=nullptr;}
static bool fixedArenaBusy(void*){return api.arena.stage!=Arena::Off||show.active;}
static bool saveScenario() {
  if(!scenarios||!scenarios->game)return false;
  scenarios->sync(now());
  if(scenarios->current())return true;
  static uint8_t arena[Arena::RecordSize],session[SessionProgress::Size];
  Arena::capture(api.arena,core);Arena::encode(api.arena,arena);
  const auto classic=ClassicProgress::capture(core);SessionProgress::encode(core,classic,arena,session);
  const bool ok=scenarios->save(session,core,*scenarios->game,scenarios->ledger);scenarios->stored(*scenarios->game,ok);return ok;
}
static bool restoreScenario(uint32_t t) {
  auto record=TaskMemory::buffer(Scenario::Checkpoint::Size);if(!record)return false;
  Scenario::CheckpointStore store(scenarioFiles);if(!store.load(reinterpret_cast<uint8_t*>(record.get())))return false;
  ClassicProgress classic;Scenario::Game game;Scenario::CommandLedger ledger;
  if(!Scenario::Checkpoint::decode(reinterpret_cast<uint8_t*>(record.get()),core,classic,api.arena,game,ledger,t))return false;
  return scenarios->restore(game,ledger,t);
}

// R5 transaction log and flash durability model. The lamp writes its record
// in a worker after the reply; the simulator can delay or fail that write
// (POST /sim/storage) so the console's "Збережено" indicator can be tested.
static Show::TxLog txlog;
static uint32_t durableRev=0,storageDelayMs=0,pendingSaveAt=0;
static bool storageFail=false,savePending=false,storageError=false;
static int dropReplies=0; // POST /sim/drop: apply the next N writes but never answer them
struct SimHall{uint32_t at=0,seq=0,missing=0,edition=0;bool seen=false;} simHall;
static void writeShowNow(){
  if(storageFail){storageError=true;return;}
  static uint8_t rec[Show::RecordSize+sizeof(Show::TxLog)+sizeof core.scores];Show::encode(show,rec);memcpy(rec+Show::RecordSize,&txlog,sizeof txlog);
  memcpy(rec+Show::RecordSize+sizeof txlog,core.scores,sizeof core.scores);
  std::ofstream out(showPath()+".tmp",std::ios::binary|std::ios::trunc);out.write((const char*)rec,sizeof rec);out.close();
  std::error_code ec;std::filesystem::rename(showPath()+".tmp",showPath(),ec);
  durableRev=show.rev;storageError=false;
}
static void saveShow(){
  if(!storageDelayMs&&!storageFail){writeShowNow();savePending=false;return;}
  if(!savePending){savePending=true;pendingSaveAt=uint32_t(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count())+storageDelayMs;}
}
static void serviceSave(uint32_t now){
  if(savePending&&int32_t(now-pendingSaveAt)>=0){savePending=false;writeShowNow();if(storageError){savePending=true;pendingSaveAt=now+1000;}}
}
static void restoreShow(){
  static uint8_t rec[Show::RecordSize+sizeof(Show::TxLog)+sizeof core.scores];std::ifstream in(showPath(),std::ios::binary);if(!in)return;
  in.read((char*)rec,sizeof rec);const size_t got=size_t(in.gcount());
  if((got!=Show::RecordSize&&got!=sizeof rec)||!Show::decode(show,rec)){fprintf(stderr,"original show record not restored\n");return;}
  Show::txClear(txlog);
  if(got==sizeof rec){memcpy(&txlog,rec+Show::RecordSize,sizeof txlog);if(show.active)memcpy(core.scores,rec+Show::RecordSize+sizeof txlog,sizeof core.scores);}
  durableRev=show.rev;
}
// Takeover copy of the game text (same codec as the lamp; stored synchronously here).
static std::string copyPath(){return showRoot+"/original-copy.bin";}
static std::string copyId;static int copyState=0; // 0 none, 2 stored
static void copyDrop(){std::error_code ec;std::filesystem::remove(copyPath(),ec);copyState=0;copyId.clear();}
static bool copyLoad(std::string &bytes,Show::Copy::View &view){
  std::ifstream in(copyPath(),std::ios::binary);if(!in)return false;
  bytes.assign(std::istreambuf_iterator<char>(in),std::istreambuf_iterator<char>());
  return Show::Copy::decode(reinterpret_cast<const uint8_t*>(bytes.data()),bytes.size(),view);
}
static void copyRestore(){
  std::string bytes;Show::Copy::View view;
  if(show.active&&copyLoad(bytes,view)){copyState=2;copyId=view.id;}else if(!show.active)copyDrop();
}
// Paired buttons as the lamp reports them: role, link (0 lost, 1 linked, 2 asleep), battery %.
struct SimButton{int role,link,percent;};
static std::vector<SimButton> simButtons={{0,1,90},{1,1,90},{2,1,90},{3,1,90}};
static void appendCopy(OperatorApi::Out &o){
  if(!show.active||o.overflow||!o.len||o.p[o.len-1]!='}')return;
  --o.len;o.put(',');
  o.raw("\"btn\":[");bool first=true;
  for(const auto &b:simButtons){if(b.role>=core.teamCount&&b.role!=32)continue;if(!first)o.put(',');first=false;
    o.raw("{\"r\":");o.num(b.role);o.raw(",\"l\":");o.num(b.link);o.raw(",\"b\":");o.num(b.percent);o.put('}');}
  o.raw("],");
  o.raw("\"copy\":");o.num(copyState);
  if(copyState==2){o.raw(",\"copyId\":");o.str(copyId.c_str());}
  o.raw(",\"durable\":");o.boolean(!savePending&&!storageError);
  o.raw(",\"storageError\":");o.boolean(storageError);
  o.raw(",\"srev\":");o.unum(durableRev);
  o.raw(",\"boot\":");o.unum(boot);
  o.raw(",\"hall\":");
  if(!simHall.seen)o.raw("null");
  else{const uint32_t n=uint32_t(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
    o.raw("{\"age\":");o.unum(n-simHall.at);o.raw(",\"seq\":");o.unum(simHall.seq);o.raw(",\"m\":");o.unum(simHall.missing);o.raw(",\"e\":");o.unum(simHall.edition);o.put('}');}
  o.put('}');
}
struct Request { std::string method, path, query, body, token, cookie, origin, host; bool brHeader = false; };
static std::string header(const std::string &head, const char *name) {
  std::istringstream in(head); std::string line; const size_t n = strlen(name);
  while (std::getline(in, line)) {
    if (line.size() > n + 1 && !strncasecmp(line.c_str(), name, n) && line[n] == ':') {
      std::string v = line.substr(n + 1);
      while (!v.empty() && (v[0] == ' ')) v.erase(0, 1);
      while (!v.empty() && (v.back() == '\r' || v.back() == ' ')) v.pop_back();
      return v;
    }
  }
  return "";
}
static void send(int fd, int code, const char *type, const std::string &body,const std::string &extra="",bool externalScripts=false) {
  const char *text = code == 200 ? "OK" : code == 401 ? "Unauthorized" : code == 403 ? "Forbidden" :
                     code == 404 ? "Not Found" : code == 429 ? "Too Many Requests" : code == 503 ? "Unavailable" : "Bad Request";
  std::string out = "HTTP/1.1 " + std::to_string(code) + " " + text + "\r\nContent-Type: " + type +
                    "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff" +
                    (std::string(type).rfind("text/html", 0) == 0 ? (externalScripts?"\r\nContent-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'":"\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'") : "") + extra + "\r\nConnection: close\r\nContent-Length: " +
                    std::to_string(body.size()) + "\r\n\r\n" + body;
  size_t at = 0;
  while (at < out.size()) { ssize_t w = write(fd, out.data() + at, out.size() - at); if (w <= 0) break; at += size_t(w); }
}
static std::string file(const std::string &name) {
  std::ifstream in(web + "/" + name, std::ios::binary); std::stringstream b; b << in.rdbuf(); return b.str();
}
static std::string json(void (*writer)(OperatorApi::Out &)) {
  static char buffer[16384]; OperatorApi::Out o(buffer, sizeof buffer); writer(o); return o.overflow ? "{}" : buffer;
}
static OperatorApi::Flags flags() { OperatorApi::Flags f; f.boot = boot; f.scenariosActive=scenarios&&scenarios->active(); f.scenariosSession=f.scenariosActive?scenarios->game->sessionId:0; f.available=!f.scenariosActive; return f; }
static std::string stateJson() {
  return json([](OperatorApi::Out &o) { OperatorApi::operatorState(o, api, core, now(), flags()); });
}
static std::string field(const std::string &body, const char *name) {
  char b[96] = {}; OperatorApi::field(body.c_str(), name, b, sizeof b); return b;
}

static void handle(int fd, const Request &r) {
  using namespace OperatorApi;
  const uint32_t t = now();
  if(r.path.rfind("/arena/scenarios/api/v1/",0)==0){
    if(r.method!="GET"&&(!r.brHeader||(!r.origin.empty()&&r.origin!="http://"+r.host)))return send(fd,403,"application/json","{\"ok\":false,\"err\":\"forbidden\"}");
    const bool authorized=api.access.authorized(r.token.c_str(),t);
    uint32_t device=0;if(authorized){device=SettingsRecord::crc(reinterpret_cast<const uint8_t*>(r.token.data()),r.token.size());if(!device)device=1;}
    const std::string route=r.path.substr(strlen("/arena/scenarios/api/v1/"));
    auto reply=scenarios->handle({r.method.c_str(),route.c_str(),r.query.c_str(),r.body.c_str(),r.body.size(),device,t});
    if(r.method!="GET"&&reply.status<300)saveScenario();
    const std::string extra=reply.total==Scenario::Missing?"":"\r\nX-Total: "+std::to_string(reply.total);
    return send(fd,reply.status,reply.type,std::string(reply.text(),reply.length?reply.length:strlen(reply.text())),extra);
  }
  if(r.method=="GET"&&r.path.rfind("/arena/scenarios",0)==0){
    std::string name=r.path.substr(strlen("/arena/scenarios"));
    if(name.empty()||name=="/")name="/index.html";
    if(name=="/public"||name=="/public/")name="/public.html";
    static const char *allowed[]={"/index.html","/public.html","/api.js","/pack.js","/zip.js","/original.js","/console.js","/editor.js","/public.js","/app.css","/public.css","/spec.md","/scenario.schema.json","/examples/quick-quiz.json","/examples/arena-template.json","/examples/bible-arena.json"};
    bool found=false;for(const char *candidate:allowed)if(name==candidate)found=true;
    if(!found)return send(fd,404,"text/plain","not found");
    std::ifstream in(scenarioWeb+name,std::ios::binary);if(!in)return send(fd,404,"text/plain","not found");
    std::stringstream content;content<<in.rdbuf();
    const char *type=name.size()>=5&&name.compare(name.size()-5,5,".html")==0?"text/html; charset=utf-8":name.size()>=3&&name.compare(name.size()-3,3,".js")==0?"application/javascript; charset=utf-8":name.size()>=4&&name.compare(name.size()-4,4,".css")==0?"text/css; charset=utf-8":name.size()>=5&&name.compare(name.size()-5,5,".json")==0?"application/json; charset=utf-8":"text/plain; charset=utf-8";
    return send(fd,200,type,content.str(),"",true);
  }
  if(r.path=="/arena/og"||r.path=="/arena/og/"||r.path=="/arena/og/hall"||r.path=="/arena/og/app.js"||r.path=="/arena/og/app.css"){
    if(r.method!="GET")return send(fd,404,"text/plain","not found");
    const std::string name=r.path=="/arena/og/app.js"?"/app.js":r.path=="/arena/og/app.css"?"/app.css":"/index.html";
    std::ifstream in(originalWeb+name,std::ios::binary);if(!in)return send(fd,404,"text/plain","not found");
    std::stringstream content;content<<in.rdbuf();
    const char *type=name=="/app.js"?"application/javascript; charset=utf-8":name=="/app.css"?"text/css; charset=utf-8":"text/html; charset=utf-8";
    return send(fd,200,type,content.str(),"",true);
  }
  if(r.path.rfind("/arena/og/api/",0)==0){
    const std::string route=r.path.substr(strlen("/arena/og/api/"));
    static char buffer[Show::DocMax+8192];
    if(r.method=="GET"&&route=="public"){
      uint32_t seq=0;
      if(Scenario::queryNumber(r.query.c_str(),"s",seq)){
        simHall.seen=true;simHall.seq=seq;simHall.missing=0;simHall.edition=0;
        Scenario::queryNumber(r.query.c_str(),"m",simHall.missing,true);Scenario::queryNumber(r.query.c_str(),"e",simHall.edition,true);
        simHall.at=uint32_t(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count());
      }
      Scenario::Document source(24576), audience(24576);
      bool scores = false;
      std::string document = "{}";
      if (show.docLen && !deserializeJson(source, static_cast<const char *>(show.doc), show.docLen) && Show::project(source, audience, scores)) {
        if (!audience.isNull()) { document.clear(); serializeJson(audience, document); }
      }
      OperatorApi::Out o(buffer,sizeof buffer);
      Show::state(o,show,core,t,true,scores,document.c_str());
      return send(fd,200,"application/json",o.overflow?"{}":buffer);
    }
    if(r.method!="GET"&&(!r.brHeader||(!r.origin.empty()&&r.origin!="http://"+r.host)))return send(fd,403,"application/json","{\"res\":\"forbidden\"}");
    if(!api.access.authorized(r.token.c_str(),t))return send(fd,401,"application/json","{\"res\":\"auth\"}");
    Show::Res res=Show::Res::Ok;
    if(route=="game"&&(r.method=="GET"||r.method=="POST")){
      if(!show.active)return send(fd,409,"application/json","{\"res\":\"off\"}");
      if(r.method=="GET"){
        std::string bytes;Show::Copy::View view;
        if(!copyLoad(bytes,view))return send(fd,404,"application/json","{\"res\":\"none\"}");
        return send(fd,200,"application/json","{\"res\":\"ok\",\"id\":\""+std::string(view.id)+"\",\"copy\":"+std::string(view.body,view.length)+"}");
      }
      char id[Show::Copy::IdSize]={};
      if(!Scenario::queryText(r.query.c_str(),"id",id,sizeof id)||!Show::Copy::validId(id))return send(fd,400,"application/json","{\"res\":\"invalid\"}");
      if(r.body.size()>Show::Copy::Max)return send(fd,413,"application/json","{\"res\":\"too_large\"}");
      std::vector<uint8_t> rec(Show::Copy::Head+r.body.size()+4);Show::Copy::Res why;
      const size_t n=Show::Copy::encode(rec.data(),rec.size(),id,r.body.data(),r.body.size(),&why);
      if(!n)return send(fd,400,"application/json",std::string("{\"res\":\"")+Show::Copy::resName(why)+"\"}");
      std::ofstream out(copyPath()+".tmp",std::ios::binary|std::ios::trunc);out.write((const char*)rec.data(),n);out.close();
      std::error_code ec;std::filesystem::rename(copyPath()+".tmp",copyPath(),ec);
      if(ec)return send(fd,503,"application/json","{\"res\":\"storage\"}");
      copyState=2;copyId=id;return send(fd,200,"application/json","{\"res\":\"ok\"}");
    }
    bool dup=false;
    if(r.method=="POST"&&route=="cmd"){
      uint32_t txid=0;char probe[16]={};
      if(Show::arg(r.body.c_str(),"tx",probe,sizeof probe)&&(!Show::u32Arg(r.body.c_str(),"tx",txid)||!txid))res=Show::Res::Invalid;
      else if(api.arena.stage!=Arena::Off||scenarios->active())res=Show::Res::Off;
      else if(txid&&show.active&&Show::txFind(txlog,txid))dup=true;
      else{res=Show::command(show,core,r.body.c_str(),t);if(res==Show::Res::Ok){char op[16]={};Show::arg(r.body.c_str(),"op",op,sizeof op);
        if(!strcmp(op,"enter")||!strcmp(op,"exit")||!strcmp(op,"reset"))Show::txClear(txlog);
        if(!strcmp(op,"enter")||!strcmp(op,"exit"))copyDrop();
        Show::txRemember(txlog,txid,show.rev);saveShow();}}
    }else if(r.method=="POST"&&route=="tx"){
      if(!Show::validJson(r.body.data(),r.body.size()))res=Show::Res::Invalid;
      else{const auto x=Show::transact(show,core,txlog,r.query.c_str(),r.body.data(),r.body.size(),t);res=x.res;dup=x.dup;if(res==Show::Res::Ok&&!dup)saveShow();}
    }else if(r.method=="POST"&&route=="doc"){
      uint32_t rev=0,score=0;
      if(!Scenario::queryNumber(r.query.c_str(),"rev",rev)||
         !Scenario::queryNumber(r.query.c_str(),"score",score,true)||score>1)res=Show::Res::Invalid;
      else {
        res=Show::writeDoc(show,rev,r.body.data(),r.body.size(),score?&core:nullptr,r.query.c_str());
        if(res==Show::Res::Ok)saveShow();
      }
    }else if(!(r.method=="GET"&&route=="state"))return send(fd,404,"application/json","{}");
    if(r.method=="POST"&&dropReplies>0){--dropReplies;return;} // applied, reply lost (connection closed unanswered)
    OperatorApi::Out o(buffer,sizeof buffer);
    o.raw("{\"res\":\"");o.raw(dup?"dup":Show::resName(res));o.raw("\",\"state\":");Show::state(o,show,core,t);appendCopy(o);o.put('}');
    return send(fd,200,"application/json",o.overflow?"{}":buffer);
  }
  if(r.method=="GET"&&r.path=="/arena/android-local.js")return send(fd,200,"application/javascript","// Native transport is injected by Android.\n");
  if (r.method == "GET" && (r.path == "/" || r.path == "/arena" || r.path == "/arena/")) return send(fd, 200, "text/html; charset=utf-8", file("console.html"));
  if (r.method == "GET" && (r.path == "/arena/public" || r.path == "/arena/public/")) return send(fd, 200, "text/html; charset=utf-8", file("public.html"));
  if (r.method == "GET" && r.path == "/arena/api/v2/public")
    return send(fd, 200, "application/json", json([](Out &o) { publicState(o, api, core, now(), flags()); }));
  if (r.path.rfind("/arena/api/v2/", 0) == 0 && r.method == "POST" && !r.brHeader)
    return send(fd, 403, "application/json", "{\"res\":\"forbidden\"}");
  if (r.method == "POST" && r.path == "/arena/api/v2/pair") {
    uint32_t code = 0; char token[2 * TokenBytes + 1] = {};
    if (!number(r.body.c_str(), "code", code)) return send(fd, 400, "application/json", "{}");
    const auto p = api.access.pair(uint16_t(code), t, random32, token);
    if (p == Access::Pair::Locked) return send(fd, 429, "application/json", "{\"res\":\"locked\"}");
    if (p == Access::Pair::Wrong) return send(fd, 403, "application/json", "{\"res\":\"wrong_code\"}");
    return send(fd, 200, "application/json", std::string("{\"res\":\"ok\",\"token\":\"") + token + "\"}",std::string("\r\nSet-Cookie: br_sim=")+token+"; Path=/arena; HttpOnly; SameSite=Strict");
  }
  if (r.path.rfind("/arena/api/v2/", 0) == 0) {
    if (!api.access.authorized(r.token.c_str(), t)) return send(fd, 401, "application/json", "{\"res\":\"auth\"}");
    if (r.method == "GET" && r.path == "/arena/api/v2/state") return send(fd, 200, "application/json", stateJson());
    if (r.method == "POST" && r.path == "/arena/api/v2/logout") { api.access.logout(r.token.c_str()); return send(fd, 200, "application/json", "{}"); }
    if (r.method == "POST" && r.path == "/arena/api/v2/cmd") {
      const Outcome out = request(api, core, r.body.c_str(), !scenarios->active()&&!show.active, t, random32);
      saveScenario();
      const bool ok = out.result == Result::Accepted || out.result == Result::Duplicate;
      return send(fd, 200, "application/json", std::string("{\"ok\":") + (ok ? "true" : "false") + ",\"res\":\"" +
                  resultName(out.result) + "\",\"state\":" + stateJson() + "}");
    }
    return send(fd, 404, "application/json", "{}");
  }
  // ---- simulator-only hooks
  if (r.method == "GET" && r.path == "/sim/board") {
    char b[320]; snprintf(b, sizeof b, "{\"phase\":%u,\"team\":%u,\"token\":%u,\"generation\":%u,\"question\":%u,\"remote\":%s,\"code\":%u,\"falseStarts\":%u,\"queue\":%u,\"scores\":[%d,%d,%d,%d]}",
      core.live.phase, core.live.team, core.live.roundToken, core.generation, core.question, core.remoteEnabled ? "true" : "false", api.access.code,
      unsigned(core.falseStartSeenMask), unsigned(core.queueCount), core.scores[0], core.scores[1], core.scores[2], core.scores[3]);
    return send(fd, 200, "application/json", b);
  }
  if (r.method == "POST" && r.path == "/sim/android") {
    if(scenarios->active())return send(fd,409,"application/json","{\"ok\":false,\"why\":\"scenario\"}");
    const std::string hex = field(r.body, "hex"); uint8_t frame[20] = {};
    if (hex.size() != 40) return send(fd, 400, "application/json", "{\"ok\":false}");
    for (int i = 0; i < 20; ++i) frame[i] = uint8_t(std::stoi(hex.substr(2 * i, 2), nullptr, 16));
    if (!androidLinked) return send(fd, 503, "application/json", "{\"ok\":false,\"why\":\"disconnected\"}");
    if (androidLinked) core.remoteEnabled = true; // RuntimeLoop: connected => remote enabled
    const bool ok = core.accept(frame, 20, t);
    return send(fd, 200, "application/json", std::string("{\"ok\":") + (ok ? "true" : "false") + "}");
  }
  if (r.method == "POST" && r.path == "/sim/android/link") {
    androidLinked = field(r.body, "on") == "1"; core.remoteEnabled = androidLinked;
    if (!androidLinked) core.lostLink();
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/press") {
    const int team = atoi(field(r.body, "team").c_str());
    if(scenarios->active()){
      const int result=scenarios->package&&scenarios->room()?Scenario::press(*scenarios->game,core,*scenarios->package,team-1,t):-1;
      saveScenario();return send(fd,200,"application/json","{\"result\":"+std::to_string(result)+"}");
    }
    // Same order as RuntimeLoop: a running button check takes the press first.
    if (team >= 1 && api.check.press(core, unsigned(team - 1), t))
      return send(fd, 200, "application/json", "{\"result\":\"check\"}");
    const int result = team >= 1 ? core.press(team - 1, t) : -1;
    arenaSync(api, core, t);
    return send(fd, 200, "application/json", "{\"result\":" + std::to_string(result) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/host") {
    if(scenarios->active()){
      const auto result=scenarios->package&&scenarios->room()?Scenario::host(*scenarios->game,core,*scenarios->package,field(r.body,"long")=="1",t):Scenario::BadPhase;
      saveScenario();return send(fd,200,"application/json","{\"result\":\""+std::string(Scenario::resultName(result))+"\"}");
    }
    if (api.check.active(core)) { api.check.end(); return send(fd, 200, "application/json", "{\"result\":\"check\"}"); }
    const int result = core.button(field(r.body, "long") == "1", t);
    arenaSync(api, core, t);
    return send(fd, 200, "application/json", "{\"result\":" + std::to_string(result) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/buttons") {
    const int role = atoi(field(r.body, "role").c_str());
    for (auto &b : simButtons) if (b.role == role) {
      if (!field(r.body, "link").empty()) b.link = atoi(field(r.body, "link").c_str());
      if (!field(r.body, "percent").empty()) b.percent = atoi(field(r.body, "percent").c_str());
    }
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/drop") { dropReplies = atoi(field(r.body, "n").c_str()); return send(fd, 200, "application/json", "{}"); }
  if (r.method == "POST" && r.path == "/sim/storage") {
    storageDelayMs = uint32_t(atoi(field(r.body, "delay").c_str())); storageFail = field(r.body, "fail") == "1";
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/reboot") {
    saveScenario();
    const uint16_t code = api.access.code;
    // What the lamp keeps in flash: classic progress (scores) and the tournament record.
    static uint8_t record[Arena::RecordSize];
    Arena::capture(api.arena, core); Arena::encode(api.arena, record);
    int32_t scores[ControllerCore::TEAMS]; memcpy(scores, core.scores, sizeof scores);
    api = State(); api.access.code = code; boot = random32() | 1; // pairing code is kept in NVS on the lamp
    core.reading(false, t, true); memcpy(core.scores, scores, sizeof scores); // running timers are not restored
    if (!Arena::decode(api.arena, record, core, t)) fprintf(stderr, "arena record not restored\n");
    scenarios->boot=boot;restoreScenario(t);
    // Only what reached "flash" survives: a pending (delayed) write is lost.
    if(!savePending&&!storageFail)writeShowNow();
    savePending=false;restoreShow();copyRestore();simHall=SimHall();
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/setup") {
    if(scenarios->active())return send(fd,409,"application/json","{\"err\":\"scenario\"}");
    // Test fixture: team names/count and rules as Android would configure them.
    const int teams = atoi(field(r.body, "teams").c_str());
    if (teams > 0) core.resizeTeams(unsigned(teams));
    for (int i = 0; i < core.teamCount; ++i) {
      char key[8]; snprintf(key, sizeof key, "n%d", i + 1);
      std::string n = field(r.body, key);
      for (auto &c : n) if (c == '+') c = ' ';
      if (!n.empty()) snprintf(core.teamNames[i], sizeof core.teamNames[i], "%s", n.c_str());
    }
    const std::string a = field(r.body, "answer"); if (!a.empty()) core.answerSeconds = uint16_t(atoi(a.c_str()));
    const std::string w = field(r.body, "wait"); if (!w.empty()) core.waitSeconds = uint8_t(atoi(w.c_str()));
    const std::string q = field(r.body, "max"); if (!q.empty()) core.maxQuestions = uint16_t(atoi(q.c_str()));
    const std::string au = field(r.body, "auto"); if (!au.empty()) core.autoAdvance = au == "1";
    const std::string at = field(r.body, "attempts"); if (!at.empty()) core.attemptLimit = uint8_t(atoi(at.c_str()));
    const std::string fsb=field(r.body,"fsblock");if(!fsb.empty())core.falseStartBlock=fsb=="1";
    const std::string fsp=field(r.body,"fspoint");if(!fsp.empty())core.falseStartPoint=fsp=="1";
    core.newGame(t, true);
    for (int i = 0; i < core.teamCount; ++i) { // optional starting scores for screenshots
      char key[8]; snprintf(key, sizeof key, "s%d", i + 1);
      const std::string v = field(r.body, key); if (!v.empty()) {
        char *end = nullptr;
        const long long score = strtoll(v.c_str(), &end, 10);
        if (end == v.c_str() || *end || score < INT32_MIN || score > INT32_MAX)
          return send(fd, 400, "application/json", "{\"err\":\"score\"}");
        core.scores[i] = int32_t(score);
      }
    }
    saveScenario();
    return send(fd, 200, "application/json", "{}");
  }
  send(fd, 404, "text/plain", "not found");
}

static bool readRequest(int fd, Request &r) {
  std::string data; char buf[4096];
  size_t headEnd = std::string::npos;
  while (headEnd == std::string::npos) {
    ssize_t n = read(fd, buf, sizeof buf); if (n <= 0) return false;
    data.append(buf, size_t(n)); headEnd = data.find("\r\n\r\n");
    if (data.size() > 65536) return false;
  }
  const std::string head = data.substr(0, headEnd);
  const size_t length = size_t(atol(header(head, "Content-Length").c_str()));if(length>65536)return false;
  std::string body = data.substr(headEnd + 4);
  while (body.size() < length) { ssize_t n = read(fd, buf, sizeof buf); if (n <= 0) break; body.append(buf, size_t(n)); }
  std::istringstream line(head.substr(0, head.find("\r\n")));
  std::string target; line >> r.method >> target;
  const size_t q = target.find('?');
  r.path = target.substr(0, q); r.query = q == std::string::npos ? "" : target.substr(q + 1);
  r.body = body.substr(0, length);
  r.token = header(head, "X-BR-Token"); r.brHeader = header(head, "X-BrainRing") == "1";
  r.origin=header(head,"Origin");r.host=header(head,"Host");r.cookie=header(head,"Cookie");
  if(r.token.empty()){
    const std::string key="br_sim=";const auto start=r.cookie.find(key);
    if(start!=std::string::npos){const auto end=r.cookie.find(';',start);r.token=r.cookie.substr(start+key.size(),end==std::string::npos?end:end-start-key.size());}
  }
  return true;
}

int main(int argc, char **argv) {
  signal(SIGPIPE, SIG_IGN);
  const int port = argc > 1 ? atoi(argv[1]) : 8080;
  if (argc > 2) web = argv[2];
  scenarioWeb=argc>3?argv[3]:web+"/scenarios";
  originalWeb=argc>5?argv[5]:web+"/../original";
  if(argc>4)scenarioFiles.root=argv[4];else{char temporary[]="/tmp/brainring-sim-XXXXXX";const char *path=mkdtemp(temporary);if(!path)return 1;scenarioFiles.root=path;}
  std::filesystem::create_directories(scenarioFiles.root);
  showRoot=scenarioFiles.root;
  boot = random32() | 1;
  api.access.rotate(random32);
  core.newGame(now(), true);
  scenarios=std::make_unique<Scenario::Service>(scenarioFiles,core,boot);scenarios->hash=digest;scenarios->random=random32;scenarios->busy=fixedArenaBusy;
  restoreScenario(now());
  restoreShow();copyRestore();
  const int s = socket(AF_INET, SOCK_STREAM, 0); int one = 1;
  setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
  sockaddr_in a{}; a.sin_family = AF_INET; a.sin_port = htons(uint16_t(port)); a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
  if (bind(s, (sockaddr *)&a, sizeof a) || listen(s, 32)) { perror("bind"); return 1; }
  printf("BrainRing lamp simulator on http://127.0.0.1:%d/arena  pairing code %04u\n", port, api.access.code);
  fflush(stdout);
  for (;;) {
    timeval tv{0, 20000}; fd_set set; FD_ZERO(&set); FD_SET(s, &set);
    if (select(s + 1, &set, nullptr, nullptr, &tv) > 0) {
      const int c = accept(s, nullptr, nullptr);
      if (c >= 0) { Request r; if (readRequest(c, r)) handle(c, r); close(c); }
    }
    if(scenarios->active()){
      if(scenarios->package&&Scenario::tick(*scenarios->game,core,*scenarios->package,now()))saveScenario();
    }else{
      core.tick(now()); // the lamp's loop owns timer transitions
      serviceSave(uint32_t(std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count()));
      OperatorApi::arenaSync(api, core, now());
    }
  }
}
