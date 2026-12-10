package com.quizbuzzer.kolyademo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import java.nio.charset.StandardCharsets;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35)
@org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.LEGACY)
@org.robolectric.annotation.ConscryptMode(org.robolectric.annotation.ConscryptMode.Mode.OFF)
@org.robolectric.annotation.SQLiteMode(org.robolectric.annotation.SQLiteMode.Mode.LEGACY)
public class AppUpdateCatalogTest{
 static byte[] manifest(int code,String name,String path,String pkg){
  return ("{\"schema\":1,\"package\":\""+pkg+"\",\"versionCode\":"+code+",\"versionName\":\""+name+"\",\"path\":\""+path+"\",\"sha256\":\""+String.format("%064d",0)+"\"}").getBytes(StandardCharsets.UTF_8);
 }
 static final String PKG="com.quizbuzzer.kolyademo.brainring";
 @Test public void acceptsCanonicalRelease()throws Exception{
  AppUpdateCatalog c=AppUpdateCatalog.parse(manifest(419,"0.2.16","/bootstrap/BrainRing_0.2.16_Android419.apk",PKG));assertEquals(419,c.code);assertEquals("0.2.16",c.version);
 }
 @Test public void rejectsOtherOriginsAndPackages()throws Exception{
  for(String path:new String[]{"https://example.invalid/app.apk","//example.invalid/a.apk","/bootstrap/../x.apk","/bootstrap/BrainRing_0.2.16_Android418.apk","/bootstrap/BrainRing_0.2.16_Android419.apk?x=1"}){
   try{AppUpdateCatalog.parse(manifest(419,"0.2.16",path,PKG));fail(path);}catch(java.io.IOException expected){}
  }
  try{AppUpdateCatalog.parse(manifest(419,"0.2.16","/bootstrap/BrainRing_0.2.16_Android419.apk","other.package"));fail();}catch(java.io.IOException expected){}
  try{AppUpdateCatalog.parse(manifest(419,"0.2.16","/bootstrap/BrainRing_0.2.16_Android419.apk",LegacyBrainRing.LEGACY_PACKAGE));fail("retired package accepted");}catch(java.io.IOException expected){}
 }
 @Test public void rejectsInvalidVersion()throws Exception{
  try{AppUpdateCatalog.parse(manifest(0,"0.2.16","/bootstrap/BrainRing_0.2.16_Android0.apk",PKG));fail();}catch(java.io.IOException expected){}
  try{AppUpdateCatalog.parse(null);fail();}catch(java.io.IOException expected){}
 }
}
