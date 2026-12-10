// g++ -std=c++17 -O2 -I src/runtime tests/browser_access_test.cpp -lcrypto -o /tmp/br-access-test
#include "BrowserAccess.h"
#include <openssl/sha.h>
#include <cassert>
#include <string>

using namespace OperatorApi;
static uint32_t randomWord() {
  static uint32_t state = 1;
  return state = state * 1664525U + 1013904223U;
}
static bool sha(const uint8_t *in,size_t size,uint8_t *out) { return SHA256(in,size,out)!=nullptr; }
struct Response { OperatorWeb::Reply reply; std::string body; };
static Response call(BrowserAccess &access, const std::string &body, bool tls=false,
                     const char *cookies=nullptr,uint32_t now=100) {
  char text[192];
  Out out(text,sizeof(text));
  auto reply=browserPair(access,body.c_str(),out,{tls,0x0201a8c0,cookies},now,randomWord,sha);
  assert(!out.overflow);
  return {reply,text};
}
static std::string proof(unsigned n) {
  char b[33]; snprintf(b,sizeof(b),"%032x",n); return b;
}
static std::string token(const Response &res) {
  const size_t start=res.body.find("\"token\":\"");
  assert(start!=std::string::npos);
  return res.body.substr(start+9,32);
}
int main() {
  using State=BrowserAccess::Result;
  BrowserAccess access;
  assert(call(access,"code=1234").reply.status==400);
  assert(call(access,"mode=session").reply.status==401);
  const auto a=proof(1), b=proof(2), c=proof(3);
  auto waiting=call(access,"mode=request&proof="+a);
  assert(waiting.body.find("waiting")!=std::string::npos&&!waiting.reply.cookie[0]);
  assert(waiting.body.find(a)==std::string::npos);
  auto id=access.waiting()->device.id;
  auto comparison=access.waiting()->comparison;
  assert(comparison>=1000&&comparison<=9999);
  assert(call(access,"mode=request&proof="+a).body==waiting.body);
  auto waiting2=call(access,"mode=request&proof="+b,true);
  assert(waiting2.body!=waiting.body);
  auto id2=access.waiting(id)->device.id;
  assert(call(access,"mode=claim&proof="+a).body==waiting.body);
  assert(call(access,"mode=claim&proof="+a,true).reply.status==410);
  BrowserAccess::Store proposal;
  assert(access.proposal(1,id,proposal)==State::Approved);
  assert(call(access,"mode=claim&proof="+a).body==waiting.body);
  access.committed(1,id,proposal);
  assert(access.trusted.valid());
  const auto *begin=reinterpret_cast<const char *>(&access.trusted);
  assert(std::string(begin,sizeof(access.trusted)).find(a)==std::string::npos);
  auto accepted=call(access,"mode=claim&proof="+a);
  assert(accepted.reply.status==200&&a==accepted.reply.cookie);
  assert(accepted.body.find(a)==std::string::npos);
  auto t=token(accepted);
  assert(access.authorized(t.c_str(),false,120));
  assert(!access.authorized(t.c_str(),true,120));
  auto jar="other=ignored; br_web_http="+a;
  assert(token(call(access,"mode=session",false,jar.c_str(),121))==t);
  assert(call(access,"mode=session",true,jar.c_str()).reply.status==401);
  auto copied="br_web_tls="+a;
  assert(call(access,"mode=session",true,copied.c_str()).reply.status==401);
  assert(access.proposal(2,id2,proposal)==State::Denied);
  assert(call(access,"mode=claim&proof="+b,true).reply.status==403);
  assert(call(access,"mode=request&proof="+c,true).reply.status==200);
  assert(call(access,"mode=claim&proof="+c,true,nullptr,BrowserAccess::RequestMs+101).reply.status==410);

  BrowserAccess reboot;
  reboot.trusted=access.trusted;
  assert(!reboot.authorized(t.c_str(),false,120));
  t=token(call(reboot,"mode=session",false,jar.c_str(),120));
  assert(reboot.authorized(t.c_str(),false,121));
  assert(!reboot.authorized(t.c_str(),false,121+BrowserAccess::SessionMs));
  assert(reboot.proposal(3,id,proposal)==State::Approved);
  reboot.committed(3,id,proposal);
  assert(!reboot.authorized(t.c_str(),false,122));
  assert(call(reboot,"mode=session",false,jar.c_str(),122).reply.status==401);
  for(unsigned i=10;i<14;++i)assert(call(reboot,"mode=request&proof="+proof(i)).reply.status==200);
  assert(call(reboot,"mode=request&proof="+proof(14)).reply.status==429);
  assert(reboot.proposal(2,reboot.waiting()->device.id,proposal)==State::Denied);
  assert(call(reboot,"mode=request&proof="+proof(14)).reply.status==200);
  assert(reboot.proposal(4,0,proposal)==State::Approved);
  reboot.committed(4,0,proposal);
  assert(!reboot.waiting());
  puts("browser_access_test: request, approval, denial, expiry, profile and scheme separation, reboot, limits, revoke");
}
