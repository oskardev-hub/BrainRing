package com.quizbuzzer.kolyademo;
import java.nio.charset.StandardCharsets;
public class LanCheck {
 static int fail=0;
 static void t(boolean want,boolean aud,String m,String p,String ct,String body){
  boolean got=ArenaOperatorLan.originalAllowed(aud,m,p,ct,body.getBytes(StandardCharsets.UTF_8));
  if(got!=want){fail++;System.out.println("FAIL "+want+" "+m+" "+p);}
 }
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
  System.out.println(fail==0?"PASS lan allowlist":"FAILURES "+fail); System.exit(fail==0?0:1);
 }
}
