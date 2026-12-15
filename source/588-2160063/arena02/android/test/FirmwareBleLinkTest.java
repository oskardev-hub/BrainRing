package com.quizbuzzer.kolyademo;
import android.bluetooth.*;import android.os.*;import android.content.Context;import java.util.*;
public final class FirmwareBleLinkTest {
 static int checks;static void check(boolean x,String why){checks++;if(!x)throw new AssertionError(why);}
 static class Env extends Context implements MiniBle.Listener{
  MiniBle h;BluetoothGatt g;FirmwareBleLink link;int received,failed,mtuReady;
  Env(){Handler.reset();h=new MiniBle(this,this);g=new BluetoothGatt(h.callbacks);g.service=new BluetoothGattService(MiniBle.SERVICE);g.service.add(new BluetoothGattCharacteristic(FirmwareBleLink.ID));h.gatt=g;h.ready=true;h.physicalConnected=true;h.busy=false;}
  public void status(String s){}public void snapshot(int[]v){}public void settings(byte[]v){}public void devices(List<BluetoothDevice>d){}public void hardware(int a,boolean b,int c,int d){}
  void acquire(){link=FirmwareBleLink.acquire(h,(why)->failed++);check(link!=null,"exclusive lane acquired");}
  void request(){link.exchange(8,new byte[0],b->received++);}
  void wrote(int code){g.cb.onCharacteristicWrite(g,g.service.getCharacteristic(FirmwareBleLink.ID),code);Handler.advance(0);}
  byte[]status(){byte[]b=new byte[20];b[0]=(byte)0xb8;b[1]=1;b[2]=(byte)link.seq;b[3]=(byte)(link.seq>>8);b[14]=1;FirmwareFile.word(b,15,link.nonce);return b;}
  void read(byte[]b){g.cb.onCharacteristicRead(g,g.service.getCharacteristic(FirmwareBleLink.ID),b,0);Handler.advance(0);}
 }
 public static void main(String[]args)throws Exception{
  Env e=new Env();e.acquire();check(FirmwareBleLink.acquire(e.h,s->{})==null,"no second updater");check(!e.h.command(3,255),"no gameplay command during OTA");check(!e.h.wirelessCommand(new byte[20]),"no radio settings during OTA");e.h.state(new Game(),new LedSettings(),new LightSettings());check(!e.h.pendingChanges(),"no stale phone settings queued");
  final Env env=e;e.link.mtu(()->env.mtuReady++);check(e.mtuReady==0,"wait for negotiated MTU");e.g.cb.onMtuChanged(e.g,247,0);Handler.advance(0);check(e.link.chunk()==128&&e.mtuReady==1,"negotiated data size");
  e.request();check(e.g.writes.size()==1&&e.g.reads==0,"wait for ATT write before read");e.wrote(0);check(e.g.reads==1,"ACK read after write");byte[]old=e.status();FirmwareFile.word(old,15,e.link.nonce+1);e.read(old);check(e.received==0,"old transfer nonce ignored");Handler.advance(50);e.read(e.status());check(e.received==1,"current transfer acknowledged");Handler.advance(20000);check(e.failed==0&&!e.g.disconnected,"normal heartbeat cannot replace OTA lane");
  e.request();e.wrote(0);byte[]stale=e.status();stale[2]--;e.read(stale);Handler.advance(50);e.read(e.status());check(e.received==2,"stale sequence ignored");e.link.release();check(e.h.ota==null&&!e.h.busy,"normal lane restored");e.h.close();
  e=new Env();e.acquire();e.link.mtu(()->{});e.g.cb.onMtuChanged(e.g,23,0);Handler.advance(0);check(e.link.chunk()==16,"default-MTU fallback");e.request();e.wrote(5);check(e.failed==1&&!e.link.active&&e.g.disconnected,"write failure aborts connection");
  e=new Env();e.acquire();e.request();e.wrote(0);byte[]bad=e.status();bad[4]=8;e.read(bad);check(e.failed==1&&!e.link.active&&!e.g.disconnected,"image rejection never succeeds and keeps the Bluetooth session (591)");
  e=new Env();e.acquire();e.request();e.wrote(0);byte[]blocked=e.status();blocked[4]=11;blocked[5]=3;e.read(blocked);check(e.received==1&&e.failed==0,"unavailable button surfaced for explicit retry");e.h.disconnect();check(e.failed==1&&!e.link.active,"disconnect ends OTA once");e.h.disconnect();check(e.failed==1,"no duplicate failure callback");
  e=new Env();e.acquire();e.request();Handler.advance(45001);check(e.failed==1&&!e.link.active,"bounded missing callback timeout");
  e=new Env();e.h.commands.add(new byte[20]);check(FirmwareBleLink.acquire(e.h,s->{})==null,"pending settings preserved before update");
  // Real callback status 17 from the user's update failure: exact-frame retries.
  e=new Env();e.acquire();e.request();byte[]frame=e.g.writes.get(0).clone();int seq=e.link.seq;
  e.wrote(17);check(e.failed==0&&e.g.writes.size()==1&&e.g.reads==0,"17 waits without disconnect or ACK read");
  Handler.advance(349);check(e.g.writes.size()==1,"retry cooldown respected");Handler.advance(1);
  check(e.g.writes.size()==2&&Arrays.equals(frame,e.g.writes.get(1))&&e.link.seq==seq,"retry identical frame and sequence");
  e.wrote(17);Handler.advance(700);check(e.g.writes.size()==3&&Arrays.equals(frame,e.g.writes.get(2)),"second identical retry");
  e.wrote(0);check(e.g.reads==1&&e.received==0,"write success still waits lamp ACK");
  e.g.cb.onCharacteristicRead(e.g,e.g.service.getCharacteristic(FirmwareBleLink.ID),new byte[0],17);Handler.advance(0);
  check(e.failed==0&&e.g.reads==1,"read 17 waits without rewriting frame");Handler.advance(350);
  check(e.g.reads==2&&e.g.writes.size()==3,"read retry only reads");e.read(e.status());check(e.received==1&&e.failed==0,"recovered transaction completes once");e.h.close();
  e=new Env();e.acquire();e.request();e.wrote(17);Handler.advance(350);e.wrote(17);Handler.advance(700);e.wrote(17);
  check(e.failed==1&&e.g.disconnected&&e.g.writes.size()==3,"persistent17 bounded to3writes");Handler.advance(50000);check(e.failed==1,"bounded failure once");
  e=new Env();e.acquire();e.request();e.wrote(17);e.link.release();Handler.advance(1000);check(e.g.writes.size()==1,"release cancels retry");e.h.close();
  e=new Env();e.acquire();e.request();e.wrote(17);e.h.disconnect();Handler.advance(1000);check(e.g.writes.size()==1&&e.failed==1,"disconnect cancels retry");
  e=new Env();e.acquire();e.request();e.wrote(0);
  for(int i=0;i<3;i++){e.g.cb.onCharacteristicRead(e.g,e.g.service.getCharacteristic(FirmwareBleLink.ID),new byte[0],17);Handler.advance(0);if(i<2)Handler.advance(350*(i+1));}
  check(e.failed==1&&e.received==0&&e.g.writes.size()==1,"persistent read17 fails without write replay");
  e=new Env();e.acquire();e.request();e.wrote(17);Handler.advance(350);e.wrote(0);byte[]reject=e.status();reject[4]=8;e.read(reject);
  check(e.failed==1&&e.received==0,"transport recovery never hides firmware rejection");
  System.out.println("PASS "+checks+" actual MiniBle/FirmwareBleLink checks (callbacks,exclusive ATT lane,MTU,nonce/sequence,errors,timeout,disconnect,old transactions)");
 }
}
