#include "wled.h"
#include "quiz_diagnostics.h"
#include "RuntimeContext.h"
#include "Platform.h"
#include "BackendHooks.h"
#include "AudioHttp.h"
#include "WebPublic.h"
#include "OperatorPages.h"
#include "OperatorWeb.h"
#include "ArenaHttp.h"
#include "ArenaHttps.h"
#include "ScenarioHttp.h"
#include <ESPmDNS.h>
namespace BrainRingRuntime { bool arenaPublicWeb(char *out); }
#include <esp_task_wdt.h>
#include "Lighting.h"

AsyncWebServer applicationServer(80);

bool NativePins::isPinAllocated(uint8_t p){return PinManager::isPinAllocated(p);}
bool NativePins::allocatePin(uint8_t p,bool out,int){return PinManager::allocatePin(p,out,PinOwner::UM_BrainRing);}
void NativePins::deallocatePin(uint8_t p,int){PinManager::deallocatePin(p,PinOwner::UM_BrainRing);}
uint8_t NativePins::allocateLedc(uint8_t n){return PinManager::allocateLedc(n);}
void NativePins::deallocateLedc(uint8_t at,uint8_t n){PinManager::deallocateLedc(at,n);}

namespace Esp32Platform {
static bool watched=false;
static bool webMdns=false, httpsMdns=false;
static IPAddress webMdnsIp;
static uint32_t webMdnsAttempt=0;
static void serviceWebDiscovery(bool online) {
 const IPAddress ip=online?BrainRingRuntime::routerIpAddress():IPAddress(0u);
 if(webMdns && (!online || ip!=webMdnsIp)) {
  MDNS.end(); webMdns=httpsMdns=false;webMdnsAttempt=0;
 }
 if(webMdns && ArenaHttps::ready() && !httpsMdns) {
  MDNS.addService("https","tcp",443); httpsMdns=true;
 }
 if(!online || webMdns) return;
 const uint32_t now=millis();
 if(webMdnsAttempt && uint32_t(now-webMdnsAttempt)<10000) return;
 // Register only between questions; never hold the game mutex during mDNS I/O.
 using namespace BrainRingRuntime;
 if(!lock || xSemaphoreTake(lock,0)!=pdTRUE) return;
 const bool idle=core.lamp.mode||core.live.phase==0||core.live.phase==4||core.live.phase==7;
 xSemaphoreGive(lock);
 if(!idle) return;
 webMdnsAttempt=now?now:1;
 webMdns=MDNS.begin("brainring");
 if(webMdns){
  webMdnsIp=ip;MDNS.addService("http","tcp",80);
  quizLog("WIFI mDNS brainring.local -> %s",ip.toString().c_str());
 }
}
void begin(){
 Serial.begin(115200);
 quizLogInit();
 #ifdef BRAINRING_DIAGNOSTICS
 quizMountFilesystem();
 #else
 LittleFS.begin(false);
 #endif
 // The application mounts storage; WLED configuration and boot presets are not loaded.
 Lighting::begin();
 ArenaHttps::begin();
 // The application owns the HTTP server. WLED's legacy server is not started.
 // Operator console and audience screen: static, gzip, served from flash.
 auto page=[](const uint8_t *data,size_t size){
  return [data,size](AsyncWebServerRequest *request){
   auto *response=request->beginResponse_P(200,ArenaHttp::PageType,data,size);
   response->addHeader("Content-Encoding","gzip");
   response->addHeader("Cache-Control","no-store");
   response->addHeader("X-Content-Type-Options","nosniff");
   response->addHeader("Referrer-Policy","no-referrer");
   response->addHeader("Content-Security-Policy",ArenaHttp::ContentPolicy);
   request->send(response);
  };
 };
 // ESPAsyncWebServer also matches descendants of a callback URI. The
 // Arena routes are exact: pages must never answer API requests.
 auto exact=[](const char *path){
  return [path](AsyncWebServerRequest *request){return request->url()==path;};
 };
 applicationServer.on("/arena/public",HTTP_GET,page(OPERATOR_PUBLIC_GZ,OPERATOR_PUBLIC_GZ_SIZE)).setFilter(exact("/arena/public"));
 applicationServer.on("/arena",HTTP_GET,page(OPERATOR_CONSOLE_GZ,OPERATOR_CONSOLE_GZ_SIZE)).setFilter(exact("/arena"));
 applicationServer.on("/arena/",HTTP_GET,page(OPERATOR_CONSOLE_GZ,OPERATOR_CONSOLE_GZ_SIZE)).setFilter(exact("/arena/"));
 applicationServer.on("/arena/public/",HTTP_GET,page(OPERATOR_PUBLIC_GZ,OPERATOR_PUBLIC_GZ_SIZE)).setFilter(exact("/arena/public/"));
 // Browser API v2. Bodies are small form-encoded fields; the reply is JSON.
 auto api=[](OperatorWeb::Route route){
  return [route](AsyncWebServerRequest *request){
   String body;
   for(size_t i=0;i<request->params();++i){
    const AsyncWebParameter *p=request->getParam(i);
    if(!p->isPost()||p->isFile())continue;
    if(body.length())body+='&';
    // The server has already decoded the value: encode it again so names with
    // '&', '=', '+' or '%' reach the API exactly as the HTTPS path sends them.
    body+=p->name();body+='=';
    static const char hex[]="0123456789ABCDEF";
    const String &value=p->value();
    for(unsigned i=0;i<value.length();++i){
     const char c=value[i];const uint8_t u=uint8_t(c);
     if((u>='0'&&u<='9')||(u>='a'&&u<='z')||(u>='A'&&u<='Z')||u=='-'||u=='_'||u=='.')body+=c;
     else{body+='%';body+=hex[u>>4];body+=hex[u&15];}
    }
   }
   const String token=request->hasHeader("X-BR-Token")?request->header("X-BR-Token"):String();
   const bool br=request->hasHeader("X-BrainRing")&&request->header("X-BrainRing")=="1";
   const String cookies=route==OperatorWeb::Route::Pair&&request->hasHeader("Cookie")?request->header("Cookie"):String();
   const auto reply=ArenaHttp::render(route,token.c_str(),br,body.c_str(),{false,uint32_t(request->client()->remoteIP()),cookies.c_str()});
   AsyncWebServerResponse *response=request->beginResponse(reply.status,ArenaHttp::JsonType,String(reply.text()));
   char responseCookie[136]={};
   ArenaHttp::cookieHeader(responseCookie,sizeof(responseCookie),reply.reply,false);
   if (responseCookie[0]) response->addHeader("Set-Cookie",responseCookie);
   response->addHeader("Cache-Control","no-store");
   response->addHeader("X-Content-Type-Options","nosniff");
   request->send(response);
  };
 };
 applicationServer.on("/arena/api/v2/public",HTTP_GET,api(OperatorWeb::Route::Public)).setFilter(exact("/arena/api/v2/public"));
 applicationServer.on("/arena/api/v2/state",HTTP_GET,api(OperatorWeb::Route::State)).setFilter(exact("/arena/api/v2/state"));
 applicationServer.on("/arena/api/v2/pair",HTTP_POST,api(OperatorWeb::Route::Pair)).setFilter(exact("/arena/api/v2/pair"));
 applicationServer.on("/arena/api/v2/cmd",HTTP_POST,api(OperatorWeb::Route::Command)).setFilter(exact("/arena/api/v2/cmd"));
 applicationServer.on("/arena/api/v2/logout",HTTP_POST,api(OperatorWeb::Route::Logout)).setFilter(exact("/arena/api/v2/logout"));
 applicationServer.on("/arena/api/v1/public",HTTP_GET,[](AsyncWebServerRequest *request){
  char frame[WebPublic::TextSize];
  const bool ready=BrainRingRuntime::arenaPublicWeb(frame);
  auto *response=request->beginResponse(ready?200:503,"text/plain; charset=utf-8",ready?frame:"unavailable");
  response->addHeader("Cache-Control","no-store");
  response->addHeader("X-Content-Type-Options","nosniff");
  request->send(response);
 }).setFilter(exact("/arena/api/v1/public"));
 // Known Arena routes are registered first. Unknown paths in this namespace
 // must not fall through to the framework's default 500 response.
 ScenarioHttp::install(applicationServer);
 applicationServer.on("/arena",HTTP_ANY,[](AsyncWebServerRequest *request){
  request->send(404,ArenaHttp::JsonType,"{\"res\":\"not_found\"}");
 });
 // Read-only controller identity for the authenticated PC session. No passwords.
 applicationServer.on("/br-desktop/info",HTTP_GET,[](AsyncWebServerRequest *request){
  if(!request->hasParam("sid") || !BrainRingRuntime::desktopOwned(request->client()->remoteIP(),
       strtoul(request->getParam("sid")->value().c_str(),nullptr,10))){
   request->send(403,"text/plain","No desktop session");return;
  }
  String ssid=WiFi.status()==WL_CONNECTED ? WiFi.SSID() : String();
  String encoded;
  encoded.reserve(ssid.length()+8);
  for(unsigned i=0;i<ssid.length();i++){
   char c=ssid[i];
   if(c=='"'||c=='\\')encoded+='\\';
   if(uint8_t(c)<32){encoded+='?';continue;}
   encoded+=c;
  }
  String info=String("{\"ssid\":\"")+encoded+"\",\"ip\":\""+
      WiFi.localIP().toString()+"\",\"connected\":"+
      (WiFi.status()==WL_CONNECTED?"true":"false")+"}";
  request->send(200,"application/json; charset=utf-8",info);
 });
 applicationServer.on("/",HTTP_GET,[](AsyncWebServerRequest *request){
  request->redirect("/arena");
 }).setFilter(exact("/"));
 #ifdef BRAINRING_DIAGNOSTICS
 applicationServer.on("/quiz/log",HTTP_GET,[](AsyncWebServerRequest *request){request->send(200,"text/plain; charset=utf-8",quizLogText());});
 #endif
}
void enableMarkers(){
 BackendHooks::get().beforeShow=BrainRingRuntime::drawMarkers;
 applicationServer.begin(); // Runtime-owned routes are now installed.
 #if WLED_WATCHDOG_TIMEOUT > 0
 esp_task_wdt_init(WLED_WATCHDOG_TIMEOUT,true);
 watched=esp_task_wdt_add(nullptr)==ESP_OK;
 #endif
}
void poll(bool updating){
 #if WLED_WATCHDOG_TIMEOUT > 0
 if(watched)esp_task_wdt_reset();
 #endif
 quizLogPump();
 const bool online=!updating && BrainRingRuntime::routerTrafficAllowed();
 ArenaHttps::poll(online,updating);
 serviceWebDiscovery(online);
 // No WLED lifecycle: playlists, presets, transitions and legacy input handlers
 // must not compete with the application for the strip or the Wi-Fi station.
 // Async HTTP and ESP networking run in their own framework tasks.
 yield();
}
}
namespace BrainRingRuntime {
void installAudioHttp(AudioHttpHandler handler){
 applicationServer.on("/br-desktop/audio",HTTP_GET,[handler](AsyncWebServerRequest *request){
  if(!request->hasParam("sid")||!desktopOwned(request->client()->remoteIP(),strtoul(request->getParam("sid")->value().c_str(),nullptr,10))){request->send(403,"text/plain","No desktop session");return;}
  bool hasId=request->hasParam("id");
  auto reply=handler(hasId,hasId?request->getParam("id")->value():String());
  if(reply.file)request->send(LittleFS,reply.content,reply.type);
  else request->send(reply.status,reply.type,reply.content);
 });
}
}
