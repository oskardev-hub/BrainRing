import android.os.*;
import android.bluetooth.*;
import android.bluetooth.le.*;
import android.content.Context;
import java.util.*;
import com.quizbuzzer.kolyademo.*;
/** Runs the production MiniBle against deterministic GATT and clock fakes. */
public final class MiniBleTransportTest {
 static int checks;static void check(boolean ok,String reason){checks++;if(!ok)throw new AssertionError(reason);}
 static final class Env extends Context implements MiniBle.Listener {
  BluetoothManager manager=new BluetoothManager();MiniBle ble;int configs,snapshots,deviceLists,metadata;byte[] lastMetadata;int[] latest;String status;
  public Object getSystemService(String n){return manager;}
  Env(){Handler.reset();ble=new MiniBle(this,this);}
  void rememberController(String address) {
   getSharedPreferences("demo",MODE_PRIVATE).edit().putBoolean("rememberController",true)
       .putString("controllerAddress",address).apply();
  }
  public void status(String s){status=s;}public void snapshot(int[] s){snapshots++;latest=s;}
  public void settings(byte[] b){configs++;if(b[0]==0x57){metadata++;lastMetadata=b.clone();}}public void devices(List<BluetoothDevice> d){deviceLists++;check(d.size()==1,"deduplicated results");}
  public void hardware(int team,boolean down,int token,int action){}
 }
 static UUID field(int n){return UUID.fromString(String.format("915100%02d-19aa-4410-b503-74da6065c010",n));}
 static byte[] snapshot(int token){byte[] b=new byte[20];b[0]=0x54;b[1]=4;b[4]=(byte)token;b[5]=15;b[6]=10;b[9]=60;b[10]=1;b[13]=55;Arrays.fill(b,14,18,(byte)255);return b;}
 static BluetoothDevice device(){return new BluetoothDevice("AA:BB:CC:DD:EE:FF","QuizGPIO10-S3");}
 static ScanResult advertisement(BluetoothDevice d){return new ScanResult(d,new ScanRecord(d.name,Collections.singletonList(new ParcelUuid(MiniBle.SERVICE))));}
 static BluetoothGatt open(Env e,BluetoothDevice d,boolean names){return open(e,d,names,false);}
 static BluetoothGatt open(Env e,BluetoothDevice d,boolean names,boolean metadata){return open(e,d,names,metadata,false);}
 static BluetoothGatt open(Env e,BluetoothDevice d,boolean names,boolean metadata,boolean audio){e.ble.connect(d);Handler.advance(350);BluetoothGatt g=d.clients.get(d.clients.size()-1);g.service=new BluetoothGattService(MiniBle.SERVICE);for(int n=2;n<=(names?12:8);n++)g.service.add(new BluetoothGattCharacteristic(field(n)));if(metadata)g.service.add(new BluetoothGattCharacteristic(field(13)));if(audio)g.service.add(new BluetoothGattCharacteristic(field(14)));BluetoothGattDescriptor desc=new BluetoothGattDescriptor(MiniBle.CCCD);g.service.getCharacteristic(MiniBle.TX).descriptors.put(MiniBle.CCCD,desc);g.cb.onConnectionStateChange(g,0,2);Handler.advance(400);g.cb.onServicesDiscovered(g,0);Handler.advance(0);if(g.mtuRequests>0){g.cb.onMtuChanged(g,247,0);Handler.advance(0);}g.cb.onDescriptorWrite(g,desc,0);Handler.advance(0);return g;}
 static byte[] readValue(UUID id){Game game=new Game();LedSettings led=new LedSettings();int n=Integer.parseInt(id.toString().substring(6,8));if(n==13)return "{\"wled\":true,\"ip\":\"192.168.1.42\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8);if(n==3)return snapshot(1);if(n==4)return MiniPacket.colors(game);if(n==5)return MiniPacket.effects(game,led);if(n==6)return MiniPacket.rules(game);if(n==7){byte[] b=new byte[20];b[0]=0x53;b[1]=4;b[10]=1;MiniPacket.checksum(b);return b;}if(n==8)return new LightSettings().packet();return ("Команда "+(n-8)).getBytes(java.nio.charset.StandardCharsets.UTF_8);}
 static void finish(Env e,BluetoothGatt g){int bound=15;while(!e.ble.connected()&&bound-->0){BluetoothGattCharacteristic c=g.reading;g.cb.onCharacteristicRead(g,c,readValue(c.getUuid()),0);Handler.advance(0);}check(e.ble.connected(),"handshake completes");}
 static byte[] ack(byte[] p){return new byte[]{0x41,4,p[17],p[18]};}
 static void changed(BluetoothGatt g,byte[] p){g.cb.onCharacteristicChanged(g,g.service.getCharacteristic(MiniBle.TX),p);Handler.advance(0);}
 static void writeDone(BluetoothGatt g){g.cb.onCharacteristicWrite(g,g.service.getCharacteristic(MiniBle.RX),0);Handler.advance(0);}

  private static void radioOffAndPermissionLossDuringScan() {
    Env e=new Env();
    e.manager.adapter.scanner=new BluetoothLeScanner() {
      @Override public void stopScan(ScanCallback c) {
        super.stopScan(c);
        throw new IllegalStateException("BT Adapter is not turned ON");
      }
    };
    e.ble.scan();Handler.advance(0);
    ScanCallback previous=e.manager.adapter.scanner.callback;
    check(previous!=null,"scan started");
    previous.onScanResult(0,advertisement(device()));Handler.advance(0);
    e.manager.adapter.enabled=false;
    e.receiver.onReceive(e,new android.content.Intent(BluetoothAdapter.STATE_TURNING_OFF));
    Handler.advance(0);
    check(!e.ble.active()&&e.status.contains("вимкнений"),"radio off stops the scan without aborting the receiver");
    check(e.manager.adapter.scanner.stops==1,"attempt exactly one platform stop");
    previous.onScanResult(0,advertisement(device()));Handler.advance(16000);
    check(e.deviceLists==0&&e.status.contains("вимкнений"),"stale result, picker and timeout stay retired");
    e.manager.adapter.enabled=true;e.manager.adapter.scanner=new BluetoothLeScanner();
    e.ble.scan();Handler.advance(0);
    e.manager.adapter.scanner.callback.onScanResult(0,advertisement(device()));Handler.advance(1500);
    check(e.deviceLists==1,"a new foreground scan can still find the lamp");
    e.ble.close();

    e=new Env();
    e.manager.adapter.deny=true;
    e.ble.scan();Handler.advance(0);
    check(!e.ble.active()&&e.status.contains("дозвіл")&&e.manager.adapter.scanner.starts==0,"permissions lost before discovery setup");
    e.manager.adapter.deny=false;
    e.ble.scan();Handler.advance(0);
    check(e.manager.adapter.scanner.starts==1,"restored permission allows scan");
    e.ble.close();

    e=new Env();
    e.manager.adapter.scanner=new BluetoothLeScanner() {
      @Override public void stopScan(ScanCallback c) {
        super.stopScan(c);
        throw new SecurityException();
      }
    };
    e.ble.scan();Handler.advance(0);
    previous=e.manager.adapter.scanner.callback;
    e.ble.disconnect();
    e.manager.adapter.scanner=new BluetoothLeScanner();
    e.ble.scan();Handler.advance(0);
    previous.onScanFailed(6);
    previous.onScanResult(0,advertisement(device()));
    Handler.advance(1500);
    check(e.ble.active()&&e.deviceLists==0,"old failure cannot cancel a new scan after denied stop");
    e.manager.adapter.scanner.callback.onScanResult(0,advertisement(device()));Handler.advance(1500);
    check(e.deviceLists==1,"new picker remains usable after failed stop");
    e.ble.close();
  }
  private static void noStaleSelectionAfterFailedStop() {
    // The platform can refuse stopScan before Android sends TURNING_OFF.
    for (boolean reconnect : new boolean[]{true, false}) {
      for (boolean denied : new boolean[]{false, true}) {
        Env e = new Env();
        BluetoothDevice lamp = device();
        e.manager.adapter.scanner = new BluetoothLeScanner() {
          @Override public void stopScan(ScanCallback c) {
            super.stopScan(c);
            if (denied) throw new SecurityException();
            throw new IllegalStateException("BT Adapter is not turned ON");
          }
        };
        if (reconnect) {
          e.rememberController(lamp.getAddress());
          e.ble.reconnect(lamp.getAddress());
        } else {
          e.ble.scan();
        }
        Handler.advance(350);
        ScanCallback stale = e.manager.adapter.scanner.callback;
        stale.onScanResult(0, advertisement(lamp));
        if (!denied) e.manager.adapter.enabled = false;
        Handler.advance(1500);
        check(e.deviceLists == 0 && lamp.clients.isEmpty() && !e.ble.active(),
            "a failed scan stop must not publish a picker or dial GATT");
        check(e.status.contains(denied ? "дозвіл" : "Bluetooth"), "specific reason to retry");
        check(e.manager.adapter.scanner.stops == 1, "failed stop is not repeated");
        if (!denied) {
          e.receiver.onReceive(e, new android.content.Intent(BluetoothAdapter.STATE_OFF));
          Handler.advance(0);
        }
        e.manager.adapter.scanner = new BluetoothLeScanner();
        e.manager.adapter.enabled = true;
        e.receiver.onReceive(e, new android.content.Intent(BluetoothAdapter.STATE_ON));
        Handler.advance(350);
        if (!reconnect || denied) {
          check(!e.ble.active(), "permission loss and unselected lamps require a fresh action");
          e.ble.scan();
          Handler.advance(0);
        }
        stale.onScanResult(0, advertisement(lamp));
        Handler.advance(1500);
        check(e.deviceLists == 0 && lamp.clients.isEmpty() && e.ble.active(), "no old callback");
        e.manager.adapter.scanner.callback.onScanResult(0, advertisement(lamp));
        Handler.advance(1500);
        if (reconnect && !denied)
          check(lamp.clients.size() == 1 && e.deviceLists == 0, "remembered lamp resumes via fresh ADV");
        else
          check(e.deviceLists == 1 && lamp.clients.isEmpty(), "manual scan still works");
        e.ble.close();
      }
    }
  }

 public static void main(String[] args){
    noStaleSelectionAfterFailedStop();
    radioOffAndPermissionLossDuringScan();
  Env e=new Env();BluetoothDevice d=device();e.ble.connect(d);e.ble.disconnect();Handler.advance(2000);check(d.clients.isEmpty(),"canceled connect never launches");e.ble.close();
  e=new Env();d=device();e.ble.scan();Handler.advance(0);ScanCallback old=e.manager.adapter.scanner.callback;e.ble.disconnect();e.ble.scan();Handler.advance(0);old.onScanResult(0,advertisement(d));Handler.advance(1600);check(e.deviceLists==0,"old scan cannot populate new picker");ScanCallback current=e.manager.adapter.scanner.callback;current.onScanResult(0,advertisement(d));current.onScanResult(0,advertisement(d));Handler.advance(1500);check(e.deviceLists==1,"one picker for repeated advertisements");e.ble.close();
  e=new Env();d=device();BluetoothGatt g=open(e,d,true);BluetoothGattCharacteristic wanted=g.reading;g.cb.onCharacteristicRead(g,g.service.getCharacteristic(field(8)),new LightSettings().packet(),0);Handler.advance(0);check(g.reading==wanted&&g.reads==1,"unrelated read cannot advance handshake");BluetoothGattDescriptor desc=g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD);g.cb.onDescriptorWrite(g,desc,0);Handler.advance(0);check(g.reads==1,"duplicate subscription completion ignored");g.cb.onCharacteristicRead(g,wanted,snapshot(1),0);Handler.advance(0);check(e.snapshots==0&&e.configs==0,"incomplete settings are unpublished");changed(g,snapshot(9));finish(e,g);check(e.latest[2]==9,"latest notification wins over initial read");check(e.configs==9,"complete configuration published once");check(g.writes.isEmpty(),"connect reads board without writing phone cache");g.cb.onConnectionStateChange(g,0,2);Handler.advance(0);check(g.discoveries==1,"duplicate connected event cannot restart handshake");
  int count=e.configs;g.cb.onCharacteristicRead(g,g.reading,readValue(g.reading.getUuid()),0);Handler.advance(0);check(e.configs==count,"duplicate read ignored");
  check(e.ble.teamName(0,"Дуже довга назва команди"),"name can enqueue before state render");check(g.writes.size()==1,"queued names do not require output frame");byte[] first=g.writes.get(0);writeDone(g);changed(g,ack(first));changed(g,ack(first));Handler.advance(80);check(g.writes.size()==2&&g.writes.get(1)[3]==12,"duplicate ACK cannot drop next name chunk");e.ble.disconnect();Handler.advance(1499);check(!g.closed,"retirement retains old handle until bounded deadline");Handler.advance(1);check(g.closed,"old GATT closed");g.cb.onConnectionStateChange(g,133,0);Handler.advance(1500);check(!e.ble.active(),"old GATT cannot restore canceled session");e.ble.close();
  e=new Env();d=device();g=open(e,d,false);finish(e,g);e.rememberController(d.getAddress());g.cb.onConnectionStateChange(g,8,0);Handler.advance(0);e.ble.pauseDiscovery();Handler.advance(2000);check(e.manager.adapter.scanner.starts==0&&d.clients.size()==1,"background recovery paused before new link");e.ble.resumeDiscovery();Handler.advance(350);check(e.manager.adapter.scanner.starts==1&&d.clients.size()==1,"foreground return first checks a fresh advertisement");e.manager.adapter.scanner.callback.onScanResult(0,advertisement(d));Handler.advance(350);check(d.clients.size()==2,"foreground advertisement reconnects known controller");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.ble.state(new Game(),new LedSettings(),new LightSettings());check(g.writes.size()>0,"settings transaction issued");byte[] sent=g.writes.get(0);changed(g,new byte[]{0x45,4,sent[17],sent[18],1});check(!g.disconnected,"NACK does not disconnect radio");writeDone(g);check(!e.ble.connected()&&g.reading.getUuid().equals(MiniBle.TX),"NACK re-reads authoritative config");finish(e,g);check(!g.disconnected,"rejected setting recovery retains GATT");e.ble.close();
  // Rejected remote-control packets must not be sent repeatedly after settings refresh.
  e=new Env();d=device();g=open(e,d,true);finish(e,g);check(e.ble.command(4,1),"enable command queued");
  byte[] rejectedCommand=g.writes.get(0);check((rejectedCommand[0]&255)==0x55,"remote command wire type");
  changed(g,new byte[]{0x45,4,rejectedCommand[17],rejectedCommand[18],1});writeDone(g);
  finish(e,g);int beforeRepeat=g.writes.size();e.ble.command(4,1);Handler.advance(80);
  check(g.writes.size()==beforeRepeat,"unchanged rejected command does not auto-loop after refresh");
  e.ble.command(3,255);Handler.advance(100);
  check(g.writes.size()==beforeRepeat+1&&g.writes.get(beforeRepeat)[2]==3,"rejected enable cannot block a new-game command");
  e.ble.disconnect();e.ble.close();
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.ble.state(new Game(),new LedSettings(),new LightSettings());Handler.advance(5000);check(!g.disconnected&&g.writes.size()==1,"slow platform write does not trigger ACK retry");writeDone(g);Handler.advance(1000);check(g.writes.size()==2,"ACK retry waits for platform write completion");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.ble.state(new Game(),new LedSettings(),new LightSettings());Handler.advance(13000);check(g.disconnected,"stalled GATT operation bounded");e.ble.disconnect();Handler.advance(2000);check(!e.ble.active(),"manual disconnect cancels watchdog recovery");e.ble.close();
  e=new Env();for(int n=0;n<5;n++){e.ble.disconnect();e.ble.scan();Handler.advance(0);}check(e.manager.adapter.scanner.starts==4,"rapid scan requests rate limited");e.ble.disconnect();Handler.advance(30000);check(e.manager.adapter.scanner.starts==4,"canceled cooldown cannot start scanner");e.ble.close();
  e=new Env();e.ble.scan();Handler.advance(0);e.manager.adapter.scanner.callback.onScanFailed(6);Handler.advance(0);e.ble.scan();Handler.advance(29999);check(e.manager.adapter.scanner.starts==1,"platform throttling enforces cooldown");Handler.advance(1);check(e.manager.adapter.scanner.starts==2,"scanner restarts after cooldown");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.rememberController(d.getAddress());check(e.receiver!=null,"radio receiver registered");e.manager.adapter.enabled=false;e.receiver.onReceive(e,new android.content.Intent(BluetoothAdapter.STATE_TURNING_OFF));Handler.advance(0);check(g.disconnected&&e.status.contains("вимкнений"),"radio off has specific reason");e.manager.adapter.enabled=true;e.receiver.onReceive(e,new android.content.Intent(BluetoothAdapter.STATE_ON));Handler.advance(1500);check(d.clients.size()==1&&e.manager.adapter.scanner.starts==1,"radio restore waits for fresh advertisement");e.manager.adapter.scanner.callback.onScanResult(0,advertisement(d));Handler.advance(350);check(d.clients.size()==2,"known device reconnects after radio enabled");e.ble.close();check(e.receiver==null,"radio receiver disposed");
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.rememberController(d.getAddress());e.receiver.onReceive(e,new android.content.Intent(BluetoothAdapter.STATE_OFF));Handler.advance(0);e.ble.disconnect();e.receiver.onReceive(e,new android.content.Intent(BluetoothAdapter.STATE_ON));Handler.advance(350);check(d.clients.size()==1,"manual disconnect cancels radio restoration");e.ble.close();
  e=new Env();d=device();e.ble.connect(d);Handler.advance(20350);check(d.clients.size()==1&&!e.ble.connected(),"connection timeout bounded");Handler.advance(65000);check(!e.ble.active(),"unavailable board exhausts finite recovery attempts");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);g.cb.onCharacteristicRead(g,g.reading,new byte[]{1,2,3},0);Handler.advance(0);check(e.ble.active()&&!g.disconnected,"one invalid TX read retried on same session");g.cb.onCharacteristicRead(g,g.reading,new byte[]{1,2,3},0);Handler.advance(0);check(!e.ble.active()&&g.disconnected&&g.writes.isEmpty(),"invalid handshake never writes cached settings");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.ble.state(new Game(),new LedSettings(),new LightSettings());byte[] pending=g.writes.get(0);changed(g,new byte[]{0x45,4,(byte)(pending[17]+1),pending[18],1});check(e.ble.connected(),"unmatched rejection ignored");e.ble.close();
  android.os.Build.VERSION.SDK_INT=37;e=new Env();d=device();e.ble.connect(d);Handler.advance(350);g=d.clients.get(0);check("legacy".equals(d.lastApi)&&!d.lastAutomatic&&!d.lastForcedPhy,"API37 starts documented standard LE without PHY/reflection overrides");
  Handler.advance(200);g.cb.onConnectionStateChange(g,147,0);Handler.advance(1200);check(g.closed,"failed native session closed without another cancel request");check(!d.lastAutomatic&&!d.lastForcedPhy&&"legacy".equals(d.lastApi)&&d.clients.size()==2,"fast 147 closes old session then starts direct foreground recovery");
  BluetoothGatt retry=d.clients.get(1);Handler.advance(200);retry.cb.onConnectionStateChange(retry,147,0);Handler.advance(2400);e.manager.adapter.scanner.callback.onScanResult(0,advertisement(d));Handler.advance(350);check("legacy".equals(d.lastApi)&&!d.lastAutomatic&&d.lastForcedPhy,"final recovery fresh scan uses bounded explicit LE 1M path");check(e.ble.diagnostics().contains("callback status=147"),"native callback identified separately from app deadline");e.ble.close();android.os.Build.VERSION.SDK_INT=35;
  e=new Env();d=device();g=open(e,d,true);finish(e,g);e.ble.connect(d);Handler.advance(350);check(d.clients.size()==1,"new client waits for old GATT retirement");Handler.advance(1150);check(g.closed&&d.clients.size()==2,"new session begins only after old client closes");e.ble.close();
  e=new Env();d=device();g=open(e,d,true);g.cb.onServiceChanged(g);Handler.advance(0);check(g.discoveries==1,"Service Changed waits for outstanding read");BluetoothGattCharacteristic oldRead=g.reading;g.cb.onCharacteristicRead(g,oldRead,snapshot(1),0);Handler.advance(0);check(g.discoveries==2&&e.configs==0,"discard stale read and discover changed database");g.cb.onServicesDiscovered(g,0);Handler.advance(0);g.cb.onDescriptorWrite(g,g.service.getCharacteristic(MiniBle.TX).getDescriptor(MiniBle.CCCD),0);Handler.advance(0);finish(e,g);check(!g.disconnected,"database update retains physical connection");e.ble.close();
  e=new Env();e.ble.scan();Handler.advance(0);ScanResult nonConnectable=advertisement(device());nonConnectable.connectable=false;e.manager.adapter.scanner.callback.onScanResult(0,nonConnectable);Handler.advance(16000);check(e.deviceLists==0&&e.status.contains("поки не приймає підключення"),"non-connectable advertisement is diagnosed before attempting GATT");check(e.ble.diagnostics().contains("connectable=false"),"advertisement flags retained in diagnostics");e.ble.close();
  for(boolean names:new boolean[]{true,false}){e=new Env();d=device();g=open(e,d,names,true);finish(e,g);check(e.metadata==1&&e.configs==10,"WLED metadata follows full or legacy name handshake");check(g.writes.isEmpty(),"native WLED handshake does not write settings");Handler.advance(1000);check(g.reading.getUuid().equals(field(7)),"poll starts with score");g.cb.onCharacteristicRead(g,g.reading,readValue(field(7)),0);Handler.advance(0);Handler.advance(1000);check(g.reading.getUuid().equals(field(8)),"poll lamp power and brightness");g.cb.onCharacteristicRead(g,g.reading,readValue(field(8)),0);Handler.advance(0);Handler.advance(1000);check(g.reading.getUuid().equals(field(7)),"score polling is not displaced by IP reads every three seconds");g.cb.onCharacteristicRead(g,g.reading,readValue(field(7)),0);Handler.advance(0);for(int poll=0;poll<12;poll++){Handler.advance(1000);g.cb.onCharacteristicRead(g,g.reading,readValue(g.reading.getUuid()),0);Handler.advance(0);}Handler.advance(1000);if(!g.reading.getUuid().equals(field(13))){g.cb.onCharacteristicRead(g,g.reading,readValue(g.reading.getUuid()),0);Handler.advance(0);Handler.advance(1000);}check(g.reading.getUuid().equals(field(13)),"metadata poll runs at fifteen-second interval");g.cb.onCharacteristicRead(g,g.reading,readValue(field(13)),0);Handler.advance(0);check(e.metadata==2,"updated metadata reaches app");e.ble.close();}
  System.out.println("PASS "+checks+" production BLE transport scenarios");
 }
}
