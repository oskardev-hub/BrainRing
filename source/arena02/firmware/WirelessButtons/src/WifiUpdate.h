#pragma once
// Unauthenticated legacy HTTP/MD5 update is deliberately unavailable in OTA2.
// Pairing, WiFi settings and ordinary game traffic remain independent.
namespace WifiUpdate {
bool active=false;
void begin(uint32_t){Serial.println("OTA2: approved lamp job required; legacy WiFi OTA disabled");}
void recover(){}
void loop(uint32_t){}
}
