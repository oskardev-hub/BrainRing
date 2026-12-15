import com.quizbuzzer.kolyademo.ColorWheelModel;
public final class ColorWheelModelTest {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  int[] expected={0xffff0000,0xffffff00,0xff00ff00,0xff00ffff,0xff0000ff,0xffff00ff};
  for(int i=0;i<6;i++)check(ColorWheelModel.rgb(i*60,1,1)==expected[i]);
  check(ColorWheelModel.rgb(0,0,1)==0xffffffff);check(ColorWheelModel.rgb(0,1,0)==0xff000000);
  check(ColorWheelModel.hue(0,-100)==0);check(ColorWheelModel.hue(100,0)==90);
  check(ColorWheelModel.hue(0,100)==180);check(ColorWheelModel.hue(-100,0)==270);
  int checks=0;for(int hue=0;hue<360;hue++)for(int sat=1;sat<=100;sat++){
   float x=ColorWheelModel.handleX(hue,sat/100f,100),y=ColorWheelModel.handleY(hue,sat/100f,100);
   float selected=ColorWheelModel.hue(x,y);float error=Math.abs(selected-hue);error=Math.min(error,360-error);
   check(error<.001f);check(Math.abs(ColorWheelModel.saturation(x,y,100)-sat/100f)<.00001f);checks+=2;
  }
  check(ColorWheelModel.saturation(1000,0,100)==1);
  System.out.println("PASS "+checks+" WLED-oriented wheel coordinate checks, primary colors, white center, brightness independence, edge clamp");
 }
}
