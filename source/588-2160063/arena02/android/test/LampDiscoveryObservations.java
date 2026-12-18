import android.os.*;import android.bluetooth.*;import android.bluetooth.le.*;
public class LampDiscoveryObservations {
 static void waitForResults(){Handler.advance(1600);}
 static void row(String scenario,boolean expected,boolean actual){System.out.println(scenario+" expected-picker="+expected+" actual-picker="+actual); if(expected!=actual) bad++;else passed++;}
 static int bad,passed;
 static ScanResult adv(BluetoothDevice d,boolean connectable,long ageMs){ScanResult r=MiniBleTransportTest.advertisement(d);r.connectable=connectable;r.timestampNanos-=ageMs*1000000L;return r;}
 public static void main(String[] args){android.os.Build.VERSION.SDK_INT=37; MiniBleTransportTest.Env e;BluetoothDevice lamp;ScanCallback cb;
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,true,0));waitForResults();row("fresh-connectable",true,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,false,0));waitForResults();row("only-unavailable",false,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,true,0));Handler.advance(25);cb.onScanResult(0,adv(lamp,false,0));waitForResults();row("available-then-busy",false,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,true,30000));waitForResults();row("sample-predates-current-search",false,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,false,0));Handler.advance(25);cb.onScanResult(0,adv(lamp,true,0));waitForResults();row("busy-then-available",true,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,true,0));Handler.advance(25);cb.onScanResult(0,adv(lamp,false,50));waitForResults();row("late-older-busy-sample-does-not-override-newer",true,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;Handler.advance(50);cb.onScanResult(0,adv(lamp,false,0));Handler.advance(25);cb.onScanResult(0,adv(lamp,true,50));waitForResults();row("late-older-available-sample-does-not-override-newer-busy",false,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;ScanResult set1=adv(lamp,true,0);set1.advertisingSid=1;cb.onScanResult(0,set1);Handler.advance(25);ScanResult set2=adv(lamp,false,0);set2.advertisingSid=2;cb.onScanResult(0,set2);waitForResults();row("other-advertising-set-does-not-hide-available-lamp",true,e.deviceLists>0);e.ble.close();
 e=new MiniBleTransportTest.Env();lamp=MiniBleTransportTest.device();e.ble.scan();Handler.advance(0);cb=e.manager.adapter.scanner.callback;cb.onScanResult(0,adv(lamp,true,0));Handler.advance(25);cb.onScanResult(0,adv(lamp,false,0));Handler.advance(1700);cb.onScanResult(0,adv(lamp,true,0));waitForResults();row("available-again-restarts-chooser-grace",true,e.deviceLists>0);e.ble.close();
 System.out.println("mock API"+Build.VERSION.SDK_INT+" pass="+passed+" fail="+bad); System.exit(bad==0?0:1);
 }
}
