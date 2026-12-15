#include "ArenaHttps.h"
#include "ArenaHttp.h"
#include "ArenaTlsIdentity.h"
#include "OperatorPages.h"
#include "ScenarioHttp.h"
#include "WebAssetPack.h"
#include "../arena/ArenaAssets.h"
#include "../arena/ScenarioService.h"
#include "../runtime/ScenarioRuntime.h"
#include "../runtime/OriginalRuntime.h"
#include "RuntimeContext.h"
#include "quiz_diagnostics.h"
#include <esp_heap_caps.h>
#include <esp_https_server.h>
#include <esp_timer.h>
#include <esp_tls.h>
#include <lwip/sockets.h>
#include <mbedtls/ssl.h>

namespace {
std::atomic<TaskHandle_t> handshakeTask{nullptr};
int64_t handshakeDeadline=0;

bool handshakeExpired() {
  const auto task=handshakeTask.load(std::memory_order_acquire);
  return task && task==xTaskGetCurrentTaskHandle() && esp_timer_get_time()>=handshakeDeadline;
}
}

// esp-tls retries WANT_READ and WANT_WRITE during server handshakes even
// after lwIP's socket timeout. Let the SDK close the session on a real
// handshake timeout. Traffic outside this handshake uses the original I/O.
extern "C" {
int __real_esp_tls_server_session_create(esp_tls_cfg_server_t *,int,esp_tls_t *);
int __real_mbedtls_net_recv(void *,unsigned char *,size_t);
int __real_mbedtls_net_send(void *,const unsigned char *,size_t);

void *__real_mbedtls_calloc(size_t,size_t);
void *__wrap_mbedtls_calloc(size_t count,size_t size) {
  // Only the large record buffers in the local HTTPS server's handshake.
  // Leave small contexts and all other (including client TLS) allocations
  // with the SDK allocator. ESP-IDF's heap_caps_free handles either heap.
  const auto task=handshakeTask.load(std::memory_order_acquire);
  if (task && task==xTaskGetCurrentTaskHandle() && size &&
      count<=SIZE_MAX/size && count*size>=16384) {
    if (auto *buffer=heap_caps_calloc(count,size,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT))
      return buffer;
  }
  return __real_mbedtls_calloc(count,size);
}


int __wrap_esp_tls_server_session_create(esp_tls_cfg_server_t *config,int fd,esp_tls_t *session) {
  handshakeDeadline=esp_timer_get_time()+2000000;
  handshakeTask.store(xTaskGetCurrentTaskHandle(),std::memory_order_release);
  const int result=__real_esp_tls_server_session_create(config,fd,session);
  handshakeTask.store(nullptr,std::memory_order_release);
  return result;
}

int __wrap_mbedtls_net_recv(void *context,unsigned char *buffer,size_t size) {
  if (handshakeExpired()) return MBEDTLS_ERR_SSL_TIMEOUT;
  return __real_mbedtls_net_recv(context,buffer,size);
}

int __wrap_mbedtls_net_send(void *context,const unsigned char *buffer,size_t size) {
  if (handshakeExpired()) return MBEDTLS_ERR_SSL_TIMEOUT;
  return __real_mbedtls_net_send(context,buffer,size);
}
}

namespace ArenaHttps {
namespace {
using OperatorWeb::Route;
struct Page { const uint8_t *data; size_t size; };
const Page Console={OPERATOR_CONSOLE_GZ,OPERATOR_CONSOLE_GZ_SIZE};
const Page Public={OPERATOR_PUBLIC_GZ,OPERATOR_PUBLIC_GZ_SIZE};
Route PublicApi=Route::Public, StateApi=Route::State, PairApi=Route::Pair,
      CommandApi=Route::Command, LogoutApi=Route::Logout;

httpd_handle_t server=nullptr;
ArenaTlsIdentity::Identity identity;
std::atomic<bool> listen{false}, allowed{false}, running{false};
bool configured=false;
uint32_t attemptedAt=0;

bool idle() {
  using namespace BrainRingRuntime;
  if (!lock || xSemaphoreTake(lock,0)!=pdTRUE) return false;
  const auto phase=core.live.phase;
  const bool result=core.lamp.mode || phase==0 || phase==4 || phase==7;
  xSemaphoreGive(lock);
  return result;
}
esp_err_t reply(httpd_req_t *req,const char *status,const char *type,const char *data,ssize_t size=HTTPD_RESP_USE_STRLEN) {
  if (status) httpd_resp_set_status(req,status);
  httpd_resp_set_type(req,type);
  httpd_resp_set_hdr(req,"Cache-Control","no-store");
  httpd_resp_set_hdr(req,"X-Content-Type-Options","nosniff");
  return httpd_resp_send(req,data,size);
}
esp_err_t unavailable(httpd_req_t *req) {
  return reply(req,"503 Service Unavailable",ArenaHttp::JsonType,"{\"res\":\"unavailable\"}");
}
esp_err_t page(httpd_req_t *req) {
  if (!allowed.load()) return unavailable(req);
  const auto &p=*static_cast<const Page *>(req->user_ctx);
  httpd_resp_set_hdr(req,"Content-Encoding","gzip");
  httpd_resp_set_hdr(req,"Referrer-Policy","no-referrer");
  httpd_resp_set_hdr(req,"Content-Security-Policy",ArenaHttp::ContentPolicy);
  httpd_resp_set_hdr(req,"Permissions-Policy","window-management=(self)");
  return reply(req,nullptr,ArenaHttp::PageType,reinterpret_cast<const char *>(p.data),p.size);
}
esp_err_t home(httpd_req_t *req) {
  if (!allowed.load()) return unavailable(req);
  httpd_resp_set_hdr(req,"Location","/arena");
  return reply(req,"302 Found","text/plain","");
}
const char *statusLine(int status) {
  switch (status) {
    case 200: return "200 OK";
    case 202: return "202 Accepted";
    case 400: return "400 Bad Request";
    case 401: return "401 Unauthorized";
    case 403: return "403 Forbidden";
    case 404: return "404 Not Found";
    case 405: return "405 Method Not Allowed";
    case 409: return "409 Conflict";
    case 410: return "410 Gone";
    case 413: return "413 Payload Too Large";
    case 429: return "429 Too Many Requests";
    case 503: return "503 Service Unavailable";
    default: return "500 Internal Server Error";
  }
}
esp_err_t api(httpd_req_t *req) {
  if (!allowed.load()) return unavailable(req);
  // Tournament setup commands carry UTF-8 names (percent-encoded) and rule sets.
  char form[768]={};
  if (req->content_len >= sizeof(form) || (req->method==HTTP_GET && req->content_len))
    return reply(req,"413 Payload Too Large",ArenaHttp::JsonType,"{}");
  for (size_t at=0;at<req->content_len;) {
    const int received=httpd_req_recv(req,form+at,req->content_len-at);
    if (received<=0) return ESP_FAIL;
    at+=received;
  }
  char token[65]={}, marker[2]={};
  if (httpd_req_get_hdr_value_str(req,"X-BR-Token",token,sizeof(token))!=ESP_OK) token[0]=0;
  const bool br=httpd_req_get_hdr_value_str(req,"X-BrainRing",marker,sizeof(marker))==ESP_OK && marker[0]=='1';
  const auto route=*static_cast<const Route *>(req->user_ctx);
  char cookies[768]={}, responseCookie[136]={};
  sockaddr_in endpoint={}; socklen_t endpointSize=sizeof(endpoint);
  uint32_t address=0;
  if (route==Route::Pair) {
    if (httpd_req_get_hdr_value_str(req,"Cookie",cookies,sizeof(cookies))!=ESP_OK) cookies[0]=0;
    if (getpeername(httpd_req_to_sockfd(req),reinterpret_cast<sockaddr *>(&endpoint),&endpointSize)==0 &&
        endpoint.sin_family==AF_INET) address=endpoint.sin_addr.s_addr;
  }
  const auto result=ArenaHttp::render(route,token,br,form,{true,address,cookies});
  ArenaHttp::cookieHeader(responseCookie,sizeof(responseCookie),result.reply,true);
  if (responseCookie[0]) httpd_resp_set_hdr(req,"Set-Cookie",responseCookie);
  return reply(req,statusLine(result.status),ArenaHttp::JsonType,result.text());
}
esp_err_t scenarioApi(httpd_req_t *req) {
  if(!allowed.load())return unavailable(req);
  std::string uri=req->uri;const auto queryAt=uri.find('?');
  const std::string path=uri.substr(0,queryAt),query=queryAt==std::string::npos?"":uri.substr(queryAt+1);
  auto header=[req](const char *key,char *out,size_t n){if(httpd_req_get_hdr_value_str(req,key,out,n)!=ESP_OK)out[0]=0;};
  if(path==WebAssetPack::Route){
    int status=200;
    if(req->method==HTTP_POST){
      char token[65]={},cookies[768]={},origin[192]={},host[128]={},marker[2]={},type[32]={};
      header("X-BR-Token",token,sizeof token);header("Cookie",cookies,sizeof cookies);
      header("Origin",origin,sizeof origin);header("Host",host,sizeof host);
      header("X-BrainRing",marker,sizeof marker);header("Content-Type",type,sizeof type);
      if(!WebAssetPack::allowed(token,!strcmp(marker,"1"),{true,0,cookies},origin,host))status=403;
      else if(strcmp(type,"application/octet-stream")||!WebAssetPack::supportsSize(req->content_len))status=400;
      else {
        TaskMemory::Buffer data(static_cast<char*>(heap_caps_malloc(req->content_len,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT)));
        if(!data)status=503;
        else {
          for(size_t at=0;at<req->content_len;){const int got=httpd_req_recv(req,data.get()+at,req->content_len-at);if(got<=0)return ESP_FAIL;at+=size_t(got);}
          status=WebAssetPack::accept(data.get(),req->content_len);
        }
      }
    }else if(req->method!=HTTP_GET)status=405;
    char json[WebAssetPack::StatusCapacity];
    const size_t n=WebAssetPack::statusJson(json,sizeof json,
        query=="v=2&p=3"?3:query=="v=2"?2:0);
    return reply(req,status==202?"202 Accepted":statusLine(status),ArenaHttp::JsonType,json,n);
  }
  if(req->method==HTTP_GET){if(const auto *asset=Arena::findAsset(path.c_str())){
    const auto body=WebAssetPack::content(*asset);
    const bool setup=!WebAssetPack::ready()&&(path=="/arena/scenarios"||path=="/arena/scenarios/");
    httpd_resp_set_hdr(req,"Content-Security-Policy",ScenarioHttp::Policy);
    httpd_resp_set_hdr(req,"Referrer-Policy","no-referrer");
    if(!body.bytes||setup)return reply(req,"503 Service Unavailable","text/html; charset=utf-8",WebAssetPack::Unavailable);
    httpd_resp_set_hdr(req,"Content-Encoding","gzip");
    return reply(req,nullptr,asset->type,reinterpret_cast<const char*>(body.bytes),body.length);
  }}
  const bool original=path.rfind("/arena/og/api/",0)==0;
  const char *prefix=original?"/arena/og/api/":"/arena/scenarios/api/v1/";
  if(path.rfind(prefix,0)!=0)return reply(req,"404 Not Found",ArenaHttp::JsonType,"{\"ok\":false,\"err\":\"not_found\"}");
  const char *route=path.c_str()+strlen(prefix);
  const size_t limit=!original?Scenario::ChunkSize:!strcmp(route,"cmd")?BrainRingRuntime::OriginalCmdMax:!strcmp(route,"doc")?BrainRingRuntime::OriginalDocMax:!strcmp(route,"game")?BrainRingRuntime::OriginalGameMax:0;
  if(query.size()>256||req->content_len>limit)return reply(req,"413 Payload Too Large",ArenaHttp::JsonType,"{}");
  auto bytes=TaskMemory::buffer(req->content_len+1);if(!bytes)return reply(req,"503 Service Unavailable",ArenaHttp::JsonType,"{\"ok\":false,\"err\":\"memory\"}");
  for(size_t at=0;at<req->content_len;){int got=httpd_req_recv(req,bytes.get()+at,req->content_len-at);if(got<=0)return ESP_FAIL;at+=size_t(got);}bytes.get()[req->content_len]=0;
  char token[65]={},cookies[768]={},origin[192]={},host[128]={},marker[2]={};
  header("X-BR-Token",token,sizeof token);header("Cookie",cookies,sizeof cookies);header("Origin",origin,sizeof origin);header("Host",host,sizeof host);header("X-BrainRing",marker,sizeof marker);
  Scenario::Request input;input.method=req->method==HTTP_GET?"GET":req->method==HTTP_POST?"POST":req->method==HTTP_PUT?"PUT":"DELETE";
  input.route=route;input.query=query.c_str();input.body=bytes.get();input.length=req->content_len;input.now=millis();
  auto result=original?BrainRingRuntime::originalWeb(input,token,!strcmp(marker,"1"),{true,0,cookies},origin,host)
                      :BrainRingRuntime::scenarioWeb(input,token,!strcmp(marker,"1"),{true,0,cookies},origin,host);
  char total[16];if(result.total!=Scenario::Missing){snprintf(total,sizeof total,"%lu",static_cast<unsigned long>(result.total));httpd_resp_set_hdr(req,"X-Total",total);}
  return reply(req,statusLine(result.status),result.type,result.text(),result.length?result.length:strlen(result.text()));
}
bool registerRoutes() {
  const httpd_uri_t routes[]={
    {"/",HTTP_GET,home,nullptr},
    {"/arena",HTTP_GET,page,const_cast<Page *>(&Console)},
    {"/arena/",HTTP_GET,page,const_cast<Page *>(&Console)},
    {"/arena/public",HTTP_GET,page,const_cast<Page *>(&Public)},
    {"/arena/public/",HTTP_GET,page,const_cast<Page *>(&Public)},
    {"/arena/api/v2/public",HTTP_GET,api,&PublicApi},
    {"/arena/api/v2/state",HTTP_GET,api,&StateApi},
    {"/arena/api/v2/pair",HTTP_POST,api,&PairApi},
    {"/arena/api/v2/cmd",HTTP_POST,api,&CommandApi},
    {"/arena/api/v2/logout",HTTP_POST,api,&LogoutApi},
    {"/arena/scenarios*",HTTP_GET,scenarioApi,nullptr},
    {"/arena/scenarios*",HTTP_POST,scenarioApi,nullptr},
    {"/arena/scenarios*",HTTP_PUT,scenarioApi,nullptr},
    {"/arena/scenarios*",HTTP_DELETE,scenarioApi,nullptr},
    {"/arena/og*",HTTP_GET,scenarioApi,nullptr},
    {"/arena/og*",HTTP_POST,scenarioApi,nullptr}
  };
  for (const auto &route:routes) {
    if (httpd_register_uri_handler(server,&route)!=ESP_OK) return false;
  }
  return true;
}
void start(void *) {
  if (ArenaTlsIdentity::load(identity)) {
    httpd_ssl_config_t config=HTTPD_SSL_CONFIG_DEFAULT();
    // Keep a small bounded pool for the two tabs, including Chrome's
    // speculative connection. Reuse TLS for the short poll requests.
    config.httpd.max_uri_handlers=16;
    config.httpd.uri_match_fn=httpd_uri_match_wildcard;
    config.httpd.max_open_sockets=4;
    config.httpd.backlog_conn=4;
    config.httpd.lru_purge_enable=true;
    config.httpd.recv_wait_timeout=2;
    config.httpd.send_wait_timeout=2;
    config.cacert_pem=identity.certificate();
    config.cacert_len=identity.certSize;
    config.prvtkey_pem=identity.privateKey();
    config.prvtkey_len=identity.keySize;
    const auto result=httpd_ssl_start(&server,&config);
    if (result==ESP_OK && registerRoutes()) {
      listen=true;
      quizLog("HTTPS ready port=443");
    } else {
      if (server) { httpd_ssl_stop(server); server=nullptr; }
      quizLog("HTTPS start failed: %s",esp_err_to_name(result));
    }
  } else {
    quizLog("HTTPS identity unavailable");
  }
  running=false;
  vTaskDelete(nullptr);
}
}
void begin() { configured=ArenaTlsIdentity::exists(); }
bool ready() { return listen.load(); }
void poll(bool online,bool updating) {
  allowed=online;
  if (Serial.available()) ArenaTlsIdentity::pollUsb(!updating && idle());
  else ArenaTlsIdentity::pollUsb(!updating);
  if (!configured || !online || listen || running) return;
  const uint32_t now=millis();
  if ((attemptedAt && uint32_t(now-attemptedAt)<15000) || !idle()) return;
  attemptedAt=now?now:1;
  running=true;
  if (xTaskCreate(start,"br-https-start",4096,nullptr,1,nullptr)!=pdPASS) running=false;
}
}
