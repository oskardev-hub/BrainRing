package com.quizbuzzer.kolyademo;
/** Bound sender bursts without depending on a BLE acknowledgement. */
final class OtaSendPacing {
 static long delayMs(int bytes,long elapsed,int bytesPerSecond){
  if(bytes<0||elapsed<0||bytesPerSecond<=0)throw new IllegalArgumentException("invalid pacing");
  return Math.max(0,(bytes*1000L+bytesPerSecond-1)/bytesPerSecond-elapsed);
 }
}
