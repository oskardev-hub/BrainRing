package com.quizbuzzer.kolyademo;
import java.util.Arrays;
import java.security.MessageDigest;
public final class SignedFirmwareFileTest {
 static void word(byte[]b,int at,int n){for(int i=0;i<4;i++)b[at+i]=(byte)(n>>(i*8));}
 static byte[] image(String role)throws Exception{byte[]b=new byte[65536];b[0]=(byte)0xe9;b[12]=9;word(b,32,0xabcd5432);byte[]marker=("BRAINRING_ROLE_"+role+"_S3_V1").getBytes("US-ASCII");System.arraycopy(marker,0,b,1000,marker.length);return b;}
 static byte[] bundle()throws Exception{byte[]a=image("LAMP"),b=image("BUTTON"),out=new byte[266+a.length+b.length];System.arraycopy("BRREL002".getBytes("US-ASCII"),0,out,0,8);out[8]=2;out[10]=9;word(out,12,2160001);word(out,16,3);word(out,36,a.length);word(out,40,b.length);word(out,172,0x53330401);out[192]=8;System.arraycopy(MessageDigest.getInstance("SHA-256").digest(a),0,out,44,32);System.arraycopy(MessageDigest.getInstance("SHA-256").digest(b),0,out,76,32);System.arraycopy(a,0,out,266,a.length);System.arraycopy(b,0,out,266+a.length,b.length);return out;}
 static void reject(byte[]b)throws Exception{try{new SignedFirmwareFile(b);throw new AssertionError("accepted malformed file");}catch(IllegalArgumentException expected){}}
 public static void main(String[]args)throws Exception{
  byte[]valid=bundle();SignedFirmwareFile file=new SignedFirmwareFile(valid);if(file.lamp.length!=65536||file.button.length!=65536)throw new AssertionError();
  byte[]bad=valid.clone();bad[266+500]^=1;reject(bad);reject(Arrays.copyOf(valid,valid.length-1));reject(image("LAMP"));bad=valid.clone();bad[16]=1;reject(bad);bad=valid.clone();bad[8]=3;reject(bad);bad=valid.clone();bad[172]^=1;reject(bad);bad=valid.clone();bad[265]=1;reject(bad);
  System.out.println("PASS signed package parser: exact two-image layout, SHA tamper, truncation, raw BIN rejection, approval flags, schema, hardware and signature padding (signature authenticity remains lamp-side)");
 }
}
