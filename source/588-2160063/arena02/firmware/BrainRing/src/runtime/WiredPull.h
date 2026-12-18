#pragma once
#include <stdint.h>
// Wired inputs on the lamp always use the internal pull-up (press = LOW).
// The mode is fixed in firmware; the BLE read/write opcodes stay only so
// older apps get a clear answer: any write other than Up is refused.
struct WiredPull {
 static constexpr uint8_t Off=0, Up=1, Read=14, Write=13, Marker=0xa7;
 static constexpr uint8_t Success=1, Busy=2, Failed=3, Invalid=4;
 static bool valid(uint8_t mode){return mode==Up;}
};
