package com.quizbuzzer.kolyademo;
public class OtaSendPacingTest {
 public static void main(String[] args){
  if(OtaSendPacing.delayMs(4096,0,20480)!=200||OtaSendPacing.delayMs(4096,100,20480)!=100||OtaSendPacing.delayMs(4096,10465,20480)!=0||OtaSendPacing.delayMs(512,0,20480)!=25)throw new AssertionError();
  long total=0;int remaining=1465000;while(remaining>0){int n=Math.min(4096,remaining);total+=OtaSendPacing.delayMs(n,0,20480);remaining-=n;}if(total<71000||total>73000)throw new AssertionError(total);
  System.out.println("PASS OTA pacing: chunk bound, slow write, partial chunk, nominal lamp transfer "+total+" ms");
 }
}
