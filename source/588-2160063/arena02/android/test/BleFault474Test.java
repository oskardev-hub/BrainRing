package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.os.*;
import java.util.*;
public class BleFault474Test {
 static int errors, checks;
 static void check(boolean b,String why){checks++;if(!b){errors++;System.out.println("FAIL "+why);}}
 public static void main(String[] args){
  FirmwareBleLinkTest.Env e=new FirmwareBleLinkTest.Env();e.acquire();
  e.g.cb.onServiceChanged(e.g);Handler.advance(0);
  check(!e.link.active&&e.h.ota==null&&e.failed==1,"service change while idle OTA must release ownership");
  check(e.g.disconnected,"changed OTA database must retire ambiguous session");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();e.link.release();
  check(e.g.disconnected,"release with pending write must retire GATT before another lane");
  check(FirmwareBleLink.acquire(e.h,s->{})==null,"new OTA lane cannot reuse pending ATT callback");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();e.wrote(0);e.link.release();
  check(e.g.disconnected,"release with pending read must retire GATT");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.link.mtu(()->{});e.link.release();
  check(e.g.disconnected,"release with pending MTU must retire GATT");e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.g.refuseWrites=1;e.request();
  Handler.advance(350);check(e.failed==0&&e.g.writes.size()==1,"temporary OTA write initiation failure recovered");
  if(e.failed==0){e.wrote(0);e.read(e.status());check(e.received==1,"retried write confirmed once");}e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.request();e.g.refuseReads=1;e.wrote(0);
  Handler.advance(350);check(e.failed==0&&e.g.reads==1,"temporary OTA read initiation failure recovered");
  if(e.failed==0){e.read(e.status());check(e.received==1,"retried read confirmed once");}e.h.close();
  e=new FirmwareBleLinkTest.Env();e.acquire();e.link.mtu(()->{});e.request();
  check(e.g.writes.isEmpty(),"no command while MTU request outstanding");e.h.close();
  System.out.println("FAULT_CHECKS "+checks+" FAILURES "+errors);
  if(errors>0)throw new AssertionError("fault regressions "+errors);
 }
}
