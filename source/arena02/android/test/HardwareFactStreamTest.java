package com.quizbuzzer.kolyademo;
import java.nio.file.*;
import java.util.*;
public final class HardwareFactStreamTest {
 static void check(boolean v){if(!v)throw new AssertionError();}
 static class Disk implements HardwareFactStream.Store{
  long cursor;boolean failAfter;Map<Long,byte[]> rows=new HashMap<>();
  public boolean append(long previous,long seq,byte[] data){
   check(previous==cursor&&seq==cursor+1&&!rows.containsKey(seq));
   rows.put(seq,data.clone());cursor=seq;return !failAfter;
  }
  public byte[] committed(long seq){return rows.get(seq);}
 }
 static HardwareFactStream open(Disk d){return new HardwareFactStream(0xf123456789abcdefL,0xfedcba9876543210L,0x80000000L,d.cursor,d);}
 public static void main(String[] args)throws Exception{
  List<String> lines=Files.readAllLines(Paths.get(args[0]));check(lines.size()==5);
  byte[][] frames=new byte[5][];
  int[] expectedTypes={7,2,7,1,3};
  for(int i=0;i<5;i++){
   String s=lines.get(i);frames[i]=new byte[s.length()/2];for(int j=0;j<frames[i].length;j++)frames[i][j]=(byte)Integer.parseInt(s.substring(j*2,j*2+2),16);
   check((frames[i][ManagedRegistry.HARDWARE_FACT_TYPE_OFFSET]&255)==expectedTypes[i]);
  }
  Disk d=new Disk();HardwareFactStream c=open(d);
  check(c.accept(frames[2])==HardwareFactStream.Result.BUFFERED&&c.cursor()==0);
  check(c.accept(frames[0])==HardwareFactStream.Result.SAVED&&c.cursor()==1);
  check(c.accept(frames[0])==HardwareFactStream.Result.DUPLICATE&&d.rows.size()==1);
  check(c.accept(frames[1])==HardwareFactStream.Result.SAVED&&c.cursor()==3&&d.rows.size()==3);
  check(c.accept(frames[4])==HardwareFactStream.Result.BUFFERED&&c.cursor()==3);
  d.failAfter=true;check(c.accept(frames[3])==HardwareFactStream.Result.STORAGE_FAULT&&c.cursor()==3&&d.cursor==4);
  check(c.accept(frames[4])==HardwareFactStream.Result.STORAGE_FAULT);
  d.failAfter=false;c=open(d);check(c.accept(frames[3])==HardwareFactStream.Result.DUPLICATE);
  check(c.accept(frames[4])==HardwareFactStream.Result.SAVED&&c.cursor()==5&&d.rows.size()==5);
  byte[] bad=frames[4].clone();bad[ManagedRegistry.HARDWARE_FACT_BOOT_OFFSET]^=1;
  check(c.accept(bad)==HardwareFactStream.Result.INVALID);ManagedWire.seal(bad);
  check(c.accept(bad)==HardwareFactStream.Result.WRONG_SCOPE);
  bad=frames[4].clone();bad[ManagedRegistry.HARDWARE_FACT_AUX_OFFSET]^=1;ManagedWire.seal(bad);
  check(c.accept(bad)==HardwareFactStream.Result.CONFLICT&&c.fault());
  c=open(d);bad=frames[4].clone();ManagedWire.put(bad,ManagedRegistry.HARDWARE_FACT_EVENT_SEQ_OFFSET,70,4);ManagedWire.put(bad,ManagedRegistry.HARDWARE_FACT_STATE_REVISION_OFFSET,70,4);ManagedWire.seal(bad);
  check(c.accept(bad)==HardwareFactStream.Result.GAP&&c.cursor()==5);
  System.out.println("PASS C++ -> Java actual facts: out-of-order, durable prefix, duplicates, ambiguous commit/restart, scope mismatch and gap");
 }
}
