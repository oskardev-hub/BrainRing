"""Production button/receiver handoff from custom stage effects to a default slot.

Mock only ESP32/Arduino peripherals. Drive pairing through the lamp command,
tap the physical contact in the real sender loop, and observe both stores and
the digest the Android settings screen consumes.
"""
from pathlib import Path
import runpy
import subprocess
import tempfile

here = Path(__file__).resolve().parent
base = runpy.run_path(str(here / "full_radio_runtime_test.py"))
sender, source, receiver = base["sender"], base["source"], base["receiver_text"]
common, button, runtime = base["common"], base["button"], base["runtime"]

declarations = """
void setSlotEffect(uint32_t now);
void openNewSlot(unsigned slot,unsigned role,uint32_t now);
bool isConfirmed(unsigned slot);int slotFor(const uint8_t*);
"""
sender = sender.replace("unsigned receiverPresses();", declarations + "unsigned receiverPresses();")
old_remove = "bool remove(const char*k){data.erase(k);return true;}"
assert sender.count(old_remove) == 1
sender = sender.replace(old_remove, """
 bool failErase=false;unsigned effectErases=0;
 bool remove(const char*k){
   if(!strcmp(k,"effects")){++effectErases;if(failErase)return false;}
   return data.erase(k)!=0;
 }""")

receiver += r'''
AudioRequest effectCommand(unsigned op,unsigned slot){
 AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;r.packet[2]=op;r.packet[3]=slot;
 const uint16_t seq=core.lastSequence+1;r.packet[17]=seq;r.packet[18]=seq>>8;return r;
}
void invokeEffectCommand(AudioRequest r,uint32_t now){
 ControllerCore::checksum(r.packet);pendingAck=pendingReject=false;processWirelessRequest(r,now);assert(pendingAck&&!pendingReject);
}
void setSlotEffect(uint32_t now){
 auto r=effectCommand(9,0);r.packet[4]=0;r.packet[5]=6;r.packet[6]=70;r.packet[7]=45;r.packet[8]=8;r.packet[9]=1;
 invokeEffectCommand(r,now);assert(buttonEffects[0].enabled);
}
void openNewSlot(unsigned slot,unsigned role,uint32_t now){
 auto r=effectCommand(1,slot);r.packet[4]=role;invokeEffectCommand(r,now);assert(pairToken);
}
bool isConfirmed(unsigned slot){return configConfirmed[slot];}
int slotFor(const uint8_t*m){return roster.find(m);}
'''

main = r'''
void runFor(unsigned ms){uint32_t end=tick+ms;while(tick<end&&!sleeping)loop();}
void tap(){levels[10]=0;runFor(40);levels[10]=1;runFor(260);}
int main(int argc,char** argv){
 const bool host=argc==2&&strcmp(argv[1],"team")!=0;
 const unsigned nextSlot=argc==2&&!strcmp(argv[1],"host-same")?0:1;
 const uint8_t nextRole=host?HOST_ROLE:1;
 receiverStart(senderMac,tick);receiverIdle(true);lampChannel=6;receiverChannel(6);
 assert(binding.save(bindingPrefs,lampMac,0,6,0x00ff00));usbHost=true;setup();runFor(1500);
 assert(joined&&buttonId==0&&slotFor(senderMac)==0);
 setSlotEffect(tick);runFor(1300);
 assert(buttonEffects.enabled&&buttonEffects.effect(ButtonEffects::READING)==6&&isConfirmed(0));
 assert(bindingPrefs.getBytesLength("effects")==ButtonEffects::SIZE);
 // Old lamps send an unmarked base frame followed separately by the effect.
 // It must not erase the saved effect in between, including on retransmission.
 Packet oldBase=make(BUTTON_CONFIG,receiverBoot,0,0,false,savedChannel);
 memcpy(&oldBase.sequence,options.p,4);memcpy(&oldBase.token,options.p+4,4);
 memcpy(&oldBase.color,options.p+8,4);oldBase.phase=options.p[12];seal(oldBase);
 callback(lampMac,(const uint8_t*)&oldBase,sizeof(oldBase));runFor(5);
 assert(buttonEffects.enabled&&bindingPrefs.effectErases==0);
 // Reassign this physical device to a default team / HOST slot while paired.
 bindingPrefs.failErase=true;
 openNewSlot(nextSlot,nextRole,tick);runFor(200);tap();runFor(1800);
 assert(joined&&buttonId==nextRole&&slotFor(senderMac)==int(nextSlot));
 assert(buttonEffects.enabled&&bindingPrefs.getBytesLength("effects")==ButtonEffects::SIZE&&!isConfirmed(nextSlot));
 bindingPrefs.failErase=false;runFor(2200);
 assert(!buttonEffects.enabled&&buttonEffects.digest(options)==options.digest());
 assert(isConfirmed(nextSlot)&&!bindingPrefs.getBytesLength("effects"));
 ButtonEffects afterRestart;afterRestart.inherit(options);
 assert(!afterRestart.load(bindingPrefs,"effects")&&!afterRestart.enabled&&afterRestart.digest(options)==options.digest());
 const auto erases=bindingPrefs.effectErases;assert(erases>=2);
 runFor(2400);assert(isConfirmed(nextSlot)&&bindingPrefs.effectErases==erases);
 printf("PASS custom -> default %s by physical pairing: confirmed, durable, retry after NVS error, no repeated writes, old lamp compatible\n",argv[1]);
}
'''

if __name__ == "__main__":
    with tempfile.TemporaryDirectory() as directory:
        out = Path(directory)
        (out / "Arduino.h").write_text("#pragma once\n")
        (out / "sender.cpp").write_text(sender + source + main)
        (out / "receiver.cpp").write_text(receiver)
        binary = out / "handoff"
        subprocess.run(["g++", "-std=c++17", "-O1", "-I" + str(out), "-I" + str(common),
                        "-I" + str(button), "-I" + str(runtime), str(out / "sender.cpp"),
                        str(out / "receiver.cpp"), "-o", str(binary)], check=True)
        for role in ("team", "host", "host-same"):
            subprocess.run([str(binary), role], check=True)
