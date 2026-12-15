import com.quizbuzzer.kolyademo.*;
public final class LedLayoutTest {
 public static void main(String[] args){int[] colors={0xffff0000,0xff00ff00,0xff0000ff,0xffff00ff};int checks=0;
 for(int scene=0;scene<10;scene++)for(int effect=0;effect<13;effect++)for(long age:new long[]{0,100,400,850,3000})for(int i=0;i<12;i++){
  int c=LedLayout.pixel(scene,effect,colors[0],55,100,12,i,age,0,colors);
  if(c!=LedEngine.pixel(scene,effect,colors[0],55,100,12,i,age,0))throw new AssertionError("Main strip layout "+i);checks++;
 }System.out.println("PASS "+checks+" full-strip preview checks");}
}
