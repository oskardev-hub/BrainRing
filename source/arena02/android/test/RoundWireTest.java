package com.quizbuzzer.kolyademo;
import java.nio.file.*;
import java.util.*;
public final class RoundWireTest {
 static void check(boolean v){if(!v)throw new AssertionError();}
 static final RoundWire.Scope S=new RoundWire.Scope(0xf123456789abcdefL,0xfedcba9876543210L,0x80000000L);
 static RoundWire.Context ctx(long attempt,long rev,long state,int phase){return new RoundWire.Context(1,attempt,rev,state,phase);}
 static byte[] action(long seq,RoundWire.Context c,int op,int actor,long arg,long next){return RoundWire.action(S,seq,c,op,actor,arg,next);}
 static byte[][] commands(){
  byte[] first=RoundWire.policy(S,1,new RoundWire.Context(0,0,0,0,0),1,1,1,7,300,50,1,1,1,1);
  byte[] open=RoundWire.policy(S,2,ctx(1,1,2,1),1,1,2,7,300,50,1,2,1,1);
  byte[] capture=action(3,ctx(1,2,3,2),5,1,0,0);
  return new byte[][]{first,open,capture,capture.clone(),
   action(4,ctx(1,2,5,3),2,255,1000,0),
   action(5,ctx(1,2,6,3),4,1,0,0),
   action(6,ctx(1,2,7,0),10,2,5,2),
   action(7,ctx(2,2,8,3),0,255,0,0),
   action(8,ctx(2,2,9,5),1,255,0,0),
   action(3,ctx(2,2,10,3),2,255,100,0)};
 }
 static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte n:b)s.append(String.format("%02x",n&255));return s.toString();}
 static byte[] parse(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
 public static void main(String[] args)throws Exception{
  check(!RoundWire.fits(64)&&!RoundWire.fits(72)&&RoundWire.fits(73));
  byte[][] commands=commands();
  if(args.length==1&&args[0].equals("emit")){for(byte[] p:commands)System.out.println(hex(p));return;}
  List<String> rows=Files.readAllLines(Paths.get(args[0]));check(rows.size()==commands.length);
  long[] states={1,3,4,4,6,7,8,9,10,10};
  int[] phases={1,2,3,3,3,0,3,5,3,3};
  for(int i=0;i<commands.length;i++){
   byte[] p=parse(rows.get(i));RoundWire.Ack a=RoundWire.receipt(S,commands[i],p);
   check(a!=null&&a.result==(i==9?ManagedRegistry.RESULT_CONFLICT:ManagedRegistry.RESULT_APPLIED));
   check(a.context.stateRevision==states[i]&&a.context.phase==phases[i]);
   if(i==1)check((a.effective&1)==0);
   if(i==6)check(a.actor==2&&a.context.attempt==2);
   if(i==3)check(rows.get(2).equals(rows.get(3)));
   check(RoundWire.receipt(new RoundWire.Scope(5,S.master,S.epoch),commands[i],p)==null);
   byte[] bad=p.clone();bad[0]^=1;check(RoundWire.receipt(S,commands[i],bad)==null);
   if(i<9){
    bad=p.clone();RoundWire.put(bad,ManagedRegistry.ROUND_ACK_ROUND_OFFSET,99,4);ManagedWire.seal(bad);
    check(RoundWire.receipt(S,commands[i],bad)==null);
   }
   for(int n=0;n<p.length;n++)check(RoundWire.receipt(S,commands[i],Arrays.copyOf(p,n))==null);
  }
  System.out.println("PASS Java command -> C++ executor -> Java correlated receipt (including replay and conflict)");
 }
}
