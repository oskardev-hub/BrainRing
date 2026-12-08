#include "ArenaHttps.h"
#include "ArenaHttp.h"
#include "ArenaTlsIdentity.h"
#include "OperatorPages.h"
#include "RuntimeContext.h"
#include "quiz_diagnostics.h"
#include <esp_https_server.h>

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
  httpd_resp_set_hdr(req,"Location","/arena/public");
  return reply(req,"302 Found","text/plain","");
}
const char *statusLine(int status) {
  switch (status) {
    case 200: return "200 OK";
    case 400: return "400 Bad Request";
    case 401: return "401 Unauthorized";
    case 403: return "403 Forbidden";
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
  const auto result=ArenaHttp::render(*static_cast<const Route *>(req->user_ctx),token,br,form);
  return reply(req,statusLine(result.status),ArenaHttp::JsonType,result.text());
}
bool registerRoutes() {
  const httpd_uri_t routes[]={
    {"/",HTTP_GET,home,nullptr},
    {"/arena",HTTP_GET,page,const_cast<Page *>(&Console)},
    {"/arena/public",HTTP_GET,page,const_cast<Page *>(&Public)},
    {"/arena/api/v2/public",HTTP_GET,api,&PublicApi},
    {"/arena/api/v2/state",HTTP_GET,api,&StateApi},
    {"/arena/api/v2/pair",HTTP_POST,api,&PairApi},
    {"/arena/api/v2/cmd",HTTP_POST,api,&CommandApi},
    {"/arena/api/v2/logout",HTTP_POST,api,&LogoutApi}
  };
  for (const auto &route:routes) {
    if (httpd_register_uri_handler(server,&route)!=ESP_OK) return false;
  }
  return true;
}
void start(void *) {
  if (ArenaTlsIdentity::load(identity)) {
    httpd_ssl_config_t config=HTTPD_SSL_CONFIG_DEFAULT();
    config.httpd.max_open_sockets=3;
    config.httpd.backlog_conn=3;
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
