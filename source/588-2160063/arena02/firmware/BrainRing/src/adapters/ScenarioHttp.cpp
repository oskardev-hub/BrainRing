#include "wled.h"
#include "ScenarioHttp.h"
#include "../arena/ArenaAssets.h"
#include "../arena/ScenarioService.h"
#include "../arena/MediaRelay.h"
#include "../runtime/ScenarioRuntime.h"
#include "../runtime/OriginalRuntime.h"
namespace ScenarioHttp {
namespace {
struct Body {size_t received=0,total=0;bool valid=true;};
void chunk(AsyncWebServerRequest *request,uint8_t *data,size_t length,size_t index,size_t total) {
  const size_t max=request->url()=="/arena/og/api/game"?BrainRingRuntime::OriginalGameMax:request->url().startsWith("/arena/og/")?BrainRingRuntime::OriginalDocMax:request->url().startsWith("/arena/scenarios/api/v1/media")?Scenario::MediaRelay::Chunk:Scenario::ChunkSize;
  if(!total||total>max||index>total||length>total-index)return;
  if(!index&&!request->_tempObject){
    void *memory=TaskMemory::allocate(sizeof(Body)+total+1);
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
  if(get){if(const auto *asset=Arena::findAsset(path.c_str())){
    // The pages are embedded in the firmware; no phone has to provision them.
    auto *out=request->beginResponse_P(200,asset->type,asset->data,asset->length);
    if(asset->gzip)out->addHeader("Content-Encoding","gzip");
    out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");
    out->addHeader("Content-Security-Policy",Policy);out->addHeader("Referrer-Policy","no-referrer");request->send(out);return;}}
  const bool original=path.startsWith("/arena/og/api/");
  const char *prefix=original?"/arena/og/api/":"/arena/scenarios/api/v1/";
  if(!path.startsWith(prefix)){request->send(404,"application/json","{\"ok\":false,\"err\":\"not_found\"}");return;}
  const String route=path.substring(strlen(prefix));if(route.indexOf('/')>=0){request->send(404);return;}
  const size_t limit=!original?(route.startsWith("media")?Scenario::MediaRelay::Chunk:Scenario::ChunkSize):route=="cmd"?BrainRingRuntime::OriginalCmdMax:route=="doc"?BrainRingRuntime::OriginalDocMax:route=="game"?BrainRingRuntime::OriginalGameMax:0;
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
  AsyncWebServerResponse *out;
  if(!strcmp(result.type,"application/octet-stream")&&result.body){
    // A picture piece stays in external memory and is copied out as TCP drains.
    const size_t length=result.length;std::shared_ptr<char> bytes(result.body.release(),TaskMemory::Free());
    out=request->beginResponse(result.type,length,[bytes,length](uint8_t *to,size_t room,size_t at)->size_t{
      if(at>=length)return 0;const size_t n=std::min(room,length-at);memcpy(to,bytes.get()+at,n);return n;});
  } else out=request->beginResponse(result.status,result.type,String(result.text(),result.length?result.length:strlen(result.text())));
  if(result.total!=Scenario::Missing)out->addHeader("X-Total",String(static_cast<unsigned long>(result.total)));
  out->addHeader("Cache-Control","no-store");out->addHeader("X-Content-Type-Options","nosniff");request->send(out);
}
}
void install(AsyncWebServer &server){
  server.on("/arena/og",HTTP_ANY,handle,nullptr,chunk).setFilter([](AsyncWebServerRequest *r){return r->url()=="/arena/og"||r->url().startsWith("/arena/og/");});
  server.on("/arena/scenarios",HTTP_ANY,handle,nullptr,chunk).setFilter([](AsyncWebServerRequest *r){return r->url()=="/arena/scenarios"||r->url().startsWith("/arena/scenarios/");});}
}
