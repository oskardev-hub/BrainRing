package com.quizbuzzer.kolyademo;
import android.bluetooth.BluetoothDevice;
import java.util.List;
public final class OperationLifecycleTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
  OperationEpoch e=new OperationEpoch();long old=e.capture();
  for(int i=0;i<10000;i++){long active=e.renew();check(e.current(active));check(!e.current(old));old=active;}
  e.renew();check(!e.current(old));
  int[] count={0};TransportEvents events=new TransportEvents(new MiniBle.Listener(){
   public void status(String s){count[0]++;}public void snapshot(int[] v){count[0]++;}public void settings(byte[] v){count[0]++;}public void devices(List<BluetoothDevice> v){count[0]++;}public void hardware(int team,boolean down,int token,int action){count[0]++;}
  });
  emit(events);check(count[0]==5);events.detach();events.detach();emit(events);check(count[0]==5);
  System.out.println("PASS 10000 operation retirements and all five detached UI callback types");
 }
 static void emit(TransportEvents e){e.status("test");e.snapshot(new int[17]);e.settings(new byte[20]);e.devices(java.util.Collections.emptyList());e.hardware(0,true,1,0);}
}
