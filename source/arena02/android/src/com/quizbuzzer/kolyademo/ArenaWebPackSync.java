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
 enum Result { READY, UNSUPPORTED, INCOMPATIBLE, BUSY, UNAVAILABLE, CANCELLED }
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
  if(pack==null||pack.length==0||pack.length>ArenaOperatorLan.WEB_PACK_LIMIT)return Result.INCOMPATIBLE;
  try{
   if(!stillPaired.current())return Result.CANCELLED;
   ArenaOperatorLan.Reply reply=lamp.status();
   if(reply.status==404)return Result.UNSUPPORTED;
   if(reply.status!=200)return Result.UNAVAILABLE;
   JSONObject status=readJson(reply);
   if(!(status.opt("ready") instanceof Boolean)||!(status.opt("bytes") instanceof Number))return Result.UNAVAILABLE;
   if(((Number)status.get("bytes")).doubleValue()!=pack.length)return Result.INCOMPATIBLE;
   if(status.getBoolean("ready"))return Result.READY;
   if(!stillPaired.current())return Result.CANCELLED;
   reply=lamp.upload(pack);
   if(reply.status==202||reply.status==409)return Result.BUSY;
   if(reply.status==404)return Result.UNSUPPORTED;
   if(reply.status==400)return Result.INCOMPATIBLE;
   return reply.status==200&&Boolean.TRUE.equals(readJson(reply).opt("ready"))?Result.READY:Result.UNAVAILABLE;
  }catch(IOException|JSONException error){return Result.UNAVAILABLE;}
 }

 private static JSONObject readJson(ArenaOperatorLan.Reply reply)throws JSONException{
  return new JSONObject(new String(reply.body,StandardCharsets.UTF_8));
 }
 private ArenaWebPackSync(){}
}
