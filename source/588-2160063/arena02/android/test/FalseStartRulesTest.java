import com.quizbuzzer.kolyademo.*;
public class FalseStartRulesTest{
 static int checks;static void ok(boolean b){checks++;if(!b)throw new AssertionError("false-start check "+checks);}
 public static void main(String[] args)throws Exception{
  for(int f=0;f<4;f++){
   Game g=new Game();g.falseStartBlock=(f&1)!=0;g.falseStartPoint=(f&2)!=0;ok(g.waitSeconds==0);g.press(0,1);g.releaseAll(2);g.press(0,3);g.releaseAll(4);ok(g.scores[0]==((f&2)!=0?-1:0));ok(g.blocked(0)==((f&1)!=0));g.press(1,5);g.releaseAll(6);ok(g.scores[1]==((f&2)!=0?-1:0));
   byte[] rules=MiniPacket.rules(g);ok((rules[15]&255)==f&&MiniPacket.configValid(rules,0x47));Game restored=GameCodec.decode(GameCodec.encode(g,7),8);ok(restored.falseStartBlock==g.falseStartBlock&&restored.falseStartPoint==g.falseStartPoint);g.next(9);ok(!g.blocked(0));g.press(0,10);g.releaseAll(11);ok(g.scores[0]==((f&2)!=0?-2:0));g.newGame();ok(g.scores[0]==0&&g.falseStartBlock==((f&1)!=0));
  }
  Game custom=new Game();custom.falseStartPoint=true;custom.falseStartPenalty=8;custom.press(0,3);custom.releaseAll(4);custom.press(0,5);ok(custom.scores[0]==-8);byte[] customPacket=MiniPacket.rules(custom);ok((customPacket[16]&255)==8&&MiniPacket.configValid(customPacket,0x47));Game loaded=GameCodec.decode(GameCodec.encode(custom,6),7);ok(loaded.falseStartPenalty==8);customPacket[16]=0;MiniPacket.checksum(customPacket);ok(MiniPacket.configValid(customPacket,0x47));customPacket[16]=21;MiniPacket.checksum(customPacket);ok(!MiniPacket.configValid(customPacket,0x47));
  Game all=new Game();all.falseStartBlock=all.falseStartPoint=true;for(int i=0;i<4;i++){all.press(i,i+1);all.releaseAll(i+10);}all.open(100);ok(all.round==1&&all.phase==Game.READING);for(int i=0;i<4;i++)ok(all.blocked(i)&&all.scores[i]==-1);ok(all.retrySameQuestion(101));for(int i=0;i<4;i++)ok(!all.blocked(i)&&all.scores[i]==-1);
  Game wait=new Game();wait.open(100);wait.tick(999999999);ok(wait.phase==Game.OPEN);Game legacy=GameCodec.decode("{}",0);ok(legacy.waitSeconds==0&&!legacy.falseStartBlock&&!legacy.falseStartPoint);wait.waitSeconds=22;ok(GameCodec.decode(GameCodec.encode(wait,0),0).waitSeconds==22);
  byte[] bad=MiniPacket.rules(wait);bad[15]=4;MiniPacket.checksum(bad);ok(!MiniPacket.configValid(bad,0x47));System.out.println("PASS "+checks+" false-start checkbox, packet, persistence, all-blocked and unlimited-wait checks");
 }
}
