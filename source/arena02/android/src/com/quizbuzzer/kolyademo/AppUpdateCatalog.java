package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import org.json.JSONObject;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** HTTPS catalogue, fixed origin and canonical filenames. Android's installer
 * independently requires the installed package's signing certificate. */
final class AppUpdateCatalog {
 static final String ROUTE="/bootstrap/BrainRing_Android_brainring_latest.json";
 final int code;final String version,path,sha256;
 private AppUpdateCatalog(int c,String v,String p,String hash){code=c;version=v;path=p;sha256=hash;}
 static int installed(Context c){
  try{return c.getPackageManager().getPackageInfo(c.getPackageName(),0).versionCode;}
  catch(Exception e){return 0;}
 }
 static String installedLabel(Context c){
  try{android.content.pm.PackageInfo p=c.getPackageManager().getPackageInfo(c.getPackageName(),0);
   if(p.versionName!=null&&p.versionCode>0)return p.versionName+" ("+p.versionCode+")";
  }catch(Exception ignored){}
  return BuildInfo.VERSION;
 }
 static AppUpdateCatalog parse(byte[] raw)throws Exception{
  if(raw==null||raw.length==0||raw.length>4096)throw new IOException("Каталог застосунку недоступний");
  JSONObject j=new JSONObject(new String(raw,StandardCharsets.UTF_8));
  int code=j.getInt("versionCode");String version=j.getString("versionName"),path=j.getString("path");
  if(j.getInt("schema")!=1||!j.getString("package").equals(LegacyBrainRing.CURRENT_PACKAGE)||
    code<1||!version.matches("[0-9]{1,4}[.][0-9]{1,4}[.][0-9]{1,4}")||
    !path.equals("/bootstrap/BrainRing_"+version+"_Android"+code+".apk"))throw new IOException("Некоректний каталог застосунку");
  String hash=j.getString("sha256");if(!hash.matches("[0-9a-f]{64}"))throw new IOException("Некоректна контрольна сума");
  return new AppUpdateCatalog(code,version,path,hash);
 }
 static AppUpdateCatalog latest()throws Exception{return parse(PhoneOtaCatalog.fetch(ROUTE,1,4096));}
}
