#pragma once
#include <algorithm>
#include <stdint.h>
namespace BrainRadio {
// Filter display values only. Protection and OTA eligibility use the live ADC.
class BatteryTelemetry {
  uint16_t samples[5] = {};
  uint16_t reported = 0;
  uint8_t next = 0;
public:
  void sample(uint16_t mv) {
    if (!reported) {
      std::fill(samples, samples + 5, mv);
      reported = mv;
      return;
    }
    samples[next] = mv;
    next = (next + 1) % 5;
    uint16_t sorted[5];
    std::copy(samples, samples + 5, sorted);
    std::sort(sorted, sorted + 5);
    const int change = int(sorted[2]) - reported;
    if (change >= 15 || change <= -15) reported = sorted[2];
  }

  uint16_t value() const { return reported; }
};

// Approximate generic 4.2V Li-ion curve; voltage-only estimate, not a fuel gauge.
// Keep the same table and integer interpolation in Android BatteryLevel.java.
inline int batteryPercent(uint16_t mv){
 if(mv<2500||mv>4500)return -1;
 const uint16_t volts[]={3000,3300,3500,3600,3700,3800,3900,4000,4100,4200};
 const uint8_t percent[]={0,5,10,20,40,60,75,85,93,100};
 if(mv<=volts[0])return 0;
 for(unsigned i=1;i<10;i++)if(mv<=volts[i])return percent[i-1]+uint32_t(mv-volts[i-1])*(percent[i]-percent[i-1])/(volts[i]-volts[i-1]);
 return 100;
}
inline bool batteryEconomy(bool low,uint16_t mv){
 if(batteryPercent(mv)<0)return low;
 // Enter at 10% or below (3.500V); leave at 15% (3.550V) to avoid flicker.
 return low?mv<3550:mv<=3500;
}
inline bool batteryLow(uint16_t mv){int p=batteryPercent(mv);return p>=0&&p<20;}
inline bool batteryCritical(bool critical,uint16_t mv){
 if(batteryPercent(mv)<0)return critical;
 return critical?mv<3500:mv<=3300;
}
// 10% red, 50% yellow, 100% green; all four pixels carry the same shade.
inline uint32_t batteryColor(int p){
 if(p<0)return 0;
 if(p<=10)return 0x300000;
 if(p<=50)return 0x300000|uint32_t((p-10)*48/40)<<8;
 if(p>=100)return 0x003000;
 return uint32_t((100-p)*48/50)<<16|0x003000;
}
struct BatteryIndicator {
 bool showing=false;uint32_t since=0;
 void start(uint32_t now){showing=true;since=now;}
 bool active(uint32_t now)const{return showing&&uint32_t(now-since)<2000;}
 bool render(uint32_t now,uint16_t mv,uint32_t out[4])const{
  if(!active(now))return false;
  const int p=batteryPercent(mv);
  uint32_t color=p<0?(((now-since)/250)%2==0?0x201000:0):batteryColor(p);
  for(unsigned i=0;i<4;i++)out[i]=color;
  return true;
 }
};
}
