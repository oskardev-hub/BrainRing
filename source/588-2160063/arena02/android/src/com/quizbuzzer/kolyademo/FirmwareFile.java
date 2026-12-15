package com.quizbuzzer.kolyademo;
import java.util.Arrays;
import java.security.MessageDigest;
/** Bounded offline validation before entering maintenance or erasing any partition. */
final class FirmwareFile {
 final byte[] header,lamp,button;
 final boolean bundle;
 final boolean hasLampBootId;
 boolean supportsLampBootId(){return hasLampBootId;}
 boolean matchesLampBootId(byte[] status){
  // IDF 4.4 app descriptor follows the 24-byte image and 8-byte segment headers.
  // app_elf_sha256 begins at byte 144 of that descriptor.
  return supportsLampBootId()&&status!=null&&status.length==20&&
      (status[0]&255)==0xb9&&status[1]==1&&
      MessageDigest.isEqual(Arrays.copyOfRange(lamp,176,192),Arrays.copyOfRange(status,2,18));
 }
 static byte[] digest(byte[] b)throws Exception{return MessageDigest.getInstance("SHA-256").digest(b);}
 static int word(byte[]b,int at){return (b[at]&255)|((b[at+1]&255)<<8)|((b[at+2]&255)<<16)|((b[at+3]&255)<<24);}
 static void word(byte[]b,int at,int v){for(int i=0;i<4;i++)b[at+i]=(byte)(v>>>(8*i));}
 static boolean has(byte[]b,String text){
  byte[]n=text.getBytes(java.nio.charset.StandardCharsets.US_ASCII);outer:for(int i=0;i+n.length<=b.length;i++){for(int j=0;j<n.length;j++)if(b[i+j]!=n[j])continue outer;return true;}return false;
 }
 static void image(byte[]b,boolean lamp)throws Exception{
  if(b.length<65536||b.length>(lamp?0x1b0000:0x140000)||b[0]!=(byte)0xe9||b[12]!=9||b[13]!=0||word(b,32)!=0xabcd5432)throw new Exception("Потрібен APP BIN для ESP32-S3. FULL 0x0 і завантажувач не підходять");
  String role=lamp?"LAMP":"BUTTON",other=lamp?"BUTTON":"LAMP";
  if(!has(b,"BRAINRING_ROLE_"+role+"_S3_V1")||!has(b,"BR_FIRMWARE_ROLE_V2:"+role)||has(b,"BR_FIRMWARE_ROLE_V2:"+other))throw new Exception("Ця прошивка призначена для іншого пристрою");
 }
 FirmwareFile(byte[] data,int kind)throws Exception{
  if(data.length>=160&&Arrays.equals(Arrays.copyOf(data,8),"BRUPD001".getBytes("US-ASCII"))){
   if(kind!=3)throw new Exception("Для .brupd виберіть «Увесь комплект»");
   bundle=true;header=Arrays.copyOf(data,160);int l=word(header,12),b=word(header,16);
   if(word(header,8)!=160||word(header,88)!=9||word(header,92)!=1||l<65536||l>0x1b0000||b<65536||b>0x140000||data.length!=160L+l+b||!Arrays.equals(digest(Arrays.copyOf(header,128)),Arrays.copyOfRange(header,128,160)))throw new Exception("Пошкоджений або несумісний .brupd");
   button=Arrays.copyOfRange(data,160,160+b);lamp=Arrays.copyOfRange(data,160+b,data.length);
   image(lamp,true);image(button,false);
   if(!Arrays.equals(digest(lamp),Arrays.copyOfRange(header,24,56))||!Arrays.equals(digest(button),Arrays.copyOfRange(header,56,88)))throw new Exception("Контрольна сума прошивки не збігається");
  }else{
   if(kind!=1&&kind!=2)throw new Exception("Виберіть .brupd для комплекту або окремий пристрій для BIN");
   bundle=false;image(data,kind==1);lamp=kind==1?data:null;button=kind==2?data:null;
   header=new byte[160];System.arraycopy("BRUPD001".getBytes("US-ASCII"),0,header,0,8);word(header,8,160);word(header,88,9);word(header,92,1);
   word(header,kind==1?12:16,data.length);System.arraycopy(digest(data),0,header,kind==1?24:56,32);System.arraycopy(digest(Arrays.copyOf(header,128)),0,header,128,32);
  }
  hasLampBootId=lamp!=null&&has(lamp,"BR_LAMP_BOOT_ID_V1");
 }
}
