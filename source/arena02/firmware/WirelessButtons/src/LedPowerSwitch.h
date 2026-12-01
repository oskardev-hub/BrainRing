#pragma once
#include <Arduino.h>
// Hardware: GPIO -> AO3400A Gate; AO3400A Drain -> SI2303 Gate.
// SI2303 Source -> +5V, Drain -> WS2812 VDD.
// R1 100k: SI2303 Gate -> +5V; R2 100k: AO3400A Gate -> GND.
// With R2 in place, GPIO floating during deep sleep means LED power OFF.
class LedPowerSwitch {
public:
  LedPowerSwitch(uint8_t power, uint8_t data): powerPin(power),dataPin(data) {}
  bool enabled() const { return on; }
  void begin() {
    on=false;
    digitalWrite(powerPin,LOW); // pre-load low output latch before OUTPUT mode
    pinMode(powerPin,OUTPUT);
    digitalWrite(dataPin,LOW);
    pinMode(dataPin,OUTPUT);
  }
  void enable() {
    if(on)return;
    digitalWrite(powerPin,HIGH); // AO3400A ON => SI2303 ON
    on=true;
    delay(2);                    // LED rail settles before RMT sends a frame
  }
  void disable(bool preserveRmt=false) {
    digitalWrite(dataPin,LOW);   // never parasitically power an unpowered LED via DIN
    // A dark RMT frame has finished with idle LOW. Preserve that routing
    // between ordinary frames; use static GPIO only for sleep/early boot.
    if(!preserveRmt)pinMode(dataPin,OUTPUT);
    digitalWrite(powerPin,LOW);  // AO3400A OFF => 100k pulls SI2303 gate to +5V
    on=false;
  }
private:
  bool on=false;
  const uint8_t powerPin, dataPin;
};
