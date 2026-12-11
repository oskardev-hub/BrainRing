package com.quizbuzzer.kolyademo;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static com.quizbuzzer.kolyademo.ArenaWebPackSync.Result.*;

public final class ArenaWebPackSyncTest {
 static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
 static ArenaOperatorLan.Reply reply(int code,String json){return new ArenaOperatorLan.Reply(code,json.getBytes(StandardCharsets.UTF_8));}
 static final class Lamp implements ArenaWebPackSync.Lamp{
  ArenaOperatorLan.Reply state=reply(200,"{\"ready\":false,\"bytes\":4}");
  ArenaOperatorLan.Reply uploaded=reply(200,"{\"ready\":true}");
  int reads,writes;byte[] stored;boolean transportLost;
  public ArenaOperatorLan.Reply status(){reads++;return state;}
  public ArenaOperatorLan.Reply upload(byte[] bytes)throws IOException{
   writes++;stored=bytes;if(transportLost)throw new IOException("simulated LAN loss");return uploaded;
  }
 }
 static String sha(byte[] bytes)throws Exception{
  StringBuilder out=new StringBuilder();
  for(byte b:java.security.MessageDigest.getInstance("SHA-256").digest(bytes))out.append(String.format("%02x",b&255));
  return out.toString();
 }
 public static void main(String[] args)throws Exception{
  byte[] pack={1,2,3,4};
  final Lamp old=new Lamp();old.state=reply(404,"");
  check(ArenaWebPackSync.sync(pack,old,()->true)==UNSUPPORTED&&old.writes==0,"404 leaves old firmware usable without any upload");
  final Lamp ready=new Lamp();ready.state=reply(200,"{\"ready\":true,\"bytes\":4}");
  check(ArenaWebPackSync.sync(pack,ready,()->true)==READY&&ready.writes==0,"no write when lamp already verifies pack");
  final Lamp different=new Lamp();different.state=reply(200,"{\"ready\":false,\"bytes\":5}");
  check(ArenaWebPackSync.sync(pack,different,()->true)==INCOMPATIBLE&&different.writes==0,"mismatched firmware does not receive an archive");
  byte[] prior={4,3,2,1,5};
  final Lamp oneBehind=new Lamp();oneBehind.state=reply(200,"{\"ready\":false,\"bytes\":5}");
  check(ArenaWebPackSync.sync(pack,prior,oneBehind,()->true)==READY&&Arrays.equals(oneBehind.stored,prior),"536 can provision the unchanged 2160051 asset");
  final Lamp next=new Lamp();
  check(ArenaWebPackSync.sync(pack,prior,next,()->true)==READY&&Arrays.equals(next.stored,pack),"new firmware receives only the new bytes");
  final Lamp collision=new Lamp();
  check(ArenaWebPackSync.sync(pack,new byte[]{9,8,7,6},collision,()->true)==INCOMPATIBLE&&collision.writes==0,"cannot guess between two different packs of equal length");
  byte[] oldest={7,6,5};
  final Lamp twoBehind=new Lamp();twoBehind.state=reply(200,"{\"ready\":false,\"bytes\":3}");
  check(ArenaWebPackSync.sync(pack,prior,oldest,twoBehind,()->true)==READY&&Arrays.equals(twoBehind.stored,oldest),
    "537 can provision the exact second historical pack");
  final Lamp sha=new Lamp();
  sha.state=reply(200,"{\"ready\":false,\"bytes\":4,\"sha256\":\"9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a\"}");
  check(ArenaWebPackSync.sync(pack,new byte[]{9,8,7,6},oldest,sha,()->true)==READY&&Arrays.equals(sha.stored,pack),
    "v2 selects the pinned digest when two packages share a length");
  // 538+ carries the exact 537 pack: a 2160053 lamp advertises only that digest even to newer Android.
  byte[] release53={5,5,5,5,5,5};
  final Lamp lamp53=new Lamp();
  lamp53.state=reply(200,"{\"ready\":false,\"bytes\":6,\"sha256\":\""+sha(release53)+"\"}");
  check(ArenaWebPackSync.sync(new byte[][]{pack,release53,prior,oldest},lamp53,()->true)==READY&&Arrays.equals(lamp53.stored,release53),
    "2160053 lamp receives the exact 537 pack");
  final Lamp lampNew=new Lamp();
  lampNew.state=reply(200,"{\"ready\":false,\"bytes\":4,\"sha256\":\""+sha(pack)+"\"}");
  check(ArenaWebPackSync.sync(new byte[][]{pack,release53,prior,oldest},lampNew,()->true)==READY&&Arrays.equals(lampNew.stored,pack),
    "current lamp receives the current pack");
  final Lamp lampLegacy=new Lamp();lampLegacy.state=reply(200,"{\"ready\":false,\"bytes\":3}");
  check(ArenaWebPackSync.sync(new byte[][]{pack,release53,prior,oldest},lampLegacy,()->true)==READY&&Arrays.equals(lampLegacy.stored,oldest),
    "length-only lamp still receives the shared 2160051 pack");
  check(ArenaWebPackSync.sync(new byte[][]{pack,null,null,null},lamp53,()->true)==INCOMPATIBLE,"missing optional packs are skipped");
  final Lamp otherSha=new Lamp();
  otherSha.state=reply(200,"{\"ready\":true,\"bytes\":4,\"sha256\":\"0000000000000000000000000000000000000000000000000000000000000000\"}");
  check(ArenaWebPackSync.sync(pack,prior,oldest,otherSha,()->true)==INCOMPATIBLE&&otherSha.writes==0,
    "ready cannot mask a mismatched digest");
  final Lamp malformedSha=new Lamp();
  malformedSha.state=reply(200,"{\"ready\":false,\"bytes\":4,\"sha256\":null}");
  check(ArenaWebPackSync.sync(pack,prior,oldest,malformedSha,()->true)==UNAVAILABLE&&malformedSha.writes==0,
    "a malformed digest cannot silently fall back to size");
  final Lamp invalid=new Lamp();invalid.state=reply(200,"{\"ready\":\"false\",\"bytes\":4}");
  check(ArenaWebPackSync.sync(pack,invalid,()->true)==UNAVAILABLE&&invalid.writes==0,"no upload on malformed discovery response");
  final Lamp activate=new Lamp();
  check(ArenaWebPackSync.sync(pack,activate,()->true)==READY&&Arrays.equals(activate.stored,pack),"only exact bundled bytes uploaded");
  final Lamp queue=new Lamp();queue.uploaded=reply(202,"{\"ready\":false,\"bytes\":4}");
  check(ArenaWebPackSync.sync(pack,queue,()->true)==BUSY,"202 is queued, not ready");
  queue.state=reply(200,"{\"ready\":true,\"bytes\":4}");
  check(ArenaWebPackSync.sync(pack,queue,()->true)==READY&&queue.writes==1,"retry checks ready before writing again");
  final Lamp busy=new Lamp();busy.uploaded=reply(409,"{\"ready\":false}");
  check(ArenaWebPackSync.sync(pack,busy,()->true)==BUSY,"409 is retryable");
  final Lamp lost=new Lamp();lost.transportLost=true;
  check(ArenaWebPackSync.sync(pack,lost,()->true)==RETRY,"unconfirmed upload retries through status");
  lost.state=reply(200,"{\"ready\":true,\"bytes\":4}");
  check(ArenaWebPackSync.sync(pack,lost,()->true)==READY&&lost.writes==1,"lost reply never duplicates a committed upload");
  final Lamp overloaded=new Lamp();overloaded.state=reply(503,"{}");
  check(ArenaWebPackSync.sync(pack,overloaded,()->true)==RETRY&&overloaded.writes==0,"temporary status failure is retried without a write");
  final Lamp forbidden=new Lamp();forbidden.uploaded=reply(401,"{}");
  check(ArenaWebPackSync.sync(pack,forbidden,()->true)==UNAVAILABLE,"authorization failure is not retried");
  final Lamp rejected=new Lamp();rejected.uploaded=reply(400,"{}");
  check(ArenaWebPackSync.sync(pack,rejected,()->true)==INCOMPATIBLE,"400 verification failure is not retried");
  final Lamp cancelled=new Lamp();
  check(ArenaWebPackSync.sync(pack,cancelled,()->cancelled.reads==0)==CANCELLED&&cancelled.writes==0,"closed or re-paired operator cannot start POST");
  final Lamp unpaired=new Lamp();
  check(ArenaWebPackSync.sync(pack,unpaired,()->false)==CANCELLED&&unpaired.reads==0,"without a current paired operator no traffic");
  check(ArenaWebPackSync.read(new ByteArrayInputStream(new byte[65536])).length==65536,"max bytes");
  for(int n:new int[]{0,65537}){
   try{ArenaWebPackSync.read(new ByteArrayInputStream(new byte[n]));throw new AssertionError("bad pack size");}catch(IOException expected){}
  }
  check(!ArenaOperatorLan.allowed(false,"GET",ArenaOperatorLan.WEB_PACK,"",""),"not available to generic bridge");
  check(!ArenaOperatorLan.originalAllowed(false,"GET",ArenaOperatorLan.WEB_PACK,"",new byte[0]),"not available to OG operator bridge");
  check(!ArenaOperatorLan.originalAllowed(true,"GET",ArenaOperatorLan.WEB_PACK,"",new byte[0]),"not available to hall");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",ArenaOperatorLan.WEB_PACK,"application/octet-stream",pack),"bridge cannot upload any bytes");
  try{ArenaOperatorLan.uploadWebPack("192.168.1.42","",pack);throw new AssertionError("native upload must be paired");}catch(IOException expected){}
  System.out.println("PASS Android native web pack sync: scoped transport, older firmware, verified readiness, bounded retries and bytes");
 }
}
