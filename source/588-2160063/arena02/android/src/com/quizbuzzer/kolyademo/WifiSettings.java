package com.quizbuzzer.kolyademo;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
public final class WifiSettings {
 public static byte[] packet(int op,int index,int part){byte[]p=new byte[20];p[0]=0x66;p[1]=4;p[2]=(byte)op;p[3]=(byte)index;p[4]=(byte)part;MiniPacket.checksum(p);return p;}
 public static boolean response(byte[]p){if(p==null||p.length!=20||(p[0]&255)!=0x67||p[1]!=4)return false;int sum=0;for(byte b:p)sum^=b&255;return sum==0&&(p[2]&255)<=4;}
 public static byte[][] save(String ssid,String password,boolean enabled){
  byte[]s=ssid.getBytes(StandardCharsets.UTF_8),k=password.getBytes(StandardCharsets.UTF_8);
  if(s.length<1||s.length>32||ssid.indexOf('\0')>=0)throw new IllegalArgumentException("Введіть назву мережі (до 32 байтів)");
  if(k.length>64||(k.length>0&&k.length<8)||password.indexOf('\0')>=0||(k.length==64&&!password.matches("[0-9a-fA-F]{64}")))throw new IllegalArgumentException("Пароль Wi-Fi має містити 8–63 символи (або 64 шістнадцяткові цифри)");
  ArrayList<byte[]>out=new ArrayList<byte[]>();byte[]p=packet(1,enabled?1:0,s.length);p[5]=(byte)k.length;MiniPacket.checksum(p);out.add(p);
  byte[]data=new byte[s.length+k.length];System.arraycopy(s,0,data,0,s.length);System.arraycopy(k,0,data,s.length,k.length);
  for(int off=0;off<data.length;off+=12){int n=Math.min(12,data.length-off);p=packet(2,off,n);System.arraycopy(data,off,p,5,n);MiniPacket.checksum(p);out.add(p);}
  out.add(packet(3,0,0));out.add(packet(0,0,0));for(int i=0;i<3;i++)out.add(packet(7,i,0));
  java.util.Arrays.fill(data,(byte)0);java.util.Arrays.fill(k,(byte)0);
  return out.toArray(new byte[out.size()][]);
 }
}
