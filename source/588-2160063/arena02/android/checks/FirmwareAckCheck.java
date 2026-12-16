package com.quizbuzzer.kolyademo;
/** A matched negative acknowledgement is a refusal over a healthy lane, not a broken link. */
public class FirmwareAckCheck {
 static int fail=0;
 static byte[] ack(int seq,int nonce,int error,boolean done){
  byte[] b=new byte[20];b[0]=(byte)0xb8;b[1]=1;b[2]=(byte)seq;b[3]=(byte)(seq>>8);b[4]=(byte)error;b[14]=(byte)(done?1:0);
  for(int i=0;i<4;i++)b[15+i]=(byte)(nonce>>(8*i));return b;
 }
 static void t(int want,byte[] b,int nonce,int seq,int op,String m){
  int got=FirmwareAck.classify(b,nonce,seq,op);
  if(got!=want){fail++;System.out.println("FAIL "+m+": want "+want+" got "+got);}
 }
 public static void main(String[] a){
  int n=0x5a17c0de;
  t(FirmwareAck.OK,ack(7,n,0,true),n,7,1,"accepted");
  t(FirmwareAck.OK,ack(7,n,11,true),n,7,1,"already applied (11)");
  t(FirmwareAck.REJECTED,ack(7,n,4,true),n,7,1,"matched refusal keeps GATT");
  t(FirmwareAck.OK,ack(7,n,4,true),n,7,20,"managed operation reports its own code");
  t(FirmwareAck.WAIT,ack(6,n,4,true),n,7,1,"older sequence: read again");
  t(FirmwareAck.WAIT,ack(7,n+1,4,true),n,7,1,"another lane's nonce: read again");
  t(FirmwareAck.WAIT,ack(7,n,0,false),n,7,1,"not done yet");
  t(FirmwareAck.MALFORMED,new byte[19],n,7,1,"short frame");
  t(FirmwareAck.MALFORMED,null,n,7,1,"no frame");
  byte[] bad=ack(7,n,0,true);bad[0]=0;t(FirmwareAck.MALFORMED,bad,n,7,1,"wrong magic");
  t(FirmwareAck.OK,ack(65535,n,0,true),n,65535,1,"sequence wrap");
  t(FirmwareAck.OK,ack(2,n,12,true),n,2,30,"reset busy is not a transport error");
  t(FirmwareAck.OK,ack(2,n,2,true),n,2,30,"old firmware reports unsupported reset");
  t(FirmwareAck.WAIT,ack(2,n+1,0,true),n,2,30,"reset requires current nonce");
  t(FirmwareAck.WAIT,ack(1,n,0,true),n,2,30,"HELLO cannot confirm reset");
  if(fail>0){System.out.println(fail+" failed");System.exit(1);}
  System.out.println("PASS firmware ack: 15 cases; a matched refusal is not a link failure");
 }
}
