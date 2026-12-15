#include "DirectOta.h"
#include <cassert>
int battery=75;int charge(){return battery;}bool safe(){return true;}
String field(String text,const char*name){String key=String("\"")+name+"\":\"";size_t at=text.find(key)+key.size();return text.substr(at,text.find('"',at)-at);}
void info(){WebServer::instance->routes["/br-info"]();}
bool upload(std::vector<uint8_t> bytes,bool authenticate=true,bool badHash=false){auto&w=*WebServer::instance;info();w.headers["X-BR-Token"]=authenticate?field(w.body,"token"):String("bad");w.headers["X-BR-Size"]=String(unsigned(bytes.size()));w.headers["X-BR-MD5"]=badHash?String(32,'0'):md5(bytes);w.upload_.status=UPLOAD_FILE_START;w.uploads["/br-firmware"]();for(size_t at=0;at<bytes.size();at+=127){w.upload_.status=UPLOAD_FILE_WRITE;w.upload_.buf=bytes.data()+at;w.upload_.currentSize=std::min(size_t(127),bytes.size()-at);w.uploads["/br-firmware"]();}w.upload_.status=UPLOAD_FILE_END;w.uploads["/br-firmware"]();w.routes["/br-firmware"]();return w.status==200;}
int main(){
 BrainOta::DirectOta service;assert(service.begin("button",safe,charge));info();assert(field(WebServer::instance->body,"role")=="button");
 std::vector<uint8_t> image(65536,0);image[0]=0xe9;image[12]=9;image[32]=0x32;image[33]=0x54;image[34]=0xcd;image[35]=0xab;const char*marker="BR_FIRMWARE_ROLE_V2:BUTTON";memcpy(image.data()+125,marker,strlen(marker));
 assert(!upload(image,false));assert(Update.bytes.empty());battery=10;assert(!upload(image));battery=75;
 auto wrong=image;wrong[12]=0;assert(!upload(wrong));wrong=image;memset(wrong.data()+125,0,strlen(marker));assert(!upload(wrong));
 wrong=image;const char*opposite="BR_FIRMWARE_ROLE_V2:LAMP";memcpy(wrong.data()+500,opposite,strlen(opposite));assert(!upload(wrong));
 assert(!upload(image,true,true));assert(Preferences::strings.count("md5")==0);
 assert(upload(image));assert(Preferences::strings["md5"]==md5(image));assert(Preferences::ints["address"]==nextPart.address);
 // Recovery confirms the actual bytes on the running slot after health readiness.
 running=nextPart;runningBytes=image;BrainOta::DirectOta boot;assert(boot.recover("button",safe,charge));boot.loop(1000,false);info();assert(WebServer::instance->body.find("\"verified\":false")!=String::npos);boot.loop(6000,true);info();assert(WebServer::instance->body.find("\"verified\":true")!=String::npos);assert(field(WebServer::instance->body,"md5")==md5(image));assert(!upload(image));
 info();auto&w=*WebServer::instance;w.headers["X-BR-Token"]=field(w.body,"token");w.routes["/br-confirm"]();assert(w.status==200&&Preferences::strings.count("md5")==0);
 // A wrong running slot never claims success after rollback.
 Preferences::strings["md5"]=md5(image);Preferences::ints["address"]=0x10000;BrainOta::DirectOta rollback;assert(!rollback.recover("button",safe,charge));
 // A ready device joins an existing lower-name group, but a phone lock freezes AP.
 BrainOta::DirectOta group;assert(group.begin("button",safe,charge));WiFi.networks={"BrainRing-OTA-000001"};group.loop(4000,true);assert(WiFi.joined=="BrainRing-OTA-000001");
 puts("PASS production DirectOta: auth/low battery/header/role/hash rejection, streaming boundary, NVS, reboot running-slot and digest confirmation, report-only, rollback, AP election");
}
