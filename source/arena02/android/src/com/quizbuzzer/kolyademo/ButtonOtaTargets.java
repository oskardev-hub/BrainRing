package com.quizbuzzer.kolyademo;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** Read-only roster snapshot and version evidence over acknowledged OTA ATT lane.
 * Fresh release reports are not cryptographic attestations of installation. */
final class ButtonOtaTargets {
 static final int OP=41,MARKER=0xe1;
 interface Guard {boolean current();}
 interface Capture {void done(String targets);}
 interface Result {void done(String evidence,int exact,int newer,int unknown,int total);}
 static boolean supported(byte[] reply){return envelope(reply)&&(reply[19]&255)==MARKER;}
 static boolean envelope(byte[] b){return b!=null&&b.length==20&&(b[0]&255)==0xb8&&b[1]==1&&b[4]==0;}
 static String identity(byte[] b){if(!envelope(b))return null;byte[] mac=Arrays.copyOfRange(b,5,11);return ManualUpdatePlan.validMac(mac)?AppInstaller.hex(mac):null;}
 static boolean validTargets(String value){
  if(value==null)return false;if(value.isEmpty())return true;
  String[] all=value.split(",",-1);if(all.length>128)return false;HashSet<String> seen=new HashSet<>();
  try{for(String id:all)if(id.isEmpty()||ManualUpdatePlan.decodeMac(id)==null||!seen.add(id))return false;}catch(Exception e){return false;}
  return true;
 }
 static void capture(FirmwareBleLink l,byte[] selected,Guard guard,Capture done){
  if(selected!=null){done.done(AppInstaller.hex(selected));return;}
  l.exchange(OP,new byte[]{(byte)255},b->{
   if(!guard.current()){l.release();return;}
   if(!envelope(b)||b[5]!=1||(b[6]&255)>128||(b[6]&255)==0){done.done(null);return;}
   readIdentity(l,guard,done,b[6]&255,new ArrayList<String>());
  });
 }
 private static void readIdentity(FirmwareBleLink l,Guard guard,Capture done,int count,List<String> ids){
  if(ids.size()==count){done.done(join(ids));return;}
  l.exchange(OP,new byte[]{(byte)ids.size()},b->{
   if(!guard.current()){l.release();return;}
   String mac=identity(b);if(mac==null||ids.contains(mac)){done.done(null);return;}
   ids.add(mac);readIdentity(l,guard,done,count,ids);
  });
 }
 private static String join(List<String> ids){StringBuilder b=new StringBuilder();for(String id:ids){if(b.length()>0)b.append(',');b.append(id);}return b.toString();}
 static void verify(FirmwareBleLink l,String targets,int release,Guard guard,Result result){
  if(!validTargets(targets)||targets.isEmpty()){result.done("",0,0,0,0);return;}
  new Scan(l,targets.split(","),release,guard,result).next();
 }
 static final class Scan{
  final FirmwareBleLink l;final String[] ids;final int target;final Guard guard;final Result result;
  final StringBuilder evidence=new StringBuilder();int at,exact,newer,unknown;
  Scan(FirmwareBleLink l,String[] ids,int target,Guard guard,Result result){this.l=l;this.ids=ids;this.target=target;this.guard=guard;this.result=result;}
  void next(){
   if(!guard.current()){l.release();return;}
   if(at==ids.length){result.done(evidence.toString(),exact,newer,unknown,ids.length);return;}
   final String id=ids[at];
   l.exchange(OP,ManualUpdatePlan.decodeMac(id),b->{
    if(!guard.current()){l.release();return;}
    int release=envelope(b)&&b[5]==1?FirmwareFile.word(b,6):0,boot=release>0?FirmwareFile.word(b,10):0;
    if(boot==0||release<=0){release=0;boot=0;unknown++;}
    else if(release==target)exact++;else if(release>target)newer++;
    if(at>0)evidence.append(',');evidence.append(id).append(':').append(release).append(':').append(Long.toString(boot&0xffffffffL));
    at++;next();
   });
  }
 }
 static String summary(int exact,int newer,int unknown,int total){
  return "Версія підтверджена: "+exact+" із "+total+" · новіші: "+newer+" · старіші: "+(total-exact-newer-unknown)+" · невідомі: "+unknown;
 }
 private ButtonOtaTargets(){}
}
