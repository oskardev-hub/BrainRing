import com.quizbuzzer.kolyademo.SoundPcm;
public final class SoundPcmTest {
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
  byte[] quiet=new byte[24000];for(int i=0;i<quiet.length;i++)quiet[i]=(byte)(120+(i%2==0?8:-8));
  byte[] pcm=SoundPcm.prepare(quiet,1000);check(pcm.length==8000);check((pcm[0]&255)==128&&(pcm[7999]&255)==128);
  int low=255,high=0;for(byte b:pcm){low=Math.min(low,b&255);high=Math.max(high,b&255);}check(low==28&&high==228);
  check(SoundPcm.prepare(quiet,3000).length==24000);check(SoundPcm.prepare(quiet,4000).length==24000);check(SoundPcm.prepare(quiet,0).length==800);
  byte[] silence=new byte[100];java.util.Arrays.fill(silence,(byte)98);for(byte b:SoundPcm.prepare(silence,1000))check((b&255)==128);
  System.out.println("PASS PCM: selected duration, DC removal, normalized level, fade endpoints, silence and limits");
 }
}
