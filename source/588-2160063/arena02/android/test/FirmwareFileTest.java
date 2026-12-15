package com.quizbuzzer.kolyademo;
import java.util.*;
public final class FirmwareFileTest {
 static int checks;static void check(boolean x)throws Exception{checks++;if(!x)throw new Exception("check "+checks);}
 interface Attempt{void run()throws Exception;}static void bad(Attempt f)throws Exception{checks++;try{f.run();throw new AssertionError("accepted invalid file "+checks);}catch(AssertionError e){throw e;}catch(Exception expected){}}
 static byte[]image(boolean lamp)throws Exception{byte[]b=new byte[66017];b[0]=(byte)0xe9;b[12]=9;FirmwareFile.word(b,32,0xabcd5432);byte[]role=((lamp?"BRAINRING_ROLE_LAMP_S3_V1 BR_FIRMWARE_ROLE_V2:LAMP":"BRAINRING_ROLE_BUTTON_S3_V1 BR_FIRMWARE_ROLE_V2:BUTTON")).getBytes("US-ASCII");System.arraycopy(role,0,b,1030,role.length);return b;}
 static byte[] bundle(byte[]lamp,byte[]button)throws Exception{byte[]b=new byte[160+lamp.length+button.length];System.arraycopy("BRUPD001".getBytes("US-ASCII"),0,b,0,8);FirmwareFile.word(b,8,160);FirmwareFile.word(b,12,lamp.length);FirmwareFile.word(b,16,button.length);FirmwareFile.word(b,88,9);FirmwareFile.word(b,92,1);System.arraycopy(FirmwareFile.digest(lamp),0,b,24,32);System.arraycopy(FirmwareFile.digest(button),0,b,56,32);System.arraycopy(FirmwareFile.digest(Arrays.copyOf(b,128)),0,b,128,32);System.arraycopy(button,0,b,160,button.length);System.arraycopy(lamp,0,b,160+button.length,lamp.length);return b;}
 public static void main(String[]args)throws Exception{
  final byte[]l=image(true),b=image(false),all=bundle(l,b);FirmwareFile f=new FirmwareFile(l,1);check(!f.bundle&&f.lamp==l&&f.button==null);check(Arrays.equals(FirmwareFile.digest(l),Arrays.copyOfRange(f.header,24,56)));check(new FirmwareFile(b,2).button==b);f=new FirmwareFile(all,3);check(f.bundle&&Arrays.equals(f.lamp,l)&&Arrays.equals(f.button,b));
  bad(()->new FirmwareFile(l,2));bad(()->new FirmwareFile(b,1));bad(()->new FirmwareFile(all,1));bad(()->new FirmwareFile(l,3));bad(()->new FirmwareFile(new byte[1],1));bad(()->new FirmwareFile(Arrays.copyOf(l,65535),1));
  byte[]full=new byte[l.length+65536];System.arraycopy(l,0,full,65536,l.length);full[0]=(byte)0xe9;full[12]=9;bad(()->new FirmwareFile(full,1));
  final byte[]badHash=all.clone();badHash[900]^=1;bad(()->new FirmwareFile(badHash,3));final byte[]badHead=all.clone();badHead[128]^=1;bad(()->new FirmwareFile(badHead,3));bad(()->new FirmwareFile(Arrays.copyOf(all,all.length-1),3));
  final byte[]large=all.clone();FirmwareFile.word(large,12,0x7fffffff);bad(()->new FirmwareFile(large,3));final byte[]chip=l.clone();chip[12]=0;bad(()->new FirmwareFile(chip,1));final byte[]other=l.clone();System.arraycopy("BR_FIRMWARE_ROLE_V2:BUTTON".getBytes("US-ASCII"),0,other,2000,26);bad(()->new FirmwareFile(other,1));
  check(!new FirmwareFile(l,1).supportsLampBootId());
  byte[] marked=l.clone();
  byte[] marker="BR_LAMP_BOOT_ID_V1".getBytes("US-ASCII");
  System.arraycopy(marker,0,marked,3000,marker.length);
  for(int i=0;i<32;i++) marked[176+i]=(byte)(i+17);
  byte[] identity=new byte[20];identity[0]=(byte)0xb9;identity[1]=1;
  System.arraycopy(marked,176,identity,2,16);
  FirmwareFile current=new FirmwareFile(marked,1);
  check(current.supportsLampBootId()&&current.matchesLampBootId(identity));
  check(!current.matchesLampBootId(null)&&!current.matchesLampBootId(new byte[20]));
  identity[9]^=1;check(!current.matchesLampBootId(identity));
  for(String path:args){
   byte[] real=java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path));
   FirmwareFile file=new FirmwareFile(real,path.endsWith(".brupd")?3:path.contains("Button")?2:1);
   checks++;
   if(file.lamp!=null){
    System.arraycopy(file.lamp,176,identity,2,16);
    check(file.supportsLampBootId()&&file.matchesLampBootId(identity));
    identity[9]^=1;check(!file.matchesLampBootId(identity));
   }
  }
  System.out.println("PASS "+checks+" actual firmware-file validations (APP roles/S3/FULL, SHA256 bundle/header, truncation/bounds, boot identity)");
 }
}
