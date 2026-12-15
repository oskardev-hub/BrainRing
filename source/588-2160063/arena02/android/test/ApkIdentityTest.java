package com.quizbuzzer.kolyademo;
import java.io.IOException;
public final class ApkIdentityTest {
 static final String P="com.quizbuzzer.kolyademo.arena.bletest";
 static void reject(String pkg,long current,long actual,String name,String error)throws Exception{
  try{ApkIdentity.check(P,current,502,"0.2.16",pkg,actual,name);throw new AssertionError("accepted invalid APK");}catch(IOException e){if(!e.getMessage().contains(error))throw new AssertionError(e);}
 }
 public static void main(String[] args)throws Exception{
  ApkIdentity.check(P,499,502,"0.2.16",P,502,"0.2.16"); ApkIdentity.check(P,501,502,"0.2.16",P,502,"0.2.16");
  reject("other.package",499,502,"0.2.16","ідентифікатор");reject(P,499,501,"0.2.16","каталогом");reject(P,502,502,"0.2.16","не новіший");reject(P,503,502,"0.2.16","не новіший");reject(P,499,502,null,"Назва");reject(P,499,502,"0.2.17","Назва");reject(P,499,(1L<<32)+502,"0.2.16","каталогом");
  System.out.println("PASS 9 APK identity cases including 499/501 upgrade, mismatch and downgrade");
 }
}
