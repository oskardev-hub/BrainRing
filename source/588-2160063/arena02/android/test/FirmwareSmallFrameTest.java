package com.quizbuzzer.kolyademo;
import java.util.*;
import android.os.Handler;
public class FirmwareSmallFrameTest {
 static int checks;static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static void exchange(FirmwareBleLinkTest.Env e,int op,byte[]p){
  int count=e.received;e.link.exchange(op,p,b->e.received++);
  e.wrote(0);e.read(e.status());ok(e.received==count+1&&e.failed==0,"confirmed frame advances exactly once");
 }
 public static void main(String[]args){
  for(int mtu:new int[]{23,247,255,517}){
   FirmwareBleLinkTest.Env e=new FirmwareBleLinkTest.Env();e.acquire();e.link.mtuDone(mtu,0);
   byte[]header=new byte[160],image=new byte[70017];new Random(71).nextBytes(header);new Random(81).nextBytes(image);
   exchange(e,1,new byte[11]);int metadataPackets=0;
   for(int at=0;at<header.length;){int next=Math.min(header.length,at+e.link.chunk());exchange(e,2,Arrays.copyOfRange(header,at,next));metadataPackets++;at=next;}
   exchange(e,3,new byte[0]);int firstDataSeq=e.link.seq+1;
   for(int at=0;at<image.length;){int next=Math.min(image.length,at+e.link.chunk());exchange(e,4,Arrays.copyOfRange(image,at,next));at=next;}
   java.io.ByteArrayOutputStream meta=new java.io.ByteArrayOutputStream(),data=new java.io.ByteArrayOutputStream();
   for(byte[]frame:e.g.writes){ok(frame.length<=Math.min(132,mtu-3),"fits ATT and small-frame ceiling");int op=frame[1]&255;if(op==2)meta.write(frame,4,frame.length-4);if(op==4)data.write(frame,4,frame.length-4);}
   ok(Arrays.equals(header,meta.toByteArray())&&Arrays.equals(image,data.toByteArray()),"fragmentation preserves exact header and image bytes");
   if(mtu>=247)ok(metadataPackets==2&&firstDataSeq==5,"128+32 metadata; first image packet is5");
   e.h.close();
  }
  FirmwareBleLinkTest.Env e=new FirmwareBleLinkTest.Env();e.acquire();e.link.mtuDone(255,0);
  final FirmwareBleLinkTest.Env oversized=e;
  e.link.exchange(4,new byte[240],b->oversized.received++);ok(e.failed==1&&e.g.writes.isEmpty(),"old244-byte frame never submitted");
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();e.wrote(133);Handler.advance(1000);
  ok(e.failed==1&&e.g.disconnected&&e.g.writes.size()==1,"133 remains terminal; no blind retries");
  System.out.println("PASS "+checks+" small-frame transport checks: exact header/image, negotiated MTUs, size guard,133 terminal");
 }
}
