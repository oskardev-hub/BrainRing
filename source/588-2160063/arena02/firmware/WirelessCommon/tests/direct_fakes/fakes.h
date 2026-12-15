#pragma once
#include <string>
#include <cstring>
#include <cstdio>
#include <cctype>
#include <map>
#include <vector>
#include <functional>
#include <algorithm>
#include <openssl/md5.h>
struct String:std::string {
 using std::string::string;String(const std::string&s):std::string(s){}String(unsigned n):std::string(std::to_string(n)){}String(int n):std::string(std::to_string(n)){}
 bool equalsIgnoreCase(const char*s)const{std::string a=*this,b=s;std::transform(a.begin(),a.end(),a.begin(),::tolower);std::transform(b.begin(),b.end(),b.begin(),::tolower);return a==b;}
 String substring(int n)const{return substr(n);}void replace(const char*a,const char*b){size_t at=0;while((at=find(a,at))!=npos){std::string::replace(at,strlen(a),b);at+=strlen(b);}}
 bool startsWith(const char*s)const{return find(s)==0;}int compareTo(const String&s)const{return compare(s);}int indexOf(const char*s)const{auto p=find(s);return p==npos?-1:int(p);}void remove(int p,int n){erase(p,n);}unsigned long toInt()const{return std::stoul(*this);}
};
String operator+(const String&a,const String&b){return String(std::string(a)+std::string(b));}
String operator+(const char*a,const String&b){return String(std::string(a)+std::string(b));}
String operator+(const String&a,const char*b){return String(std::string(a)+std::string(b));}
struct IPAddress {int last=0;IPAddress(){}IPAddress(int,int,int,int d):last(d){}};
uint32_t tick=0;uint32_t millis(){return tick;}void delay(int){}uint32_t esp_random(){return 1234;}
struct {int restarts=0;void restart(){restarts++;}}ESP;
enum {WIFI_AP_STA=3,WIFI_STA=1,WL_CONNECTED=3,WIFI_SCAN_RUNNING=-1};
struct {std::vector<String> networks;bool connected=false;String joined,ap;void persistent(bool){}void setAutoReconnect(bool){}void disconnect(bool,bool){connected=false;}void mode(int){}void softAPConfig(IPAddress,IPAddress,IPAddress){}bool softAP(const char*s,const char*,int,bool,int n){ap=s;return n==10;}void softAPdisconnect(bool){ap="";}String macAddress(){return "AA:BB:CC:DD:EE:FF";}int status(){return connected?WL_CONNECTED:0;}void scanNetworks(bool){}int scanComplete(){return networks.size();}String SSID(int i){return networks[i];}void scanDelete(){}void begin(const char*s,const char*){joined=s;}}WiFi;
struct WiFiUDP {void begin(int){}int parsePacket(){return 0;}int read(char*,int){return 0;}IPAddress remoteIP(){return {};}int remotePort(){return 0;}void beginPacket(IPAddress,int){}void print(String){}void endPacket(){}};
enum {HTTP_GET,HTTP_POST,UPLOAD_FILE_START,UPLOAD_FILE_WRITE,UPLOAD_FILE_END,UPLOAD_FILE_ABORTED,U_FLASH};
struct HTTPUpload {int status=0;uint8_t*buf=nullptr;size_t currentSize=0;};
struct WebServer {static WebServer*instance;std::map<std::string,std::function<void()>> routes,uploads;std::map<std::string,String> headers;HTTPUpload upload_;String body;int status=0;WebServer(int){instance=this;}void collectHeaders(const char**,int){}String header(const char*s){return headers[s];}HTTPUpload&upload(){return upload_;}void on(const char*p,int,std::function<void()> fn){routes[p]=fn;}void on(const char*p,int,std::function<void()> fn,std::function<void()> u){routes[p]=fn;uploads[p]=u;}void send(int n,const char* ="",String s=String()){status=n;body=s;}void begin(){}void handleClient(){}};WebServer*WebServer::instance=nullptr;
struct Preferences {static std::map<std::string,String> strings;static std::map<std::string,uint32_t> ints;bool begin(const char*,bool){return true;}void end(){}size_t putUInt(const char*k,uint32_t n){ints[k]=n;return 4;}size_t putString(const char*k,String n){strings[k]=n;return n.size();}String getString(const char*k,const char*){return strings[k];}uint32_t getUInt(const char*k,uint32_t){return ints[k];}void remove(const char*k){strings.erase(k);ints.erase(k);}};std::map<std::string,String>Preferences::strings;std::map<std::string,uint32_t>Preferences::ints;
struct esp_partition_t {uint32_t address,size;};esp_partition_t running={0x10000,0x140000},nextPart={0x150000,0x140000};std::vector<uint8_t> runningBytes;
const esp_partition_t*esp_ota_get_running_partition(){return &running;}const esp_partition_t*esp_ota_get_next_update_partition(void*){return &nextPart;}const int ESP_OK=0;
int esp_partition_read(const esp_partition_t*,int at,void*out,size_t n){if(at+n>runningBytes.size())return -1;memcpy(out,runningBytes.data()+at,n);return 0;}
String md5(const std::vector<uint8_t>&b){uint8_t d[16];MD5(b.data(),b.size(),d);char text[33];for(int i=0;i<16;i++)snprintf(text+i*2,3,"%02x",d[i]);return text;}
struct {bool active=false;size_t total=0;std::vector<uint8_t> bytes;String hash;bool begin(size_t n,int){active=true;total=n;bytes.clear();return true;}bool setMD5(const char*s){hash=s;return true;}void abort(){active=false;}bool isRunning(){return active;}size_t write(uint8_t*p,size_t n){bytes.insert(bytes.end(),p,p+n);return n;}bool end(bool){active=false;return bytes.size()==total&&md5(bytes)==hash;}}Update;
using mbedtls_md5_context=MD5_CTX;
void mbedtls_md5_init(MD5_CTX*){}void mbedtls_md5_free(MD5_CTX*){}
void mbedtls_md5_starts_ret(MD5_CTX*p){MD5_Init(p);}void mbedtls_md5_update_ret(MD5_CTX*p,uint8_t*b,size_t n){MD5_Update(p,b,n);}void mbedtls_md5_finish_ret(MD5_CTX*p,uint8_t*d){MD5_Final(d,p);}
