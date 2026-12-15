#include "wled.h"
#include "ScenarioHttp.h"
#include "WebAssetPack.h"
#include "../arena/ArenaAssets.h"
#include "../arena/ScenarioService.h"
#include "../runtime/ScenarioRuntime.h"
#include "../runtime/OriginalRuntime.h"
namespace ScenarioHttp {
namespace {
struct Body {size_t received=0,total=0;bool valid=true;};
bool packAuth(AsyncWebServerRequest *r) {
  const String origin=r->header("Origin"),host=r->host(),cookie=r->header("Cookie"),token=r->header("X-BR-Token");
  return WebAssetPack::allowed(token.c_str(),r->header("X-BrainRing")=="1",
      {false,uint32_t(r->client()->remoteIP()),cookie.c_str()},origin.c_str(),host.c_str());
}
void chunk(AsyncWebServerRequest *request,uint8_t *data,size_t length,size_t index,size_t total) {
  const bool pack=request->url()==WebAssetPack::Route;
  if(pack&&(!index&&(!WebAssetPack::supportsSize(total)||request->contentType()!="application/octet-stream"||!packAuth(request))))return;
  const size_t max=pack?total:request->url()=="/arena/og/api/game"?BrainRingRuntime::OriginalGameMax:request->url().startsWith("/arena/og/")?BrainRingRuntime::OriginalDocMax:Scenario::ChunkSize;
  if(!total||total>max||index>total||length>total-index)return;
  if(!index&&!request->_tempObject){
    void *memory=pack?heap_caps_malloc(sizeof(Body)+total+1,MALLOC_CAP_SPIRAM|MALLOC_CAP_8BIT):TaskMemory::allocate(sizeof(Body)+total+1);
    if(!memory)return;
    auto *body=new(memory) Body();body->total=total;request->_tempObject=body;
  }
  auto *body=static_cast<Body*>(request->_tempObject);if(!body)return;
  if(!body->valid||body->total!=total||body->received!=index){body->valid=false;return;}
  char *out=reinterpret_cast<char*>(body+1);memcpy(out+index,data,length);body->received+=length;out[body->received]=0;
}
String escaped(const String &in){String out;static const char hex[]="0123456789ABCDEF";for(unsigned i=0;i<in.length();++i){uint8_t c=in[i];if((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='-'||c=='_'||c=='.')out+=char(c);else{out+='%';out+=hex[c>>4];out+=hex[c&15];}}return out;}
void handle(AsyncWebServerRequest *request) {
  const String path=request->url();const bool get=request->method()==HTTP_GET;
  if(path==WebAssetPack::Route){
    int status=200;
    if(!get){
      if(request->method()!=HTTP_POST)status=405;
      else if(!packAuth(request))status=403;
      else if(request->contentType()!="application/octet-stream"||!WebAssetPack::supportsSize(request->contentLength()))status=400;
      else {
        const auto *body=static_cast<const Body*>(request->_tempObject);
        status=body&&body->valid&&body->received==request->contentLength()?
            WebAssetPack::accept(reinterpret_cast<const char*>(body+1),body->received):503;
      }
    }
    const auto *version=request->getParam("v");
    const auto *packLevel=request->getParam("p");
    char json[WebAssetPack::StatusCapacity];
    WebAssetPack::statusJson(json,sizeof json,WebAssetPack::statusClient(
        version?version->value().c_str():nullptr,packLevel?packLevel->value().c_str():nullptr));
    auto *out=request->beginResponse(status,"application/json",json);
    out->addHeader("Cache-Control","no-store");request->send(out);return;
  }
  if(get){if(const auto *asset=Arena::findAsset(path.c_str())){
    const auto body=WebAssetPack::content(*asset);
    const bool setup=!WebAssetPack::ready()&&(path=="/arena/scenarios"||path=="/arena/scenarios/");
    auto *out=body.bytes&&!setup?request->beginResponse_P(200,asset->type,body.bytes,body.length):
        request->beginResponse(503,"text/html; charset=utf-8",WebAssetPack::Unavailable);
    if(body.bytes&&!setup)out->addHeader("Content-Encoding","gzip");
    out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");
    out->addHeader("Content-Security-Policy",Policy);out->addHeader("Referrer-Policy","no-referrer");request->send(out);return;}}
  const bool original=path.startsWith("/arena/og/api/");
  const char *prefix=original?"/arena/og/api/":"/arena/scenarios/api/v1/";
  if(!path.startsWith(prefix)){request->send(404,"application/json","{\"ok\":false,\"err\":\"not_found\"}");return;}
  const String route=path.substring(strlen(prefix));if(route.indexOf('/')>=0){request->send(404);return;}
  const size_t limit=!original?Scenario::ChunkSize:route=="cmd"?BrainRingRuntime::OriginalCmdMax:route=="doc"?BrainRingRuntime::OriginalDocMax:route=="game"?BrainRingRuntime::OriginalGameMax:0;
  if(request->contentLength()>limit){request->send(413);return;}
  auto *body=static_cast<Body*>(request->_tempObject);
  const char *method=get?"GET":request->method()==HTTP_POST?"POST":request->method()==HTTP_PUT?"PUT":request->method()==HTTP_DELETE?"DELETE":"";
  if(!*method){request->send(405);return;}
  const bool form=original&&route=="cmd"&&request->contentType().startsWith("application/x-www-form-urlencoded");
  String query,encoded;
  for(size_t i=0;i<request->params();++i){
    const auto *p=request->getParam(i);if(p->isFile())continue;
    if(p->isPost()&&!form)continue;
    String &field=p->isPost()?encoded:query;
    if(field.length())field+='&';field+=escaped(p->name());field+='=';field+=escaped(p->value());
    if((p->isPost()&&field.length()>limit)||(!p->isPost()&&field.length()>256)){request->send(413);return;}
  }
  if(request->contentLength()&&!form&&(!body||!body->valid||body->received!=request->contentLength())){request->send(400);return;}
  const String token=request->hasHeader("X-BR-Token")?request->header("X-BR-Token"):String();
  const String cookies=request->hasHeader("Cookie")?request->header("Cookie"):String();
  const String origin=request->hasHeader("Origin")?request->header("Origin"):String();
  const String host=request->host();
  const bool marker=request->hasHeader("X-BrainRing")&&request->header("X-BrainRing")=="1";
  Scenario::Request input;input.method=method;input.route=route.c_str();input.query=query.c_str();input.body=form?encoded.c_str():body?reinterpret_cast<char*>(body+1):"";input.length=form?encoded.length():body?body->received:0;input.now=millis();
  OperatorWeb::Peer peer{false,uint32_t(request->client()->remoteIP()),cookies.c_str()};
  auto result=original?BrainRingRuntime::originalWeb(input,token.c_str(),marker,peer,origin.c_str(),host.c_str())
                      :BrainRingRuntime::scenarioWeb(input,token.c_str(),marker,peer,origin.c_str(),host.c_str());
  auto *out=request->beginResponse(result.status,result.type,String(result.text(),result.length?result.length:strlen(result.text())));
  if(result.total!=Scenario::Missing)out->addHeader("X-Total",String(static_cast<unsigned long>(result.total)));
  out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");request->send(out);
}
}
void install(AsyncWebServer &server){
  server.on("/arena/og",HTTP_ANY,handle,nullptr,chunk).setFilter([](AsyncWebServerRequest *r){return r->url()=="/arena/og"||r->url().startsWith("/arena/og/");});
  server.on("/arena/scenarios",HTTP_ANY,handle,nullptr,chunk).setFilter([](AsyncWebServerRequest *r){return r->url()=="/arena/scenarios"||r->url().startsWith("/arena/scenarios/");});}
}
