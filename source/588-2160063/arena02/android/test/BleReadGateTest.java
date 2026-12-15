import java.util.UUID;
import com.quizbuzzer.kolyademo.BleReadGate;
public final class BleReadGateTest {
 public static void main(String[] args){
  UUID score=UUID.randomUUID(),lamp=UUID.randomUUID();BleReadGate gate=new BleReadGate();
  gate.begin(score);
  if(gate.complete(lamp)||gate.complete(null))throw new AssertionError("Unrelated callback consumed read");
  try{gate.begin(lamp);throw new AssertionError("Concurrent reads allowed");}catch(IllegalStateException expected){}
  if(!gate.complete(score)||gate.complete(score))throw new AssertionError("Missing or duplicate completion");
  gate.begin(lamp);gate.cancel();if(gate.complete(lamp))throw new AssertionError("Callback after disconnect accepted");
  gate.begin(score);if(gate.complete(lamp)||!gate.complete(score))throw new AssertionError("Old field advanced new handshake");
  System.out.println("PASS out-of-order reads, duplicate callbacks, cancellation and overlapping operations");
 }
}
