#include <Arduino.h>
#include <Preferences.h>
#include <NeoPixelBus.h>
#include <atomic>
#include <WiFi.h>
#include <WebServer.h>
#include <WiFiUdp.h>
#include <Update.h>
#include <esp_now.h>
#include <esp_wifi.h>
#include <esp_sleep.h>
#include <esp_system.h>
#include <driver/rtc_io.h>
#include <driver/rmt.h>
#include "OtaLed.h"
#include "RadioProtocol.h"
#include "ButtonVersion.h"
#include "ReleaseVersion.h"
#include "ButtonBinding.h"
#include "DiagnosticEvent.h"
#include "DiagnosticRetention.h"
#include "DiagnosticRadio.h"
namespace {RTC_NOINIT_ATTR BrDiag::Retained buttonRetained;BrDiag::Ring<24> diagRing;uint32_t diagBoot=0;char diagLine[112]={};size_t diagAt=0,diagLen=0;uint32_t diagLost=0,diagWritten=0,diagSerialNext=0;uint8_t radioSnapshot[BrDiag::RecordsMax][BrDiag::Record];uint8_t radioCount=0,radioOffset=0;uint32_t radioToken=0,radioBoot=0,radioDeadline=0,radioAt=0;bool radioSending=false;BrDiag::Retained::Entry replayEntries[8];uint8_t replayCount=0,replayAt=0;
void bd(uint8_t code,uint32_t epoch,uint32_t seq,int32_t a,int32_t b,int32_t c){BrDiag::Event e={millis(),epoch,seq,code,a,b,c};diagRing.push(e);++diagWritten;if(BrDiag::important(e))buttonRetained.save('B',diagBoot,e);}
void bdPump(){
#ifdef ARDUINO
if(!Serial.isPlugged())return;int avail=Serial.availableForWrite();if(avail<=0)return;if(diagAt==diagLen){BrDiag::Event e;uint32_t eventBoot=diagBoot;char eventRole='B';if(replayAt<replayCount){if(!BrDiag::decodeRecord(replayEntries[replayAt++].bytes,eventRole,eventBoot,e))return;}else if(diagRing.lost!=diagLost){diagLost=diagRing.lost;e={millis(),0,0,BrDiag::Queue,int32_t(diagLost),0,0};}else{uint32_t oldest=diagWritten-diagRing.count;if(int32_t(oldest-diagSerialNext)>0)diagSerialNext=oldest;if(diagSerialNext==diagWritten)return;e=diagRing.items[(diagRing.head+uint32_t(diagSerialNext-oldest))%24];++diagSerialNext;}int n=BrDiag::format(diagLine,sizeof(diagLine),eventRole,eventBoot,e);if(n<0||n>=int(sizeof(diagLine)-1))return;diagLine[n]='\n';diagLen=n+1;diagAt=0;}size_t n=diagLen-diagAt;if(n>size_t(avail))n=avail;if(n>48)n=48;diagAt+=Serial.write((const uint8_t*)diagLine+diagAt,n);
#endif
}
}
#include "ButtonLed.h"
#include "HostLight.h"
#include "ButtonPower.h"
#include "ButtonInputRuntime.h"
#include "ButtonRadioLane.h"
#include "ButtonChargeRuntime.h"
#include "BatteryLevel.h"
#include "ButtonGamma.h"
#include "BatterySleep.h"
#include "CrashRejoin.h"
#include "ChargeIndicator.h"
#include "WakePress.h"
#include "ButtonNap.h"
#include "OtaGesture.h"
#include "LedPowerSwitch.h"
BrainRadio::OtaGesture otaGesture;
#include "RebindGesture.h"
BrainRadio::RebindGesture rebind;uint32_t rebindFlashAt=0;
#include "ButtonOptions.h"
#include "QuizFeedback.h"
#include "GameIndicator.h"
#include "OtaBootHealth.h"
extern "C" bool verifyRollbackLater(){return true;}
BrainOta::BootHealth bootHealth;
BrainRadio::ButtonPower powerPolicy;
BrainRadio::WakePress wakePress;
uint32_t maintenanceUntil=0,otaBootAt=0;bool otaBootAwake=false;
bool maintenance(uint32_t now){return maintenanceUntil&&int32_t(maintenanceUntil-now)>0;}
bool otaBootHold(uint32_t now){return otaBootAwake&&uint32_t(now-otaBootAt)<90000;}
bool otaBootReady(uint32_t now){return !otaBootAwake||uint32_t(now-otaBootAt)>=5000;}
uint32_t wakeReplaySequence=0,wakeReplayAt=0;BrainRadio::Packet wakeOrigin={};
BrainRadio::TeamPulse teamPulse;
BrainRadio::BatteryIndicator batteryIndicator;
BrainRadio::BatteryTelemetry batteryTelemetry;
uint16_t batteryMv=0;
BrainRadio::ButtonOptions options;
BrainRadio::ButtonEffects buttonEffects;
using namespace BrainRadio;
IndicatorStyle gameStyles[StageCount];
IndicatorState indicatorState;
bool indicatorLinked=false;
uint32_t indicatorDisconnectedAt=0;
uint32_t indicatorCueDuration(uint8_t cue) {
  if (!oneShot(cue)) return 0;
  const auto& style = gameStyles[cue];
  return style.bytes[0] ? style.bytes[4]*100UL : cue==Early ? 1500u : 900u;
}
bool renderGameIndicator(uint32_t now,const ButtonOptions& base,uint32_t teamColor,bool host,
                         bool linked,uint32_t* pixels,unsigned count,uint8_t& brightness){
  const bool fresh=linked&&indicatorState.valid&&uint32_t(now-indicatorState.receivedAt)<650;
  if(linked&&!fresh)return false;
  uint8_t stage=fresh?indicatorState.stage:uint8_t(Disconnected);
  uint32_t age=now-(fresh?indicatorState.stageAt:indicatorDisconnectedAt);
  const uint8_t cue=fresh?indicatorState.cue:uint8_t(StageCount);
  // Keep the lock visible for the entire penalty, including timeout cues.
  if(!host&&fresh&&stage==EarlyLocked){
    for(unsigned i=0;i<count;i++)pixels[i]=0xff0000;
    return true;
  }
  if(oneShot(cue)){
    const uint32_t elapsed=now-indicatorState.eventAt;
    if(elapsed<indicatorCueDuration(cue)&&(gameStyles[cue].bytes[0]||!host)){stage=cue;age=elapsed;}
  }
  const auto& style=gameStyles[stage];
  if(!style.bytes[0]&&(!fresh||host))return false;
  ButtonOptions opts=base;
  opts.p[4]=100;
  uint8_t effect=base.p[1];
  uint32_t color=teamColor;
  if(style.bytes[0]){
    effect=style.bytes[1];opts.p[5]=style.bytes[3];opts.p[6]=style.bytes[4];
    brightness=uint16_t(brightness)*style.bytes[2]/100;
    color=uint32_t(style.bytes[5])<<16|uint32_t(style.bytes[6])<<8|style.bytes[7];
  }else if(stage==Early||stage==EarlyLocked){
    const uint32_t red=opts.frame(age,0xff0000,1,age,nullptr,0);
    for(unsigned i=0;i<count;i++)pixels[i]=i==ButtonOptions::bounce(age/100,count)?red:0;
    return true;
  }else if(oneShot(stage)){
    effect=stage==Accepted?base.p[2]:4;
    color=stage==Correct?0x00ff00:stage==Accepted?teamColor:0xff0000;
  }else if(stage==Locked){
    effect=base.p[3];
    color=uint32_t(base.p[10])<<16|uint32_t(base.p[11])<<8|base.p[12];
  }else if(buttonEffects.enabled&&(stage==Reading||stage==Open||stage==Answering)){
    const auto legacy=stage==Reading?ButtonEffects::READING:stage==Open?ButtonEffects::WAITING:ButtonEffects::PRESSED;
    opts=buttonEffects.display(opts,legacy);opts.p[4]=100;effect=buttonEffects.effect(legacy);
  }else if(stage==Answering)effect=3;
  opts.frame(age,color,effect,age,pixels,count);
  return true;
}
BrainRadio::QuizFeedbackLight quizFeedbackLight;
namespace WifiUpdate {extern bool active;void begin(uint32_t);void loop(uint32_t);}
BrainRadio::ButtonRadioLane radioLane;
#ifndef BUTTON_ROLE_HOST
#define BUTTON_ROLE_HOST 0
#endif
static_assert(BUTTON_GPIO==10,"Primary contact is GPIO10");
constexpr int batteryGpio=9;
constexpr int chargeGpio=5;
constexpr int chargeFullGpio=6;
constexpr uint64_t buttonWakeMask=1ULL<<BUTTON_GPIO;
constexpr uint64_t chargerWakeMask=(1ULL<<chargeGpio)|(1ULL<<chargeFullGpio);
#ifndef BUTTON_LED_COUNT
#define BUTTON_LED_COUNT 4
#endif
#ifndef LED_POWER_GPIO
#define LED_POWER_GPIO 11
#endif
constexpr uint16_t buttonLedCount=BUTTON_LED_COUNT;
constexpr uint8_t buttonLedGpio=8;
constexpr uint8_t normalEffectBrightness=20;
static_assert(buttonLedCount==4 || buttonLedCount==5,"Only validated 4/5 pixel variants");
static_assert(LED_POWER_GPIO!=buttonLedGpio && LED_POWER_GPIO!=batteryGpio &&
              LED_POWER_GPIO!=BUTTON_GPIO && LED_POWER_GPIO!=chargeGpio &&
              LED_POWER_GPIO!=chargeFullGpio,"LED power GPIO conflicts with button hardware");
LedPowerSwitch ledPower(LED_POWER_GPIO,buttonLedGpio);
NeoPixelBus<NeoGrbFeature, NeoEsp32Rmt0800KbpsMethod> buttonPixels(buttonLedCount,buttonLedGpio);
bool pixelsReady=false,runtimeReady=false,ledOverride=false,pixelsFaulted=false;
uint32_t pixelRetryAt=0;
bool pixelPending=false,pixelLit=false,pixelWaiting=false,pixelDarkInFlight=false;
uint32_t pixelWaitAt=0;
bool chargeOnly=false;
BrainRadio::ButtonChargeRuntime chargeRuntime;
RTC_DATA_ATTR bool chargeProtectionBlocked=false;

uint64_t assertedChargePins(){
  return (digitalRead(chargeGpio)==LOW?(1ULL<<chargeGpio):0)|
         (digitalRead(chargeFullGpio)==LOW?(1ULL<<chargeFullGpio):0);
}
ChargeIndicator chargeIndicator;
ChargeState readChargeStatus(){
  return decodeChargeStatus(digitalRead(chargeGpio)==LOW,digitalRead(chargeFullGpio)==LOW);
}
// Never wait in the contact loop for an RMT transaction. Keep the newest
// desired frame, and resume only when the hardware is ready.
static void resetPixelOutput(){
 pixelPending=pixelWaiting=pixelDarkInFlight=false;
}
static void servicePixelOutput(uint32_t now){
 if(!pixelsReady)return;
 if(pixelDarkInFlight||pixelPending){
  if(!buttonPixels.CanShow()){
   if(!pixelWaiting){pixelWaiting=true;pixelWaitAt=now;}
   if(!pixelsFaulted&&uint32_t(now-pixelWaitAt)>=20){
    pixelsFaulted=true;pixelRetryAt=now;pixelWaiting=false;pixelDarkInFlight=false;
    ledPower.disable();Serial.println("BR BUTTON LED rmt_timeout");
   }
   return;
  }
  pixelWaiting=false;
  if(pixelDarkInFlight){
   pixelDarkInFlight=false;
   // A newer lit frame supersedes the dark request.
   if(!pixelPending||!pixelLit){ledPower.disable(true);pixelPending=false;return;}
  }
  if(!pixelPending)return;
  if(pixelsFaulted){
   if(!pixelLit){pixelPending=false;return;}
   if(uint32_t(now-pixelRetryAt)<1000)return;
   pixelRetryAt=now;
   if(rmt_set_pin(RMT_CHANNEL_0,RMT_MODE_TX,gpio_num_t(buttonLedGpio))!=ESP_OK)return;
   pixelsFaulted=false;buttonPixels.Dirty();Serial.println("BR BUTTON LED rmt_recovered");
  }
  if(!pixelLit&&!ledPower.enabled()){pixelPending=false;return;}
  if(pixelLit){ledPower.enable();buttonPixels.Dirty();}
  buttonPixels.Show();
  pixelPending=false;
  pixelDarkInFlight=!pixelLit;
  if(pixelDarkInFlight&&buttonPixels.CanShow()){pixelDarkInFlight=false;ledPower.disable(true);}
 }
}
void showButtonFrame(bool lit){
 if(!pixelsReady)return;
 pixelPending=true;pixelLit=lit;
 servicePixelOutput(millis());
}
bool buttonDown(){return digitalRead(BUTTON_GPIO)==LOW;}
// Contact pull-up is fixed in firmware (press = LOW); it is not a setting.
void configureContact(){pinMode(BUTTON_GPIO,INPUT_PULLUP);}
RTC_DATA_ATTR uint8_t savedChannel=6;
RTC_DATA_ATTR bool ecoLow=false;
// Cold boot starts guarded too: the cell must reach 3.1V to start work.
RTC_DATA_ATTR bool criticalBattery=true;
RTC_DATA_ATTR uint16_t lastCutoffMv=0;
RTC_DATA_ATTR uint32_t protectionSleeps=0;
RTC_DATA_ATTR uint8_t lastProtectionErrors=0;
uint8_t sleepSetupErrors=0;
RTC_DATA_ATTR bool sleepWakeOnRelease=false;
RTC_DATA_ATTR ButtonNap nap;RestWatch restWatch;
RTC_NOINIT_ATTR CrashRejoin crashRejoin;
void writeButtonLeds(uint32_t rgb){
  if(ecoLow)rgb=0;
  buttonPixels.ClearTo(RgbColor(uint8_t(rgb>>16),uint8_t(rgb>>8),uint8_t(rgb)));
  ledOverride=true;showButtonFrame(rgb!=0);
}
void renderOtaRainbow(uint32_t now,bool firstFrame){
  static uint32_t last=0,started=0;
  if(firstFrame)started=now;
  if(!firstFrame&&uint32_t(now-last)<70)return;
  last=now;
  if(ecoLow||criticalBattery){writeButtonLeds(0);return;}
  uint32_t colors[buttonLedCount];otaLedFrame(now-started,colors,buttonLedCount);
  for(unsigned i=0;i<buttonLedCount;i++)buttonPixels.SetPixelColor(i,RgbColor(uint8_t(colors[i]>>16),uint8_t(colors[i]>>8),uint8_t(colors[i])));
  ledOverride=true;showButtonFrame(true);
}
struct Rx {uint8_t mac[6];Packet p;uint32_t at,epoch;};
ButtonContact contact;
ButtonDelivery delivery;
QueueHandle_t inbox;
uint8_t receiver[6]={},buttonId=255;
const uint8_t broadcastMac[6]={255,255,255,255,255,255};
bool found=false,joined=false,quiz=false;
bool inputRecovering=false;uint32_t inputRecoveryAt=0,inputRecoveryCount=0;
uint32_t bootId,seq=0,receiverBoot=0,lastActivity=0;
bool receiverBootKnown=false;
RetiredBoots retiredReceiverBoots;
uint32_t lastContact=0,lastState=0,lastScan=0,lastProbe=0,lastLog=0;
void receive(const uint8_t*,const uint8_t*,int);
namespace ButtonOta {
bool receive(const uint8_t*,const uint8_t*,int);
void setSource(const uint8_t*);
}
Preferences bindingPrefs;ButtonBinding binding;bool storageOpen=false;
uint32_t radioColor=0xa000ff,pairToken=0,pairAt=0,consumedPairToken=0;
uint8_t radioFlags=0,radioPhase=0,radioWinner=0;
Packet latestRoundBeacon={},contactRoundBeacon={};
bool beaconQuestionOpen=false,bootPendingAtStart=false;
uint32_t beaconQuestionAt=0;
HostLight hostLight;HostLightStore<Preferences> hostLightStore(bindingPrefs);
bool ledAction=false,ledDirty=false;uint32_t ledActionAt=0,hostRemoteGeneration=0;
// Keep a snapshot so a retry never uses a later discovery candidate.
struct PendingBinding {
  bool dirty=false,erase=false;
  uint8_t mac[6]={},role=255,channel=6;
  uint32_t color=0,next=0;
} pendingBinding;
void syncOtaSource(){
  ButtonOta::setSource(!pendingBinding.dirty&&binding.valid&&binding.id<=HOST_ROLE?binding.mac:nullptr);
}
bool flushBinding(uint32_t now){
  auto &p=pendingBinding;
  bool ok=false;
  if(!storageOpen)storageOpen=bindingPrefs.begin("br-button",false);
  if(storageOpen){
    if(p.erase){
      ok=!bindingPrefs.getBytesLength("binding")||
         (bindingPrefs.remove("binding")&&!bindingPrefs.getBytesLength("binding"));
      if(!ok&&AutoPairing::valid(p.mac)){
        ButtonBinding tombstone;
        ok=tombstone.save(bindingPrefs,p.mac,255,p.channel);
      }
    }else ok=binding.save(bindingPrefs,p.mac,p.role,p.channel,p.color);
  }
  p.dirty=!ok;
  if(!ok){
    binding=ButtonBinding();
    p.next=now+5000;
    Serial.println("BINDING STORAGE ERROR: retry pending");
    bd(BrDiag::Link,bootId,seq,-2,p.erase,p.role);
  }
  syncOtaSource();
  return ok;
}
bool persistRole(){
  if(buttonId<=HOST_ROLE&&(radioFlags&128))return false;
  auto &p=pendingBinding;
  if(p.dirty&&!p.erase&&p.role==buttonId&&p.channel==savedChannel&&
     p.color==radioColor&&!memcmp(p.mac,receiver,6))return false;
  p.erase=false;p.role=buttonId;p.channel=savedChannel;p.color=radioColor;
  memcpy(p.mac,receiver,6);
  return flushBinding(millis());
}
bool assignedLink(){return joined&&buttonId<=HOST_ROLE;}
bool playing(){return assignedLink()&&quiz;}
bool questionOpen(bool game,uint8_t phase){return game&&phase!=0&&phase!=4&&phase!=7;}
bool activeQuestion(){
  if(!assignedLink())return false;
  // A queued older ACK may arrive after the lamp's new phase beacon.
  return questionOpen(quiz,radioPhase)||
         (beaconQuestionOpen&&uint32_t(millis()-beaconQuestionAt)<250);
}
void updateLed(uint32_t now){
 static uint32_t lastAt=0,last[buttonLedCount]={};
 static bool first=true;
 if(!ledDirty&&uint32_t(now-lastAt)<20)return;lastAt=now;ledDirty=false;
 uint32_t pixels[buttonLedCount];
 uint32_t batteryPixels[4];
 bool effectFrame=false;
 uint8_t effectBrightness=normalEffectBrightness;
 if(chargeOnly){
   for(auto& color:pixels)color=0;
 }else if(rebindFlashAt&&uint32_t(now-rebindFlashAt)<1200){
   // Three white blinks: the old lamp is forgotten, press once to join the new one.
   effectFrame=true;const bool on=((now-rebindFlashAt)/200)%2==0;
   for(auto& color:pixels)color=on?0xffffff:0;
 }else if(const unsigned filled=rebind.progress(now,buttonLedCount)){
   // White fill while the move-to-new-lamp hold is counting.
   effectFrame=true;for(unsigned i=0;i<buttonLedCount;i++)pixels[i]=i<filled?0xffffff:0;
 }else if(!assignedLink()&&batteryIndicator.render(now,batteryTelemetry.value(),batteryPixels)){
   for(unsigned i=0;i<buttonLedCount;i++)pixels[i]=batteryPixels[i<4?i:3];
 }else{
  effectFrame=true;
  uint8_t role=buttonId==255&&binding.valid?binding.id:buttonId;
  uint32_t color=buttonId==255&&binding.valid?binding.color:radioColor;
  uint32_t c;bool spatialFrame=false;
  const bool linked=assignedLink();
  if(indicatorLinked&&role<=HOST_ROLE&&renderGameIndicator(now,options,radioColor,role==HOST_ROLE,linked,pixels,buttonLedCount,effectBrightness)){
    c=pixels[0];spatialFrame=true;
  }else if(linked){
    ButtonOptions display=options;
    display.p[4]=100;
    if(role<HOST_ROLE){
      ButtonEffects effects=buttonEffects;
      for(unsigned stage=0;stage<3;stage++)effects.p[stage*4+1]=100;
      c=quizFeedbackLight.render(now,color,quiz,radioFlags,display,ledAction,ledActionAt,&effects,radioPhase,radioWinner,pixels,buttonLedCount);spatialFrame=true;
    }
    else {
      const uint32_t duration=options.p[6]*100u;
      const uint32_t elapsed=now-ledActionAt;
      const bool pressed=ledAction&&elapsed<duration;
      c=display.frame(pressed?elapsed:now,color,pressed?options.p[2]:options.p[1],pressed?elapsed:now%duration,pixels,buttonLedCount);spatialFrame=true;
    }
  }else{
    const uint32_t standbyColor=color;
    c=buttonLed(now,joined,role,standbyColor,quiz,radioFlags,pairToken!=0,ledAction,ledActionAt,hostLight);
  }
  if(!assignedLink())quizFeedbackLight.reset();
  if(!spatialFrame)for(unsigned i=0;i<buttonLedCount;i++)pixels[i]=c;
  if(!indicatorLinked&&assignedLink()&&role<HOST_ROLE){
    if(quiz&&(radioFlags&34)==34){for(unsigned i=0;i<buttonLedCount;i++)pixels[i]=0xff0000;}
    else quizFeedbackLight.falseStartFrame(now,c,pixels,buttonLedCount);
  }
 }
 const bool stateFresh=indicatorLinked&&indicatorState.valid&&uint32_t(now-indicatorState.receivedAt)<650;
 const uint8_t stage=indicatorState.stage;
 const bool gestures=rebind.progress(now,buttonLedCount)||(rebindFlashAt&&uint32_t(now-rebindFlashAt)<1200);
 const bool game=!chargeOnly&&(gestures||(assignedLink()&&(stateFresh?stage!=Standby&&stage!=Results:quiz)));
 const bool moment=gestures||(stateFresh?(stage!=Reading&&stage!=Between)||
   (oneShot(indicatorState.cue)&&uint32_t(now-indicatorState.eventAt)<indicatorCueDuration(indicatorState.cue)):activeQuestion());
 const bool chargingFrame=chargeIndicator.covers(game,moment,stateFresh?now-(oneShot(indicatorState.cue)&&indicatorState.eventAt-indicatorState.stageAt<0x80000000u?indicatorState.eventAt:indicatorState.stageAt):0)&&chargeIndicator.render(now,pixels,buttonLedCount,batteryPercent(batteryTelemetry.value()));
 bool lit=false,changed=first||ledOverride;
 for(unsigned i=0;i<buttonLedCount;i++){
   if(effectFrame&&!chargingFrame)pixels[i]=ButtonGamma::render(pixels[i],effectBrightness);
   if(ecoLow&&!chargeIndicator.visible())pixels[i]=0;
   lit|=pixels[i]!=0;
   if(last[i]!=pixels[i])changed=true;
 }
  if(lit&&!ledPower.enabled())changed=true;
 if(changed){first=false;ledOverride=false;for(unsigned i=0;i<buttonLedCount;i++){last[i]=pixels[i];buttonPixels.SetPixelColor(i,RgbColor(uint8_t(pixels[i]>>16),uint8_t(pixels[i]>>8),uint8_t(pixels[i])));}showButtonFrame(lit);}
}
uint16_t readBatteryMv(){
  uint32_t mv=0;
  for(int i=0;i<8;i++)mv+=analogReadMilliVolts(batteryGpio);
  return uint16_t((mv+2)/4);
}
BatteryGuard batteryGuard;
void sampleBattery(bool starting=false){
  batteryMv=readBatteryMv();
  if(starting){
    delay(2);const uint16_t second=readBatteryMv();delay(2);
    batteryMv=BatteryGuard::median(batteryMv,second,readBatteryMv());
  }
  batteryTelemetry.sample(batteryMv);
  const bool wasEco=ecoLow;
  ecoLow=batteryEconomy(ecoLow,batteryMv);
  criticalBattery=starting?BatterySleep::locked(criticalBattery,batteryMv):batteryGuard.update(criticalBattery,batteryMv,millis());
  if(ecoLow!=wasEco){
    ledDirty=true;
    // The OTA loop can bypass updateLed(), so cut the LED rail at the transition.
    if(ecoLow&&ledPower.enabled()&&!chargeIndicator.visible())writeButtonLeds(0);
  }
}


std::atomic<bool> rxOverflow{false};
std::atomic<uint32_t> rxDrops{0};
uint32_t radioAttemptAt=0,lastBeaconRx=0,lastAckRx=0,ackCount=0,beaconCount=0,heartbeatMisses=0;
int lastSendError=0;
bool radioTxBusy(){return !radioLane.online()||radioLane.busy();}
void sent(const uint8_t*mac,esp_now_send_status_t status){
 radioLane.complete(mac,status==ESP_NOW_SEND_SUCCESS);
}
esp_err_t submitRaw(const uint8_t *mac,const void *bytes,size_t length,uint32_t now){
 if(!radioLane.online())return ESP_ERR_ESPNOW_NOT_INIT;
 const auto ticket=radioLane.begin(mac,now);
 if(!ticket)return ESP_ERR_ESPNOW_NO_MEM;
 esp_err_t result=esp_now_send(mac,reinterpret_cast<const uint8_t*>(bytes),length);
 if(result!=ESP_OK){lastSendError=result;radioLane.fail(ticket);}
 return result;
}
esp_err_t submit(const uint8_t *mac,const Packet &source,uint32_t now){Packet p=source;if((p.type==STATE||p.type==HELLO)&&!wakeState(p)&&!roundState(p)){p.flags|=64|FIXED_LED_TELEMETRY;if(ecoLow)p.flags|=32;p.flags|=8;p.color=buttonEffects.digest(options);p.token=batteryTelemetry.value();markButtonVersion(p,BRAINRING_BUTTON_RELEASE);seal(p);}return submitRaw(mac,&p,sizeof(p),now);}
void stopRadio(uint32_t now){
 radioLane.retire(now);esp_now_deinit();radioAttemptAt=now;
}
bool startRadio(){
 const uint32_t now=millis();
 if(!radioLane.canStart(now))return radioLane.online();
 radioAttemptAt=now;
 if(!inbox||esp_now_init()!=ESP_OK)return false;
 const bool registered=esp_now_register_recv_cb(receive)==ESP_OK&&esp_now_register_send_cb(sent)==ESP_OK;
 if(!registered){stopRadio(now);return false;}
 return radioLane.open(now);
}
void receive(const uint8_t *mac,const uint8_t *bytes,int length){
 if(!radioLane.online()||!inbox)return;
 const auto epoch=radioLane.rxEpoch.load();
 if(!radioLane.online())return;
 if(ButtonOta::receive(mac,bytes,length))return;
 Rx r;
 if(!decode(bytes,length,r.p)||(r.p.type!=BEACON&&r.p.type!=ACK&&r.p.type!=FEEDBACK&&r.p.type!=LIGHT_CONFIG&&r.p.type!=BUTTON_CONFIG))return;
 memcpy(r.mac,mac,6);r.at=millis();r.epoch=epoch;
 if(xQueueSend(inbox,&r,0)!=pdTRUE){rxDrops.fetch_add(1);rxOverflow.store(true);}
}
bool peer(const uint8_t *mac){
  if(esp_now_is_peer_exist(mac))return true;
  esp_now_peer_info_t p={};memcpy(p.peer_addr,mac,6);p.ifidx=WIFI_IF_STA;
  return esp_now_add_peer(&p)==ESP_OK;
}
void dropLink(uint32_t now,const char *reason="queue_full"){
  if(joined)bd(BrDiag::Link,bootId,seq,1,int32_t(now-lastAckRx),lastSendError);
  if(joined)Serial.printf("LINK LOST reason=%s channel=%u ackAge=%lu beaconAge=%lu txOK=%lu txFail=%lu sendErr=%d\n",
    reason,unsigned(savedChannel),(unsigned long)(now-lastAckRx),(unsigned long)(now-lastBeaconRx),
    (unsigned long)radioLane.good.load(),(unsigned long)radioLane.failed.load(),lastSendError);
  indicatorState.valid=false;indicatorDisconnectedAt=now;quizFeedbackLight.reset();restWatch.reset();
  inputRecovering=false;maintenanceUntil=0;beaconQuestionOpen=false;latestRoundBeacon={};contactRoundBeacon={};joined=false;delivery.reset();wakeReplaySequence=0;
  // A reconnect is a fresh radio session. Old ACKs cannot complete new sends,
  // and the lamp cancels a held HOST gesture instead of treating it as release.
  uint32_t nextBoot=esp_random();
  bootId=(nextBoot && nextBoot!=bootId) ? nextBoot : bootId+1;
  if(!bootId)bootId=1;
  seq=0;
  buttonId=255;
  contact.reset(buttonDown(),now);
  // Stay on the current channel for the first probe before scanning.
  lastScan=now;lastProbe=now-12;
}
// A short edge deadline limits how late a press may enter the game. It does
// not prove RF loss. Re-handshake on the known channel while live beacons keep
// the link awake. A new boot lets the lamp cancel an uncertain HOST hold rather
// than execute it as a late release. No old DOWN is replayed across this boundary.
void recoverInput(uint32_t now,const char *reason){
  if(!assignedLink()||uint32_t(now-lastContact)>600){dropLink(now,reason);return;}
  if(inputRecovering)return;
  inputRecovering=true;inputRecoveryAt=now;++inputRecoveryCount;
  wakePress.cancel();wakeReplaySequence=0;delivery.reset();
  uint32_t nextBoot=esp_random();
  bootId=(nextBoot&&nextBoot!=bootId)?nextBoot:bootId+1;if(!bootId)bootId=1;
  seq=0;contact.reset(buttonDown(),now);lastState=now-250;
  Serial.printf("INPUT RECOVERY reason=%s count=%lu channel=%u ackAge=%lu beaconAge=%lu\n",reason,
    (unsigned long)inputRecoveryCount,unsigned(savedChannel),(unsigned long)(now-lastAckRx),(unsigned long)(now-lastBeaconRx));
}
bool observeReceiverBoot(uint32_t value,uint32_t now){
  if(receiverBootKnown&&receiverBoot!=value){
    if(retiredReceiverBoots.contains(value))return false;
    retiredReceiverBoots.remember(receiverBoot);
    receiverBoot=value;hostRemoteGeneration=0;
    if(joined)dropLink(now,"lamp_reboot");
  }
  receiverBoot=value;receiverBootKnown=true;return true;
}
void releaseBinding(uint32_t now){
  wakePress.cancel();wakeReplaySequence=0;
  pendingBinding.erase=true;
  memcpy(pendingBinding.mac,binding.valid?binding.mac:receiver,6);
  pendingBinding.channel=binding.valid?binding.channel:savedChannel;
  binding=ButtonBinding();
  flushBinding(now);
  indicatorLinked=false;for(auto& style:gameStyles)style=IndicatorStyle();
  binding=ButtonBinding();syncOtaSource();dropLink(now,"unpaired");
  found=false;quiz=false;receiverBootKnown=false;receiverBoot=0;retiredReceiverBoots=RetiredBoots();
  pairToken=consumedPairToken=0;hostRemoteGeneration=0;memset(receiver,0,6);
}
void noteMaintenance(const Packet& p,uint32_t now){maintenanceUntil=(!p.quiz&&(p.flags&128)&&p.id<=HOST_ROLE)?now+2000:0;}
void process(const Rx &r,uint32_t now){
  if(r.epoch!=radioLane.rxEpoch.load()||int32_t(now-r.at)>200)return;
  if(binding.valid&&!memcmp(r.mac,binding.mac,6))rebind.ownLampSeen(now);
  if(found&&memcmp(receiver,r.mac,6)){
    // Remember a different lamp that is pairing right now: the only case in
    // which a person may move this saved button to it (RebindGesture).
    if(r.p.type==BEACON&&r.p.token&&r.p.flags<=HOST_ROLE&&binding.valid&&binding.id<=HOST_ROLE&&memcmp(r.mac,binding.mac,6))
      rebind.foreignPairingSeen(now);
    // Only an unassigned button with no live pairing window may choose a new
    // controller. A saved TEAM/HOST binding never follows a different lamp.
    if(r.p.type!=BEACON||assignedLink()||(binding.valid&&binding.id<=HOST_ROLE)||
       (pairToken&&uint32_t(now-pairAt)<600)||!r.p.token)return;
    dropLink(now,"pair_target_changed");found=false;receiverBootKnown=false;retiredReceiverBoots=RetiredBoots();
  }
  if(r.p.type==BUTTON_CONFIG){
    if(!joined||buttonId>HOST_ROLE||r.p.id!=buttonId)return;
    if(receiverBootKnown&&r.p.boot!=receiverBoot)return;
    if(r.p.flags==1){if(!activeQuestion()&&!contact.stable()&&!delivery.count()&&batteryPercent(batteryMv)>=20){delivery.reset();contact.suppress();WifiUpdate::begin(r.p.token);if(WifiUpdate::active){Packet status=make(STATE,bootId,++seq,buttonId,false,savedChannel);status.flags=16;seal(status);submit(receiver,status,now);}}return;}
    if(r.p.flags==BrDiag::Request){
      if(activeQuestion()||contact.busy()||inputRecovering||!r.p.sequence||!receiverBootKnown)return;
      if(radioToken!=r.p.sequence||radioBoot!=bootId){radioToken=r.p.sequence;radioBoot=bootId;radioCount=0;for(unsigned i=0;i<replayCount;i++)memcpy(radioSnapshot[radioCount++],replayEntries[i].bytes,BrDiag::Record);for(unsigned i=0;i<diagRing.count;i++)BrDiag::encodeRecord(radioSnapshot[radioCount++],'B',diagBoot,diagRing.items[(diagRing.head+i)%24]);}
      radioOffset=0;radioDeadline=now+3000;radioAt=now;radioSending=true;return;
    }
    if(r.p.flags==indicatorStatePacket){
      if(indicatorState.receive(r.p,now)){
        indicatorLinked=true;radioColor=indicatorState.color;lastContact=now;ledDirty=true;
      }
      return;
    }
    if(r.p.flags==indicatorProfilePacket){
      IndicatorStyle style;
      if(style.decode(r.p)){gameStyles[r.p.phase]=style;ledDirty=true;}
      return;
    }
    if(r.p.flags==2){
      ButtonEffects next=buttonEffects;
      if(buttonId<HOST_ROLE&&next.decodePacket(r.p)){
        uint8_t before[ButtonEffects::SIZE],after[ButtonEffects::SIZE];buttonEffects.encode(before);next.encode(after);
        if(!buttonEffects.enabled||memcmp(before,after,sizeof(before))){
          if(storageOpen&&next.save(bindingPrefs,"effects")){buttonEffects=next;ledDirty=true;}
          else Serial.println("EFFECTS SAVE FAILED");
        }
      }
      return;
    }
    if(r.p.flags!=0)return;
    uint8_t b[13];memcpy(b,&r.p.sequence,4);memcpy(b+4,&r.p.token,4);memcpy(b+8,&r.p.color,4);b[12]=r.p.phase;
    if(!ButtonOptions::valid(b))return;
    if(memcmp(b,options.p,13)){
      uint8_t check[13];
      const bool saved=storageOpen&&bindingPrefs.putBytes("options",b,13)==13&&
                       bindingPrefs.getBytes("options",check,13)==13&&!memcmp(b,check,13);
      if(!saved){Serial.println("OPTIONS SAVE FAILED");return;}
      memcpy(options.p,b,13);if(!buttonEffects.enabled)buttonEffects.inherit(options);ledDirty=true;
    }
    if(ButtonEffects::inheritsFromBase(r.p)&&buttonEffects.enabled){
      // Do not claim the new slot is in sync if the next boot could still
      // restore the old team's effect. The lamp periodically retries this frame.
      const bool cleared=storageOpen&&(!bindingPrefs.getBytesLength("effects")||
          (bindingPrefs.remove("effects")&&!bindingPrefs.getBytesLength("effects")));
      if(!cleared){Serial.println("EFFECTS RESET FAILED");return;}
      buttonEffects=ButtonEffects();buttonEffects.inherit(options);ledDirty=true;
    }
    return;
  }
  if(r.p.type==LIGHT_CONFIG){
    if(!joined||buttonId!=HOST_ROLE||r.p.id!=HOST_ROLE||(hostRemoteGeneration&&int32_t(r.p.boot-hostRemoteGeneration)<0))return;
    hostRemoteGeneration=r.p.boot;
    HostLight c;c.idle=r.p.phase;c.press=r.p.flags&7;c.trigger=(r.p.flags>>3)&3;c.gameOnly=r.p.flags&32;
    c.color=r.p.token;c.pressColor=r.p.color;c.period=r.p.sequence&65535;c.duration=r.p.sequence>>16;c.brightness=r.p.brightness;c.pressBrightness=r.p.pressBrightness;
    uint8_t p[20],old[20];c.encode(p);hostLight.encode(old);HostLight valid;
    if(HostLight::decode(p,valid)&&memcmp(p,old,20)){
      hostLight=valid;if(storageOpen&&!hostLightStore.save(hostLight))Serial.println("HOST LED SAVE ERROR");
    }
    return;
  }
  if(r.p.type==BEACON){
    if(!found&&!(binding.valid&&binding.id<=HOST_ROLE)&&(!r.p.token||r.p.flags>HOST_ROLE))return;
    if(!observeReceiverBoot(r.p.boot,now))return;
    wakePress.observe(r.p,now);
    memcpy(receiver,r.mac,6);found=true;
    restWatch.beacon(ButtonNap::rest(r.p),now);
    // A current controller beacon can open a question just before the next
    // heartbeat ACK. Do not enter standby using the previous reading phase.
    if(wakeBeacon(r.p)){
      latestRoundBeacon=roundBeacon(r.p)?r.p:Packet{};
      beaconQuestionOpen=questionOpen(r.p.quiz,r.p.phase);
      beaconQuestionAt=now;
      if(assignedLink())radioPhase=r.p.phase;
    }
    quiz=r.p.quiz;lastBeaconRx=now;++beaconCount;
    pairAt=now;pairToken=r.p.token==consumedPairToken?0:r.p.token;
    // Receiving a beacon proves the physical channel, never retune from a
    // queued packet's advertised channel while a transaction is in flight.
    if(joined)lastContact=now;
    return;
  }
  if(r.p.type==FEEDBACK){
    if(!joined)return;
    if(receiverBootKnown&&r.p.boot&&r.p.boot!=receiverBoot)return;
    if(r.p.id==255&&(r.p.flags&128)){
      releaseBinding(now);return;
    }
    if(r.p.id==buttonId){bool colorChanged=radioColor!=r.p.color;radioColor=r.p.color;radioFlags=r.p.flags;radioPhase=r.p.phase;radioWinner=r.p.pressBrightness;noteMaintenance(r.p,now);quiz=r.p.quiz;lastContact=now;if(colorChanged&&buttonId<HOST_ROLE)persistRole();}
    return;
  }
  if(r.p.boot!=bootId)return;
  if(joined&&delivery.pending.active&&delivery.pending.p.type==CLAIM&&r.p.token==delivery.pending.p.token&&r.p.sequence==delivery.pending.p.sequence&&r.p.id<=HOST_ROLE){
    buttonId=r.p.id;radioColor=r.p.color;radioFlags=r.p.flags;radioPhase=r.p.phase;radioWinner=r.p.pressBrightness;noteMaintenance(r.p,now);quiz=r.p.quiz;
    consumedPairToken=delivery.pending.p.token;pairToken=0;lastAckRx=lastContact=now;
    delivery.reset();contact.suppressHeld();++seq;lastState=now-80;
    if(persistRole())Serial.printf("BOUND role=%u saved locally\n",unsigned(buttonId));return;
  }
  if(!joined){
    if(r.p.sequence!=0||r.p.down)return;
    if(r.p.id==255&&(!found||!pairToken||uint32_t(now-pairAt)>=600)){
      if(binding.valid&&binding.id<=HOST_ROLE)releaseBinding(now);
      return;
    }
    // New central firmware identifies its boot in HELLO ACK.token. Older
    // firmware leaves it zero; its ordinary beacons remain the fallback.
    if(r.p.token&&!observeReceiverBoot(r.p.token,now))return;
    // The scan may have hopped after the ACK was queued. Lock to the lamp's
    // confirmed channel, not to our scan cursor at the time we drain the queue.
    if(savedChannel!=r.p.channel){
      if(!radioLane.canRetune()||esp_wifi_set_channel(r.p.channel,WIFI_SECOND_CHAN_NONE)!=ESP_OK)return;
      savedChannel=r.p.channel;
    }
    memcpy(receiver,r.mac,6);found=true;buttonId=r.p.id;joined=true;
    lastAckRx=now;++ackCount;radioColor=r.p.color;radioFlags=r.p.flags;radioPhase=r.p.phase;radioWinner=r.p.pressBrightness;noteMaintenance(r.p,now);persistRole();
    lastContact=lastState=now;quiz=r.p.quiz;delivery.reset();
    const bool down=buttonDown();
    contact.handshake(down,now);
    // A fresh contact still in debounce must survive the HELLO ACK. A key
    // already held before the handshake stays suppressed until release.
    ++seq;
    Serial.printf("CONNECTED %s slot=%u channel=%u\n",buttonId==HOST_ROLE?"HOST":buttonId==255?"UNASSIGNED":"TEAM",unsigned(buttonId),unsigned(savedChannel));
    return;
  }
  if(delivery.pending.active&&delivery.pending.p.type==HELLO&&r.p.sequence==0&&!r.p.down){
    if(r.p.token){if(!observeReceiverBoot(r.p.token,now)||!joined)return;}
    buttonId=r.p.id;radioColor=r.p.color;radioFlags=r.p.flags;radioPhase=r.p.phase;radioWinner=r.p.pressBrightness;noteMaintenance(r.p,now);quiz=r.p.quiz;persistRole();
    lastAckRx=lastContact=now;inputRecovering=false;delivery.reset();contact.suppressHeld();++seq;lastState=now;return;
  }
  // An ACK from an abandoned heartbeat must not refresh the link or change roles.
  if(!delivery.pending.matches(r.p))return;
  if(r.p.id!=buttonId){if(r.p.flags&128)dropLink(now,"role_changed");return;}
  lastAckRx=now;++ackCount;
  lastContact=now;quiz=r.p.quiz;radioColor=r.p.color;radioFlags=r.p.flags;radioPhase=r.p.phase;radioWinner=r.p.pressBrightness;noteMaintenance(r.p,now);
  if(delivery.pending.edge){
    // Team light confirms a matching lamp ACK, not just a local contact.
    const bool wakeRejected=(wakeState(delivery.pending.p)||roundState(delivery.pending.p))&&r.p.token==WAKE_REJECT_TOKEN;
    if(wakeRejected){
      // A normal heartbeat must not replay a DOWN rejected with wake context.
      if(contact.busy())contact.suppress();
      Serial.println("WAKE PRESS discarded: controller state changed");
    }
    if(!indicatorLinked&&!wakeRejected&&buttonId<HOST_ROLE&&r.p.down&&quiz&&radioPhase==0&&!(radioFlags&(2|4|16|32))){
      quizFeedbackLight.acknowledgeEarlyPress(now);ledDirty=true;
    }else if(!wakeRejected&&buttonId<HOST_ROLE&&r.p.down&&teamPulse.start(now,quiz&&!(radioFlags&(2|4|16|32)))){
      ledAction=true;ledActionAt=now;ledDirty=true;
    }
    bd(BrDiag::RadioAck,r.p.boot,r.p.sequence,r.p.down,int32_t(now-delivery.pending.first),wakeRejected);
    Serial.printf("ACK %s seq=%lu rtt=%lu ms\n",r.p.down?"DOWN":"UP",(unsigned long)r.p.sequence,(unsigned long)(now-delivery.pending.first));
    if(wakeState(delivery.pending.p))wakeReplaySequence=0;
    delivery.completeEdge(r.p);
  }
  delivery.pending.active=false;
}
void queueEdge(bool down,uint32_t now){
  if(inputRecovering)return; // Inputs resume only after fresh HELLO ACK and a release.
  if(delivery.count()==ButtonDelivery::Capacity){recoverInput(now,"queue_full");return;} // Never overwrite a key-down with key-up.
  if(pairToken&&uint32_t(now-pairAt)>=600)pairToken=0;
  if(pairToken&&!down)return;
  if(!pairToken&&buttonId==255)return;
  if(!delivery.push({++seq,now,down,pairToken?CLAIM:STATE,pairToken,contactRoundBeacon}))recoverInput(now,"queue_full");else bd(BrDiag::RadioEdge,bootId,seq,buttonId,down,delivery.count());
}
void flushWakePress(uint32_t now){
  wakePress.contact(buttonDown(),now);
  if(inputRecovering||!wakePress.pending(now))return;
  if(!binding.valid||binding.id>HOST_ROLE||pairToken){wakePress.cancel();return;}
  if(!joined||buttonId>HOST_ROLE||!wakePress.ready(now)||delivery.count()||(delivery.pending.edge&&delivery.pending.active))return;
  const bool released=wakePress.released;
  wakeOrigin=wakePress.origin;wakeReplayAt=wakePress.at;wakePress.cancel();
  queueEdge(true,now);wakeReplaySequence=seq;
  if(released)queueEdge(false,now);
  // Not surely released yet: treat it as held, the normal debounce sends the UP.
  contact.wakeReplay(buttonDown()||!released,released,now);
  Serial.println("WAKE PRESS queued after reconnect");
}
void serviceTransmit(uint32_t now){
  // The one-second window includes queueing and every radio retry, not just
  // finding the lamp. A release may still clear a DOWN already accepted.
  if(wakeReplaySequence&&uint32_t(now-wakeReplayAt)>=WakePress::TTL_MS){
    delivery.expireWake(wakeReplaySequence);
    wakeReplaySequence=0;contact.suppressHeld();
    Serial.println("WAKE PRESS expired at 1s; no further DOWN retries");
  }
  if(!joined||!radioLane.online())return;
  if(inputRecovering&&uint32_t(now-inputRecoveryAt)>=600){dropLink(now,"input_recovery_timeout");return;}
  if(delivery.pending.expired(now)){
    if(delivery.pending.edge){recoverInput(now,"edge_ack_timeout");return;}
    // A missed keepalive ACK is not loss of a live beacon/ACK-confirmed link.
    // Keep sampling contacts and try the next keepalive; only liveness decides
    // whether to scan. Physical edges have their own short, bounded lifetime.
    ++heartbeatMisses;delivery.pending.active=false;lastState=now;return;
  }
  if(!delivery.pending.active){
    if(delivery.count()){
      const ButtonEdge &e=delivery.front();
      if(ButtonPending::tooLate(now,e.at)){recoverInput(now,"stale_edge");return;}
      delivery.pending.p=make(e.type,bootId,e.sequence,buttonId,e.down,savedChannel);
      delivery.pending.p.token=e.token;
      if(e.type==STATE&&e.down&&e.sequence==wakeReplaySequence)markWakeState(delivery.pending.p,wakeOrigin);
      else if(e.type==STATE&&e.down&&buttonId<HOST_ROLE&&roundBeacon(e.roundContext))markRoundState(delivery.pending.p,e.roundContext);
      seal(delivery.pending.p);
      delivery.pending.start(now,e.at,true);
    }else{
      if(uint32_t(now-lastState)<(contact.stable()?80u:250u))return;
      delivery.pending.p=(buttonId==255||inputRecovering) ? make(HELLO,bootId,0,255,false,savedChannel) : make(STATE,bootId,seq,buttonId,contact.downForRadio(),savedChannel);
      delivery.pending.start(now,now,false);
    }
    lastState=now;
  }
  if(delivery.pending.due(now)){
    delivery.pending.last=now;
    // Lamp-gated press age (RadioProtocol.h): refreshed on every retry.
    if(delivery.pending.edge&&delivery.count()&&delivery.pending.p.down&&roundState(delivery.pending.p)&&
       beaconPressAge(delivery.front().roundContext)){
      delivery.pending.p.brightness=pressAgeByte(now-delivery.front().at);seal(delivery.pending.p);
    }
    if(!peer(receiver)){dropLink(now,"peer_error");return;}
    esp_err_t result=submit(receiver,delivery.pending.p,now);
    if(result==ESP_ERR_ESPNOW_NOT_INIT){
      stopRadio(now);dropLink(now,"radio_not_initialized");
    }
  }
}
void serviceSearch(uint32_t now){
  if(joined||!radioLane.online())return;
  // Active HELLO discovers a receiver even if all broadcast beacons are lost.
  // A longer dwell and bounded probe rate reduce idle radio duty cycle while
  // still completing a full 13-channel sweep in about 1.3 seconds.
  const bool waking=wakePress.pending(now);
  // One bounded fast sweep fits the 1s wake intent. Afterwards return to the
  // economical search rate; cached channel still gets the first HELLO.
  const uint32_t dwell=waking?40u:100u;
  const uint32_t probePeriod=waking?12u:(binding.valid?40u:80u);
  if(radioLane.canRetune() && uint32_t(now-lastScan)>=dwell){
    lastScan=now;
    const uint8_t next=savedChannel%13+1;
    if(esp_wifi_set_channel(next,WIFI_SECOND_CHAN_NONE)==ESP_OK)savedChannel=next;
  }
  if(uint32_t(now-lastProbe)>=probePeriod){
    lastProbe=now;
    Packet hello=make(HELLO,bootId,0,255,false,savedChannel);
    if(peer(broadcastMac)){
      esp_err_t result=submit(broadcastMac,hello,now);
      if(result==ESP_ERR_ESPNOW_NOT_INIT)stopRadio(now);
    }
  }
  if(Serial.isPlugged()&&uint32_t(now-lastLog)>=3000){lastLog=now;Serial.println("SEARCHING lamp (HELLO)");}
}
bool armChargerAndContact(uint64_t pins,bool chargerWakeHigh){
  const auto mode=chargerWakeHigh?ESP_EXT1_WAKEUP_ANY_HIGH:ESP_EXT1_WAKEUP_ANY_LOW;
  const bool contactWakeHigh=ButtonOptions::wakeHigh(options.pull(),sleepWakeOnRelease);
  if(chargerWakeHigh==contactWakeHigh)
    return esp_sleep_enable_ext1_wakeup(pins|buttonWakeMask,mode)==ESP_OK;

  // EXT1 watches both charger inputs; EXT0 watches the opposite contact level.
  if(esp_sleep_enable_ext0_wakeup(gpio_num_t(BUTTON_GPIO),contactWakeHigh?HIGH:LOW)!=ESP_OK)
    return false;
  if(esp_sleep_enable_ext1_wakeup(pins,mode)==ESP_OK)return true;
  esp_sleep_disable_wakeup_source(ESP_SLEEP_WAKEUP_EXT0);
  return false;
}

// A held contact wakes only on release. If both charge inputs are LOW,
// either releasing can reveal a valid state without a continuous wake loop.
bool armButtonSleep(bool protection){
  sleepSetupErrors=0;nap.end();
  if(esp_sleep_disable_wakeup_source(ESP_SLEEP_WAKEUP_ALL)!=ESP_OK){sleepSetupErrors|=1;if(!protection)return false;}
  for(int pin:{chargeGpio,chargeFullGpio}){rtc_gpio_pullup_en(gpio_num_t(pin));rtc_gpio_pulldown_dis(gpio_num_t(pin));}
  const auto contact=gpio_num_t(BUTTON_GPIO);
  rtc_gpio_pullup_en(contact);rtc_gpio_pulldown_dis(contact);
  if(esp_sleep_pd_config(ESP_PD_DOMAIN_RTC_PERIPH,ESP_PD_OPTION_ON)!=ESP_OK)sleepSetupErrors|=16;
  sleepWakeOnRelease=buttonDown();
  const uint64_t asserted=assertedChargePins();
  if(!asserted)chargeProtectionBlocked=false;
  const bool waitForRelease=(protection&&chargeProtectionBlocked)||asserted==chargerWakeMask;
  const uint64_t chargePins=waitForRelease?asserted:chargerWakeMask;
  if(protection){
    // A depleted cell wakes only for a charger transition or a voltage probe.
    const auto mode=waitForRelease?ESP_EXT1_WAKEUP_ANY_HIGH:ESP_EXT1_WAKEUP_ANY_LOW;
    if(!chargePins||esp_sleep_enable_ext1_wakeup(chargePins,mode)!=ESP_OK)sleepSetupErrors|=2;
    if(esp_sleep_enable_timer_wakeup(BatterySleep::PROBE_US)!=ESP_OK)sleepSetupErrors|=4;
    return true; // Stay in deep sleep even if a wake source failed to arm.
  }
  bool key=armChargerAndContact(chargePins,waitForRelease);
  if(!key){
    const auto mode=ButtonOptions::wakeHigh(options.pull(),sleepWakeOnRelease)?ESP_EXT1_WAKEUP_ANY_HIGH:ESP_EXT1_WAKEUP_ANY_LOW;
    key=esp_sleep_enable_ext1_wakeup(buttonWakeMask,mode)==ESP_OK;
  }
  if(!key)sleepSetupErrors|=2;
  return key;
}
void retainLedOff(){
  gpio_num_t pin=gpio_num_t(LED_POWER_GPIO);
  bool ok=rtc_gpio_hold_dis(pin)==ESP_OK;
  ok=(rtc_gpio_init(pin)==ESP_OK)&&ok;
  ok=(rtc_gpio_set_direction(pin,RTC_GPIO_MODE_OUTPUT_ONLY)==ESP_OK)&&ok;
  ok=(rtc_gpio_set_level(pin,0)==ESP_OK)&&ok;
  ok=(rtc_gpio_pullup_dis(pin)==ESP_OK)&&ok;
  ok=(rtc_gpio_pulldown_en(pin)==ESP_OK)&&ok;
  ok=(rtc_gpio_hold_en(pin)==ESP_OK)&&ok;
  if(!ok)sleepSetupErrors|=8;
}

void stopButtonHardware(){
  wakePress.cancel();wakeReplaySequence=0;
  if(pixelsReady&&ledPower.enabled())writeButtonLeds(0);
  resetPixelOutput();ledPower.disable();
  if(radioLane.online()||runtimeReady){stopRadio(millis());WiFi.mode(WIFI_OFF);}
  runtimeReady=false;
}
bool sleepQuietly(bool protection){
  if(!armButtonSleep(protection))return false;
  stopButtonHardware();retainLedOff();if(protection)lastProtectionErrors=sleepSetupErrors;esp_deep_sleep_start();return true;
}
void sleepBattery(){
  // Cut off the game/USB/OTA runtime. An asserted charger input can wake
  // immediately into a clean indicator-only boot with the protection latch set.
  bd(BrDiag::Power,bootId,seq,batteryMv,0,1);
  lastCutoffMv=batteryMv;++protectionSleeps;
  stopButtonHardware();sleepQuietly(true);
}
void sleepIdle(){
  if(assignedLink()||!armButtonSleep(false))return;
  if(buttonDown()!=sleepWakeOnRelease){
    powerPolicy.touch();
    return;
  }
  stopButtonHardware();retainLedOff();esp_deep_sleep_start();
}
// The lamp allows rest: sleep with the contact armed and look again in a few seconds.
void startNap(){
  if(!assignedLink()||!binding.valid||pendingBinding.dirty||!armButtonSleep(false))return;
  if(sleepWakeOnRelease||buttonDown()){powerPolicy.touch();return;}
  nap.begin(receiver);
  if(esp_sleep_enable_timer_wakeup(nap.periodUs())!=ESP_OK){nap.end();lastActivity=millis();return;}
  stopButtonHardware();retainLedOff();esp_deep_sleep_start();
}
// Between naps: no LEDs, no HELLO, only a short listen on the lamp's channel.
// False: go on with a full start. `pressed` tells that the contact closed meanwhile.
bool continueNap(bool &pressed){
  if(!inbox)inbox=xQueueCreate(32,sizeof(Rx));
  WiFi.mode(WIFI_STA);WiFi.setAutoReconnect(false);WiFi.disconnect(false,false);WiFi.setSleep(false);
  if(savedChannel<1||savedChannel>13)savedChannel=6;
  esp_wifi_set_channel(savedChannel,WIFI_SECOND_CHAN_NONE);
  ButtonNap::Next next=ButtonNap::Again;bool heard=false;
  if(inbox&&startRadio())for(const uint32_t from=millis();!heard&&uint32_t(millis()-from)<ButtonNap::PEEK_MS;delay(1)){
    if(buttonDown()){pressed=true;nap.end();return false;}
    Rx r;while(!heard&&xQueueReceive(inbox,&r,0)==pdTRUE)if(nap.mine(r.mac,r.p)){heard=true;next=nap.heard(r.p);}
  }
  if(!heard)next=nap.silent();
  if(next==ButtonNap::Wake)return false;
  const ButtonNap kept=nap; // arming any sleep ends the nap first
  if(!armButtonSleep(false))return false;
  if(buttonDown()){pressed=true;return false;}
  if(next==ButtonNap::Again){nap=kept;if(esp_sleep_enable_timer_wakeup(nap.periodUs())!=ESP_OK){nap.end();return false;}}
  stopRadio(millis());WiFi.mode(WIFI_OFF);retainLedOff();esp_deep_sleep_start();return true;
}
void suspendGameInput(uint32_t now){
 wakePress.cancel();wakeReplaySequence=0;delivery.reset();
 contact.reset(buttonDown(),now);contactRoundBeacon={};latestRoundBeacon={};
}
static void discardGameInbox(){
 Rx ignored;for(unsigned n=0;inbox&&n<32&&xQueueReceive(inbox,&ignored,0)==pdTRUE;++n){}
}
bool peer(const uint8_t*);
#include "ButtonOta.h"
#include "WifiUpdate.h"
void startButtonLeds(){
  if(pixelsReady)return;
  buttonPixels.Begin();
  pixelsReady=true;
  writeButtonLeds(0);
}
void startActiveRuntime(bool contactWake=false){
  Serial.begin(115200);Serial.setTxTimeoutMs(0);
  if(protectionSleeps)Serial.printf("LAST_PROTECTION mV=%u count=%lu wakeErrors=%u wakeCause=%u\n",unsigned(lastCutoffMv),(unsigned long)protectionSleeps,unsigned(lastProtectionErrors),unsigned(esp_sleep_get_wakeup_cause()));
  Serial.printf("\nBrainRing Arena 0.2.16 OTA2 CANDIDATE RADIO RECOVERY GAMMA22 ECO10 GPIO%d / WS2812 x%d DATA GPIO8 / ADC9 / BTN10 / CHRG5 / STDBY6\n",LED_POWER_GPIO,buttonLedCount);
  startButtonLeds();
  if(!inbox)inbox=xQueueCreate(32,sizeof(Rx));
  if(!inbox)Serial.println("RADIO unavailable: RX queue allocation failed");
  if(storageOpen)hostLightStore.load(hostLight);
  buttonEffects.inherit(options);if(storageOpen)buttonEffects.load(bindingPrefs,"effects");
  if(storageOpen&&binding.load(bindingPrefs)){
    if(binding.id<=HOST_ROLE){memcpy(receiver,binding.mac,6);found=true;buttonId=binding.id;savedChannel=binding.channel;}
    else{bindingPrefs.remove("binding");binding=ButtonBinding();}
  }
  if(!binding.valid||binding.id>HOST_ROLE)wakePress.cancel();
  Serial.println("BR_FIRMWARE_ROLE_V2:BUTTON");
  Serial.printf("BR BUTTON BOOT release=%lu pixels=%u battery=%u eco=%u\n",(unsigned long)BRAINRING_BUTTON_RELEASE,unsigned(buttonLedCount),unsigned(batteryMv),unsigned(ecoLow));
  if(inbox){ButtonOta::setup();syncOtaSource();}
  bootId=esp_random()|1;WiFi.mode(WIFI_STA);WiFi.setAutoReconnect(false);WiFi.disconnect(false,false);
  WiFi.setSleep(false); // No BLE in buttons: keep their radio awake during play.
  if(savedChannel<1||savedChannel>13)savedChannel=6;
  esp_wifi_set_channel(savedChannel,WIFI_SECOND_CHAN_NONE);
  if(inbox&&!startRadio())Serial.println("RADIO initialization failed; retrying");
  WifiUpdate::recover();
  lastActivity=lastScan=millis();lastProbe=lastScan-12;powerPolicy.touch();
  contact.reset(buttonDown(),lastScan);
  // The waking contact may be high by now. Its LED indication is independent of radio replay and binding.
  if(contact.stable()||contactWake)batteryIndicator.start(lastScan);
  chargeOnly=false;runtimeReady=true;
  // A wake contact is consumed until release; do not show a false accepted press.
}
bool beginChargeOnly(){
  const ChargeState charge=readChargeStatus();
  if(!chargeRuntime.enter(criticalBattery,charge,buttonDown(),chargeProtectionBlocked))return false;
  chargeOnly=true;
  chargeIndicator.poll(millis(),charge);
  return true;
}
void setup(){
  diagBoot=esp_random()|1;
  if(esp_reset_reason()==ESP_RST_POWERON)buttonRetained.clear();
  replayAt=replayCount=0;buttonRetained.replay([](char role,uint32_t boot,const BrDiag::Event&e){BrDiag::encodeRecord(replayEntries[replayCount++].bytes,role,boot,e);});
  bd(BrDiag::Boot,0,0,int(esp_reset_reason()),int(esp_sleep_get_wakeup_cause()),BRAINRING_BUTTON_RELEASE);
  setCpuFrequencyMhz(80);
  // GPIO11 was latched LOW in the RTC domain during deep sleep. Release only
  // this pad before restoring its digital output; leave the LED data route alone.
  rtc_gpio_hold_dis(gpio_num_t(LED_POWER_GPIO));rtc_gpio_deinit(gpio_num_t(LED_POWER_GPIO));ledPower.begin();
  for(int pin:{BUTTON_GPIO,chargeGpio,chargeFullGpio})rtc_gpio_deinit(gpio_num_t(pin));
  for(int pin:{chargeGpio,chargeFullGpio})pinMode(pin,INPUT_PULLUP);
  // Read the persisted mode BEFORE checking a wake contact or entering sleep.
  storageOpen=bindingPrefs.begin("br-button",false);
  if(storageOpen){uint8_t b[13];if(bindingPrefs.getBytes("options",b,13)==13&&ButtonOptions::valid(b))memcpy(options.p,b,13);}
  configureContact();
  pinMode(batteryGpio,INPUT);analogReadResolution(12);analogSetPinAttenuation(batteryGpio,ADC_11db);
  delay(2);sampleBattery(true); // GPIO11 stays LOW; no pixel/radio initialization yet
  if(criticalBattery){
    if(!beginChargeOnly())sleepBattery();
    return;
  }
  const auto reset=esp_reset_reason();
  const bool crashed=reset==ESP_RST_PANIC||reset==ESP_RST_INT_WDT||reset==ESP_RST_TASK_WDT||reset==ESP_RST_WDT||reset==ESP_RST_BROWNOUT;
  const bool rejoin=crashRejoin.admit(crashed);
  otaBootAwake=reset==ESP_RST_SW||rejoin;otaBootAt=millis();
  bootPendingAtStart=bootHealth.pending();
  const auto wakeCause=esp_sleep_get_wakeup_cause();
  const bool pressWake=!sleepWakeOnRelease&&(wakeCause==ESP_SLEEP_WAKEUP_EXT0||
      (wakeCause==ESP_SLEEP_WAKEUP_EXT1&&(esp_sleep_get_ext1_wakeup_status()&buttonWakeMask)));
  if(nap.active()&&wakeCause==ESP_SLEEP_WAKEUP_TIMER&&!otaBootAwake&&!Serial.isPlugged()&&!bootPendingAtStart){
    bool pressed=buttonDown();
    if(!pressed&&continueNap(pressed))return;
    if(pressed)wakePress.begin(millis(),buttonDown());
    startActiveRuntime(pressed);return;
  }
  nap.end();
  // A short waking press may be released before boot completes. Preserve that
  // genuine press wake, but consume release wakes and voltage-probe timer wakes.
  if(!pressWake&&!otaBootAwake&&!buttonDown()&&!Serial.isPlugged()&&!bootPendingAtStart){
    if(beginChargeOnly()||sleepQuietly(false))return;
  }
  if(pressWake)wakePress.begin(millis(),buttonDown());
  startActiveRuntime(pressWake);
}
void loop(){
  bdPump();
  if(!runtimeReady&&!chargeOnly){
    sampleBattery(true);
    if(beginChargeOnly())return;
    if(criticalBattery)sleepBattery();
    else if(!pixelsReady&&(buttonDown()||Serial.isPlugged()||bootHealth.pending()))startActiveRuntime();
    else sleepQuietly(false);
    delay(1000);return; // wake-configuration failure: remain dark and retry slowly
  }
  uint32_t now=millis();static uint32_t lastBattery=0;
  if(pendingBinding.dirty&&runtimeReady&&!chargeOnly&&!criticalBattery&&
     !activeQuestion()&&!contact.busy()&&!delivery.count()&&int32_t(now-pendingBinding.next)>=0)
    flushBinding(now);
  if(!lastBattery||uint32_t(now-lastBattery)>=100){lastBattery=now;sampleBattery();}
  if(criticalBattery&&!chargeOnly){sleepBattery();return;}
  servicePixelOutput(now);
  const ChargeState charge=readChargeStatus();
  if(chargeRuntime.cutoff(now,criticalBattery,chargeOnly,chargeProtectionBlocked)){sleepBattery();return;}
  const bool chargeChanged=chargeIndicator.poll(now,charge);
  if(chargeChanged){ledDirty=true;bd(BrDiag::Power,bootId,0,batteryMv,int(charge),criticalBattery);}
  if(chargeOnly){
    const bool down=buttonDown();
    if(chargeRuntime.activate(criticalBattery,down,Serial.isPlugged())){
      // A held contact when USB debugging starts is not a wake press.
      const bool contactWake=down&&!Serial.isPlugged();
      if(contactWake)wakePress.begin(now,true);
      startActiveRuntime(contactWake);
    }else if(!chargeIndicator.visible()&&!chargeIndicator.settling(now)){
      if(criticalBattery)sleepBattery();
      else if(!sleepQuietly(false))delay(1000);
    }else{
      if(chargeIndicator.visible())startButtonLeds();
      if(pixelsReady)updateLed(now);
      delay(2);
    }
    return;
  }
  wakePress.pending(now);wakePress.contact(buttonDown(),now);
  crashRejoin.stable(now);
  if(!radioLane.online()&&inbox&&!WifiUpdate::active&&uint32_t(now-radioAttemptAt)>=500)startRadio();
  bootHealth.poll(storageOpen&&radioLane.online(),now);
  // OTA uses the same TX slot and watchdog as game packets.
  if(radioLane.timedOut(now)){
    stopRadio(now);if(!ButtonOta::active)dropLink(now,"tx_callback_timeout");
  }
  WifiUpdate::loop(now);
  if(WifiUpdate::active){
    if(chargeIndicator.visible())updateLed(now);
    else writeButtonLeds((now%500<100)?0x000020:0);
    delay(1);return;
  }
  static bool otaWasActive=false;
  ButtonOta::loop(now);now=millis();
  if(ButtonOta::active){
    if(!otaWasActive){bd(BrDiag::Ota,bootId,seq,1,batteryMv,0);suspendGameInput(now);discardGameInbox();}
    if(chargeIndicator.visible())updateLed(now);
    else renderOtaRainbow(now,!otaWasActive||chargeChanged);
    otaWasActive=true;
    powerPolicy.touch();lastActivity=now;delay(1);return;
  }
  if(otaWasActive){
    bd(BrDiag::Ota,bootId,seq,0,batteryMv,0);otaWasActive=false;discardGameInbox();suspendGameInput(now);
    dropLink(now,"ota_return");ledDirty=true;ledOverride=true;
  }
  if(rxOverflow.exchange(false)){discardGameInbox();if(joined)recoverInput(now,"rx_queue_overflow");else dropLink(now,"rx_queue_overflow");}
  Rx r;
  for(int n=0;inbox&&n<32&&xQueueReceive(inbox,&r,0)==pdTRUE;++n)process(r,now);
  if(joined&&uint32_t(now-lastContact)>600)dropLink(now,"no_beacons_or_acks");
  static uint32_t diagHealthAt=0;if(uint32_t(now-diagHealthAt)>=5000){diagHealthAt=now;bd(BrDiag::Health,bootId,seq,batteryMv,ESP.getFreeHeap(),rxDrops.load());}
  if(Serial.isPlugged()&&joined&&uint32_t(now-lastLog)>=3000){
    lastLog=now;
    Serial.printf("LINK OK channel=%u ack=%lu beacon=%lu hbMiss=%lu txOK=%lu txFail=%lu sendErr=%d mv=%u reported=%u critical=%u rxDrop=%lu lateTx=%lu\n",
      unsigned(savedChannel),(unsigned long)ackCount,(unsigned long)beaconCount,(unsigned long)heartbeatMisses,
      (unsigned long)radioLane.good.load(),(unsigned long)radioLane.failed.load(),lastSendError,unsigned(batteryMv),unsigned(batteryTelemetry.value()),unsigned(criticalBattery),(unsigned long)rxDrops.load(),(unsigned long)radioLane.ignored.load());
  }
  if(maintenance(now)){
    wakePress.cancel();delivery.clearEdges();
    contact.reset(buttonDown(),now);powerPolicy.touch();lastActivity=now;
    serviceTransmit(now);serviceSearch(now);
    if(chargeIndicator.visible())updateLed(now);
    else writeButtonLeds(0);
    delay(1);return;
  }
  flushWakePress(now);
  bool down=buttonDown();
  if(contact.sample(down,now)){if(down)contactRoundBeacon=latestRoundBeacon;lastActivity=now;powerPolicy.touch();}
  if(contact.commit(now)){
    bd(BrDiag::Input,bootId,seq,buttonId,contact.stable(),delivery.count());
    lastActivity=now;
    if(contact.stable()&&!assignedLink()){sampleBattery();if(criticalBattery){sleepBattery();return;}batteryIndicator.start(now);ledDirty=true;}
    uint8_t role=buttonId==255&&binding.valid?binding.id:buttonId;
    bool hostAction=role==HOST_ROLE&&(hostLight.trigger==2||(contact.stable()?hostLight.trigger==0:hostLight.trigger==1));
    if(hostAction){ledAction=true;ledActionAt=now;ledDirty=true;}
    if(joined&&!wakePress.pending(now))queueEdge(contact.downForRadio(),now);
  }
  if(rebind.poll(now,contact.stable(),binding.valid&&binding.id<=HOST_ROLE,joined)){
    bd(BrDiag::Link,bootId,seq,2,0,0);
    Serial.println("REBIND saved lamp silent, another lamp pairing: binding released");
    releaseBinding(now);rebind.clearForeign();otaGesture.reset(true);
    rebindFlashAt=now|1;ledDirty=true;powerPolicy.touch();
  }
  if(otaGesture.poll(now,contact.stable(),joined)){
    sampleBattery();
    if(criticalBattery){sleepBattery();return;}
    if(batteryPercent(batteryMv)>=20){
      delivery.reset();contact.suppress();
      WifiUpdate::begin(0);
      if(WifiUpdate::active)return;
    }else{batteryIndicator.start(now);ledDirty=true;}
  }
  serviceTransmit(now);serviceSearch(now);updateLed(now);
  if(radioSending){if(!joined||radioBoot!=bootId||activeQuestion()||contact.busy()||int32_t(now-radioDeadline)>=0){radioSending=false;}else if(!delivery.pending.active&&!delivery.count()&&!radioTxBusy()&&uint32_t(now-radioAt)>=100){uint8_t bytes[BrDiag::RadioMax];size_t n=BrDiag::radioFrame(bytes,radioToken,radioBoot,radioOffset,radioCount,radioSnapshot);radioAt=now;if(submitRaw(receiver,bytes,n,now)==ESP_OK){radioOffset+=bytes[14];if(radioOffset>=radioCount)radioSending=false;}}}

  const bool pairing=pairToken&&uint32_t(now-pairAt)<600;
  const bool bootVerifying=bootPendingAtStart&&!bootHealth.ready&&uint32_t(now-otaBootAt)<15000;
  const bool indicatorPlaying = assignedLink() && indicatorState.valid &&
      uint32_t(now-indicatorState.receivedAt)<650 &&
      uint32_t(now-indicatorState.eventAt)<indicatorCueDuration(indicatorState.cue);
  const bool keepAwake=ButtonOta::active||otaBootHold(now)||otaGesture.pending()||pairing||bootVerifying||indicatorPlaying||
      chargeIndicator.visible()||chargeIndicator.settling(now)||
      (quizFeedbackLight.falseStartActive(now)||(quizFeedbackLight.cue&&quizFeedbackLight.cue!=32&&uint32_t(now-quizFeedbackLight.cueAt)<900));
  powerPolicy.boundIdleMs=ButtonPower::idleFromOption(options.p[9]);
  const bool idle=powerPolicy.sleep(now,assignedLink(),keepAwake,Serial.isPlugged(),
      contact.busy(),delivery.count()||(delivery.pending.active&&delivery.pending.edge),binding.valid&&binding.id<=HOST_ROLE,ecoLow);
  if(restWatch.ready(now,lastActivity)&&!keepAwake&&!Serial.isPlugged()&&!contact.busy()&&!contact.stable()&&!activeQuestion()&&!inputRecovering&&!radioSending&&
     !delivery.count()&&!delivery.pending.active&&!radioLane.busy()&&!batteryIndicator.active(now))startNap();
  // Finish showing charge if needed without restarting the standby timer.
  if(idle&&!batteryIndicator.active(now)&&!delivery.pending.active&&!radioLane.busy())sleepIdle();
  delay(1);
}
