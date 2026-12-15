package com.quizbuzzer.kolyademo;
import java.nio.charset.StandardCharsets;
public class LanCheck {
 static int fail=0;
 static void t(boolean want,boolean aud,String m,String p,String ct,String body){
  boolean got=ArenaOperatorLan.originalAllowed(aud,m,p,ct,body.getBytes(StandardCharsets.UTF_8));
  if(got!=want){fail++;System.out.println("FAIL "+want+" "+m+" "+p);}
 }
 static void w(String want,java.io.IOException e){String got=ArenaOperatorLan.why(e);if(!want.equals(got)){fail++;System.out.println("FAIL reason "+want+" got "+got);}}
 static void s(boolean want,boolean got){if(want!=got){fail++;System.out.println("FAIL subnet case "+want);}}
 public static void main(String[] a){
  String O="/arena/og/api/",J="application/json";
  t(true,false,"POST",O+"tx?rev=12&tx=4294967295","" +J,"{}");
  t(true,false,"POST",O+"tx?rev=12&tx=7&score=1&d1=600&d3=-400",J,"{}");
  t(true,false,"POST",O+"tx?rev=12&tx=7&op=question&q=123456789&blocked=255",J,"{}");
  t(true,false,"POST",O+"tx?rev=12&tx=7&op=stop&qid=55",J,"{}");
  t(true,false,"POST",O+"tx?rev=12&tx=7&op=stop",J,"{}");
  t(true,false,"POST",O+"tx?rev=12&tx=7&op=again&t=3&qid=55",J,"{}");
  t(false,true,"POST",O+"tx?rev=12&tx=7",J,"{}");               // hall can't write
  t(false,false,"POST",O+"tx?rev=12&tx=7&op=reset",J,"{}");       // unknown op
  t(false,false,"POST",O+"tx?rev=12&tx=7&op=again&t=9",J,"{}");
  t(false,false,"POST",O+"tx?rev=12&tx=7",J,"x".repeat(12289));
  t(false,false,"POST",O+"tx?rev=12&tx=7","text/plain","{}");
  t(true,true,"GET",O+"public?s=4&m=0&e=0",null,"");
  t(true,true,"GET",O+"public?s=4&m=12&e=3",null,"");
  t(false,true,"GET",O+"public?s=4&m=0&e=4",null,"");
  t(false,true,"GET",O+"state",null,"");
  t(true,false,"GET",O+"state",null,"");
  t(true,false,"POST",O+"doc?rev=3&score=1&d2=100",J,"{}");
  // Wi-Fi route: the lamp must be inside the phone's Wi-Fi prefix.
  byte[] lamp={(byte)192,(byte)168,0,5},phone={(byte)192,(byte)168,0,23},other={(byte)192,(byte)168,1,5},ten={10,0,0,7};
  s(true,ArenaOperatorLan.sameSubnet(lamp,phone,24));
  s(false,ArenaOperatorLan.sameSubnet(other,phone,24));
  s(true,ArenaOperatorLan.sameSubnet(other,phone,16));
  s(false,ArenaOperatorLan.sameSubnet(ten,phone,8));
  s(false,ArenaOperatorLan.sameSubnet(lamp,new byte[16],64));    // IPv6 link
  s(false,ArenaOperatorLan.sameSubnet(lamp,phone,0));             // no default-route match
  s(true,ArenaOperatorLan.sameSubnet(lamp,lamp,32));
  try{ArenaOperatorLan.socket("8.8.8.8").close();fail++;System.out.println("FAIL public address accepted");}catch(java.io.IOException expected){}
  // Reasons shown on the console when the lamp is unreachable.
  w("timeout",new java.net.SocketTimeoutException("connect timed out"));
  w("unreachable",new java.net.NoRouteToHostException("No route to host"));
  w("unreachable",new java.net.ConnectException("failed to connect: ENETUNREACH (Network is unreachable)"));
  w("refused",new java.net.ConnectException("failed to connect: ECONNREFUSED (Connection refused)"));
  w("reset",new java.io.EOFException());
  w("reset",new java.net.SocketException("Connection reset"));
  w("io",new java.io.IOException("invalid status"));
  System.out.println(fail==0?"PASS lan allowlist":"FAILURES "+fail); System.exit(fail==0?0:1);
 }
}
