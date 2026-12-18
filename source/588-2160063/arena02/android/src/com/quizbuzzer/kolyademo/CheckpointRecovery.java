package com.quizbuzzer.kolyademo;
import android.bluetooth.BluetoothGatt;
/** Detect an unfinished controller checkpoint even when the phone lost its update plan.
 * Read-only until a verified paused state is presented to the existing recovery UI. */
final class CheckpointRecovery {
 final MainActivity host;
 BluetoothGatt checked,attempt;
 long nextAt;
 byte[] heldStatus;
 CheckpointRecovery(MainActivity h){host=h;}
 static boolean held(byte[] b){
  if(b==null||b.length!=20||(b[0]&255)!=0xb8||b[1]!=1||(b[4]&255)!=0)return false;
  int s=(b[5]&255)-16;return s==8||s==10;
 }
 boolean tick(boolean blocked){
  MiniBle m=host.mini;
  BluetoothGatt g=m.connected()&&!m.userDetached?m.gatt:null;
  if(g==null){checked=null;heldStatus=null;return false;}
  if(checked!=null&&checked!=g){checked=null;heldStatus=null;}
  if(blocked||attempt!=null||!host.foreground||host.destroyed||!FirmwareBleLink.available(m)
     ||FirmwareVersion.build(m.firmwareVersion)<2160025)return false;
  if(heldStatus!=null&&checked==g){
   if(!ProductDialog.hasOpen(host)){
    byte[] b=heldStatus;heldStatus=null;ManagedUpdateScreen.showRecoveryStatus(host,b);
    return true;
   }
   return true;
  }
  if((checked==g&&!m.checkpointProbeRequested)||host.now()<nextAt)return false;
  FirmwareBleLink l=FirmwareBleLink.acquire(m,new FirmwareBleLink.Failure(){public void failed(String why){
   attempt=null;nextAt=host.now()+30000;m.record("CHECKPOINT probe failed: "+why);
  }},false);
  if(l==null)return false;
  attempt=g;nextAt=host.now()+5000;m.checkpointProbeRequested=false;
  l.exchangeTimeoutMs=8000;
  byte[] hello=new byte[4];FirmwareFile.word(hello,0,l.nonce);
  l.exchange(16,hello,new FirmwareBleLink.Reply(){public void received(byte[] r){
   if((r[4]&255)!=0){l.release();attempt=null;nextAt=host.now()+30000;return;}
   l.exchange(17,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[] b){
    l.release();attempt=null;
    if(host.destroyed||m.gatt!=g||m.userDetached)return;
    if((b[4]&255)!=0){nextAt=host.now()+30000;return;}
    OtaCommandJournal.observe(host,b);
    checked=g;
    m.record("CHECKPOINT state="+((b[5]&255)-16)+" error="+(b[7]&255)+" controllerReady="+((b[6]&2)!=0));
    if(held(b)){
     heldStatus=b.clone();
     m.status("Не відновлено стан гри після оновлення · потрібне відновлення");
    }
   }});
  }});
  return true;
 }
}
