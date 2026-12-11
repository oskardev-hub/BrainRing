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
  String scenario=ArenaOperatorLan.SCENARIOS;
  byte[] chunk=new byte[8192];
  String upload="0123456789abcdef01234567";
  check(ArenaOperatorLan.scenarioAllowed(false,"PUT",scenario+"scenario?id=cup&upload="+upload+"&offset=8000&final=1&base=4",t,"application/octet-stream",chunk),"bounded binary scenario chunk");
  check(ArenaOperatorLan.scenarioAllowed(false,"POST",scenario+"scenario?upload="+upload+"&cancel=1",t,"application/json",new byte[0]),"cancel only this upload");
  check(!ArenaOperatorLan.scenarioAllowed(false,"POST",scenario+"scenario?cancel=1",t,"application/json",new byte[0]),"no unscoped cancellation");
  check(!ArenaOperatorLan.scenarioAllowed(false,"POST",scenario+"scenario?upload="+upload+"&cancel=1",t,"application/json",new byte[1]),"no cancellation body");
  check(!ArenaOperatorLan.scenarioAllowed(true,"POST",scenario+"scenario?upload="+upload+"&cancel=1",t,"application/json",new byte[0]),"public cannot cancel upload");
  check(!ArenaOperatorLan.scenarioAllowed(false,"PUT",scenario+"scenario?id=cup",t,"application/octet-stream",new byte[8193]),"oversize scenario chunk rejected");
  check(ArenaOperatorLan.scenarioAllowed(true,"GET",scenario+"public?rev=-1","","",new byte[0]),"scenario public projection");
  check(!ArenaOperatorLan.scenarioAllowed(true,"GET",scenario+"question?q=3",t,"",new byte[0]),"audience cannot read answers");
  check(!ArenaOperatorLan.scenarioAllowed(true,"PUT",scenario+"scenario?id=cup",t,"application/octet-stream",chunk),"audience cannot edit");
  check(!ArenaOperatorLan.scenarioAllowed(false,"GET",scenario+"../state",t,"",new byte[0]),"no scenario path traversal");
  check(!ArenaOperatorLan.scenarioAllowed(false,"POST",scenario+"cmd",t,"application/json\r\nHost:example.com",new byte[0]),"no content type injection");
  r=parse("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nX-Total: 96000\r\nContent-Type: application/x-ndjson\r\n\r\n{}");
  check("96000".equals(r.headers.get("x-total")),"chunk total preserved");
  r=parse("HTTP/1.1 204 No Content\r\nSet-Cookie: br_web_http=; Path=/arena\r\n\r\n");
  check("".equals(r.cookie),"logout cookie clearing preserved on empty response");
  String og=ArenaOperatorLan.ORIGINAL;
  byte[] empty=new byte[0], command="op=enter".getBytes(StandardCharsets.US_ASCII);
  check(ArenaOperatorLan.originalAllowed(true,"GET",og+"public","",empty),"Original Show hall can read public state");
  check(!ArenaOperatorLan.originalAllowed(true,"GET",og+"state","",empty),"Original Show hall cannot read private state");
  check(ArenaOperatorLan.originalAllowed(false,"GET",og+"state","",empty),"Original Show operator can read state");
  check(ArenaOperatorLan.originalAllowed(false,"POST",og+"cmd","application/x-www-form-urlencoded",command),"Original Show command");
  check(!ArenaOperatorLan.originalAllowed(true,"POST",og+"cmd","application/x-www-form-urlencoded",command),"Original Show hall cannot command lamp");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",og+"cmd","application/x-www-form-urlencoded",new byte[3073]),"Original Show command bound");
  check(ArenaOperatorLan.originalAllowed(false,"POST",og+"doc?rev=4294967295","application/json",new byte[12288]),"Original Show document exact bound");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",og+"doc?rev=0","application/json",new byte[12289]),"Original Show document length bound");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",og+"doc?rev=0&evil=1","application/json",new byte[1]),"No unexpected query parameters");
  check(ArenaOperatorLan.originalAllowed(false,"POST",og+"doc?rev=33&score=1&d1=100&d8=-50","application/json",new byte[1]),"Original Show scored document");
  check(!ArenaOperatorLan.originalAllowed(true,"POST",og+"doc?rev=33&score=1&d1=100","application/json",new byte[1]),"Original Show hall cannot score");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",og+"doc?rev=33&score=1&d1=100&anything=1","application/json",new byte[1]),"Original Show scoring query remains scoped");
  check(!ArenaOperatorLan.originalAllowed(true,"POST",og+"doc?rev=0","application/json",new byte[1]),"Original Show hall cannot write a document");
  check(!ArenaOperatorLan.originalAllowed(false,"POST",og+"cmd","application/x-www-form-urlencoded","op=enter\r\n".getBytes(StandardCharsets.US_ASCII)),"Original Show command rejects raw line breaks");
  check(!ArenaOperatorLan.originalAllowed(false,"GET",og+"../state","",empty),"Original Show path traversal blocked");
  System.out.println("PASS modern Arena LAN adapter: Wi-Fi discovery, private IPv4, current protocol, read-only stage, bounded HTTP parser");
 }
}
