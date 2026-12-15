#pragma once
#include <Arduino.h>
namespace BrainRingRuntime {
struct AudioHttpResponse {int status;const char *type;String content;bool file;};
using AudioHttpHandler=AudioHttpResponse (*)(bool,const String&);
void installAudioHttp(AudioHttpHandler);
}
