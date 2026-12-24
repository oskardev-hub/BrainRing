package com.quizbuzzer.kolyademo;

import java.io.IOException;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** One transport for APK and signed firmware. Current pointers use the live OTA origin
 * to avoid cached Latest redirects. Versioned files still prefer GitHub.
 * Neither origin is trusted: signatures, digests and the APK certificate decide.
 * No GitHub credentials are accepted or stored on the device. */
final class ReleaseAssetSource {
 static final String PUBLIC_REPOSITORY = "oskardev-hub/BrainRing"; // owner/name, public release assets only
 static final String BRAINRING_ANDROID_CATALOG_ROUTE = "/bootstrap/BrainRing_Android_brainring_latest.json";
 private static final String LEGACY = "https://brainring-ota.oskarpp.pp.ua";
 private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_.-]{1,100}");
 private static final Pattern EXACT = Pattern.compile("/v2/releases/([1-9][0-9]{0,9})/(manifest[.]bin|lamp[.]bin|button[.]bin)");
 private static final Pattern APK = Pattern.compile("/bootstrap/(BrainRing_[0-9]{1,4}[.][0-9]{1,4}[.][0-9]{1,4}_Android[1-9][0-9]{0,9}[.]apk)");
 private static final Pattern BUTTONS = Pattern.compile("/bootstrap/(BrainRing_buttons_[1-9][0-9]{0,9}[.]json)");

 static String asset(String route)throws IOException{
  if("/v2/current/manifest.bin".equals(route))return "BrainRing_OTA_current_manifest.bin";
  if("/v2/current/package.brota".equals(route))return "BrainRing_OTA_current_package.brota";
  if("/bootstrap/BrainRing_Android_latest.json".equals(route))return "BrainRing_Android_latest.json";
  if(BRAINRING_ANDROID_CATALOG_ROUTE.equals(route))return "BrainRing_Android_brainring_latest.json";
  if("/bootstrap/BrainRing_recovery.json".equals(route))return "BrainRing_recovery.json";
  Matcher exact=EXACT.matcher(route);
  if(exact.matches())return "BrainRing_OTA_"+exact.group(1)+"_"+exact.group(2);
  for(Pattern p:new Pattern[]{APK,BUTTONS}){
   Matcher m=p.matcher(route);if(m.matches())return m.group(1);
  }
  throw new IOException("Unknown release asset");
 }
 static URL initial(String repository,String route)throws IOException{
  String name=asset(route);
  if(repository.isEmpty())return new URL(LEGACY+route);
  if(!REPOSITORY.matcher(repository).matches()||repository.endsWith("/.")||repository.endsWith("/.."))
   throw new IOException("Invalid public distribution repository");
  return new URL("https://github.com/"+repository+"/releases/latest/download/"+name);
 }
 static URL redirect(URL previous,String location)throws IOException{
  if(location==null||location.isEmpty())throw new IOException("Missing release redirect");
  URL next=new URL(previous,location);
  String host=next.getHost();
  if(!"https".equals(next.getProtocol())||next.getUserInfo()!=null||
    (next.getPort()!=-1&&next.getPort()!=443)||next.getRef()!=null||
    !("release-assets.githubusercontent.com".equalsIgnoreCase(host)||
      "objects.githubusercontent.com".equalsIgnoreCase(host)||
      "github-releases.githubusercontent.com".equalsIgnoreCase(host)||
      "github.com".equalsIgnoreCase(host)))
   throw new IOException("Untrusted release redirect");
  // GitHub's first redirect may pin the latest tag. Keep that hop in
  // the exact repository's release download namespace, not arbitrary GitHub pages.
  if("github.com".equalsIgnoreCase(host)){
   String prefix=previous.getPath().split("/releases/",2)[0]+"/releases/download/";
   if(!"github.com".equalsIgnoreCase(previous.getHost())||
     !previous.getPath().contains("/releases/")||!next.getPath().startsWith(prefix)||
     !next.getPath().endsWith("/"+previous.getPath().substring(previous.getPath().lastIndexOf('/')+1))||
     next.getQuery()!=null||next.getPath().contains(".."))
    throw new IOException("Unexpected GitHub release redirect");
  }
  return next;
 }
 static HttpsURLConnection open(String route,int connect,int read)throws IOException{
  if(route.startsWith("/v2/current/")||BRAINRING_ANDROID_CATALOG_ROUTE.equals(route)){
   HttpsURLConnection live=null;
   try{
    live=request(initial("",route),Math.min(connect,4000),read);
    live.setRequestProperty("Cache-Control","no-cache");
    if(live.getResponseCode()==200&&live.getContentLength()>0)return live;
   }catch(IOException unavailable){}
   if(live!=null)live.disconnect();
  }
  if(!PUBLIC_REPOSITORY.isEmpty()){
   try{
    HttpsURLConnection c=follow(initial(PUBLIC_REPOSITORY,route),connect,read);
    if(c.getResponseCode()==200)return c;
    c.disconnect(); // An Android-only release has no firmware assets.
   }catch(IOException unavailable){}
  }
  return request(initial("",route),connect,read);
 }
 private static HttpsURLConnection request(URL url,int connect,int read)throws IOException{
  HttpsURLConnection c=(HttpsURLConnection)url.openConnection();
  c.setConnectTimeout(connect);c.setReadTimeout(read);
  c.setInstanceFollowRedirects(false);c.setUseCaches(false);
  c.setRequestProperty("Accept-Encoding","identity");
  return c;
 }
 private static HttpsURLConnection follow(URL url,int connect,int read)throws IOException{
  for(int hop=0;hop<5;hop++){
   HttpsURLConnection c=request(url,connect,read);
   boolean returnConnection=false;
   try{
    int status=c.getResponseCode();
    if(status==301||status==302||status==303||status==307||status==308){
     url=redirect(url,c.getHeaderField("Location"));
     continue;
    }
    returnConnection=true;return c;
   }finally{if(!returnConnection)c.disconnect();}
  }
  throw new IOException("Too many release redirects");
 }
}
