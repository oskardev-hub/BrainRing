import android.bluetooth.*;
import android.os.Handler;
import com.quizbuzzer.kolyademo.*;
import java.util.Arrays;

public final class MiniBleReturnToQuizTest {
 static class Link {
  final MiniBleTransportTest.Env env=new MiniBleTransportTest.Env();
  final BluetoothGatt g=MiniBleTransportTest.open(env,MiniBleTransportTest.device(),false);
  final LightSettings light=new LightSettings();
  Link(){MiniBleTransportTest.finish(env,g);light.mode=true;}
  byte[] board(boolean lamp){byte[] b=MiniBleTransportTest.snapshot(42);b[19]=(byte)(lamp?1:0);return b;}
  void observe(boolean lamp){MiniBleTransportTest.changed(g,board(lamp));}
  byte[] sent(){return g.writes.get(g.writes.size()-1);}
  void ack(byte[] p){MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(p));}
  void check(boolean ok,String what){MiniBleTransportTest.check(ok,what);}
  void end(){env.ble.close();}
 }
 public static void main(String[] args){
  Link x=new Link();
  x.observe(true);x.check(x.g.writes.isEmpty(),"passive reconnect/snapshot does not leave lamp mode");
  x.check(x.env.ble.command(4,0),"other command can be in progress");
  byte[] prior=x.sent();x.check(x.env.ble.returnToQuiz(x.light),"explicit return queues during busy write");
  x.env.ble.state(new Game(),new LedSettings(),x.light);
  x.ack(prior);Handler.advance(100);
  byte[] ret=x.sent();x.check(ret[0]==0x48&&ret[2]==0,"explicit return beats stale coalesced settings");
  x.ack(ret);x.check(x.env.ble.quizReturning(),"ACK alone is not a confirmed game mode");
  x.observe(false);x.check(!x.env.ble.quizReturning()&&x.env.latest[15]==0,"game snapshot finishes return");
  x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"request while idle");ret=x.sent();
  int reads=x.g.reads;x.ack(ret);Handler.advance(350);
  x.check(x.g.reads==reads+1&&x.g.reading.getUuid().equals(MiniBle.TX),"one TX read replaces missed notification");
  x.g.cb.onCharacteristicRead(x.g,x.g.reading,x.board(false),0);Handler.advance(0);
  x.check(!x.env.ble.quizReturning()&&x.env.latest[15]==0&&x.env.ble.connected(),"status read finishes return without disconnect");
  x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"start return before a refused read");
  ret=x.sent();x.ack(ret);int baseline=x.g.reads, attempts=x.g.readAttempts,writes=x.g.writes.size();
  x.g.refuseReads=1;Handler.advance(310);
  x.check(x.g.readAttempts==attempts+1&&x.g.reads==baseline&&x.env.ble.quizReturning(),"Android refused the first probe without queuing a read");
  Handler.advance(750);
  x.check(x.g.reads==baseline+1&&x.g.reading.getUuid().equals(MiniBle.TX),"refused read is retried before deadline");
  x.g.cb.onCharacteristicRead(x.g,x.g.reading,x.board(false),0);Handler.advance(0);
  x.check(!x.env.ble.quizReturning()&&x.env.ble.quizReturnError().isEmpty()&&x.env.latest[15]==0&&x.g.writes.size()==writes,"recovered via readback without re-sending the command");x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"start return before continuous read refusals");
  ret=x.sent();x.ack(ret);writes=x.g.writes.size();x.g.refuseReads=1000;Handler.advance(10005);
  x.check(!x.env.ble.quizReturning()&&!x.env.ble.quizReturnError().isEmpty()&&x.g.writes.size()==writes,"continuous refusal stops on original return deadline without resending");x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"request before reject");
  ret=x.sent();MiniBleTransportTest.writeDone(x.g);
  MiniBleTransportTest.changed(x.g,new byte[]{0x45,4,ret[17],ret[18],3});
  x.check(x.env.ble.connected()&&!x.env.ble.quizReturning()&&!x.env.ble.quizReturnError().isEmpty(),"NACK is visible and keeps BLE");
  x.check(x.env.ble.returnToQuiz(x.light),"same payload may be retried explicitly");
  Handler.advance(100);ret=x.sent();x.ack(ret);x.observe(false);
  x.check(!x.env.ble.quizReturning()&&x.env.ble.quizReturnError().isEmpty(),"retry clears failure after actual game state");
  x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"request before timeout");
  ret=x.sent();x.ack(ret);Handler.advance(350);
  x.g.cb.onCharacteristicRead(x.g,x.g.reading,x.board(true),0);Handler.advance(0);
  x.check(x.env.ble.quizReturning(),"lamp-mode read is not a success");
  Handler.advance(10000);
  x.check(!x.env.ble.quizReturning()&&!x.env.ble.quizReturnError().isEmpty(),"no endless progress if mode stays on");
  x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"request before background");
  ret=x.sent();x.ack(ret);reads=x.g.reads;
  x.env.ble.pauseDiscovery();Handler.advance(15000);
  x.check(x.env.ble.quizReturning()&&x.g.reads==reads&&x.env.ble.connected(),"pending readback waits in the background without closing BLE");
  x.env.ble.resumeDiscovery();Handler.advance(350);
  x.check(x.g.reads==reads+1&&x.g.reading.getUuid().equals(MiniBle.TX),"readback resumes in foreground without resending the command");
  x.observe(false);
  int[] latest=x.env.latest;
  x.g.cb.onCharacteristicRead(x.g,x.g.reading,x.board(true),0);Handler.advance(0);
  x.check(!x.env.ble.quizReturning()&&x.env.latest==latest&&x.env.latest[15]==0,"late lamp read cannot undo game notification");
  x.end();

  x=new Link();x.observe(true);x.check(x.env.ble.returnToQuiz(x.light),"request before user disconnect");
  x.env.ble.disconnect();x.check(!x.env.ble.quizReturning(),"session reset clears pending request");
  x.end();
  System.out.println("PASS mode return: passive reconnect, busy lane, stale settings, ACK, readback, NACK, retry, timeout and disconnect");
 }
}
