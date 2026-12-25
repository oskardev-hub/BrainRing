// BrainRing lamp simulator for the PC.
//
// Runs the real controller rules (ControllerCore) and the real browser API
// (OperatorApi) behind a tiny HTTP server, so the operator console, the
// projector and the Android BLE command frames can be exercised end to end
// without hardware. It is a development tool: radio timing, BLE, flash and
// Wi-Fi coexistence are NOT simulated.
//
//   g++ -std=c++17 -O2 -I../../src/runtime lamp_sim.cpp -lcrypto -o lamp-sim
//   ./lamp-sim [port] [web-dir] [scenario-web-dir] [store-dir]
//
// Extra simulator endpoints (no auth, loopback only):
//   POST /sim/android      body: hex=<40 hex chars>  BLE command frame from the app
//   POST /sim/android/link body: on=0|1             BLE connect / disconnect
//   GET  /sim/board                                  what the app sees (scoped snapshot)
//   POST /sim/press        body: team=<1..N>          radio button press
//   POST /sim/reboot                                  restart: RAM API state is lost, game kept
//   POST /sim/storage      body: fail=0|1              make every flash write of the game engine fail (full or worn flash)
//   POST /sim/buttons  role=N [link=0|1|2] [percent=N]   set what the lamp reports for a team button
//                                                    (the tournament is restored from its saved record)
//   POST /sim/host         body: long=0|1             the physical host button
//   Login: by default the old 4-digit code (lamps up to 588). With BR_SIM_ACCESS=browser
//   in the environment the sim runs the lamp's real request/claim code (BrowserAccess.h):
//   GET  /sim/access                                  pending requests and trusted browsers
//   POST /sim/access  body: action=approve|deny|revoke|forget [id=N] [fail=1]  the phone owner
//   POST /sim/access  body: action=age ms=N           move the login clock forward (expiry)
#include "../../src/arena/ArenaAssets.cpp"
#include "ControllerCore.h"
#include "OperatorApi.h"
#include "../../src/arena/ScenarioService.h"
#include "../../src/arena/MediaShelf.h"
#include <openssl/sha.h>
#include "../../src/runtime/BrowserAccess.h"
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
static bool browserLogin = false;           // BR_SIM_ACCESS=browser: the lamp's real request/claim flow
static OperatorApi::BrowserAccess browser;  // trusted store survives /sim/reboot like NVS does
static uint32_t accessSkew = 0;
static bool androidLinked = true;
static uint32_t boot = 0;
static std::string web = "../../web/operator";
static std::string scenarioWeb;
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
  bool failWrites=false; // /sim/storage fail=1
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
    if(path(p).empty()||failWrites)return false;
    std::ofstream out(path(p),std::ios::binary|(append?std::ios::app:std::ios::trunc));if(!out)return false;
    out.write(static_cast<const char*>(data),bytes);out.flush();const bool good=out.good();out.close();return good&&!out.fail();
  }
  bool replace(const std::string &from,const std::string &to)override {
    if(path(from).empty()||path(to).empty()||failWrites)return false;std::error_code ec;std::filesystem::rename(path(from),path(to),ec);return !ec;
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
static Scenario::MediaRelay relay;
// The idle firmware slot: a file in the store, so it outlives a cold boot.
struct SlotFile:Scenario::ShelfFlash {
  std::string path;std::vector<uint8_t> bytes;
  void open(const std::string &p){path=p;bytes.assign(0x1B0000,0xff);std::ifstream in(p,std::ios::binary);in.read(reinterpret_cast<char*>(bytes.data()),long(bytes.size()));}
  bool save(size_t at,size_t n){std::fstream f(path,std::ios::binary|std::ios::in|std::ios::out);if(!f){std::ofstream(path,std::ios::binary).write(reinterpret_cast<char*>(bytes.data()),long(bytes.size()));return true;}f.seekp(long(at));f.write(reinterpret_cast<char*>(&bytes[at]),long(n));return f.good();}
  size_t size()override{return bytes.size();}
  bool read(size_t at,void *out,size_t n)override{memcpy(out,&bytes[at],n);return true;}
  bool write(size_t at,const void *data,size_t n)override{for(size_t i=0;i<n;++i)bytes[at+i]&=static_cast<const uint8_t*>(data)[i];return save(at,n);}
  bool erase(size_t at,size_t n)override{std::fill_n(&bytes[at],n,0xff);return save(at,n);}
  bool digest(size_t at,size_t n,uint8_t *out)override{SHA256(&bytes[at],n,out);return true;}
};
static SlotFile slotFile;static const char *slotState=nullptr; // POST /sim/slot
static const char *slotBlocked(bool write){
  if(slotState)return slotState;
  return write&&scenarios&&scenarios->active()?"game":nullptr;
}
static Scenario::MediaShelf shelf(slotFile,slotBlocked);
static bool digest(const uint8_t *data,size_t n,uint8_t *out){return SHA256(data,n,out)!=nullptr;}
static bool fixedArenaBusy(void*){return api.arena.stage!=Arena::Off;}
// As in OperatorWeb::operatorArenaCurrentLocked, a fixed tournament can
// change without advancing Scenario::Game::rev or the classic generation.
// In particular WriteEntry only advances Arena::Game::rev. Record a revision
// only on durable success so a failed write can still be retried.
static uint32_t storedTournamentRev = 0;
static uint32_t tournamentRev() { return Arena::active(api.arena) ? api.arena.rev : 0; }
static bool saveScenario() {
  if(!scenarios||!scenarios->game)return false;
  scenarios->sync(now());
  if(scenarios->current() && tournamentRev()==storedTournamentRev)return true;
  static uint8_t arena[Arena::RecordSize],session[SessionProgress::Size];
  Arena::capture(api.arena,core);Arena::encode(api.arena,arena);
  // Match SettingsRuntime: the active scenario projects zero points and
  // timeouts onto the live controller. Those are NOT valid classic settings.
  auto settings=core;
  if(api.arena.stage!=Arena::Off)Arena::classicRules(api.arena,settings);
  auto snapshot=*scenarios->game;
  if(Scenario::active(snapshot))Scenario::restoreClassic(snapshot,settings);
  Scenario::prepareCheckpoint(snapshot,now());
  SessionProgress::encode(settings,ClassicProgress::capture(core),arena,session);
  const bool ok=scenarios->save(session,settings,snapshot,scenarios->ledger);
  if(ok)storedTournamentRev=tournamentRev();
  scenarios->stored(snapshot,ok);return ok;
}
static bool restoreScenario(uint32_t t) {
  auto record=TaskMemory::buffer(Scenario::Checkpoint::Size);if(!record)return false;
  Scenario::CheckpointStore store(scenarioFiles);if(!store.load(reinterpret_cast<uint8_t*>(record.get())))return false;
  ControllerCore next;Arena::Game arena;ClassicProgress classic;Scenario::Game game;Scenario::CommandLedger ledger;
  if(!Scenario::Checkpoint::decode(reinterpret_cast<uint8_t*>(record.get()),next,classic,arena,game,ledger,t))return false;
  core=next;api.arena=arena;storedTournamentRev=tournamentRev();
  return scenarios->restore(game,ledger,t);
}
// Paired buttons, set by a test through /sim/hardware. Nothing until then, like older lamps.
static Scenario::HardwareStatus simHardware;
static bool startScenarios(uint32_t t) {
  // A simulated restart must not keep Game, receipts or a cached journal
  // alive in RAM when the on-disk checkpoint cannot be decoded.
  // The device generates distinct boot ids in scenarioBegin / operatorBegin.
  // Keep the two namespaces disjoint even in deterministic test runs.
  scenarios=std::make_unique<Scenario::Service>(scenarioFiles,core,boot^2u);
  scenarios->bindClassicHall();scenarios->devices=[](void *,Scenario::HardwareStatus &out){out=simHardware;};scenarios->hash=digest;scenarios->random=random32;scenarios->busy=fixedArenaBusy;
  if(restoreScenario(t)){
    // recover() advances the revision even for an already finished show.
    // Match the lamp's SettingsRuntime autosave after a healthy restore:
    // otherwise /state says "pending" forever until the next host action.
    // Do not replace a damaged checkpoint or commit a missing package.
    if(scenarios->active()&&scenarios->package&&scenarios->storageOK&&
       !scenarios->recoveryFailed&&!scenarios->current())saveScenario();
    return true;
  }
  if(!Scenario::CheckpointStore(scenarioFiles).exists())return true;
  scenarios->storageOK=false;scenarios->recoveryFailed=true;return false;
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
                    (std::string(type).rfind("text/html", 0) == 0 ? (externalScripts?"\r\nContent-Security-Policy: default-src 'none'; script-src 'self' 'unsafe-inline' 'unsafe-eval' blob:; worker-src blob:; style-src 'self' 'unsafe-inline' blob:; img-src 'self' blob: data:; media-src 'self' blob: data:; font-src blob: data:; connect-src 'self' blob: data:; frame-src 'self' blob:; object-src blob:; frame-ancestors 'none'; base-uri 'none'; form-action 'none'":"\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'") : "") + extra + "\r\nConnection: close\r\nContent-Length: " +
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

static uint32_t accessNow(){return now()+accessSkew;}
// The lamp: a session token (X-BR-Token) or the trusted-browser cookie (scenario API only).
static uint32_t authorizedDevice(const Request &r,uint32_t t,bool cookie){
  if(!browserLogin){
    if(!api.access.authorized(r.token.c_str(),t))return 0;
    const uint32_t d=SettingsRecord::crc(reinterpret_cast<const uint8_t*>(r.token.data()),r.token.size());return d?d:1;
  }
  const auto *d=browser.authorized(r.token.c_str(),false,accessNow());char proof[33]={};
  if(!d&&cookie&&OperatorApi::cookieValue(r.cookie.c_str(),false,proof))d=browser.credential(proof,false,digest);
  return d?d->id:0;
}
static std::string accessJson(){
  using R=OperatorApi::BrowserAccess::Result;
  browser.expire(accessNow());
  std::string out="{\"pending\":[";bool first=true;
  for(const auto &p:browser.pending){
    if(!p.device.id)continue;
    const char *state=p.result==R::Waiting?"waiting":p.result==R::Approved?"approved":p.result==R::Denied?"denied":"other";
    out+=std::string(first?"":",")+"{\"id\":"+std::to_string(p.device.id)+",\"code\":"+std::to_string(p.comparison)+",\"state\":\""+state+"\"}";first=false;
  }
  out+="],\"trusted\":[";first=true;
  for(const auto &d:browser.trusted.devices)if(d.id){out+=std::string(first?"":",")+std::to_string(d.id);first=false;}
  int sessions=0;for(const auto &x:browser.sessions)if(x.device)++sessions;
  return out+"],\"sessions\":"+std::to_string(sessions)+"}";
}

static void handle(int fd, const Request &r) {
  using namespace OperatorApi;
  const uint32_t t = now();
  if(r.path.rfind("/arena/scenarios/api/v1/",0)==0){
    if(r.method!="GET"&&(!r.brHeader||(!r.origin.empty()&&r.origin!="http://"+r.host)))return send(fd,403,"application/json","{\"ok\":false,\"err\":\"forbidden\"}");
    const uint32_t device=authorizedDevice(r,t,true);
    const std::string route=r.path.substr(strlen("/arena/scenarios/api/v1/"));
    const auto *g=scenarios->game.get();
    const bool hot=g&&g->state==Scenario::Running&&g->phase==Scenario::Open&&!g->paused;
    if(route.rfind("media",0)==0){
      const Scenario::Request media{r.method.c_str(),route.c_str(),r.query.c_str(),r.body.c_str(),r.body.size(),device,t};
      const bool playing=g&&g->state==Scenario::Running&&!g->paused;
      auto reply=Scenario::MediaShelf::owns(media)?shelf.handle(media,playing):relay.handle(media,hot,playing);
      return send(fd,reply.status,reply.type,std::string(reply.text(),reply.length?reply.length:strlen(reply.text())),
                  reply.total==Scenario::Missing?"":"\r\nX-Total: "+std::to_string(reply.total));
    }
    Scenario::Request request{r.method.c_str(),route.c_str(),r.query.c_str(),r.body.c_str(),r.body.size(),device,t};
    request.relayWanted=route=="state"&&device&&relay.pending(t,hot);
    auto reply=scenarios->handle(request);
    if(r.method!="GET"&&reply.status<300)saveScenario();
    const std::string extra=reply.total==Scenario::Missing?"":"\r\nX-Total: "+std::to_string(reply.total);
    return send(fd,reply.status,reply.type,std::string(reply.text(),reply.length?reply.length:strlen(reply.text())),extra);
  }
  if(r.method=="GET"&&r.path.rfind("/arena/scenarios",0)==0){
    std::string name=r.path.substr(strlen("/arena/scenarios"));
    if(name.empty()||name=="/")name="/index.html";
    if(name=="/public"||name=="/public/")name="/public.html";
    // The lamp's own packed bytes (ArenaAssets.cpp), or the plain files Android carries.
    const char *packed=getenv("BR_SIM_LAMP_WEB");
    if(packed&&!strcmp(packed,"1"))if(const auto *asset=Arena::findAsset(r.path.c_str()))
      return send(fd,200,asset->type,std::string(reinterpret_cast<const char*>(asset->data),asset->length),asset->gzip?"\r\nContent-Encoding: gzip":"",true);
    static const char *allowed[]={"/index.html","/public.html","/api.js","/pack.js","/zip.js","/htmlgame.js","/aigame.js","/ai-kit.zip","/original.js","/console.js","/editor.js","/public.js","/app.css","/public.css","/theme.css","/theme.js","/scenery.js","/spec.md","/scenario.schema.json","/examples/quick-quiz.json","/examples/arena-template.json","/examples/bible-arena.json"};
    bool found=false;for(const char *candidate:allowed)if(name==candidate)found=true;
    if(!found)return send(fd,404,"text/plain","not found");
    std::ifstream in(scenarioWeb+name,std::ios::binary);if(!in)return send(fd,404,"text/plain","not found");
    std::stringstream content;content<<in.rdbuf();
    const char *type=name.size()>=5&&name.compare(name.size()-5,5,".html")==0?"text/html; charset=utf-8":name.size()>=3&&name.compare(name.size()-3,3,".js")==0?"application/javascript; charset=utf-8":name.size()>=4&&name.compare(name.size()-4,4,".css")==0?"text/css; charset=utf-8":name.size()>=5&&name.compare(name.size()-5,5,".json")==0?"application/json; charset=utf-8":"text/plain; charset=utf-8";
    return send(fd,200,type,content.str(),"",true);
  }
  // The retired «Покоління» mode: same answer as the lamp, so an old console explains itself.
  if(r.method=="GET"&&(r.path=="/arena/og"||r.path=="/arena/og/"||r.path=="/arena/og/hall")){
    std::ifstream in(scenarioWeb+"/../og/"+(r.path=="/arena/og/hall"?"hall":"index")+".html",std::ios::binary);if(!in)return send(fd,404,"text/plain","not found");
    std::stringstream content;content<<in.rdbuf();return send(fd,200,"text/html; charset=utf-8",content.str(),"",true);
  }
  if(r.path=="/arena/og"||r.path.rfind("/arena/og/",0)==0)return send(fd,410,"application/json","{\"res\":\"removed\"}");
  if(r.method=="GET"&&r.path=="/arena/android-local.js")return send(fd,200,"application/javascript","// Native transport is injected by Android.\n");
  // Exercise the exact shell embedded by operator_web_build.py when requested.
  // Keep legacy operator fixtures available for their compatibility suite.
  const char *shell = getenv("BR_SIM_EMBEDDED_WEB");
  const bool embedded = shell && !strcmp(shell, "1");
  if (r.method == "GET" && (r.path == "/" || r.path == "/arena" || r.path == "/arena/")) return send(fd, 200, "text/html; charset=utf-8", file(embedded ? "console-redirect.html" : "console.html"));
  if (r.method == "GET" && (r.path == "/arena/public" || r.path == "/arena/public/")) return send(fd, 200, "text/html; charset=utf-8", file(embedded ? "public-redirect.html" : "public.html"));
  if (r.method == "GET" && r.path == "/arena/api/v2/public")
    return send(fd, 200, "application/json", json([](Out &o) { publicState(o, api, core, now(), flags()); }));
  // ESP32 registers these as exact routes before the /arena 404 handler.
  // An unknown route is not the private state endpoint.
  if (r.path.rfind("/arena/api/v2/", 0) == 0 &&
      !(r.method == "GET" && r.path == "/arena/api/v2/state") &&
      !(r.method == "POST" && (r.path == "/arena/api/v2/pair" || r.path == "/arena/api/v2/logout" || r.path == "/arena/api/v2/cmd")))
    return send(fd, 404, "application/json", "{\"res\":\"not_found\"}");
  if (r.path.rfind("/arena/api/v2/", 0) == 0 && r.method == "POST" && !r.brHeader)
    return send(fd, 403, "application/json", "{\"res\":\"forbidden\"}");
  if (r.method == "POST" && r.path == "/arena/api/v2/pair" && browserLogin) {
    char out[192]; Out o(out, sizeof out);
    const OperatorWeb::Peer peer(false, 0x0100007fu, r.cookie.c_str());
    const auto reply = browserPair(browser, r.body.c_str(), o, peer, accessNow(), random32, digest);
    std::string cookie;
    if (reply.cookie[0]) cookie = std::string("\r\nSet-Cookie: br_web_http=") + std::string(reply.cookie, strnlen(reply.cookie, sizeof reply.cookie)) + "; Path=/arena; Max-Age=7776000; HttpOnly; SameSite=Strict";
    return send(fd, reply.status, "application/json", o.overflow ? "{}" : out, cookie);
  }
  if (r.method == "POST" && r.path == "/arena/api/v2/pair") {
    uint32_t code = 0; char token[2 * TokenBytes + 1] = {};
    if (!number(r.body.c_str(), "code", code)) return send(fd, 400, "application/json", "{}");
    const auto p = api.access.pair(uint16_t(code), t, random32, token);
    if (p == Access::Pair::Locked) return send(fd, 429, "application/json", "{\"res\":\"locked\"}");
    if (p == Access::Pair::Wrong) return send(fd, 403, "application/json", "{\"res\":\"wrong_code\"}");
    return send(fd, 200, "application/json", std::string("{\"res\":\"ok\",\"token\":\"") + token + "\"}",std::string("\r\nSet-Cookie: br_sim=")+token+"; Path=/arena; HttpOnly; SameSite=Strict");
  }
  if (r.path.rfind("/arena/api/v2/", 0) == 0) {
    if (!authorizedDevice(r, t, false)) return send(fd, 401, "application/json", "{\"res\":\"auth\"}");
    if (r.method == "GET" && r.path == "/arena/api/v2/state") return send(fd, 200, "application/json", stateJson());
    if (r.method == "POST" && r.path == "/arena/api/v2/logout") {
      if (!browserLogin) { api.access.logout(r.token.c_str()); return send(fd, 200, "application/json", "{}"); }
      browser.logout(r.token.c_str());
      return send(fd, 200, "application/json", "{}", "\r\nSet-Cookie: br_web_http=; Path=/arena; Max-Age=0; HttpOnly; SameSite=Strict");
    }
    if (r.method == "POST" && r.path == "/arena/api/v2/cmd") {
      const Outcome out = request(api, core, r.body.c_str(), !scenarios->active(), t, random32);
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
  if (r.method == "POST" && r.path == "/sim/slot") { // state=update takes the slot, state= gives it back
    static std::string state;state=field(r.body,"state");slotState=state.empty()?nullptr:state.c_str();
    if(state=="update")slotFile.erase(0,0x1A0000);
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/android/link") {
    androidLinked = field(r.body, "on") == "1"; core.remoteEnabled = androidLinked;
    if (!androidLinked) core.lostLink();
    return send(fd, 200, "application/json", "{}");
  }
  // input=2&rows=0:3:80,1:2 is role:state:percent, see HardwareStatus.h.
  if (r.method == "POST" && r.path == "/sim/hardware") {
    simHardware=Scenario::HardwareStatus();simHardware.input=uint8_t(atoi(field(r.body,"input").c_str()));
    std::stringstream rows(field(r.body,"rows"));std::string row;
    while(std::getline(rows,row,',')){int role=0,state=0,percent=-1;
      if(sscanf(row.c_str(),"%d:%d:%d",&role,&state,&percent)>=2)simHardware.add(uint8_t(role),state==3,state==2,percent);}
    return send(fd,200,"application/json","{}");
  }
  if (r.method == "POST" && r.path == "/sim/press") {
    const int team = atoi(field(r.body, "team").c_str());
    if(scenarios->active()){
      if(team>=1)scenarios->tap(uint8_t(team-1));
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
      if(scenarios->tap(field(r.body,"long")=="1"?33:32))return send(fd,200,"application/json","{\"result\":\"page\"}");
      const auto result=scenarios->package&&scenarios->room()?Scenario::host(*scenarios->game,core,*scenarios->package,field(r.body,"long")=="1",t):Scenario::BadPhase;
      saveScenario();return send(fd,200,"application/json","{\"result\":\""+std::string(Scenario::resultName(result))+"\"}");
    }
    if (api.check.active(core)) { api.check.end(); return send(fd, 200, "application/json", "{\"result\":\"check\"}"); }
    const int result = core.button(field(r.body, "long") == "1", t);
    arenaSync(api, core, t);
    return send(fd, 200, "application/json", "{\"result\":" + std::to_string(result) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/storage") {
    scenarioFiles.failWrites = field(r.body, "fail") == "1";
    if (!scenarioFiles.failWrites) saveScenario(); // the next write after the fault
    return send(fd, 200, "application/json", "{}");
  }
  if (r.path == "/sim/access") {
    if (!browserLogin) return send(fd, 409, "application/json", "{\"err\":\"code login\"}");
    if (r.method == "GET") return send(fd, 200, "application/json", accessJson());
    using R = OperatorApi::BrowserAccess::Result;
    const std::string action = field(r.body, "action");
    if (action == "age") { accessSkew += uint32_t(atol(field(r.body, "ms").c_str())); return send(fd, 200, "application/json", accessJson()); }
    // The phone owner. Without id: the oldest waiting request (what the phone shows first).
    uint32_t id = uint32_t(strtoul(field(r.body, "id").c_str(), nullptr, 10));
    browser.expire(accessNow());
    if (!id && (action == "approve" || action == "deny")) { const auto *p = browser.waiting(); id = p ? p->device.id : 0; }
    if (!id && action == "revoke") for (const auto &d : browser.trusted.devices) if (d.id) { id = d.id; break; }
    const uint8_t code = action == "approve" ? 1 : action == "deny" ? 2 : action == "revoke" ? 3 : action == "forget" ? 4 : 0;
    if (!code || (code != 4 && !id)) return send(fd, 400, "application/json", "{\"err\":\"action\"}");
    OperatorApi::BrowserAccess::Store next;
    const R result = browser.proposal(code, code == 4 ? 0 : id, next);
    const bool fail = field(r.body, "fail") == "1"; // the NVS write failed: nothing changes, phone shows the error
    if (result == R::Approved && !fail) browser.committed(code, code == 4 ? 0 : id, next);
    const char *name = fail && result == R::Approved ? "storage" : result == R::Approved ? "ok" : result == R::Denied ? "denied" : result == R::Full ? "full" : "expired";
    return send(fd, 200, "application/json", std::string("{\"res\":\"") + name + "\",\"id\":" + std::to_string(id) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/reboot") {
    saveScenario();
    const uint16_t code = api.access.code;
    // What the lamp keeps in flash: classic progress (scores) and the tournament record.
    static uint8_t record[Arena::RecordSize];
    Arena::capture(api.arena, core); Arena::encode(api.arena, record);
    int32_t scores[ControllerCore::TEAMS]; memcpy(scores, core.scores, sizeof scores);
    api = State(); api.access.code = code; boot = random32() | 1; // pairing code is kept in NVS on the lamp
    { const auto kept = browser.trusted; browser = OperatorApi::BrowserAccess(); browser.trusted = kept; } // NVS keeps trusted browsers, RAM loses requests and sessions
    core.reading(false, t, true); memcpy(core.scores, scores, sizeof scores); // running timers are not restored
    if (!Arena::decode(api.arena, record, core, t)) fprintf(stderr, "arena record not restored\n");
    if(!startScenarios(t))return send(fd,500,"application/json","{\"err\":\"recovery\"}");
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
  if(argc>4)scenarioFiles.root=argv[4];else{char temporary[]="/tmp/brainring-sim-XXXXXX";const char *path=mkdtemp(temporary);if(!path)return 1;scenarioFiles.root=path;}
  std::filesystem::create_directories(scenarioFiles.root);
  std::filesystem::create_directories(scenarioFiles.root+"/slot");slotFile.open(scenarioFiles.root+"/slot/pictures.bin");
  boot = random32() | 1;
  { const char *mode = getenv("BR_SIM_ACCESS"); browserLogin = mode && !strcmp(mode, "browser"); }
  api.access.rotate(random32);
  core.newGame(now(), true);
  if(!startScenarios(now()))fprintf(stderr,"scenario checkpoint not restored\n");
  const int s = socket(AF_INET, SOCK_STREAM, 0); int one = 1;
  setsockopt(s, SOL_SOCKET, SO_REUSEADDR, &one, sizeof one);
  sockaddr_in a{}; a.sin_family = AF_INET; a.sin_port = htons(uint16_t(port)); a.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
  if (bind(s, (sockaddr *)&a, sizeof a) || listen(s, 32)) { perror("bind"); return 1; }
  if (browserLogin) printf("BrainRing lamp simulator on http://127.0.0.1:%d/arena  login: phone approval (/sim/access)\n", port);
  else printf("BrainRing lamp simulator on http://127.0.0.1:%d/arena  pairing code %04u\n", port, api.access.code);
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
      OperatorApi::arenaSync(api, core, now());
    }
  }
}
