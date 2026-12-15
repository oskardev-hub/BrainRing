import com.quizbuzzer.kolyademo.ArtNetSettings;
public class ArtNetSettingsTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 static void checksum(byte[] p){p[19]=0;for(int i=0;i<19;i++)p[19]^=p[i];}
 public static void main(String[] args){
  byte[] p=ArtNetSettings.global(true,"192.168.1.50",64,300); check(p[0]==0x64&&p[3]==1&&(p[4]&255)==192&&p[8]==64&&p[10]==44&&p[11]==1);
  int sum=0;for(byte b:p)sum^=b&255;check(sum==0);
  for(String ip:new String[]{"","x.x.x.x","192.168.0.256","0.0.0.0","224.0.0.1","1.2.3.4.5","1..2.3"}){boolean rejected=false;try{ArtNetSettings.ip(ip);}catch(IllegalArgumentException ex){rejected=true;}check(rejected);}
  for(String valid:new String[]{"192.168.0.58","192.168.0.100","192.168.1.58","10.0.0.58"}) {
   int[] octets=ArtNetSettings.ip(valid);byte[] cmd=ArtNetSettings.global(true,valid,64,100,165);
   for(int i=0;i<4;i++)check((cmd[4+i]&255)==octets[i]);
  }
  p=ArtNetSettings.mapping(15,512,255,1);check((p[3]&255)==15&&p[4]==0&&p[5]==2&&(p[6]&255)==255&&p[7]==1);
  ArtNetSettings s=new ArtNetSettings();p=new byte[20];p[0]=0x65;p[1]=4;p[2]=15;p[3]=0;p[4]=2;p[5]=73;p[6]=1;checksum(p);check(s.read(p)&&s.channel[15]==512&&s.value[15]==73&&s.hold[15]==1&&s.loaded==32768);
  p[3]=1;checksum(p);check(!s.read(p)&&s.channel[15]==512);
  p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)255;p[3]=1;p[4]=(byte)192;p[5]=(byte)168;p[6]=1;p[7]=50;p[8]=64;p[10]=44;p[11]=1;p[12]=1;p[13]=(byte)192;p[14]=(byte)168;p[15]=1;p[16]=80;checksum(p);check(s.read(p)&&s.enabled&&s.online&&s.target.equals("192.168.1.50")&&s.localIp.equals("192.168.1.80")&&s.pulse==300);
  p[19]^=1;check(!s.read(p));
  for(int fixtures:new int[]{1,10,12,20,165})for(int pulse:new int[]{50,100,500,5000}) {
   p=ArtNetSettings.global(true,"192.168.1.50",64,pulse,fixtures);
   check((p[13]&255)==fixtures&&(p[14]&255)==0xa5&&((p[10]&255)|((p[11]&255)<<8))==pulse);
   sum=0;for(byte b:p)sum^=b&255;check(sum==0);
  }
  for(int invalid:new int[]{0,166}){boolean rejected=false;try{ArtNetSettings.global(true,"192.168.1.50",64,100,invalid);}catch(IllegalArgumentException ex){rejected=true;}check(rejected);}
  p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)254;p[3]=(byte)165;p[4]=(byte)0xa5;p[5]=1;checksum(p);
  check(s.read(p)&&s.rgbRead&&s.fixtures==165);p[3]=(byte)166;checksum(p);check(!s.read(p)&&s.fixtures==165);
  System.out.println("PASS Android Art-Net: IPv4/bounds validation, BLE packets and controller readback");
 }
}
