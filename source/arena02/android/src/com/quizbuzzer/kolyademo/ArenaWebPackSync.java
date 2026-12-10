package com.quizbuzzer.kolyademo;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONException;
import org.json.JSONObject;

/** Optional native upload of the APK's exact web assets, never game data or a firmware image. */
final class ArenaWebPackSync {
 static final String ASSET="arena-web.pack";
 static final String PREVIOUS_ASSET="arena-web-2160051.pack";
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
  return sync(pack,null,lamp,stillPaired);
 }
 static Result sync(byte[] current,byte[] previous,Lamp lamp,Paired stillPaired){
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
   final byte[] pack;
   // Old lamps advertise only size, then independently verify the pinned SHA-256.
   // Choose only an exact shipped asset and refuse ambiguous equal-size builds.
   if(current.length==expected){
    if(validPack(previous)&&previous.length==expected&&!java.util.Arrays.equals(current,previous))
     return Result.INCOMPATIBLE;
    pack=current;
   }else if(validPack(previous)&&previous.length==expected)pack=previous;
   else return Result.INCOMPATIBLE;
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

 private static boolean validPack(byte[] pack){return pack!=null&&pack.length>0&&pack.length<=ArenaOperatorLan.WEB_PACK_LIMIT;}

 private static boolean retryableStatus(int status){return status==408||status>=500&&status<=599;}

 private static JSONObject readJson(ArenaOperatorLan.Reply reply)throws JSONException{
  return new JSONObject(new String(reply.body,StandardCharsets.UTF_8));
 }
 private ArenaWebPackSync(){}
}
