package com.quizbuzzer.kolyademo;

import org.json.JSONObject;

/** Address of the lamp associated with this BLE session, never an example or phone address. */
final class LampNetwork {
 boolean known,configured;
 String address="";
 int code=-1;
 long observedAt;

 boolean update(byte[] p,long now){
  if(!WifiSettings.response(p)||p[2]!=0||p[14]!=(byte)0xa7||(p[3]&255)>5)return false;
  final int state=p[3]&255;
  String ip=(p[6]&255)+"."+(p[7]&255)+"."+(p[8]&255)+"."+(p[9]&255);
  int pairing=p[16]==(byte)0xc1?(p[17]&255)|((p[18]&255)<<8):-1;
  return apply(state==3||state==5, p[4]!=0&&(p[5]&255)>0, ip,pairing,now);
 }
 boolean update(JSONObject meta,long now){
  if(!meta.has("wifiSta")||!(meta.opt("wifiSta") instanceof Boolean))return false;
  return apply(meta.optBoolean("wifiSta"),meta.optBoolean("wifiConfigured",configured),
      meta.optString("ip",""),code,now);
 }
 private boolean apply(boolean online,boolean saved,String ip,int pairing,long now){
  String next=online&&ArenaOperatorLan.privateAddress(ip)?ip:"";
  int nextCode=pairing>=1000&&pairing<=9999?pairing:-1;
  boolean changed=!known||configured!=saved||!address.equals(next)||code!=nextCode;
  known=true;configured=saved;address=next;code=nextCode;observedAt=now;
  return changed;
 }
 boolean fresh(long now){return known&&now-observedAt<=18000;}
 void reset(){known=configured=false;address="";code=-1;observedAt=0;}
}
