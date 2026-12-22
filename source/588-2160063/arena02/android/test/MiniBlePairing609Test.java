import android.bluetooth.*;
import android.os.Build;
import android.os.Handler;
import com.quizbuzzer.kolyademo.MiniBle;

/** Pixel 8 regression: service setup while bonding, PIN activity and status 147. */
public final class MiniBlePairing609Test {
  static class Peer extends BluetoothDevice {
    int bond = BOND_BONDED;
    Peer() { super("AA:BB:CC:DD:EE:FF", "QuizGPIO10-S3"); }
    @Override public int getBondState() { return bond; }
  }
  static void check(boolean valid, String message) {
    if (!valid) throw new AssertionError(message);
  }
  final MiniBleTransportTest.Env env = new MiniBleTransportTest.Env();
  final Peer peer = new Peer();
  final BluetoothGatt g;
  final BluetoothGattCharacteristic access = new BluetoothGattCharacteristic(MiniBleTransportTest.field(24));
  MiniBlePairing609Test(int bond) {
    peer.bond = bond;
    g = MiniBlePixelCompatTest.first(env,peer);
    check("modern".equals(peer.lastApi) && peer.lastAutomatic==(bond==BluetoothDevice.BOND_BONDED),"bonded lamp starts with the scheduled API37 connect");
    MiniBlePixelTest.database(g);
    g.service.add(access);
    g.cb.onConnectionStateChange(g,0,2);
    Handler.advance(599);
    check(g.discoveries==0 && g.priorities.isEmpty(),"no early discovery or link update");
    Handler.advance(1);
  }
  void discover() {
    g.cb.onServicesDiscovered(g,0);
    Handler.advance(0);
    check(g.reading==access,"must read access");
  }
  void accept() {
    g.cb.onCharacteristicRead(g,access,new byte[]{1},0);
    Handler.advance(0);
  }
  void finish() {
    check(g.mtuRequests==1 && g.priorities.isEmpty(),"one MTU request after access");
    MiniBlePixel2Test.subscribe(g,247,0);
    MiniBleTransportTest.finish(env,g);
    check(env.ble.connected() && g.priorities.size()==1 && g.subscriptions==1,"one setup and fast link");
    env.ble.close();
  }
  public static void main(String[] args) {
    Build.VERSION.SDK_INT=37;
    MiniBlePairing609Test t=new MiniBlePairing609Test(BluetoothDevice.BOND_BONDING);
    Handler.advance(1800);
    check(t.g.discoveries==0,"wait for Android bonding");
    t.peer.bond=BluetoothDevice.BOND_BONDED;
    Handler.advance(300);
    check(t.g.discoveries==1,"one discovery after bond");
    t.discover();
    t.env.ble.pauseDiscovery();
    Handler.advance(9000);
    t.env.ble.resumeDiscovery();
    check(!t.g.disconnected && t.g.reads==1,"return while PIN read is pending");
    t.accept(); t.finish();

    t=new MiniBlePairing609Test(BluetoothDevice.BOND_BONDED);
    t.discover(); t.env.ble.pauseDiscovery(); t.accept();
    check(t.g.mtuRequests==0 && t.g.subscriptions==0 && !t.g.disconnected,"no hidden subscription");
    t.env.ble.resumeDiscovery();
    check(t.g.discoveries==2,"foreground rechecks services");
    t.discover(); t.accept(); t.finish();

    t=new MiniBlePairing609Test(BluetoothDevice.BOND_BONDED);
    t.discover(); t.env.ble.pauseDiscovery(); Handler.advance(65000);
    check(t.g.closed && t.peer.clients.size()==1,"parked access expires");
    t.accept(); check(t.g.mtuRequests==0,"late success ignored"); t.env.ble.close();

    t=new MiniBlePairing609Test(BluetoothDevice.BOND_BONDED);
    t.g.cb.onConnectionStateChange(t.g,147,0); Handler.advance(3500);
    MiniBlePixel4Test.adv(t.env,t.peer);
    check(t.g.closed && t.peer.clients.size()==2 && !t.peer.lastForcedPhy && t.peer.lastAutomatic && "modern".equals(t.peer.lastApi),"paired 147 retries with scheduled API37 after fresh scan");
    t.env.ble.close();
    // The lamp vanished after its advertisement: scan again after 12 s, not 32 s.
    MiniBleTransportTest.Env gone=new MiniBleTransportTest.Env();Peer lamp=new Peer();
    BluetoothGatt hung=MiniBlePixelCompatTest.first(gone,lamp);
    int scans=gone.manager.adapter.scanner.starts;
    Handler.advance(11000);
    check(!hung.disconnected && gone.manager.adapter.scanner.starts==scans,"bounded connect still waits");
    Handler.advance(4500);
    check(hung.disconnected && gone.manager.adapter.scanner.starts==scans+1,"vanished lamp returns to scanning");
    gone.ble.close();
    Build.VERSION.SDK_INT=35;
    System.out.println("PASS Pixel paired setup, PIN activity, bounded expiry, 147 fallback");
  }
}
