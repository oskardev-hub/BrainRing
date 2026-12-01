package com.quizbuzzer.kolyademo;
import java.util.*;import android.os.Handler;import android.bluetooth.*;
public class FirmwarePriorityTest {
 static int checks;static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 public static void main(String[]args){
  FirmwareBleLinkTest.Env e=new FirmwareBleLinkTest.Env();e.acquire();
  ok(e.g.priorities.equals(Arrays.asList(1)),"HIGH requested only after exclusive acquisition");
  e.request();ok(e.received==0&&e.g.reads==0,"priority never bypasses write callback");e.wrote(0);ok(e.received==0,"priority never bypasses ACK");e.read(e.status());ok(e.received==1,"normal confirmation retained");
  e.link.release();ok(e.g.priorities.equals(Arrays.asList(1,0)),"release restores BALANCED");e.link.release();e.h.close();ok(e.g.priorities.size()==2,"restore at most once");
  e=new FirmwareBleLinkTest.Env();e.g.refusePriority=true;e.acquire();e.request();e.wrote(0);e.read(e.status());ok(e.received==1&&e.failed==0,"denied priority cannot fail valid OTA");e.link.release();ok(e.g.priorities.size()==1,"no spurious restore for refused request");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.g.throwPriority=true;e.acquire();e.request();e.wrote(0);e.read(e.status());ok(e.received==1&&e.failed==0,"priority exception nonfatal");e.link.release();e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();e.wrote(133);ok(e.failed==1&&e.g.priorities.equals(Arrays.asList(1,0)),"terminal write failure restores priority");
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();Handler.advance(45001);ok(e.failed==1&&e.g.priorities.equals(Arrays.asList(1,0)),"timeout restores priority");
  e=new FirmwareBleLinkTest.Env();e.acquire();e.h.disconnect();ok(e.failed==1&&e.g.priorities.equals(Arrays.asList(1)),"disconnected GATT receives no new priority operation");
  e=new FirmwareBleLinkTest.Env();e.h.busy=true;ok(FirmwareBleLink.acquire(e.h,s->{})==null&&e.g.priorities.isEmpty(),"failed acquisition cannot alter radio priority");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();BluetoothGatt newer=new BluetoothGatt(e.h.callbacks);e.h.gatt=newer;e.link.release();ok(e.g.priorities.equals(Arrays.asList(1))&&newer.priorities.isEmpty(),"stale link cannot change newer session");e.h.close();
  System.out.println("PASS "+checks+" OTA priority lifecycle checks; requests are not speed guarantees");
 }
}
