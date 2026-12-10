#pragma once
#include "OperatorWeb.h"
#include "TaskMemory.h"
#include <stdio.h>

namespace ArenaHttp {
constexpr char PageType[]="text/html; charset=utf-8";
constexpr char JsonType[]="application/json; charset=utf-8";
constexpr char ContentPolicy[]="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
inline void cookieHeader(char *out,size_t cap,const OperatorWeb::Reply &reply,bool tls) {
  out[0]=0;
  if (!reply.clearCookie&&!reply.cookie[0]) return;
  snprintf(out,cap,"%s=%s; Path=/arena; Max-Age=%lu; HttpOnly; SameSite=Strict%s",
           tls?"br_web_tls":"br_web_http",reply.cookie,reply.clearCookie?0UL:7776000UL,tls?"; Secure":"");
}
struct Result {
  int status;
  TaskMemory::Buffer body;
  OperatorWeb::Reply reply;
  const char *text() const { return body ? body.get() : "{\"res\":\"memory\"}"; }
};
inline Result render(OperatorWeb::Route route,const char *token,bool br,const char *form,OperatorWeb::Peer peer={}) {
  const bool poll=route==OperatorWeb::Route::Public || route==OperatorWeb::Route::State;
  const bool shortReply=route==OperatorWeb::Route::Pair||route==OperatorWeb::Route::Logout;
  size_t capacity=shortReply?192:(poll?OperatorWeb::PollReply:OperatorWeb::MaxReply);
  auto body=TaskMemory::buffer(capacity);
  if (!body) return {503,nullptr};
  auto reply=BrainRingRuntime::operatorWeb(route,token,br,form,body.get(),capacity,peer);
  if (poll && reply.status==500) {
    body.reset();
    capacity=OperatorWeb::MaxReply;
    body=TaskMemory::buffer(capacity);
    if (!body) return {503,nullptr};
    reply=BrainRingRuntime::operatorWeb(route,token,br,form,body.get(),capacity,peer);
  }
  return {reply.status,std::move(body),reply};
}
}
