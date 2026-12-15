package com.quizbuzzer.kolyademo;
public final class ArchitecturePolicyTest {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[]args){
  int[][] edges={{0,1},{0,3},{0,7},{1,2},{2,3},{2,7},{3,4},{3,5},{3,6},{4,5},{5,6},{6,7},{7,8},{8,9},{9,10}};
  for(int from=-1;from<=11;from++)for(int to=-1;to<=11;to++){
   boolean expected=false;for(int[] e:edges)if(e[0]==from&&e[1]==to)expected=true;
   check(UpdatePhase.allows(from,to)==expected);
  }
  for(int p=-1;p<=11;p++)check(UpdatePhase.restorable(p)==(p==2||p==6||p==10));
  check(UpdatePhase.timeout(2,777,888)==180000);check(UpdatePhase.timeout(4,777,888)==777);check(UpdatePhase.timeout(9,777,888)==888);
  int[] frame=new int[17];frame[0]=Game.READING;frame[1]=0;frame[3]=10;frame[6]=40;frame[7]=1;frame[8]=55;frame[13]=42;frame[15]=1;for(int i=9;i<13;i++)frame[i]=-1;
  ControllerSnapshot snap=ControllerSnapshot.decode(frame);frame[3]=48;frame[13]=0;frame[15]=0;
  LedSettings led=new LedSettings();snap.applyLed(led);check(led.pin==10&&led.count==40&&led.order==1&&led.speed==55);check(snap.lampMode()&&snap.scene()==42);check(ControllerSnapshot.decode(null)==null&&ControllerSnapshot.decode(new int[16])==null);
  Game game=new Game();snap.apply(game,100);check(game.externalControl);
  System.out.println("PASS 169 OTA transition combinations, restore/timeout policy, immutable controller snapshot");
 }
}
