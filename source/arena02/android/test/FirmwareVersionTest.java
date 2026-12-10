package com.quizbuzzer.kolyademo;

public final class FirmwareVersionTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 public static void main(String[] args){
  String live="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";
  check(FirmwareVersion.build(live)==2160047,"actual lamp metadata enables 530 capabilities");
  check(FirmwareVersion.usb(live)&&FirmwareVersion.usbLabel(live).equals("0.4.0 (2160047)"),"honest release label");
  check(FirmwareVersion.otaBuild(live)==0,"USB build never admits the OTA catalogue");
  check(FirmwareVersion.managedState(live),"a held game checkpoint can be recovered on USB firmware");
  for(String name:new String[]{"OTA2_LOCAL_2160041","BrainRing_OTA2_LOCAL_2160047","BrainRing_Arena_0.2.16_OTA2_LOCAL_2160004"}){
   check(FirmwareVersion.build(name)>0&&FirmwareVersion.otaBuild(name)==FirmwareVersion.build(name),"legacy channel: "+name);
   check(!FirmwareVersion.usb(name),"legacy OTA is not labelled USB");
  }
  String released="BrainRing_Arena_0.4.0_ACCESS_2160051";
  check(FirmwareVersion.build(released)==2160051&&FirmwareVersion.usb(released),"535 lamp is recognized as a manual-install image");
  check(FirmwareVersion.usbLabel(released).equals("0.4.0 (2160051)")&&FirmwareVersion.managedState(released),"manual build retains telemetry and checkpoint features");
  check(FirmwareVersion.otaBuild(released)==0,"a recognized manual build never enters the signed OTA path");
  String candidate="BrainRing_Arena_0.2.16_OTA2_CANDIDATE";
  check(FirmwareVersion.managedState(candidate)&&FirmwareVersion.otaBuild(candidate)==0,"candidate recovery does not authorize a release");
  for(String name:new String[]{null,"","2160047","other_2160047","OTA2_LOCAL_2160047evil","xOTA2_LOCAL_2160047","OTA2_LOCAL_-1","OTA2_LOCAL_0","OTA2_LOCAL_2147483648",live+"_OTA2_LOCAL_9999999",live+"\n"})
   check(FirmwareVersion.build(name)==0&&FirmwareVersion.otaBuild(name)==0&&!FirmwareVersion.managedState(name),"reject unknown or malformed identity: "+name);
  System.out.println("PASS real USB and legacy metadata, capability build, strict OTA separation, candidate recovery and malformed identities");
 }
}
