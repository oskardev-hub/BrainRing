#pragma once
#include "OperatorWeb.h"
#include "TaskMemory.h"

namespace ArenaHttp {
constexpr char PageType[]="text/html; charset=utf-8";
constexpr char JsonType[]="application/json; charset=utf-8";
constexpr char ContentPolicy[]="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";
struct Result {
  int status;
  TaskMemory::Buffer body;
  const char *text() const { return body ? body.get() : "{\"res\":\"memory\"}"; }
};
inline Result render(OperatorWeb::Route route,const char *token,bool br,const char *form) {
  const bool poll=route==OperatorWeb::Route::Public || route==OperatorWeb::Route::State;
  size_t capacity=poll ? OperatorWeb::PollReply : OperatorWeb::MaxReply;
  auto body=TaskMemory::buffer(capacity);
  if (!body) return {503,nullptr};
  auto reply=BrainRingRuntime::operatorWeb(route,token,br,form,body.get(),capacity);
  if (poll && reply.status==500) {
    body.reset();
    capacity=OperatorWeb::MaxReply;
    body=TaskMemory::buffer(capacity);
    if (!body) return {503,nullptr};
    reply=BrainRingRuntime::operatorWeb(route,token,br,form,body.get(),capacity);
  }
  return {reply.status,std::move(body)};
}
}
