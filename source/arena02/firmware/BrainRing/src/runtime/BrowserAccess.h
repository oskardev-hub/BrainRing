#pragma once
#include "OperatorApi.h"
#include "OperatorWeb.h"

namespace OperatorApi {

// A comparison code is shown to both people. It never authorizes a request.
struct BrowserAccess {
  static constexpr unsigned Limit = 4, RequestHistory = 8;
  static constexpr uint32_t RequestMs = 180000, SessionMs = 900000;
  static constexpr uint32_t Schema = 0x42525431;
  using Random = uint32_t (*)();
  using Digest = bool (*)(const uint8_t *, size_t, uint8_t *);
  enum class Result : uint8_t { Invalid, Waiting, Approved, Denied, Full, Expired, Storage };
  struct Device {
    uint32_t id = 0, ip = 0;
    uint8_t hash[32] = {}, tls = 0, reserved[3] = {};
  };
  struct Store {
    uint32_t schema = Schema;
    Device devices[Limit];
    bool valid() const {
      if (schema != Schema) return false;
      for (unsigned i = 0; i < Limit; ++i) {
        const Device &d = devices[i];
        if (d.tls > 1 || d.reserved[0] || d.reserved[1] || d.reserved[2]) return false;
        if (d.id) {
          uint8_t nonzero = 0;
          for (auto b : d.hash) nonzero |= b;
          if (!nonzero) return false;
          for (unsigned j = 0; j < i; ++j) if (devices[j].id == d.id) return false;
        }
      }
      return true;
    }
  };
  struct Pending {
    Device device;
    uint32_t at = 0;
    uint16_t comparison = 0;
    Result result = Result::Invalid;
  };
  struct Session {
    uint8_t token[TokenBytes] = {};
    uint32_t device = 0, seen = 0;
  };

  Store trusted;
  Pending pending[RequestHistory];
  Session sessions[Limit];

  static bool equal(const uint8_t *a, const uint8_t *b, size_t n) {
    uint8_t difference = 0;
    for (size_t i = 0; i < n; ++i) difference |= uint8_t(a[i] ^ b[i]);
    return difference == 0;
  }
  static bool digest(const char *proof, uint8_t *hash, Digest hashFn) {
    uint8_t binary[TokenBytes];
    return Access::parse(proof, binary) && hashFn(binary, sizeof(binary), hash);
  }
  const Device *device(uint32_t id) const {
    if (!id) return nullptr;
    for (const auto &d : trusted.devices) if (d.id == id) return &d;
    return nullptr;
  }
  const Device *credential(const char *proof, bool tls, Digest hashFn) const {
    uint8_t hash[32];
    if (!digest(proof, hash, hashFn)) return nullptr;
    for (const auto &d : trusted.devices) {
      if (d.id && d.tls == tls && equal(d.hash, hash, sizeof(hash))) return &d;
    }
    return nullptr;
  }
  void expire(uint32_t now) {
    for (auto &p : pending) {
      if (p.device.id && uint32_t(now - p.at) >= RequestMs) p = Pending();
    }
  }
  const Pending *find(uint32_t id) const {
    if (!id) return nullptr;
    for (const auto &p : pending) if (p.device.id == id) return &p;
    return nullptr;
  }
  const Pending *waiting(uint32_t skip = 0) const {
    const Pending *first = nullptr;
    for (const auto &p : pending) {
      if (p.result != Result::Waiting || p.device.id == skip) continue;
      if (!first || int32_t(p.at - first->at) < 0) first = &p;
    }
    return first;
  }
  Result ask(const char *proof, bool tls, uint32_t ip, uint32_t now, Random random, Digest hashFn,
             bool create, const Pending *&request) {
    request = nullptr;
    uint8_t hash[32];
    if (!digest(proof, hash, hashFn)) return Result::Invalid;
    expire(now);
    for (const auto &p : pending) {
      if (p.device.id && p.device.tls == tls && equal(p.device.hash, hash, sizeof(hash))) {
        request = &p;
        return p.result;
      }
    }
    if (!create) return Result::Expired;
    // An already-issued credential can only renew a session with its cookie.
    if (credential(proof, tls, hashFn)) return Result::Invalid;
    Pending *slot = nullptr, *oldestCompleted = nullptr;
    unsigned queued = 0;
    for (auto &p : pending) {
      if (!p.device.id) { if (!slot) slot = &p; }
      else if (p.result == Result::Waiting) ++queued;
      else if (!oldestCompleted || int32_t(p.at - oldestCompleted->at) < 0) oldestCompleted = &p;
    }
    if (queued >= Limit) return Result::Full;
    if (!slot) slot = oldestCompleted;
    if (!slot) return Result::Full;
    *slot = Pending();
    uint32_t id = random();
    if (!id) id = 1;
    while (device(id) || find(id)) if (++id == 0) id = 1;
    uint16_t comparison = uint16_t(1000 + random() % 9000);
    for (;;) {
      bool collision = false;
      for (const auto &p : pending) if (p.device.id && p.comparison == comparison) collision = true;
      if (!collision) break;
      comparison = comparison == 9999 ? 1000 : comparison + 1;
    }
    slot->device.id = id;
    slot->device.ip = ip;
    slot->device.tls = tls;
    memcpy(slot->device.hash, hash, sizeof(hash));
    slot->at = now;
    slot->comparison = comparison;
    slot->result = Result::Waiting;
    request = slot;
    return Result::Waiting;
  }
  // Prepare a snapshot for durable commit. Apply it only after storage reports success.
  Result proposal(uint8_t action, uint32_t id, Store &out) {
    out = trusted;
    if (action == 1 || action == 2) {
      const auto *p = find(id);
      if (!p || p->result != Result::Waiting) return Result::Expired;
      if (action == 2) { end(id, Result::Denied); return Result::Denied; }
      for (auto &d : out.devices) {
        if (!d.id) { d = p->device; return Result::Approved; }
      }
      return Result::Full;
    }
    if (action == 3) {
      if (!id) return Result::Invalid;
      for (auto &d : out.devices) {
        if (d.id == id) { d = Device(); return Result::Approved; }
      }
      return Result::Expired;
    }
    if (action == 4) { out = Store(); return Result::Approved; }
    return Result::Invalid;
  }
  void end(uint32_t id, Result outcome) {
    if (!id) return;
    for (auto &p : pending) if (p.device.id == id) p.result = outcome;
  }
  void committed(uint8_t action, uint32_t id, const Store &store) {
    trusted = store;
    if (action == 1) end(id, Result::Approved);
    else if (action == 3) end(id, Result::Denied);
    else if (action == 4) {
      // In-flight requests also require a fresh, explicit confirmation.
      for (auto &p : pending) if (p.device.id) p.result = Result::Denied;
    }
    for (auto &s : sessions) if (s.device && !device(s.device)) s = Session();
  }
  bool session(const Device &d, uint32_t now, Random random, char *token) {
    if (!d.id) return false;
    Session *slot = nullptr;
    for (auto &s : sessions) {
      if (s.device == d.id && uint32_t(now - s.seen) < SessionMs) {
        s.seen = now; Access::hex(s.token, token); return true;
      }
      if (!slot && (!s.device || s.device == d.id || uint32_t(now - s.seen) >= SessionMs)) slot = &s;
    }
    if (!slot) return false;
    for (unsigned i = 0; i < TokenBytes; i += 4) {
      const uint32_t word = random();
      memcpy(slot->token + i, &word, 4);
    }
    slot->device = d.id;
    slot->seen = now;
    Access::hex(slot->token, token);
    return true;
  }
  const Device *authorized(const char *token, bool tls, uint32_t now) {
    uint8_t binary[TokenBytes];
    if (!Access::parse(token, binary)) return nullptr;
    for (auto &s : sessions) {
      const auto *d = device(s.device);
      if (d && d->tls == tls && uint32_t(now - s.seen) < SessionMs && equal(s.token, binary, sizeof(binary))) {
        s.seen = now; return d;
      }
    }
    return nullptr;
  }
  void logout(const char *token) {
    uint8_t binary[TokenBytes];
    if (!Access::parse(token, binary)) return;
    for (auto &s : sessions) if (s.device && equal(s.token, binary, sizeof(binary))) s = Session();
  }
};

inline bool cookieValue(const char *header, bool tls, char *out) {
  constexpr size_t Length=2*OperatorApi::TokenBytes;
  const char *name=tls?"br_web_tls":"br_web_http";
  const size_t n=strlen(name);
  bool found=false;
  for (const char *p=header; p&&*p;) {
    while (*p==' '||*p==';') ++p;
    const char *end=strchr(p,';');
    if (!end) end=p+strlen(p);
    if (size_t(end-p)==n+1+Length&&!strncmp(p,name,n)&&p[n]=='=') {
      if (found) return false;
      memcpy(out,p+n+1,Length); out[Length]=0; found=true;
    }
    p=end;
  }
  return found;
}

inline OperatorWeb::Reply browserPair(BrowserAccess &access,const char *body,Out &o,
                                      OperatorWeb::Peer peer,uint32_t wall,
                                      BrowserAccess::Random random,BrowserAccess::Digest hash) {
  OperatorWeb::Reply reply;
  char mode[10]={}, proof[2*TokenBytes+1]={}, tokenHex[2*TokenBytes+1]={};
  field(body,"mode",mode,sizeof(mode));
  if (!strcmp(mode,"session")) {
    const auto *d=cookieValue(peer.cookies,peer.tls,proof)?access.credential(proof,peer.tls,hash):nullptr;
    if (d&&access.session(*d,wall,random,tokenHex)) {
      o.raw("{\"res\":\"ok\",\"token\":"); o.str(tokenHex); o.raw("}");
    } else { reply.status=401; o.raw("{\"res\":\"auth\"}"); }
  } else if ((!strcmp(mode,"request")||!strcmp(mode,"claim"))&&field(body,"proof",proof,sizeof(proof))) {
    using PairResult=BrowserAccess::Result;
    const bool create=!strcmp(mode,"request");
    const BrowserAccess::Pending *pending=nullptr;
    auto result=access.ask(proof,peer.tls,peer.address,wall,random,hash,create,pending);
    const auto *d=(!create&&(result==PairResult::Approved||result==PairResult::Expired))?
        access.credential(proof,peer.tls,hash):nullptr;
    if (d&&access.session(*d,wall,random,tokenHex)) {
      memcpy(reply.cookie,proof,sizeof(reply.cookie));
      o.raw("{\"res\":\"ok\",\"token\":"); o.str(tokenHex); o.raw("}");
    } else if (pending && (result==PairResult::Waiting || (create&&result==PairResult::Approved))) {
      o.raw("{\"res\":\"waiting\",\"code\":"); o.unum(pending->comparison); o.raw("}");
    } else if (result==PairResult::Denied) {
      reply.status=403; o.raw("{\"res\":\"denied\"}");
    } else if (result==PairResult::Full) {
      reply.status=429; o.raw("{\"res\":\"full\"}");
    } else if (result==PairResult::Expired) {
      reply.status=410; o.raw("{\"res\":\"expired\"}");
    } else { reply.status=400; o.raw("{\"res\":\"invalid\"}"); }
  } else { reply.status=400; o.raw("{\"res\":\"request_required\"}"); }
  return reply;
}
}
