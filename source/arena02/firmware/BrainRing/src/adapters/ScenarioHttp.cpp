#include "wled.h"
#include "ScenarioHttp.h"
#include "../arena/ArenaAssets.h"
#include "../arena/ScenarioService.h"
#include "../runtime/ScenarioRuntime.h"
namespace ScenarioHttp {
namespace {
struct Body {size_t received=0,total=0;bool valid=true;};
void chunk(AsyncWebServerRequest *request,uint8_t *data,size_t length,size_t index,size_t total) {
  if(!total||total>Scenario::ChunkSize||index>total||length>total-index)return;
  if(!index&&!request->_tempObject){
    void *memory=TaskMemory::allocate(sizeof(Body)+total+1);if(!memory)return;
    auto *body=new(memory) Body();body->total=total;request->_tempObject=body;
  }
  auto *body=static_cast<Body*>(request->_tempObject);if(!body)return;
  if(!body->valid||body->total!=total||body->received!=index){body->valid=false;return;}
  char *out=reinterpret_cast<char*>(body+1);memcpy(out+index,data,length);body->received+=length;out[body->received]=0;
}
String escaped(const String &in){String out;static const char hex[]="0123456789ABCDEF";for(unsigned i=0;i<in.length();++i){uint8_t c=in[i];if((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='-'||c=='_'||c=='.')out+=char(c);else{out+='%';out+=hex[c>>4];out+=hex[c&15];}}return out;}
void handle(AsyncWebServerRequest *request) {
  const String path=request->url();const bool get=request->method()==HTTP_GET;
  if(get){if(const auto *asset=Arena::findAsset(path.c_str())){
    auto *out=request->beginResponse_P(200,asset->type,asset->data,asset->length);
    out->addHeader("Content-Encoding","gzip");out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");
    out->addHeader("Content-Security-Policy",Policy);out->addHeader("Referrer-Policy","no-referrer");request->send(out);return;}}
  constexpr char Prefix[]="/arena/scenarios/api/v1/";
  if(!path.startsWith(Prefix)){request->send(404,"application/json","{\"ok\":false,\"err\":\"not_found\"}");return;}
  const String route=path.substring(sizeof(Prefix)-1);if(route.indexOf('/')>=0){request->send(404);return;}
  if(request->contentLength()>Scenario::ChunkSize){request->send(413);return;}
  auto *body=static_cast<Body*>(request->_tempObject);
  if(request->contentLength()&&(!body||!body->valid||body->received!=request->contentLength())){request->send(400);return;}
  const char *method=get?"GET":request->method()==HTTP_POST?"POST":request->method()==HTTP_PUT?"PUT":request->method()==HTTP_DELETE?"DELETE":"";
  if(!*method){request->send(405);return;}
  String query;
  for(size_t i=0;i<request->params();++i){const auto *p=request->getParam(i);if(p->isPost()||p->isFile())continue;if(query.length())query+='&';query+=escaped(p->name());query+='=';query+=escaped(p->value());}
  const String token=request->hasHeader("X-BR-Token")?request->header("X-BR-Token"):String();
  const String cookies=request->hasHeader("Cookie")?request->header("Cookie"):String();
  const String origin=request->hasHeader("Origin")?request->header("Origin"):String();
  const String host=request->host();
  const bool marker=request->hasHeader("X-BrainRing")&&request->header("X-BrainRing")=="1";
  Scenario::Request input;input.method=method;input.route=route.c_str();input.query=query.c_str();input.body=body?reinterpret_cast<char*>(body+1):"";input.length=body?body->received:0;input.now=millis();
  auto result=BrainRingRuntime::scenarioWeb(input,token.c_str(),marker,{false,uint32_t(request->client()->remoteIP()),cookies.c_str()},origin.c_str(),host.c_str());
  auto *out=request->beginResponse(result.status,result.type,String(result.text(),result.length?result.length:strlen(result.text())));
  if(result.total!=Scenario::Missing)out->addHeader("X-Total",String(static_cast<unsigned long>(result.total)));
  out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");request->send(out);
}
}
void install(AsyncWebServer &server){server.on("/arena/scenarios",HTTP_ANY,handle,nullptr,chunk).setFilter([](AsyncWebServerRequest *r){return r->url()=="/arena/scenarios"||r->url().startsWith("/arena/scenarios/");});}
}
