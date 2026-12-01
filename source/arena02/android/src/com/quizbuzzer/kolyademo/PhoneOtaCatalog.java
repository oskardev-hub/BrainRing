package com.quizbuzzer.kolyademo;
import java.io.*;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
final class PhoneOtaCatalog {
 static final String ORIGIN="https://brainring-ota.oskarpp.pp.ua";
 static byte[] fetch(String route,int min,int max)throws Exception{return fetch(route,min,max,false);}
 static byte[] fetch(String route,int min,int max,boolean optional)throws Exception{
  HttpsURLConnection c=(HttpsURLConnection)new URL(ORIGIN+route).openConnection();
  try{
   c.setConnectTimeout(12000);c.setReadTimeout(12000);c.setInstanceFollowRedirects(false);c.setUseCaches(false);c.setRequestProperty("Accept-Encoding","identity");
   int status=c.getResponseCode();if(status==204||optional&&status==404)return null;if(status!=200)throw new IOException("HTTP "+status);
   int length=c.getContentLength();if(length<min||length>max)throw new IOException("Некоректний розмір");
   try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream(length)){
    byte[] b=new byte[8192];int n;
    while((n=in.read(b))!=-1){if(Thread.currentThread().isInterrupted())throw new InterruptedIOException();if(out.size()+n>length)throw new IOException("Надлишкові дані");out.write(b,0,n);}
    if(out.size()!=length)throw new IOException("Неповний пакет");return out.toByteArray();
   }
  }finally{c.disconnect();}
 }
 static int installed(String version){
  int i=version.lastIndexOf("OTA2_LOCAL_");if(i<0)return 0;
  i+="OTA2_LOCAL_".length();int end=i;while(end<version.length()&&Character.isDigit(version.charAt(end)))end++;
  try{return Integer.parseInt(version.substring(i,end));}catch(Exception e){return 0;}
 }
 static int latest()throws Exception{
  byte[] env=fetch("/v2/current/manifest.bin",266,266);if(env==null)return 0;SignedFirmwareFile.verifyEnvelope(env);return SignedFirmwareFile.word(env,12);
 }
 // The catalogue is only a hint; the exact release must pass the existing
 // signature and monotonic-version checks before any transfer.
 static int recovery(int installed)throws Exception{
  byte[] data=fetch("/bootstrap/BrainRing_recovery.json",2,4096);
  if(data==null)return 0;
  org.json.JSONObject j=new org.json.JSONObject(new String(data,java.nio.charset.StandardCharsets.UTF_8));
  if(j.getInt("fromRelease")!=installed)return 0;
  int release=j.getInt("recoveryRelease");
  if(release<=installed)return 0;
  exactEnvelope(release);return release;
 }
 static SignedFirmwareFile bundle()throws Exception{
  byte[] raw=fetch("/v2/current/package.brota",266,0x300000);
  if(raw==null)throw new IOException("Нових оновлень немає");
  return validated(raw);
 }
 static SignedFirmwareFile validated(byte[] bytes)throws Exception{
  SignedFirmwareFile f=new SignedFirmwareFile(bytes);f.verifyServerSignature();return f;
 }
 static boolean unified(int installed){return installed>=2160006;}
 static boolean independentButtons(int installed){return installed>=2160024;}
 static int buttonRelease(int installed)throws Exception{
  if(!independentButtons(installed))return installed;
  byte[] pointer=fetch("/bootstrap/BrainRing_buttons_"+installed+".json",2,4096,true);
  if(pointer==null)return installed;
  org.json.JSONObject j=new org.json.JSONObject(new String(pointer,java.nio.charset.StandardCharsets.UTF_8));
  int target=j.getInt("buttonRelease");
  if(j.getInt("lampRelease")!=installed||target<installed)throw new SecurityException("Некоректний канал кнопок");
  byte[] base=exactEnvelope(installed),candidate=exactEnvelope(target);
  if(!reusableImage(base,candidate,false))throw new SecurityException("Прошивка кнопок несумісна з контролером");
  return target;
 }

 static byte[] exactEnvelope(int release)throws Exception{
  if(release<=0)throw new IOException("Версія невідома");
  byte[] env=fetch("/v2/releases/"+release+"/manifest.bin",266,266);
  if(env==null)throw new IOException("Для цієї версії немає пакета");
  SignedFirmwareFile.verifyEnvelope(env);if(SignedFirmwareFile.word(env,12)!=release)throw new SecurityException("Версія пакета не збігається");return env;
 }
 static SignedFirmwareFile lastVerified(android.content.Context context){
  android.util.AtomicFile f=new android.util.AtomicFile(new File(context.getFilesDir(),"verified-suite.brota"));
  try{return validated(f.readFully());}catch(Exception ignored){return null;}
 }
 static SignedFirmwareFile cached(android.content.Context context,int release){
  SignedFirmwareFile data=lastVerified(context);
  return data!=null&&SignedFirmwareFile.word(data.envelope,12)==release?data:null;
 }
 static boolean reusableImage(byte[] oldEnvelope,byte[] newEnvelope,boolean button){
  if(oldEnvelope==null||newEnvelope==null||oldEnvelope.length!=266||newEnvelope.length!=266)return false;
  int at=button?76:44,size=button?40:36;
  return SignedFirmwareFile.word(oldEnvelope,size)==SignedFirmwareFile.word(newEnvelope,size)&&
    java.security.MessageDigest.isEqual(java.util.Arrays.copyOfRange(oldEnvelope,at,at+32),java.util.Arrays.copyOfRange(newEnvelope,at,at+32));
 }
 static void remember(android.content.Context context,SignedFirmwareFile data)throws IOException{
  android.util.AtomicFile file=new android.util.AtomicFile(new File(context.getFilesDir(),"verified-suite.brota"));
  FileOutputStream out=file.startWrite();try{out.write(data.envelope);out.write(data.lamp);out.write(data.button);file.finishWrite(out);}catch(IOException|RuntimeException e){file.failWrite(out);throw e;}
 }
 static SignedFirmwareFile bundleFor(android.content.Context context,int release)throws Exception{
  SignedFirmwareFile old=lastVerified(context);if(old!=null&&SignedFirmwareFile.word(old.envelope,12)==release)return old;
  SignedFirmwareFile data;
  byte[] env=exactEnvelope(release);int a=SignedFirmwareFile.word(env,36),b=SignedFirmwareFile.word(env,40);
  if(a<65536||a>0x1b0000||b<65536||b>0x140000||266+a+b>0x300000)throw new SecurityException("Некоректний пакет");
  byte[] lamp=old!=null&&reusableImage(old.envelope,env,false)?old.lamp:fetch("/v2/releases/"+release+"/lamp.bin",a,a);
  byte[] button=old!=null&&reusableImage(old.envelope,env,true)?old.button:fetch("/v2/releases/"+release+"/button.bin",b,b);
  if(lamp==null||button==null)throw new IOException("Неповний пакет");
  ByteArrayOutputStream out=new ByteArrayOutputStream(266+a+b);out.write(env);out.write(lamp);out.write(button);data=validated(out.toByteArray());remember(context,data);return data;
 }
}
