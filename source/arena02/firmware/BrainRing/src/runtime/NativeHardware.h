#pragma once

#include <Arduino.h>
#include <WiFi.h>
#include <LittleFS.h>
#include <atomic>
#include <cstdarg>
#include <cstdio>
#include <cstring>

void quizLog(const char *fmt,...);
bool quizFilesystemReady();
// Hardware allocation is provided by the selected platform adapter.
struct NativePins {
 static bool isPinAllocated(uint8_t);
 static bool allocatePin(uint8_t,bool,int);
 static void deallocatePin(uint8_t,int);
 static uint8_t allocateLedc(uint8_t);
 static void deallocateLedc(uint8_t,uint8_t);
};
