import com.quizbuzzer.kolyademo.*;
import android.bluetooth.*;
import android.os.Handler;
import java.util.UUID;

/** A lost status notification must be repaired by the periodic status re-read. */
public class StatusResyncTest {
  static void ok(boolean b, String m) { if (!b) throw new AssertionError(m); }

  static void tickUntilStatusRead(BluetoothGatt g, MiniBleTransportTest.Env e) {
    for (int i = 0; i < 8; i++) {
      Handler.advance(1000);
      if (g.reading != null && g.reading.getUuid().equals(MiniBle.TX)) return;
      if (g.reading != null) { g.cb.onCharacteristicRead(g, g.reading, MiniBleTransportTest.readValue(g.reading.getUuid()), 0); Handler.advance(0); }
    }
    throw new AssertionError("status characteristic was never re-read");
  }

  public static void main(String[] args) {
    MiniBleTransportTest.Env e = new MiniBleTransportTest.Env();
    BluetoothDevice d = MiniBleTransportTest.device();
    BluetoothGatt g = MiniBleTransportTest.open(e, d, true);
    MiniBleTransportTest.finish(e, g);
    int before = e.snapshots;
    // The lamp moved on (token 7) but the notification never reached the phone.
    tickUntilStatusRead(g, e);
    g.cb.onCharacteristicRead(g, g.reading, MiniBleTransportTest.snapshot(7), 0);
    Handler.advance(0);
    ok(e.snapshots == before + 1, "re-read delivers the corrected lamp state to the UI");
    // Same state again: nothing to repaint.
    int after = e.snapshots;
    g.reading = null;
    tickUntilStatusRead(g, e);
    g.cb.onCharacteristicRead(g, g.reading, MiniBleTransportTest.snapshot(7), 0);
    Handler.advance(0);
    ok(e.snapshots == after, "unchanged re-read does not rebuild the screen");
    System.out.println("PASS lost status notification is repaired by the periodic re-read; unchanged reads stay silent");
  }
}
