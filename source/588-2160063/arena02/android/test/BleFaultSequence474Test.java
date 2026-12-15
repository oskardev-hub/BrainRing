package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.os.*;
import java.util.*;
public class BleFaultSequence474Test {
 public static void main(String[]args){
  Random rng=new Random(474);int count=0,success=0,cancelled=0;
  for(int trial=0;trial<1000;trial++){
   FirmwareBleLinkTest.Env e=new FirmwareBleLinkTest.Env();e.acquire();
   int writeRefusals=rng.nextInt(3),readRefusals=rng.nextInt(3),writeResources=rng.nextInt(3),readResources=rng.nextInt(3);
   int stop=rng.nextInt(8);
   e.g.refuseWrites=writeRefusals;e.request();Handler.advance(500);
   if(e.g.writes.size()!=1||e.failed!=0)throw new AssertionError("write admission "+trial);
   byte[] packet=e.g.writes.get(0).clone();
   for(int j=0;j<writeResources;j++){e.wrote(17);Handler.advance(350L*(j+1));}
   for(byte[] b:e.g.writes)if(!Arrays.equals(b,packet))throw new AssertionError("changed retry "+trial);
   if(stop==0){e.link.release();if(!e.g.disconnected||e.h.ota!=null)throw new AssertionError("cancel write");cancelled++;}
   else{
    e.g.refuseReads=readRefusals;e.wrote(0);Handler.advance(500);
    if(e.g.reads!=1||e.failed!=0)throw new AssertionError("read admission "+trial);
    if(stop==1){e.link.release();if(!e.g.disconnected||e.h.ota!=null)throw new AssertionError("cancel read");cancelled++;}
    else{
     for(int j=0;j<readResources;j++){e.g.cb.onCharacteristicRead(e.g,e.g.service.getCharacteristic(FirmwareBleLink.ID),new byte[0],17);Handler.advance(350L*(j+1));}
     byte[] old=e.status();FirmwareFile.word(old,15,e.link.nonce^1);e.read(old);Handler.advance(50);
     if(e.received!=0)throw new AssertionError("stale nonce accepted");
     if(stop==2){e.g.cb.onServiceChanged(e.g);Handler.advance(0);if(e.failed!=1||e.h.ota!=null||!e.g.disconnected)throw new AssertionError("service change");cancelled++;}
     else{e.read(e.status());e.read(e.status());if(e.received!=1||e.failed!=0)throw new AssertionError("duplicate completion "+trial);e.link.release();if(e.g.disconnected||e.h.ota!=null)throw new AssertionError("healthy release");success++;}
    }
   }
   int writes=e.g.writes.size(),reads=e.g.reads;e.h.close();Handler.advance(60000);
   if(e.g.writes.size()!=writes||e.g.reads!=reads||e.h.ota!=null)throw new AssertionError("orphan operation "+trial);
   count++;
  }
  System.out.println("PASS "+count+" seeded combined OTA/BLE fault sequences, "+success+" confirmed, "+cancelled+" safely cancelled");
 }
}
