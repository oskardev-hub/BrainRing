package com.quizbuzzer.kolyademo;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Display identity and protocol capabilities are independent of OTA admission. */
final class FirmwareVersion {
 private static final String SEMVER="[0-9]+\\.[0-9]+\\.[0-9]+";
 private static final Pattern OTA=Pattern.compile("(?:BrainRing_(?:Arena_"+SEMVER+"_)?)?OTA2_LOCAL_([0-9]{1,10})");
 private static final Pattern USB=Pattern.compile("BrainRing_Arena_("+SEMVER+")_ACCESS(?:_USB)?_([0-9]{1,10})");
 private static final Pattern CANDIDATE=Pattern.compile("BrainRing_Arena_"+SEMVER+"_OTA2_CANDIDATE");
 private FirmwareVersion(){}
 private static int number(String text){
  try{int value=Integer.parseInt(text);return value>0?value:0;}catch(NumberFormatException e){return 0;}
 }
 /** Known build for feature gates; ACCESS and ACCESS_USB are manual-install builds. */
 static int build(String name){
  int ota=otaBuild(name);if(ota>0)return ota;
  if(name==null)return 0;
  Matcher m=USB.matcher(name);return m.matches()?number(m.group(2)):0;
 }
 /** Only the existing signed OTA2_LOCAL catalogue channel is eligible. */
 static int otaBuild(String name){
  if(name==null)return 0;
  Matcher m=OTA.matcher(name);return m.matches()?number(m.group(1)):0;
 }
 static boolean usb(String name){return name!=null&&USB.matcher(name).matches()&&build(name)>0;}
 static String usbLabel(String name){
  if(!usb(name))return "";
  Matcher m=USB.matcher(name);m.matches();return m.group(1)+" ("+build(name)+")";
 }
 // Reading/resuming a held checkpoint is also valid on the USB release.
 // Installation continues to require otaBuild and a verified signed package.
 static boolean managedState(String name){return build(name)>0||name!=null&&CANDIDATE.matcher(name).matches();}
}
