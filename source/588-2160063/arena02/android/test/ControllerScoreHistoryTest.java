package com.quizbuzzer.kolyademo;
public final class ControllerScoreHistoryTest {
 private static void require(boolean v,String m){if(!v)throw new AssertionError(m);}
 private static byte[] decode(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);return b;}
 private static void checksum(byte[] b){int x=0;for(int i=0;i<b.length-1;i++)x^=b[i]&255;b[b.length-1]=(byte)x;}
 public static void main(String[] args){
  int[] board=MiniPacket.snapshot(decode(args[0].substring(0,40)),true);
  byte[] wire=decode(args[0].substring(40));
  ControllerScoreHistory h=ControllerScoreHistory.decode(wire);
  require(h!=null&&h.current(board)&&h.canUndo(board),"current durable snapshot");
  require(h.entries.size()==1&&h.entries.get(0).team==1&&h.entries.get(0).delta==5&&h.entries.get(0).question==9,"firmware record");
  require(h.json().contains("\"delta\":5"),"export");
  int[] stale=board.clone();stale[17]++;require(!h.canUndo(stale),"stale revision");
  stale=board.clone();stale[0]=3;require(!h.canUndo(stale),"active answer");
  byte[] bad=wire.clone();bad[13]^=1;require(ControllerScoreHistory.decode(bad)==null,"bad checksum");
  bad=wire.clone();bad[3]=1;checksum(bad);ControllerScoreHistory pending=ControllerScoreHistory.decode(bad);
  require(pending!=null&&!pending.canUndo(board),"uncommitted");
  bad=wire.clone();bad[3]=0;checksum(bad);require(ControllerScoreHistory.decode(bad)==null,"unavailable");
  byte[] command=MiniPacket.command(7,255,board,true);command[17]=42;MiniPacket.checksum(command);
  for(byte v:command)System.out.printf("%02x",v&255);System.out.println();
 }
}
