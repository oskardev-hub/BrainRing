package com.quizbuzzer.kolyademo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional native upload of the APK's exact web assets, never game data or a firmware image. */
final class ArenaWebPackSync {
 static final String ASSET="arena-web.pack";
 /** Exact pack of Android 537, for lamps on firmware 2160053 that pin only that digest. */
 static final String RELEASE53_ASSET="arena-web-2160053.pack";
 static final String PREVIOUS_ASSET="arena-web-2160052.pack";
 static final String OLDEST_ASSET="arena-web-2160051.pack";
 enum Result { READY, UNSUPPORTED, INCOMPATIBLE, BUSY, RETRY, UNAVAILABLE, CANCELLED }
 interface Paired { boolean current(); }
 interface Lamp {
  ArenaOperatorLan.Reply status()throws IOException;
  ArenaOperatorLan.Reply upload(byte[] bytes)throws IOException;
 }

 static byte[] read(InputStream input)throws IOException{
  try(InputStream in=input){
   ByteArrayOutputStream out=new ByteArrayOutputStream(8192);
   byte[] buffer=new byte[4096];
   for(int n;(n=in.read(buffer))!=-1;){
    if(n>ArenaOperatorLan.WEB_PACK_LIMIT-out.size())throw new IOException("web pack exceeds limit");
    if(n==0)throw new IOException("invalid web pack asset stream");
    out.write(buffer,0,n);
   }
   if(out.size()==0)throw new IOException("empty web pack");
   return out.toByteArray();
  }
 }

 static Result sync(byte[] pack,Lamp lamp,Paired stillPaired){
  return sync(pack,null,null,lamp,stillPaired);
 }
 static Result sync(byte[] current,byte[] previous,Lamp lamp,Paired stillPaired){
  return sync(current,previous,null,lamp,stillPaired);
 }
 static Result sync(byte[] current,byte[] previous,byte[] oldest,Lamp lamp,Paired stillPaired){
  return sync(new byte[][]{current,previous,oldest},lamp,stillPaired);
 }
 /** candidates[0] is this APK's own pack; the rest are exact historical packs, newest first. */
 static Result sync(byte[][] candidates,Lamp lamp,Paired stillPaired){
  byte[] current=candidates.length>0?candidates[0]:null;
  if(!validPack(current))return Result.INCOMPATIBLE;
  try{
   if(!stillPaired.current())return Result.CANCELLED;
   ArenaOperatorLan.Reply reply=lamp.status();
   if(reply.status==404)return Result.UNSUPPORTED;
   if(retryableStatus(reply.status))return Result.RETRY;
   if(reply.status!=200)return Result.UNAVAILABLE;
   JSONObject status=readJson(reply);
   if(!(status.opt("ready") instanceof Boolean)||!(status.opt("bytes") instanceof Number))return Result.UNAVAILABLE;
   final double expected=((Number)status.get("bytes")).doubleValue();
   final String hash=status.has("sha256")?status.optString("sha256",""):null;
   if(hash!=null&&!hash.matches("[0-9a-f]{64}"))return Result.UNAVAILABLE;
   byte[] pack=null;
   // Legacy status has only the length. The lamp independently verifies its pinned SHA-256.
   for(byte[] candidate:candidates){
    if(!validPack(candidate)||candidate.length!=expected||(hash!=null&&!hash.equals(sha256(candidate))))continue;
    if(pack!=null&&!Arrays.equals(pack,candidate))return Result.INCOMPATIBLE;
    pack=candidate;
   }
   if(pack==null)return Result.INCOMPATIBLE;
   if(status.getBoolean("ready"))return Result.READY;
   if(!stillPaired.current())return Result.CANCELLED;
   reply=lamp.upload(pack);
   if(reply.status==202||reply.status==409)return Result.BUSY;
   if(reply.status==404)return Result.UNSUPPORTED;
   if(reply.status==400)return Result.INCOMPATIBLE;
   if(retryableStatus(reply.status))return Result.RETRY;
   return reply.status==200&&Boolean.TRUE.equals(readJson(reply).opt("ready"))?Result.READY:Result.UNAVAILABLE;
  }catch(IOException error){return Result.RETRY;}
   catch(JSONException error){return Result.UNAVAILABLE;}
 }

 private static String sha256(byte[] pack){
  try{
   byte[] digest=MessageDigest.getInstance("SHA-256").digest(pack);
   char[] hex=new char[digest.length*2];
   for(int i=0;i<digest.length;i++){
    hex[i*2]=Character.forDigit((digest[i]>>>4)&15,16);
    hex[i*2+1]=Character.forDigit(digest[i]&15,16);
   }
   return new String(hex);
  }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
 }

 private static boolean validPack(byte[] pack){return pack!=null&&pack.length>0&&pack.length<=ArenaOperatorLan.WEB_PACK_LIMIT;}

 private static boolean retryableStatus(int status){return status==408||status>=500&&status<=599;}

 private static JSONObject readJson(ArenaOperatorLan.Reply reply)throws JSONException{
  return new JSONObject(new String(reply.body,StandardCharsets.UTF_8));
 }
 private ArenaWebPackSync(){}
}
