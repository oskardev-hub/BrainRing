package com.quizbuzzer.kolyademo;

final class BrowserAccessFrame {
 static final int SUMMARY=255, RESULT=254, LIMIT=4;
 static final int APPROVE=1, DENY=2, REVOKE=3, REVOKE_ALL=4;
 static final int WAITING=1, APPROVED=2, DENIED=3, FULL=4, EXPIRED=5, STORAGE=6;
 final int index, value, comparison, action;
 final long id;
 final boolean tls;
 final String address;

 private BrowserAccessFrame(byte[] p){
  index=p[3]&255;value=p[4]&255;id=number(p,5);comparison=(p[9]&255)|((p[10]&255)<<8);
  tls=p[11]==1;action=p[16]&255;
  address=number(p,12)==0?"":(p[12]&255)+"."+(p[13]&255)+"."+(p[14]&255)+"."+(p[15]&255);
 }
 private static long number(byte[] p,int at){
  return (p[at]&255L)|((p[at+1]&255L)<<8)|((p[at+2]&255L)<<16)|((p[at+3]&255L)<<24);
 }
 static BrowserAccessFrame parse(byte[] p){
  if(!WifiSettings.response(p)||p[2]!=3)return null;
  int index=p[3]&255;
  if(index>=LIMIT&&index!=SUMMARY&&index!=RESULT)return null;
  BrowserAccessFrame result=new BrowserAccessFrame(p);
  if(index==SUMMARY&&(result.value>LIMIT||
      (result.id==0)!=(result.value==0)||
      (result.id!=0&&(result.comparison<1000||result.comparison>9999))))return null;
  return result;
 }
 static byte[] read(int index){return WifiSettings.packet(9,index,0);}
 static byte[] decision(int action,long id){
  byte[] p=WifiSettings.packet(10,action,0);
  for(int i=0;i<4;i++)p[5+i]=(byte)(id>>(8*i));
  MiniPacket.checksum(p);return p;
 }
}
