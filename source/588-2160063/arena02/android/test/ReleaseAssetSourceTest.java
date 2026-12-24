package com.quizbuzzer.kolyademo;
import java.net.URL;
import java.io.IOException;
public class ReleaseAssetSourceTest {
 static void equal(String a,String b){if(!a.equals(b))throw new AssertionError(a+" != "+b);}
 static void rejected(String route)throws Exception{
  try{ReleaseAssetSource.asset(route);throw new AssertionError(route);}catch(IOException expected){}
 }
 static void badRedirect(URL from,String to)throws Exception{
  try{ReleaseAssetSource.redirect(from,to);throw new AssertionError(to);}catch(IOException expected){}
 }
 public static void main(String[] args)throws Exception{
  equal(ReleaseAssetSource.asset("/v2/current/manifest.bin"),"BrainRing_OTA_current_manifest.bin");
  equal(ReleaseAssetSource.asset("/v2/current/package.brota"),"BrainRing_OTA_current_package.brota");
  equal(ReleaseAssetSource.asset("/v2/releases/2160037/lamp.bin"),"BrainRing_OTA_2160037_lamp.bin");
  equal(ReleaseAssetSource.asset("/v2/releases/2160037/button.bin"),"BrainRing_OTA_2160037_button.bin");
  equal(ReleaseAssetSource.asset("/v2/releases/2160037/manifest.bin"),"BrainRing_OTA_2160037_manifest.bin");
  equal(ReleaseAssetSource.asset("/bootstrap/BrainRing_Android_latest.json"),"BrainRing_Android_latest.json");
  String currentAndroidRoute="/bootstrap/BrainRing_Android_brainring_latest.json";
  equal(ReleaseAssetSource.asset(currentAndroidRoute),"BrainRing_Android_brainring_latest.json");
  equal(ReleaseAssetSource.initial("",currentAndroidRoute).toString(),"https://brainring-ota.oskarpp.pp.ua"+currentAndroidRoute);
  equal(ReleaseAssetSource.initial("example/BrainRing-Releases",currentAndroidRoute).toString(),"https://github.com/example/BrainRing-Releases/releases/latest/download/BrainRing_Android_brainring_latest.json");
  rejected(currentAndroidRoute+"?x=1");
  rejected("/bootstrap/BrainRing_Android_other_latest.json");
  equal(ReleaseAssetSource.asset("/bootstrap/BrainRing_0.2.16_Android501.apk"),"BrainRing_0.2.16_Android501.apk");
  equal(ReleaseAssetSource.asset("/bootstrap/BrainRing_buttons_2160037.json"),"BrainRing_buttons_2160037.json");
  equal(ReleaseAssetSource.asset("/bootstrap/BrainRing_recovery.json"),"BrainRing_recovery.json");
  for(String bad:new String[]{"https://bad.invalid","/v2/releases/../lamp.bin","/v2/releases/01/lamp.bin","/bootstrap/BrainRing_0.2.16_Android501.apk?x=1","/bootstrap/BrainRing_Android_LAN501_CANDIDATE.apk"})rejected(bad);
  URL start=ReleaseAssetSource.initial("example/BrainRing-Releases","/v2/current/manifest.bin");
  equal(start.toString(),"https://github.com/example/BrainRing-Releases/releases/latest/download/BrainRing_OTA_current_manifest.bin");
  URL pinned=ReleaseAssetSource.redirect(start,"/example/BrainRing-Releases/releases/download/ota-2160038/BrainRing_OTA_current_manifest.bin");
  equal(ReleaseAssetSource.redirect(pinned,"https://release-assets.githubusercontent.com/some-object?sig=example").getHost(),"release-assets.githubusercontent.com");
  for(String bad:new String[]{"http://release-assets.githubusercontent.com/a","https://release-assets.githubusercontent.com.evil.invalid/a","https://evil.invalid/a","https://user@release-assets.githubusercontent.com/a","https://release-assets.githubusercontent.com:8443/a","https://github.com/other/repo/releases/download/x/BrainRing_OTA_current_manifest.bin","/example/BrainRing-Releases/releases/download/x/other.bin","/example/BrainRing-Releases/releases/download/../BrainRing_OTA_current_manifest.bin"})badRedirect(start,bad);
  equal(ReleaseAssetSource.initial(ReleaseAssetSource.PUBLIC_REPOSITORY,"/v2/current/package.brota").toString(),"https://github.com/oskardev-hub/BrainRing/releases/latest/download/BrainRing_OTA_current_package.brota");
  equal(ReleaseAssetSource.initial("","/v2/current/manifest.bin").toString(),"https://brainring-ota.oskarpp.pp.ua/v2/current/manifest.bin");
  System.out.println("PASS release asset mapping, exact releases, candidate exclusion and constrained HTTPS redirects");
 }
}
