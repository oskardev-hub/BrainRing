// Execute the production audio implementation with in-memory NVS/files and PWM.
#include "../src/runtime/ControllerCore.h"
#include <map>
#include <string>
#include <vector>
#include <cstring>
#include <cassert>
#include <cstdio>
#include <cstdlib>
#define IRAM_ATTR
#define MALLOC_CAP_INTERNAL 1
#define MALLOC_CAP_8BIT 2
inline void quizLog(const char*, ...) {}
#define F(x) x
static uint32_t fakeMillis=100;
uint32_t millis(){return fakeMillis;}
void* heap_caps_malloc(size_t n,int){return malloc(n);}
struct String:std::string {
 using std::string::string;
 String(const std::string& s):std::string(s){}
 String(int n):std::string(std::to_string(n)){}
};
static std::map<std::string,std::vector<uint8_t>> nv,files;
struct Preferences {
 static bool fail;
 std::string ns;
 void begin(const char* name,bool){ns=name;}
 size_t getBytesLength(const char* key){return nv[ns+key].size();}
 size_t getBytes(const char* key,void* out,size_t n){auto& b=nv[ns+key];n=n<b.size()?n:b.size();memcpy(out,b.data(),n);return n;}
 size_t putBytes(const char* key,const void* data,size_t n){if(fail)return 0;auto p=static_cast<const uint8_t*>(data);nv[ns+key]=std::vector<uint8_t>(p,p+n);return n;}
 uint8_t getUChar(const char* key,uint8_t fallback){auto& b=nv[ns+key];return b.empty()?fallback:b[0];}
 bool getBool(const char* key,bool fallback){return getUChar(key,fallback)!=0;}
 size_t putUChar(const char* key,uint8_t value){return putBytes(key,&value,1);}
 size_t putBool(const char* key,bool value){return putUChar(key,value);}
};
bool Preferences::fail=false;
struct File {
 std::string name;bool valid=false;
 operator bool()const{return valid;}
 size_t size(){return files[name].size();}
 size_t write(const uint8_t* p,size_t n){files[name]=std::vector<uint8_t>(p,p+n);return n;}
 size_t read(uint8_t* p,size_t n){auto& b=files[name];n=n<b.size()?n:b.size();memcpy(p,b.data(),n);return n;}
 void close(){}
};
struct FS {
 bool fail=false;
 bool exists(const String& p){return files.count(p);}
 File open(const String& p,const char* mode){if(fail && mode[0]=='w') return File();if(mode[0]=='w')files[p].clear();File f;f.name=p;f.valid=files.count(p);return f;}
 bool remove(const String& p){return files.erase(p)>0;}
 bool rename(const String& a,const String& b){if(!exists(a))return false;files[b]=files[a];files.erase(a);return true;}
} LittleFS;
enum class PinOwner {UM_BrainRing};
struct NativePins {
 static bool pins[49],channels[8];
 static bool isPinAllocated(uint8_t pin){return pins[pin];}
 static bool allocatePin(uint8_t pin,bool,int){if(pins[pin])return false;pins[pin]=true;return true;}
 static void deallocatePin(uint8_t pin,int){pins[pin]=false;}
 static uint8_t allocateLedc(int){for(int i=0;i<8;i+=2)if(!channels[i]){channels[i]=true;return i;}return 255;}
 static void deallocateLedc(uint8_t c,int){channels[c]=false;}
};
bool NativePins::pins[49]={},NativePins::channels[8]={};
struct Duty {uint32_t duty=0;};struct Reg {uint32_t duty_start=0,low_speed_update=0;};
struct Channel {Duty duty;Reg conf0,conf1;};struct Group {Channel channel[8];};struct Ledc {Group channel_group[1];} LEDC;
struct hw_timer_t{};static uint32_t lastDuty=0;static bool failSetup=false;
void ledcWrite(int,uint32_t duty){lastDuty=duty;}
double ledcSetup(int,uint32_t frequency,int){return failSetup?0:frequency;}
void ledcAttachPin(int,int){}void ledcDetachPin(int){}
void timerAlarmDisable(hw_timer_t*){}void timerDetachInterrupt(hw_timer_t*){}void timerEnd(hw_timer_t*){}
hw_timer_t* timerBegin(int,int,bool){static hw_timer_t timer;return &timer;}
void timerAttachInterrupt(hw_timer_t*,void(*)(),bool){}void timerAlarmWrite(hw_timer_t*,int,bool){}
void timerWrite(hw_timer_t*,int){}void timerAlarmEnable(hw_timer_t*){}
bool quizFilesystemReady(){return true;}
#define BRAINRING_SETTINGS_NVS_H
struct SettingsNvs {
 std::string name;SettingsNvs(const char* n):name(n){}
 bool read(int i,uint8_t* p,size_t n){auto& v=nv[name+std::to_string(i)];if(v.size()!=n)return false;memcpy(p,v.data(),n);return true;}
 bool write(int i,const uint8_t* p,size_t n){if(Preferences::fail)return false;nv[name+std::to_string(i)]=std::vector<uint8_t>(p,p+n);return true;}
};
namespace BrainRingRuntime {void desktopSound(uint8_t){}bool settingsWorkBusy(){return false;}bool wifiSettingsWorkBusy(){return false;}bool originalWorkBusy(){return false;}bool phoneWorkBusy(){return false;}bool scheduled=false,allowRead=true;bool scheduleAudioRead(){scheduled=allowRead;return scheduled;}}
#include "../src/runtime/SoundAudio.h"
static void configure(uint8_t* p,bool on,int pin,int volume,int event,int mode){memset(p,0,20);p[0]=0x60;p[1]=4;p[3]=on;p[4]=pin;p[5]=volume;p[6]=event;p[7]=mode;ControllerCore::checksum(p);}
int main(){
 SoundAudio::permitted=true;SoundAudio::init();
 assert(SoundAudio::enabled&&SoundAudio::pin==5&&SoundAudio::volume==100);
 uint8_t p[20];configure(p,false,4,33,5,0);
 assert(SoundAudio::accept(p,100));assert(!SoundAudio::enabled&&SoundAudio::pin==4&&SoundAudio::volume==33&&SoundAudio::modes[5]==0);
 SoundAudio::release();SoundAudio::enabled=true;SoundAudio::pin=5;SoundAudio::volume=100;SoundAudio::modes[5]=1;
 SoundAudio::init();assert(!SoundAudio::enabled&&SoundAudio::pin==4&&SoundAudio::volume==33&&SoundAudio::modes[5]==0);
 configure(p,true,5,50,5,1);Preferences::fail=true;LittleFS.fail=true;
 assert(!SoundAudio::accept(p,101));assert(!SoundAudio::enabled&&SoundAudio::pin==4&&SoundAudio::volume==33&&SoundAudio::modes[5]==0);
 Preferences::fail=false;LittleFS.fail=false;assert(SoundAudio::accept(p,102));
 Preferences::fail=true;configure(p,true,5,51,5,1);assert(SoundAudio::accept(p,102));Preferences::fail=false;LittleFS.fail=false;configure(p,true,5,50,5,1);assert(SoundAudio::accept(p,102));assert(SoundAudio::enabled&&SoundAudio::volume==50);
 configure(p,true,2,50,5,1);assert(!SoundAudio::accept(p,103));
 configure(p,true,5,101,5,1);assert(!SoundAudio::accept(p,104));
 configure(p,true,5,50,5,2);assert(!SoundAudio::accept(p,105));
 // A failed new PWM setup must preserve the working output.
 int oldChannel=SoundAudio::channel;failSetup=true;configure(p,true,4,50,5,1);
 assert(!SoundAudio::accept(p,105));assert(SoundAudio::enabled&&SoundAudio::pin==5&&SoundAudio::channel==oldChannel&&!NativePins::pins[4]);failSetup=false;
 // Upload a short custom clip through the production begin/data/commit paths.
 const uint8_t clip[]={128,129,130,131,132,133,134,135,136,137,138,139,140};
 memset(p,0,20);p[0]=0x60;p[1]=4;p[2]=1;p[3]=5;p[4]=sizeof(clip);
 uint32_t crc=soundCrc(clip,sizeof(clip));for(int i=0;i<4;i++)p[6+i]=crc>>(8*i);
 assert(SoundAudio::accept(p,106));
 for(int at=0;at<int(sizeof(clip));at+=12){memset(p,0,20);p[2]=2;p[3]=at;memcpy(p+5,clip+at,sizeof(clip)-at<12?sizeof(clip)-at:12);assert(SoundAudio::accept(p,107));}
 memset(p,0,20);p[2]=3;Preferences::fail=true;LittleFS.fail=true;assert(!SoundAudio::accept(p,108));assert(!files.count(SoundAudio::path(5))&&SoundAudio::upload.active);Preferences::fail=false;LittleFS.fail=false;assert(SoundAudio::accept(p,108));assert(SoundAudio::fileMask&(1u<<5));
 SoundAudio::release();SoundAudio::modes[5]=1;SoundAudio::init();assert(SoundAudio::modes[5]==2);
 SoundAudio::play(5);assert(BrainRingRuntime::scheduled&&SoundAudio::readBusy()&&SoundAudio::playingLength==0);
 assert(!SoundAudio::accept(p,109));SoundAudio::readClip();assert(SoundAudio::playingLength==0);
 SoundAudio::serviceRead(fakeMillis,false);assert(!SoundAudio::readBusy()&&SoundAudio::playingLength==sizeof(clip));
 SoundAudio::play(5);SoundAudio::readClip();SoundAudio::serviceRead(fakeMillis,true);assert(!SoundAudio::readBusy()&&SoundAudio::playingLength==0);
 SoundAudio::play(5);SoundAudio::readClip();SoundAudio::serviceRead(fakeMillis+1501,false);assert(!SoundAudio::readBusy()&&SoundAudio::playingLength==0);
 BrainRingRuntime::allowRead=false;SoundAudio::play(5);assert(!SoundAudio::readBusy()&&SoundAudio::melody.active);BrainRingRuntime::allowRead=true;
 SoundAudio::play(5);SoundAudio::readClip();SoundAudio::serviceRead(fakeMillis,false);assert(SoundAudio::playingLength==sizeof(clip));
 SoundAudio::tick();assert(SoundAudio::position==1);
 SoundAudio::position=SoundAudio::playingLength;SoundAudio::tick();
 SoundAudio::stop();assert(SoundAudio::playingLength==0&&lastDuty==0);
 // Failed deletion preserves the previous custom clip and mode.
 p[2]=7;p[3]=5;Preferences::fail=true;LittleFS.fail=true;assert(!SoundAudio::accept(p,109));assert(files.count(SoundAudio::path(5))&&SoundAudio::modes[5]==2);
 Preferences::fail=false;LittleFS.fail=false;assert(SoundAudio::accept(p,110));assert(!files.count(SoundAudio::path(5))&&SoundAudio::modes[5]==1);
 p[2]=5;assert(SoundAudio::accept(p,111));p[2]=6;p[3]=16;assert(!SoundAudio::accept(p,112));p[3]=5;assert(SoundAudio::accept(p,113));
 MiniState frame;SoundAudio::observe(frame,false,113);assert(SoundAudio::melody.active);
 for(int scene=0;scene<=9;scene++){frame.scene=scene;frame.animationKey++;SoundAudio::observe(frame,false,114+scene);}
 SoundAudio::observe(frame,true,130);SoundAudio::observe(frame,false,131);
 p[2]=4;assert(SoundAudio::accept(p,132));p[2]=255;assert(!SoundAudio::accept(p,133));
 SoundAudio::permitted=false;assert(SoundAudio::output(true,4));assert(SoundAudio::channel<0);SoundAudio::play(0);
 SoundAudio::permitted=true;assert(SoundAudio::output(true,5));SoundAudio::modes[0]=0;SoundAudio::play(0);

 puts("PASS production audio: enabled/volume/pin persistence, write-failure rollback, reserved pin, upload/commit/reboot and playback");
}
