package com.quizbuzzer.kolyademo;

public final class WideScoreTest {
 static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
 static byte[] scores(int... values){byte[] b=MiniPacket.packet(0x73,0);for(int i=0;i<4;i++)FirmwareFile.word(b,2+4*i,values[i]);b[18]=1;MiniPacket.checksum(b);return b;}
 static byte[] history(int version,int delta){
  int size=version==2?270:238,entry=version==2?16:14;byte[] b=new byte[size];b[0]='B';b[1]='J';b[2]=(byte)version;b[3]=3;FirmwareFile.word(b,4,12);FirmwareFile.word(b,8,2);b[12]=1;FirmwareFile.word(b,13,1);b[21]=9;
  if(version==2)FirmwareFile.word(b,23,delta);else{b[23]=(byte)delta;b[24]=(byte)(delta>>8);}
  b[13+entry-2]=1;b[13+entry-1]=(byte)(delta>0?1:2);checksum(b);return b;
 }
 static void checksum(byte[] b){int sum=0;for(int i=0;i<b.length-1;i++)sum^=b[i]&255;b[b.length-1]=(byte)sum;}
 public static void main(String[] args)throws Exception{
  Game game=new Game();LedSettings led=new LedSettings();LightSettings lamp=new LightSettings();
  byte[] full=scores(163200,-1408000,Integer.MAX_VALUE,-Integer.MAX_VALUE);
  check(ControllerSettingsReducer.apply(game,led,lamp,full).accepted,"full score frame accepted");
  check(game.scores[0]==163200&&game.scores[1]==-1408000&&game.scores[2]==Integer.MAX_VALUE,"full tournament scores");
  byte[] old=MiniPacket.packet(0x53,0);old[2]=(byte)255;old[3]=127;old[10]=9;MiniPacket.checksum(old);
  ControllerSettingsReducer.apply(game,led,lamp,old);
  check(game.round==9&&game.scores[0]==163200&&game.scores[1]==-1408000,"legacy read advances round without narrowing full values");
  byte[] bad=full.clone();bad[18]=2;MiniPacket.checksum(bad);check(!ControllerSettingsReducer.apply(game,led,lamp,bad).accepted&&game.scores[0]==163200,"unknown wire marker rejected atomically");
  check(!MiniPacket.configValid(scores(Integer.MIN_VALUE,0,0,0),0x73),"reserved score cannot enter model");
  game.wideScoreMask=0;ControllerSettingsReducer.apply(game,led,lamp,old);check(game.scores[0]==32767,"old firmware works after session reset");
  TeamRosterState roster=new TeamRosterState();byte[] team=MiniPacket.packet(0x70,0);team[2]=7;team[3]=8;team[6]=(byte)255;team[18]=1;FirmwareFile.word(team,14,1408000);MiniPacket.checksum(team);
  TeamRosterState.Update update=roster.receive(team);check(update!=null&&update.wideScore&&update.score==1408000,"extended roster keeps team 8 score");
  team[18]=0;team[7]=42;team[8]=0;MiniPacket.checksum(team);update=roster.receive(team);check(update!=null&&!update.wideScore&&update.score==42,"old roster still decodes");
  for(int delta:new int[]{163200,-1408000,Integer.MAX_VALUE,-Integer.MAX_VALUE}){
   ControllerScoreHistory h=ControllerScoreHistory.decode(history(2,delta));check(h!=null&&h.entries.get(0).delta==delta&&h.json().contains("\"delta\":"+delta),"BJ2 exact delta and export");
  }
  check(ControllerScoreHistory.decode(history(1,5)).entries.get(0).delta==5,"BJ1 compatibility");
  check(ControllerScoreHistory.decode(history(2,Integer.MIN_VALUE))==null,"BJ2 rejects non-reversible delta");
  final java.util.ArrayList<byte[]> delivered=new java.util.ArrayList<>();
  MiniBle.Listener listener=new MiniBle.Listener(){
   public void status(String s){}public void snapshot(int[] s){}public void settings(byte[] b){delivered.add(b);}
   public void devices(java.util.List<android.bluetooth.BluetoothDevice> d){}public void hardware(int t,boolean down,int token,int action){}
  };
  TransportEvents events=new TransportEvents(listener);events.beginGap();byte[] retained=scores(163200,42,0,0);events.settings(retained);retained[2]=0;
  events.attach(listener);events.hydrationComplete();check(delivered.size()==1&&FirmwareFile.word(delivered.get(0),2)==163200,"UI gap retains an immutable full-score snapshot");
  delivered.clear();events.beginGap();events.sessionReset();events.attach(listener);events.hydrationComplete();check(delivered.isEmpty(),"a new controller session cannot inherit old wide scores");
  game.scores[0]=163200;game.scores[1]=-1408000;game.scores[2]=Integer.MAX_VALUE;game.scores[3]=-Integer.MAX_VALUE;
  Game restored=GameCodec.decode(GameCodec.encode(game,100),0);check(java.util.Arrays.equals(game.scores,restored.scores),"full scores survive local cache encode/decode");
  restored.scores[0]=10000;restored.active[1]=restored.active[2]=restored.active[3]=false;check(restored.standings().startsWith("1."),"10000 points ranks first, not zero");
  System.out.println("PASS full-score wire, legacy anti-narrowing, all-team telemetry, BJ1/BJ2, bounds, persistence and ranking");
 }
}
