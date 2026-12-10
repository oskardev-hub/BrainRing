package com.quizbuzzer.kolyademo;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import java.security.MessageDigest;

/** A narrowly scoped migration. Never offers removal of an unrecognized app. */
final class LegacyBrainRing {
 static final String CURRENT_PACKAGE="com.quizbuzzer.kolyademo.brainring";
 static final String LEGACY_PACKAGE="com.quizbuzzer.kolyademo.arena.bletest";
 static final String LEGACY_CERT="854feeb582140703c0e5ff018b6282c834e2089723085104abb1842bdd9f0b57";
 static final String TRANSITION_CERT="85b8d0700bac8d823403d4060d61a70f754279c4e423d0db92af60f988d498df";
 private LegacyBrainRing(){}
 static boolean eligible(String runningPackage,long runningVersion,String otherPackage,long otherVersion,String fingerprint) {
  return CURRENT_PACKAGE.equals(runningPackage)&&LEGACY_PACKAGE.equals(otherPackage)
   && otherVersion>0&&otherVersion<runningVersion
   && (LEGACY_CERT.equals(fingerprint)||TRANSITION_CERT.equals(fingerprint));
 }
 @SuppressWarnings("deprecation")
 static boolean shouldOffer(Context context) {
  PackageManager pm=context.getPackageManager();
  try {
   int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
   PackageInfo old=pm.getPackageInfo(LEGACY_PACKAGE,flags);
   PackageInfo current=pm.getPackageInfo(context.getPackageName(),0);
   Signature[] sig=Build.VERSION.SDK_INT>=28&&old.signingInfo!=null?old.signingInfo.getApkContentsSigners():old.signatures;
   if(sig==null||sig.length!=1)return false;
   String digest=AppInstaller.hex(MessageDigest.getInstance("SHA-256").digest(sig[0].toByteArray()));
   long oldCode=Build.VERSION.SDK_INT>=28?old.getLongVersionCode():old.versionCode;
   long newCode=Build.VERSION.SDK_INT>=28?current.getLongVersionCode():current.versionCode;
   return eligible(context.getPackageName(),newCode,old.packageName,oldCode,digest);
  } catch (Exception ignored) {return false;}
 }
 static boolean requestRemoval(Context context) {
  if(!shouldOffer(context))return false;
  try {
   context.startActivity(new Intent(Intent.ACTION_DELETE,Uri.fromParts("package",LEGACY_PACKAGE,null)));
   return true;
  } catch(ActivityNotFoundException|SecurityException ignored) {return false;}
 }
}
