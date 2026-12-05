package com.quizbuzzer.kolyademo;
import java.nio.file.*;
import java.util.*;
public final class ManagedWireTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  List<String> rows=Files.readAllLines(Paths.get(args[0]));check(rows.size()==9);
  check(ManagedWire.crc16("123456789".getBytes("US-ASCII"),9)==0x29b1);
  for(int i=0;i<rows.size();i++){
   String hex=rows.get(i);byte[] b=new byte[hex.length()/2];for(int j=0;j<b.length;j++)b[j]=(byte)Integer.parseInt(hex.substring(j*2,j*2+2),16);
   if(i==0){ManagedWire.Discovery d=ManagedWire.discovery(b);check(d!=null&&d.boot==0xf123456789abcdefL&&d.features==0);}
   else if(i<4){ManagedWire.Mode m=ManagedWire.mode(b);check(m!=null&&Arrays.equals(b,m.encode()));if(i==2)check(m.master==0xfedcba9876543210L&&m.epoch==0x80000000L&&m.nextMaster==0x8000000100000001L&&m.sequence==0xffffffffL);}
   else{ManagedWire.LeaseStatus st=ManagedWire.leaseStatus(b);check(st!=null&&Arrays.equals(b,st.encode())&&st.boot==0xf123456789abcdefL);
    if(i==5)check(st.master==0xfedcba9876543210L&&st.epoch==0x80000000L&&st.state==ManagedRegistry.STATE_LINK_HOLD);
    if(i==6)check(st.master==0&&st.epoch==7);}
   for(int n=0;n<b.length;n++){byte[] shortFrame=Arrays.copyOf(b,n);check(ManagedWire.mode(shortFrame)==null&&ManagedWire.discovery(shortFrame)==null&&ManagedWire.leaseStatus(shortFrame)==null);}
   for(int bit=0;bit<b.length*8;bit++){b[bit/8]^=1<<(bit%8);check(ManagedWire.mode(b)==null&&ManagedWire.discovery(b)==null&&ManagedWire.leaseStatus(b)==null);b[bit/8]^=1<<(bit%8);}
   b[1]=3;ManagedWire.seal(b);check(ManagedWire.mode(b)==null&&ManagedWire.discovery(b)==null&&ManagedWire.leaseStatus(b)==null);
  }
  check(!new ManagedWire.Mode(1,1,0,0,0,1).valid());
  check(!new ManagedWire.LeaseStatus(1,0,0,ManagedRegistry.STATE_LINK_HOLD).valid());
  byte[] invalid=new ManagedWire.LeaseStatus(1,0,0,ManagedRegistry.STATE_AUTONOMOUS).encode();
  invalid[ManagedRegistry.LEASE_STATUS_STATE_OFFSET]=(byte)255;ManagedWire.seal(invalid);
  check(ManagedWire.leaseStatus(invalid)==null);
  System.out.println("PASS Java/C++ shared golden vectors, unsigned 64-bit IDs, invalid frames, no advertised managed authority");
 }
}
