package com.quizbuzzer.kolyademo;
final class BatteryLevel {
 static int percent(int mv){
  if(mv<2500||mv>4500)return -1;
  int[] volts={3000,3300,3500,3600,3700,3800,3900,4000,4100,4200};
  int[] percent={0,5,10,20,40,60,75,85,93,100};
  if(mv<=volts[0])return 0;
  for(int i=1;i<volts.length;i++)if(mv<=volts[i])return percent[i-1]+(mv-volts[i-1])*(percent[i]-percent[i-1])/(volts[i]-volts[i-1]);
  return 100;
 }
}
