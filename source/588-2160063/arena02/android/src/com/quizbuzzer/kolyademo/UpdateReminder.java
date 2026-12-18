package com.quizbuzzer.kolyademo;

import android.content.SharedPreferences;

/** A pause belongs to the specific versions shown when the dialog opened. */
final class UpdateReminder {
 static final long DAY_MS=24*60*60*1000L;
 static final String LEGACY="softwareUpdateRemindAfter";
 private static final String PREFIX=LEGACY+":";
 private final int apk, lamp;
 UpdateReminder(int apk,int lamp){this.apk=apk;this.lamp=lamp;}

 private static boolean due(SharedPreferences prefs,String channel,int version,long now){
  if(version<=0)return false;
  long until=prefs.getLong(PREFIX+channel+version,0);
  return until<=now||until>now+DAY_MS;
 }
 boolean due(SharedPreferences prefs,long now){
  return due(prefs,"apk:",apk,now)||due(prefs,"lamp:",lamp,now);
 }
 void postpone(SharedPreferences prefs,long now){
  SharedPreferences.Editor edit=prefs.edit().remove(LEGACY);
  for(String key:prefs.getAll().keySet()){
   if(key.startsWith(PREFIX)&&prefs.getLong(key,0)<=now)edit.remove(key);
  }
  if(apk>0)edit.putLong(PREFIX+"apk:"+apk,now+DAY_MS);
  if(lamp>0)edit.putLong(PREFIX+"lamp:"+lamp,now+DAY_MS);
  edit.apply();
 }
}
