#pragma once

#include <Arduino.h>
#include <WiFi.h>
#include <LittleFS.h>
#include <atomic>
#include <cstdarg>
#include <cstdio>
#include <cstring>

#include "../../../WirelessCommon/BootTrace.h"

void quizLog(const char *fmt,...);
void quizDiag(uint8_t,uint32_t,uint32_t,int32_t,int32_t,int32_t);
uint32_t quizDiagBootId();
BrDiag::BootReport quizBootReport();
size_t quizCrashText(char*out,size_t size); // last firmware crash kept in flash, 0 when none
void quizBootAlive(uint32_t now);
size_t quizDiagPage(uint8_t*out,uint32_t epoch,uint32_t now,bool idle);
bool quizFilesystemReady();
// Hardware allocation is provided by the selected platform adapter.
struct NativePins {
 static bool isPinAllocated(uint8_t);
 static bool allocatePin(uint8_t,bool,int);
 static void deallocatePin(uint8_t,int);
 static uint8_t allocateLedc(uint8_t);
 static void deallocateLedc(uint8_t,uint8_t);
};
