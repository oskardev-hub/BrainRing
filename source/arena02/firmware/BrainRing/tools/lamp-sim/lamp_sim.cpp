// BrainRing lamp simulator for the PC.
//
// Runs the real controller rules (ControllerCore) and the real browser API
// (OperatorApi) behind a tiny HTTP server, so the operator console, the
// projector and the Android BLE command frames can be exercised end to end
// without hardware. It is a development tool: radio timing, BLE, flash and
// Wi-Fi coexistence are NOT simulated.
//
//   g++ -std=c++14 -O2 -I../../src/runtime lamp_sim.cpp -o lamp-sim
//   ./lamp-sim [port] [web-dir]          (default 8080, ../../web/operator)
//
// Extra simulator endpoints (no auth, loopback only):
//   POST /sim/android      body: hex=<40 hex chars>  BLE command frame from the app
//   POST /sim/android/link body: on=0|1             BLE connect / disconnect
//   GET  /sim/board                                  what the app sees (scoped snapshot)
//   POST /sim/press        body: team=<1..N>          radio button press
//   POST /sim/reboot                                  restart: RAM API state is lost, game kept
//                                                    (the tournament is restored from its saved record)
//   POST /sim/host         body: long=0|1             the physical host button
#include "ControllerCore.h"
#include "OperatorApi.h"
#include <arpa/inet.h>
#include <chrono>
#include <fstream>
#include <netinet/in.h>
#include <random>
#include <signal.h>
#include <sstream>
#include <string>
#include <sys/socket.h>
#include <unistd.h>

static ControllerCore core;
static OperatorApi::State api;
static bool androidLinked = true;
static uint32_t boot = 0;
static std::string web = "../../web/operator";
static std::mt19937 rng{std::random_device{}()};
static uint32_t random32() { return rng(); }
static uint32_t now() {
  using namespace std::chrono;
  static const auto start = steady_clock::now();
  return uint32_t(duration_cast<milliseconds>(steady_clock::now() - start).count()) + 1;
}

struct Request { std::string method, path, query, body; std::string token; bool brHeader = false; };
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
static void send(int fd, int code, const char *type, const std::string &body) {
  const char *text = code == 200 ? "OK" : code == 401 ? "Unauthorized" : code == 403 ? "Forbidden" :
                     code == 404 ? "Not Found" : code == 429 ? "Too Many Requests" : code == 503 ? "Unavailable" : "Bad Request";
  std::string out = "HTTP/1.1 " + std::to_string(code) + " " + text + "\r\nContent-Type: " + type +
                    "\r\nCache-Control: no-store\r\nX-Content-Type-Options: nosniff" +
                    (std::string(type).rfind("text/html", 0) == 0 ? "\r\nContent-Security-Policy: default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'" : "") + "\r\nConnection: close\r\nContent-Length: " +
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
static OperatorApi::Flags flags() { OperatorApi::Flags f; f.boot = boot; return f; }
static std::string stateJson() {
  return json([](OperatorApi::Out &o) { OperatorApi::operatorState(o, api, core, now(), flags()); });
}
static std::string field(const std::string &body, const char *name) {
  char b[96] = {}; OperatorApi::field(body.c_str(), name, b, sizeof b); return b;
}

static void handle(int fd, const Request &r) {
  using namespace OperatorApi;
  const uint32_t t = now();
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
    return send(fd, 200, "application/json", std::string("{\"res\":\"ok\",\"token\":\"") + token + "\"}");
  }
  if (r.path.rfind("/arena/api/v2/", 0) == 0) {
    if (!api.access.authorized(r.token.c_str(), t)) return send(fd, 401, "application/json", "{\"res\":\"auth\"}");
    if (r.method == "GET" && r.path == "/arena/api/v2/state") return send(fd, 200, "application/json", stateJson());
    if (r.method == "POST" && r.path == "/arena/api/v2/logout") { api.access.logout(r.token.c_str()); return send(fd, 200, "application/json", "{}"); }
    if (r.method == "POST" && r.path == "/arena/api/v2/cmd") {
      const Outcome out = request(api, core, r.body.c_str(), true, t, random32);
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
    // Same order as RuntimeLoop: a running button check takes the press first.
    if (team >= 1 && api.check.press(core, unsigned(team - 1), t))
      return send(fd, 200, "application/json", "{\"result\":\"check\"}");
    const int result = team >= 1 ? core.press(team - 1, t) : -1;
    arenaSync(api, core, t);
    return send(fd, 200, "application/json", "{\"result\":" + std::to_string(result) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/host") {
    if (api.check.active(core)) { api.check.end(); return send(fd, 200, "application/json", "{\"result\":\"check\"}"); }
    const int result = core.button(field(r.body, "long") == "1", t);
    arenaSync(api, core, t);
    return send(fd, 200, "application/json", "{\"result\":" + std::to_string(result) + "}");
  }
  if (r.method == "POST" && r.path == "/sim/reboot") {
    const uint16_t code = api.access.code;
    // What the lamp keeps in flash: classic progress (scores) and the tournament record.
    static uint8_t record[Arena::RecordSize];
    Arena::capture(api.arena, core); Arena::encode(api.arena, record);
    int16_t scores[ControllerCore::TEAMS]; memcpy(scores, core.scores, sizeof scores);
    api = State(); api.access.code = code; boot = random32() | 1; // pairing code is kept in NVS on the lamp
    core.reading(false, t, true); memcpy(core.scores, scores, sizeof scores); // running timers are not restored
    if (!Arena::decode(api.arena, record, core, t)) fprintf(stderr, "arena record not restored\n");
    return send(fd, 200, "application/json", "{}");
  }
  if (r.method == "POST" && r.path == "/sim/setup") {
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
    core.newGame(t, true);
    for (int i = 0; i < core.teamCount; ++i) { // optional starting scores for screenshots
      char key[8]; snprintf(key, sizeof key, "s%d", i + 1);
      const std::string v = field(r.body, key); if (!v.empty()) core.scores[i] = int16_t(atoi(v.c_str()));
    }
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
  const size_t length = size_t(atol(header(head, "Content-Length").c_str()));
  std::string body = data.substr(headEnd + 4);
  while (body.size() < length) { ssize_t n = read(fd, buf, sizeof buf); if (n <= 0) break; body.append(buf, size_t(n)); }
  std::istringstream line(head.substr(0, head.find("\r\n")));
  std::string target; line >> r.method >> target;
  const size_t q = target.find('?');
  r.path = target.substr(0, q); r.query = q == std::string::npos ? "" : target.substr(q + 1);
  r.body = body.substr(0, length);
  r.token = header(head, "X-BR-Token"); r.brHeader = header(head, "X-BrainRing") == "1";
  return true;
}

int main(int argc, char **argv) {
  signal(SIGPIPE, SIG_IGN);
  const int port = argc > 1 ? atoi(argv[1]) : 8080;
  if (argc > 2) web = argv[2];
  boot = random32() | 1;
  api.access.rotate(random32);
  core.newGame(now(), true);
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
    core.tick(now()); // the lamp's loop owns timer transitions
    OperatorApi::arenaSync(api, core, now());
  }
}
