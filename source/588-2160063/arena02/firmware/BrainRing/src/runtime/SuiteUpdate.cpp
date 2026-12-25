#include "RuntimeContext.h"
#include "ButtonOtaEvidence.h"
#include "FactoryReset.h"
#include "PhoneGame.h"
#include "../../../WirelessCommon/OtaProtocol.h"
#include "../../../WirelessCommon/OtaBootHealth.h"
namespace BrainRingRuntime {
uint32_t managedLampStageRelease();
uint8_t requestFactoryReset();
namespace {
struct BleFrame {uint32_t epoch;uint16_t size;uint8_t bytes[244];};
QueueHandle_t frames=nullptr;
portMUX_TYPE mux=portMUX_INITIALIZER_UNLOCKED;
// Shared between the GAP host and the main loop under mux. Boot probes
// and command replies use the same characteristic but have different formats.
const uint8_t pending[20]={0xb8,1}; // done flag (byte 14) is clear
uint8_t bootIdentity[20]={0xb8,1},response[20]={0xb8,1};
uint32_t responseEpoch=0;
unsigned inFlight=0;
bool resetReceipt=false;
// Loop-owned. Rejections outside the sequence must not destroy this receipt.
uint8_t lastReply[20]={};
uint32_t ownerEpoch=0,nonce=0;
uint16_t sequence=0,lastSize=0;
uint8_t lastFrame[244]={};
bool initializedReply=false,identityPublished=false;
uint8_t evidenceRoster[BrainRadio::BUTTON_CAPACITY][6]={};unsigned evidenceCount=0;bool evidenceCaptured=false;
BrainOta::BootHealth health;
bool owner(uint32_t epoch){xSemaphoreTake(lock,portMAX_DELAY);bool ok=connected&&statusSubscribed&&blePeer.epoch==epoch;xSemaphoreGive(lock);return ok;}
void publish(uint32_t epoch,const uint8_t *bytes,bool reset=false){
 portENTER_CRITICAL(&mux);
 memcpy(response,bytes,20);
 responseEpoch=epoch;
 resetReceipt=reset;
 portEXIT_CRITICAL(&mux);
}
void completeWrite(){
 portENTER_CRITICAL(&mux);--inFlight;portEXIT_CRITICAL(&mux);
}
void snapshot(uint32_t epoch,uint32_t replyNonce,uint16_t seq,uint8_t error,uint8_t op=0,const uint8_t* data=nullptr,unsigned length=0){
 uint8_t b[20]={0xb8,1};b[2]=seq;b[3]=seq>>8;b[4]=error;b[14]=1;memcpy(b+15,&replyNonce,4);managedStatus(b);
 if(op==16&&!error)b[19]=0xe1; // capability marker on HELLO only
 if(op==LampReset::Operation&&!error)b[19]=0xfa;
 if((op==38||op==40)&&error==11&&!managedHeld())b[19]=managedLocalRefusal();
 // Only status for a prepared lamp can carry a release. Preserve offsets
 // for progress, game checkpoints, button telemetry and HELLO.
 if(op==17&&!error&&b[5]==19&&b[13]==1){
  uint32_t staged=managedLampStageRelease();
  if(staged){memcpy(b+9,&staged,4);b[19]=0xa3;}
 }
 if(op==PhoneGame::Operation&&(!error||error==11))phoneGameStatus(b);
 if(op==25&&!error){uint32_t cached=managedButtonCacheRelease();memcpy(b+9,&cached,4);}
 if(op==ButtonOtaEvidence::OP&&!error){
  if(length==1&&data[0]==ButtonOtaEvidence::HEADER){
   evidenceCount=suiteRoster(evidenceRoster);evidenceCaptured=true;ButtonOtaEvidence::header(b,evidenceCount);
  }else if(length==1){
   if(!evidenceCaptured||data[0]>=evidenceCount)b[4]=2;
   else ButtonOtaEvidence::identity(b,evidenceRoster[data[0]]);
  }else if(length==6){
   uint32_t release=0,boot=0;bool bound=suiteNodeEvidence(data,release,boot);
   ButtonOtaEvidence::version(b,bound,release,boot);
  }else b[4]=2;
 }

 if(op)memcpy(lastReply,b,20);
 publish(epoch,b,op==LampReset::Operation&&!error);
}
void command(const BleFrame&frame){
 // Keep the committed reset acknowledgement readable until reboot.
 if(initializedReply&&lastSize>=2&&lastFrame[1]==LampReset::Operation&&lastReply[19]==0xfa&&managedHeld())return;
 if(!owner(frame.epoch))return;
 const uint8_t*b=frame.bytes;unsigned n=frame.size;
 if(n<4||b[0]!=0xb7)return;
 const uint8_t op=b[1];const uint16_t seq=b[2]|uint16_t(b[3])<<8;
 uint32_t replyNonce=frame.epoch==ownerEpoch?nonce:0;
 if(op<16||op>PhoneGame::Operation){
  // No unsigned legacy BLE/HTTP/MD5 installation path in approved-only builds.
  if(op==1&&n==15)memcpy(&replyNonce,b+11,4);
  snapshot(frame.epoch,replyNonce,seq,5);return;
 }
 uint32_t incomingNonce=nonce;if(op==16){if(n!=8)return;memcpy(&incomingNonce,b+4,4);}
 if(initializedReply&&ownerEpoch==frame.epoch&&seq==sequence&&(op!=16||incomingNonce==nonce)){
  if(n==lastSize&&!memcmp(b,lastFrame,n)){
   // Re-publish the original bytes even if a delayed rejection intervened.
   publish(frame.epoch,lastReply,op==LampReset::Operation&&!lastReply[4]);
   return;
  }
  snapshot(frame.epoch,replyNonce,seq,2);return;
 }
 if(op!=16&&(!initializedReply||ownerEpoch!=frame.epoch||seq!=uint16_t(sequence+1)||(op>=32?(n<4||n>132):op==LampReset::Operation?n!=12:op==26?n!=14:(op==24||op==27)?n!=8:n!=4))){snapshot(frame.epoch,replyNonce,seq,2);return;}
 if(op==16){ownerEpoch=frame.epoch;nonce=incomingNonce;evidenceCaptured=false;evidenceCount=0;}
 uint32_t token=0;if(op==24||op==27)memcpy(&token,b+4,4);if(op==26)memcpy(&token,b+10,4);
 bool rosterChanged=false;
 if(op==27&&evidenceCaptured){uint8_t currentRoster[BrainRadio::BUTTON_CAPACITY][6];unsigned count=suiteRoster(currentRoster);rosterChanged=!ButtonOtaEvidence::sameRoster(evidenceRoster,evidenceCount,currentRoster,count);}
 const uint8_t error=op==LampReset::Operation ?
   (LampReset::confirmed(b+4,n-4,nonce)?requestFactoryReset():2) :
   rosterChanged?11:op==16||op==ButtonOtaEvidence::OP?0:op==24?managedCommit(token):op==26?managedSelectButtons(b+4,token):op==27?managedSelectButtons(nullptr,token):op==PhoneGame::Operation?phoneGame(b+4,n-4):op>=32?managedUpload(op,b+4,n-4,frame.epoch):managedCommand(op);
 if(op==27){evidenceCaptured=false;evidenceCount=0;}
 sequence=seq;lastSize=n;memcpy(lastFrame,b,n);initializedReply=true;snapshot(frame.epoch,nonce,seq,error,op,b+4,n-4);
}
}
bool managedBootHealthy(){return health.ready;}
bool suiteActive(){return managedHeld()||managedButtonBusy();}
bool startSuiteUpdate(uint32_t){return false;}
bool setupSuiteBle(){if(!frames)frames=xQueueCreate(2,sizeof(BleFrame));return frames!=nullptr;}
bool suiteBleWrite(const uint8_t*b,size_t n,uint32_t epoch){
 if(!frames||!b||n<4||n>244)return false;
 BleFrame f;f.epoch=epoch;f.size=n;memcpy(f.bytes,b,n);
 // Reserve before enqueue. The loop may run immediately on the other core.
 portENTER_CRITICAL(&mux);++inFlight;portEXIT_CRITICAL(&mux);
 if(xQueueSend(frames,&f,0)==pdTRUE)return true;
 completeWrite();
 return false;
}
void suiteBleRead(uint8_t*out,uint32_t epoch){
 portENTER_CRITICAL(&mux);
 // An immediate ATT read may precede the loop, even on the first HELLO.
 // Keep a committed reset receipt readable until the lamp restarts.
 if(inFlight&&!(responseEpoch==epoch&&resetReceipt))memcpy(out,pending,20);
 else memcpy(out,responseEpoch==epoch?response:bootIdentity,20);
 portEXIT_CRITICAL(&mux);
}
bool suiteReceive(const uint8_t*,const uint8_t*b,int n){BrainOta::Packet p;return BrainOta::decode(b,n,p);}
void suiteLoop(uint32_t now){
 managedLoop(now);
 // A fixed heap threshold can deadlock recovery on a healthy connected S3.
 // Require actual initialized services and a recoverable checkpoint instead.
 // Pending images retain the BootHealth five-second verification window.
 if(!health.ready&&now>=5000)health.poll(bleStartupState.load()==2&&wirelessHealthy()&&managedBootPrerequisites(),now);
 // A new image whose radio or storage never comes up would otherwise sit there
 // unreachable. Its next restart lets the bootloader return the previous one.
 if(!health.ready&&now>=120000&&!managedLocalWifi()&&health.pending()){quizLog("OTA first boot not healthy: returning to the previous image");delay(50);ESP.restart();}
 if(!identityPublished&&health.ready){
  const auto*app=esp_ota_get_app_description();if(app){uint8_t b[20]={0xb9,1};memcpy(b+2,app->app_elf_sha256,16);
   portENTER_CRITICAL(&mux);memcpy(bootIdentity,b,20);portEXIT_CRITICAL(&mux);identityPublished=true;}
 }
 BleFrame frame;for(unsigned i=0;i<2&&frames&&xQueueReceive(frames,&frame,0)==pdTRUE;i++){
  command(frame);
  completeWrite();
 }
}
}
