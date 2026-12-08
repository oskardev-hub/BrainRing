package com.quizbuzzer.kolyademo;
import java.io.*;
import java.nio.charset.StandardCharsets;

public class ArenaOperatorLanTest {
 private static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
 private static ArenaOperatorLan.Reply parse(String response)throws IOException{
  return ArenaOperatorLan.parse(new ByteArrayInputStream(response.getBytes(StandardCharsets.US_ASCII)));
 }
 private static void rejects(String response)throws Exception{
  try{parse(response);throw new AssertionError("accepted invalid response");}catch(IOException expected){}
 }
 public static void main(String[] args)throws Exception{
  for(String addr:new String[]{"10.0.1.42","172.16.0.1","172.31.255.1","192.168.1.42","169.254.0.5"})check(ArenaOperatorLan.privateAddress(addr),addr);
  for(String addr:new String[]{"8.8.8.8","127.0.0.1","172.32.0.1","192.168.001.1","192.168.1.256","192.168.1.42\n","brainring.local","192.168.1.42:80"})check(!ArenaOperatorLan.privateAddress(addr),addr);
  byte[] p=new byte[20]; p[3]=3;p[6]=(byte)192;p[7]=(byte)168;p[8]=1;p[9]=42;p[14]=(byte)0xa7;p[15]=1;p[16]=(byte)0xc1;p[17]=(byte)210;p[18]=4;
  check("192.168.1.42".equals(ArenaOperatorLan.addressFromStatus(p)),"fresh verified status");
  p[16]=0;check(ArenaOperatorLan.addressFromStatus(p).isEmpty(),"legacy lamp");
  String a=ArenaOperatorLan.API,t="0123456789abcdef0123456789abcdef";
  check(ArenaOperatorLan.allowed(true,"GET",a+"public","",""),"public");
  check(ArenaOperatorLan.allowed(false,"GET",a+"state",t,""),"authenticated state");
  check(ArenaOperatorLan.allowed(false,"POST",a+"pair","","code=1234"),"pair");
  check(ArenaOperatorLan.allowed(false,"POST",a+"cmd",t,"cid=a&op=correct&n=1"),"operator cmd");
  check(ArenaOperatorLan.allowed(false,"POST",a+"logout",t,""),"operator logout");
  check(!ArenaOperatorLan.allowed(true,"GET",a+"state",t,""),"no private state");
  check(!ArenaOperatorLan.allowed(true,"POST",a+"cmd",t,"op=correct"),"readonly projection");
  check(!ArenaOperatorLan.allowed(false,"POST",a+"cmd",t,"what\r\nfoo"),"no raw newlines");
  check(!ArenaOperatorLan.allowed(false,"POST",a+"cmd",t+"\r\n",""),"no malformed token");
  check(!ArenaOperatorLan.allowed(false,"GET",a+"../state","",""),"no relative path");
  ArenaOperatorLan.Reply r=parse("HTTP/1.1 200 OK\r\nContent-Length: 2\r\n\r\n{}");
  check(r.status==200&&new String(r.body,StandardCharsets.US_ASCII).equals("{}"),"fixed length");
  r=parse("HTTP/1.1 401 Unauthorized\r\nTransfer-Encoding: chunked\r\n\r\n1\r\n{\r\n1\r\n}\r\n0\r\n\r\n");
  check(r.status==401&&r.body.length==2,"chunked/error status");
  rejects("HTTP/1.1 200 OK\r\nContent-Length: 999999999\r\n\r\n");
  rejects("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\nffff\r\n");
  rejects("HTTP/1.1 200 OK\r\nContent-Length: 4\r\n\r\n{}");
  System.out.println("PASS modern Arena LAN adapter: Wi-Fi discovery, private IPv4, current protocol, read-only stage, bounded HTTP parser");
 }
}
