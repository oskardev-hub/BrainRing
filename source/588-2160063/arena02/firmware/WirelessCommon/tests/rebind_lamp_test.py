"""Move a saved button to a new lamp after its old lamp is gone.

Real button main.cpp + real lamp WirelessRuntime.cpp (same fixture as
full_radio_runtime_test.py). The button is saved to a lamp that no longer
exists. The new lamp opens pairing; holding the button for 5 s releases the
old binding and one press joins the new lamp. Also proves the gesture cannot
fire by accident: no pairing lamp nearby, short taps, the saved lamp still on
air, or a key held in a storage box.
"""
from pathlib import Path
import runpy
import subprocess
import tempfile

here = Path(__file__).resolve().parent
base = runpy.run_path(str(here / 'full_radio_runtime_test.py'))
sender, source, receiver_text = base['sender'], base['source'], base['receiver_text']
common, button, runtime = base['common'], base['button'], base['runtime']

declarations = 'void receiverStartEmpty(uint32_t);bool receiverOpenPairing(uint8_t,uint8_t,uint32_t);int receiverRole(const uint8_t*);\n'
anchor = 'unsigned receiverPresses();'
assert sender.count(anchor) == 1
sender = sender.replace(anchor, declarations + anchor)

receiver_text += r'''
void receiverStartEmpty(uint32_t now){
 clockMs=now;blePeer.connect(7);initializeWireless();inputMode=2;core.lamp.mode=false;core.live.phase=0;receiverTick(now);assert(cb);
}
bool receiverOpenPairing(uint8_t slot,uint8_t role,uint32_t now){
 AudioRequest r={};r.epoch=blePeer.epoch;r.packet[0]=0x6a;r.packet[1]=4;r.packet[2]=1;r.packet[3]=slot;r.packet[4]=role;
 r.packet[17]=uint8_t(core.lastSequence+1);ControllerCore::checksum(r.packet);processWirelessRequest(r,now);return pairToken!=0;
}
int receiverRole(const uint8_t*mac){int slot=roster.find(mac);return slot<0?-1:roster.entries[slot][6]-1;}
'''

main = r'''
const uint8_t deadLamp[6]={2,9,9,9,9,9},otherLamp[6]={2,8,8,8,8,8};
bool foreignBeacons=false;
void runFor(unsigned ms){uint32_t until=tick+ms;while(tick<until&&!sleeping){
 if(foreignBeacons&&tick%25==0){Packet p=make(BEACON,4242,0,0,false,actualChannel,false);p.token=0x1234567;p.flags=1;seal(p);callback(otherLamp,(const uint8_t*)&p,sizeof(p));}
 loop();}}
void hold(unsigned ms){levels[10]=0;runFor(ms);levels[10]=1;runFor(300);}
void tap(){levels[10]=0;runFor(60);levels[10]=1;runFor(400);}
int main(){
 setvbuf(stdout,nullptr,_IONBF,0);
 receiverStartEmpty(tick);lampChannel=6;receiverChannel(6);
 assert(binding.save(bindingPrefs,deadLamp,0,6,0x00ff00));usbHost=true;setup();
 runFor(2000);assert(!joined&&binding.valid);
 // No lamp is pairing: a long hold changes nothing.
 hold(6000);assert(binding.valid&&!joined&&!memcmp(binding.mac,deadLamp,6));
 // Already squeezed while no lamp is pairing: a newly opened window
 // must not instantly erase the old binding without the five-second hold.
 levels[10]=0;runFor(6000);assert(binding.valid);
 assert(receiverOpenPairing(0,0,tick));runFor(6800);
 assert(binding.valid&&!memcmp(binding.mac,deadLamp,6)&&!rebindFlashAt);
 levels[10]=1;runFor(400);
 puts("PASS a fresh pairing window does not consume an earlier hold");
 // New lamp starts "add button". Short taps do not move the button.
 assert(receiverOpenPairing(0,0,tick));runFor(1500);
 for(int i=0;i<4;i++)tap();assert(binding.valid&&!memcmp(binding.mac,deadLamp,6)&&receiverRole(senderMac)<0);
 // A 3 s hold is not enough; the progress light shows while counting.
 levels[10]=0;runFor(3000);assert(rebind.progress(tick,buttonLedCount)>0);levels[10]=1;runFor(300);
 assert(binding.valid&&!memcmp(binding.mac,deadLamp,6));
 // Hold 5 s: old binding released, white blinks, one press joins the new lamp.
 assert(receiverOpenPairing(0,0,tick));runFor(1500);
 levels[10]=0;runFor(5300);assert(!binding.valid&&rebindFlashAt);levels[10]=1;runFor(600);
 assert(receiverRole(senderMac)<0);
 tap();runFor(1000);
 assert(receiverRole(senderMac)==0&&joined&&buttonId==0&&binding.valid&&!memcmp(binding.mac,lampMac,6));
 puts("PASS saved button moves to a new pairing lamp after a 5 s hold, then one press binds it");
 // Game presses work on the new lamp.
 receiverIdle(false);runFor(300);auto count=receiverPresses();tap();assert(receiverPresses()==count+1);
 // The saved lamp is alive: a foreign lamp pairing nearby cannot take the button.
 foreignBeacons=true;hold(6500);foreignBeacons=false;runFor(300);
 assert(joined&&binding.valid&&!memcmp(binding.mac,lampMac,6)&&receiverRole(senderMac)==0);
 puts("PASS foreign pairing lamp cannot take a button whose saved lamp is on air");
 // Storage box: lamp off, no pairing nearby, key squeezed -> sleeps, binding kept.
 lampPowered=false;runFor(1500);assert(!joined);usbHost=false;levels[10]=0;runFor(40000);
 assert(sleeping&&binding.valid&&!memcmp(binding.mac,lampMac,6));
 puts("PASS key held in storage sleeps and keeps its lamp");
}
'''

with tempfile.TemporaryDirectory() as d:
    p = Path(d)
    (p / 'Arduino.h').write_text('#pragma once\n')
    (p / 'sender.cpp').write_text(sender + source + main)
    (p / 'receiver.cpp').write_text(receiver_text)
    exe = p / 'rebind'
    subprocess.run(['g++', '-std=c++17', '-O1', '-I' + str(p), '-I' + str(common), '-I' + str(button),
                    '-I' + str(runtime), str(p / 'sender.cpp'), str(p / 'receiver.cpp'), '-o', str(exe)], check=True)
    subprocess.run([str(exe)], check=True)
