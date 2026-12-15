import com.quizbuzzer.kolyademo.*;
public class StripCountPacketTest {
 static void check(boolean value){if(!value)throw new AssertionError();}
 public static void main(String[] args){
  for(int count:new int[]{1,40,256,1024,2048}){
   LedSettings s=new LedSettings();s.pin=10;s.count=count;check(s.valid());check(LedSettings.decode(s.encode()).count==count);
   byte[] output=MiniPacket.output(new Game(),s);check(((output[10]&255)|((output[11]&255)<<8))==count);
   byte[] state=new byte[20];java.util.Arrays.fill(state,(byte)255);state[0]=0x54;state[1]=4;state[2]=0;state[3]=0;state[4]=1;state[5]=15;state[6]=10;state[7]=state[8]=0;state[9]=60;state[10]=(byte)count;state[11]=(byte)(count>>8);state[12]=0;state[13]=55;state[18]=0;state[19]=0;
   check(MiniPacket.snapshot(state)[6]==count);state[10]=1;state[11]=8;check(MiniPacket.snapshot(state)==null);
  }
  LedSettings invalid=new LedSettings();invalid.pin=10;invalid.count=2049;check(!invalid.valid());
  System.out.println("PASS variable strip settings: 40/256/1024/2048 pixels, two-byte wire count, persistence, snapshot validation");
 }
}
