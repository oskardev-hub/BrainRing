#pragma once
#include <WiFi.h>
#include <WiFiUdp.h>
#include <WebServer.h>
#include <Update.h>
#include <Preferences.h>
#include <esp_ota_ops.h>
#include <mbedtls/md5.h>
#include "AppImageGuard.h"
namespace BrainOta {
// A temporary, standalone maintenance LAN. The first device is the AP;
// other OTA devices converge to an existing lower-name AP before phone lock.
class DirectOta {
 WebServer web{82};WiFiUDP udp;Preferences store;
 String role,ssid,token,marker,expected,bootDigest;bool routes=false,ok=false,roleSeen=false,otherRoleSeen=false,staged=false;
 bool scanning=false,locked=false,client=false,report=false,checked=false,healthy=false;
 uint32_t since=0,touched=0,scanAt=0,joinAt=0,restartAt=0,expectedSize=0,written=0;
 uint32_t bootSize=0,bootAddress=0;BrainRadio::AppImageGuard image;
 bool (*safe)()=nullptr;int (*charge)()=nullptr;
 const char*key="BrainRing-OTA";
 String info(){
  String result="{\"protocol\":2,\"id\":\""+WiFi.macAddress()+"\",\"role\":\""+role+"\",\"version\":\"3.82\",\"port\":82,\"battery\":"+String(charge?charge():100);
  return result+",\"token\":\""+token+"\",\"verified\":"+(healthy?"true":"false")+",\"md5\":\""+(healthy?bootDigest:String())+"\",\"report\":"+(report?"true":"false")+"}";
 }
 bool authorized(){return web.header("X-BR-Token")==token;}
 bool remember(){
  const esp_partition_t*p=esp_ota_get_next_update_partition(nullptr);if(!p)return false;
  return store.putUInt("size",expectedSize)==4&&store.putUInt("address",p->address)==4&&store.putString("md5",expected)==expected.length();
 }
 void forget(){store.remove("md5");store.remove("size");store.remove("address");}
 void upload(){
  HTTPUpload&u=web.upload();touched=millis();
  if(u.status==UPLOAD_FILE_START){
   ok=false;staged=false;roleSeen=otherRoleSeen=false;marker="";image=BrainRadio::AppImageGuard();written=0;
   if(report||!authorized()||(safe&&!safe())||(charge&&charge()<20))return;
   expected=web.header("X-BR-MD5");String count=web.header("X-BR-Size");
   if(expected.length()!=32||!count.length()||count.length()>7)return;
   for(unsigned i=0;i<expected.length();i++)if(!isxdigit(expected[i]))return;
   for(unsigned i=0;i<count.length();i++)if(count[i]<'0'||count[i]>'9')return;
   expectedSize=count.toInt();const esp_partition_t*p=esp_ota_get_next_update_partition(nullptr);
   if(!p||expectedSize<65536||expectedSize>p->size)return;
   locked=true;Update.abort();ok=Update.begin(expectedSize,U_FLASH)&&Update.setMD5(expected.c_str());
  }else if(u.status==UPLOAD_FILE_WRITE){
   if(!ok)return;
   if(u.currentSize>expectedSize-written||!image.accept(u.buf,u.currentSize)){ok=false;Update.abort();return;}
   String needle=String("BR_FIRMWARE_ROLE_V2:")+(role=="button"?"BUTTON":"LAMP");
   String other=String("BR_FIRMWARE_ROLE_V2:")+(role=="button"?"LAMP":"BUTTON");
   for(size_t i=0;i<u.currentSize;i++){marker+=char(u.buf[i]);if(marker.length()>29)marker.remove(0,1);if(marker.indexOf(needle.c_str())>=0)roleSeen=true;if(marker.indexOf(other.c_str())>=0)otherRoleSeen=true;}
   if(Update.write(u.buf,u.currentSize)!=u.currentSize){ok=false;Update.abort();return;}written+=u.currentSize;
  }else if(u.status==UPLOAD_FILE_END){
   ok=ok&&written==expectedSize&&image.ready&&roleSeen&&!otherRoleSeen;
   if(ok){staged=true;ok=remember();}
   if(ok)ok=Update.end(false);else Update.abort();
   if(!ok&&staged)forget();
  }else if(u.status==UPLOAD_FILE_ABORTED){ok=false;Update.abort();if(staged)forget();}
 }
 void accessPoint(){
  WiFi.mode(WIFI_AP_STA);WiFi.softAPConfig(IPAddress(192,168,4,1),IPAddress(192,168,4,1),IPAddress(255,255,255,0));
  WiFi.softAP(ssid.c_str(),key,6,false,10);client=false;
 }
 void checkBoot(bool ready){
  if(checked||!report||!ready)return;checked=true;
  const esp_partition_t*p=esp_ota_get_running_partition();if(!p||p->address!=bootAddress||bootSize>p->size)return;
  mbedtls_md5_context ctx;mbedtls_md5_init(&ctx);mbedtls_md5_starts_ret(&ctx);uint8_t b[512],digest[16];bool good=true;
  for(uint32_t at=0;at<bootSize;){size_t n=bootSize-at<sizeof(b)?bootSize-at:sizeof(b);if(esp_partition_read(p,at,b,n)!=ESP_OK){good=false;break;}mbedtls_md5_update_ret(&ctx,b,n);at+=n;delay(0);}
  mbedtls_md5_finish_ret(&ctx,digest);mbedtls_md5_free(&ctx);char hex[33];for(int i=0;i<16;i++)snprintf(hex+i*2,3,"%02x",digest[i]);
  healthy=good&&bootDigest.equalsIgnoreCase(hex);
 }
public:
 bool active=false;
 bool begin(const char*kind,bool (*guard)(),int (*battery)(),bool recovery=false){
  if(active)return true;role=kind;safe=guard;charge=battery;report=recovery;
  if(!store.begin("br-direct-ota",false))return false;
  if(recovery){bootDigest=store.getString("md5","");bootSize=store.getUInt("size",0);bootAddress=store.getUInt("address",0);const esp_partition_t*p=esp_ota_get_running_partition();if(!bootDigest.length()||!p||p->address!=bootAddress){forget();store.end();return false;}}
  String mac=WiFi.macAddress();mac.replace(":","");ssid="BrainRing-OTA-"+mac.substring(6);
  char secret[17];snprintf(secret,sizeof(secret),"%08lx%08lx",(unsigned long)esp_random(),(unsigned long)esp_random());token=secret;
  WiFi.persistent(false);WiFi.setAutoReconnect(false);WiFi.disconnect(false,false);accessPoint();
  if(!routes){routes=true;const char*headers[]={"X-BR-Token","X-BR-MD5","X-BR-Size"};web.collectHeaders(headers,3);
   web.on("/br-info",HTTP_GET,[this]{touched=millis();web.send(200,"application/json",info());});
   web.on("/br-lock",HTTP_POST,[this]{if(!authorized()){web.send(403);return;}locked=true;touched=millis();web.send(200,"application/json",info());});
   web.on("/br-confirm",HTTP_POST,[this]{if(!authorized()||!healthy){web.send(409);return;}forget();web.send(200,"text/plain","confirmed");restartAt=millis()+1000;});
   web.on("/br-firmware",HTTP_POST,[this]{web.send(ok?200:400,"application/json",ok?"{\"accepted\":true}":"{\"accepted\":false}");if(ok)restartAt=millis()+1000;},[this]{upload();});
  }
  web.begin();udp.begin(48542);active=true;since=touched=millis();scanAt=since;return true;
 }
 bool recover(const char*kind,bool (*guard)(),int (*battery)()){return begin(kind,guard,battery,true);}
 void loop(uint32_t now,bool bootReady){
  if(!active)return;checkBoot(bootReady);web.handleClient();
  if(restartAt&&int32_t(now-restartAt)>=0){ESP.restart();return;}
  if((report&&uint32_t(now-since)>90000)||uint32_t(now-since)>900000||(!locked&&uint32_t(now-touched)>300000)){Update.abort();if(report)forget();ESP.restart();return;}
  int n=udp.parsePacket();if(n>0){char request[24]={};int count=udp.read(request,sizeof(request)-1);if(count==17&&!memcmp(request,"BRAINRING_OTA_V2?",17)){String response=info();udp.beginPacket(udp.remoteIP(),udp.remotePort());udp.print(response);udp.endPacket();}}
  if(locked||Update.isRunning())return;
  if(client){if(WiFi.status()==WL_CONNECTED)return;if(uint32_t(now-joinAt)<12000)return;WiFi.disconnect(false,false);accessPoint();scanAt=now;}
  if(!scanning&&uint32_t(now-scanAt)>=3000){WiFi.scanNetworks(true);scanning=true;}
  if(scanning){int count=WiFi.scanComplete();if(count==WIFI_SCAN_RUNNING)return;scanning=false;scanAt=now;String best=ssid;
   for(int i=0;i<count;i++){String candidate=WiFi.SSID(i);if(candidate.startsWith("BrainRing-OTA-")&&candidate.length()==20&&candidate.compareTo(best)<0)best=candidate;}
   WiFi.scanDelete();if(best!=ssid){WiFi.softAPdisconnect(true);WiFi.mode(WIFI_STA);WiFi.begin(best.c_str(),key);client=true;joinAt=now;}
  }
 }
};
}
