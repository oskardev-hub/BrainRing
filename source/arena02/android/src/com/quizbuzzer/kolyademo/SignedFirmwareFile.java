package com.quizbuzzer.kolyademo;
import java.security.MessageDigest;
import java.util.Arrays;
/** Public envelope + two exact APP images. Authenticity is checked by the lamp. */
final class SignedFirmwareFile {
 final byte[] envelope,lamp,button;
 SignedFirmwareFile(byte[] bytes)throws Exception{
  if(bytes==null||bytes.length<266||bytes.length>0x300000)throw new IllegalArgumentException("Потрібен підписаний пакет .brota");
  envelope=Arrays.copyOfRange(bytes,0,266);
  if(!new String(envelope,0,8,"US-ASCII").equals("BRREL002")||u16(envelope,8)!=2||u16(envelope,10)!=9||word(envelope,16)!=3||word(envelope,172)!=0x53330401)throw new IllegalArgumentException("Непідтримуваний пакет OTA");
  int a=word(envelope,36),b=word(envelope,40),signature=u16(envelope,192);
  if(a<65536||a>0x1b0000||b<65536||b>0x140000||bytes.length!=266+a+b||signature<8||signature>72)throw new IllegalArgumentException("Пакет неповний або пошкоджений");
  for(int i=176;i<192;i++)if(envelope[i]!=0)throw new IllegalArgumentException("Невідома версія пакета");
  for(int i=194+signature;i<266;i++)if(envelope[i]!=0)throw new IllegalArgumentException("Пошкоджений підпис");
  lamp=Arrays.copyOfRange(bytes,266,266+a);button=Arrays.copyOfRange(bytes,266+a,bytes.length);
  check(lamp,"LAMP",Arrays.copyOfRange(envelope,44,76));check(button,"BUTTON",Arrays.copyOfRange(envelope,76,108));
 }
 // Phone verification of server-supplied bytes; lamp independently verifies the same envelope.
 void verifyServerSignature()throws Exception{verifyEnvelope(envelope);}
 static void verifyEnvelope(byte[] envelope)throws Exception{
  if(envelope==null||envelope.length!=266||!new String(envelope,0,8,"US-ASCII").equals("BRREL002")||u16(envelope,8)!=2||u16(envelope,10)!=9||word(envelope,12)<=0||word(envelope,16)!=3||word(envelope,172)!=0x53330401||u16(envelope,192)<8||u16(envelope,192)>72)throw new SecurityException("Некоректний манифест");
  for(int i=176;i<192;i++)if(envelope[i]!=0)throw new SecurityException("Невідома версія");
  for(int i=194+u16(envelope,192);i<266;i++)if(envelope[i]!=0)throw new SecurityException("Некоректний підпис");
  String hex="3059301306072a8648ce3d020106082a8648ce3d03010703420004fa8239afad92923576602d3d6a96e81cddee85f1e476a009dbfdcfb6d0d554551e82b150c27506387bc2c0db1ae70240b61914eb79826ff667ccdd740fd84358";
  byte[] der=new byte[hex.length()/2];for(int i=0;i<der.length;i++)der[i]=(byte)Integer.parseInt(hex.substring(i*2,i*2+2),16);
  java.security.PublicKey key=java.security.KeyFactory.getInstance("EC").generatePublic(new java.security.spec.X509EncodedKeySpec(der));
  java.security.Signature signature=java.security.Signature.getInstance("SHA256withECDSA");signature.initVerify(key);signature.update(envelope,0,192);
  if(!signature.verify(Arrays.copyOfRange(envelope,194,194+u16(envelope,192))))throw new SecurityException("Підпис серверного пакета не підтверджено");
 }
 static int u16(byte[]b,int i){return (b[i]&255)|((b[i+1]&255)<<8);}
 static int word(byte[]b,int i){return u16(b,i)|(u16(b,i+2)<<16);}
 static void check(byte[]b,String role,byte[]hash)throws Exception{
  if((b[0]&255)!=0xe9||u16(b,12)!=9||word(b,32)!=0xabcd5432||!Arrays.equals(MessageDigest.getInstance("SHA-256").digest(b),hash))throw new IllegalArgumentException("Контрольна сума або тип APP не збігається");
  byte[] marker=("BRAINRING_ROLE_"+role+"_S3_V1").getBytes("US-ASCII");boolean found=false;
  for(int at=0;at+marker.length<=b.length&&!found;at++){int n=0;while(n<marker.length&&b[at+n]==marker[n])n++;found=n==marker.length;}
  if(!found)throw new IllegalArgumentException("APP призначений для іншого пристрою");
 }
}
