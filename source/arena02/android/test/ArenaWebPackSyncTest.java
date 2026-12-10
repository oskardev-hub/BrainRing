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
