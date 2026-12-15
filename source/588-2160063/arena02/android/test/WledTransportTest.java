package com.quizbuzzer.kolyademo;
import android.content.Context;import android.bluetooth.*;import android.os.*;import java.util.*;
public class WledTransportTest {
 static void ok(boolean v){if(!v)throw new AssertionError();}
 static class Env extends Context implements MiniBle.Listener{public void status(String s){}public void snapshot(int[] s){}public void settings(byte[] p){}public void hardware(int a,boolean b,int c,int d){}public void devices(List<BluetoothDevice> d){}}
 static MiniBle b;static BluetoothGatt g;
 static void finish(){int guard=90;while(b.pendingChanges()&&guard-->0){Handler.advance(90);if(b.awaitingAck){byte[] p=g.writes.get(g.writes.size()-1);b.busy=false;b.writePending=false;b.notifyAck(new byte[]{0x41,4,p[17],p[18]});}}ok(guard>0&&!b.pendingChanges());}
 public static void main(String[]args){Handler.reset();b=new MiniBle(new Env(),new Env());b.h.removeCallbacks(b.heartbeat);g=new BluetoothGatt(b.callbacks);b.gatt=g;b.rx=new BluetoothGattCharacteristic(MiniBle.RX);b.ready=true;b.profilesAvailable=true;b.firmwareVersion="3.75 WLED Studio";
  Game game=new Game();LedSettings led=new LedSettings();LightSettings lamp=new LightSettings();b.state(game,led,lamp);finish();int[] main=new int[11],extra=new int[11];for(byte[]p:g.writes){if(p[0]==0x49)main[p[2]&255]++;if(p[0]==0x4a)extra[p[2]&255]++;}for(int i=0;i<11;i++)ok(main[i]==1&&extra[i]==1);
  int before=g.writes.size();b.state(game,led,lamp);finish();ok(g.writes.size()==before);
  led.profile(2).speed=0;b.state(game,led,lamp);finish();ok(g.writes.size()==before+2);ok(g.writes.get(before)[0]==0x49&&g.writes.get(before+1)[0]==0x4a);ok(g.writes.get(before)[4]==0);
  before=g.writes.size();led.profile(2).palette=71;b.state(game,led,lamp);finish();ok(g.writes.size()==before+1&&g.writes.get(before)[0]==0x4a);
  // Edits during a transfer coalesce to the latest main/extra pair.
  before=g.writes.size();led.profile(2).speed=255;b.state(game,led,lamp);led.profile(2).speed=42;led.profile(2).intensity=219;b.state(game,led,lamp);finish();ok((b.lastProfiles[4][4]&255)==42&&(b.lastProfiles[4][16]&255)==219);
  b.close();System.out.println("PASS WLED BLE lanes: 11 acknowledged profile pairs, deduplication, speed-only commit, palette-only update and edits in flight");
 }
}
