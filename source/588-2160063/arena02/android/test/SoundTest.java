import android.os.Handler;
import android.bluetooth.*;
import com.quizbuzzer.kolyademo.*;
import java.util.*;
import java.util.zip.CRC32;
/** Exercises actual audio packet generation and production BLE ACK sequencing. */
public final class SoundTest {
 static int checks;
 static void ok(boolean b,String why){checks++;if(!b)throw new AssertionError(why);}
 static int le(byte[] b,int at){return (b[at]&255)|((b[at+1]&255)<<8);}
 static void roundtrip(int length){
  byte[] input=new byte[length];new Random(length).nextBytes(input);SoundTransfer t=new SoundTransfer(15,input);byte[] begin=t.packet();
  ok(le(begin,4)==length&&begin[3]==15,"event and length survive serialization");CRC32 crc=new CRC32();crc.update(input);long sent=0;for(int i=0;i<4;i++)sent|=(begin[6+i]&255L)<<(i*8);ok(sent==crc.getValue(),"CRC covers original PCM");
  ok(Arrays.equals(begin,t.packet()),"no progress without ACK");t.acknowledged(begin);byte[] output=new byte[length];int at=0;
  while(at<length){byte[] packet=t.packet();ok(packet[2]==2&&le(packet,3)==at,"contiguous upload offset");int n=Math.min(12,length-at);System.arraycopy(packet,5,output,at,n);int xor=0;for(byte b:packet)xor^=b&255;ok(xor==0,"wire checksum");t.acknowledged(packet);at+=n;}
  ok(Arrays.equals(input,output),"PCM round trip including partial last packet");ok(t.packet()[2]==3&&!t.done,"commit required");t.acknowledged(t.packet());ok(t.done&&t.progress()==100,"done only after commit ACK");
 }
 public static void main(String[] args){
  for(int n:new int[]{1,11,12,13,7999,24000})roundtrip(n);
  SoundTransfer t=new SoundTransfer(0,new byte[100]);t.cancel=true;ok(t.packet()[2]==4,"cancel has explicit abort packet");t.acknowledged(t.packet());ok(t.done,"abort acknowledged");
  byte[] config=new byte[20];config[0]=0x61;config[1]=4;config[2]=1;config[3]=4;config[4]=50;config[5]=(byte)0xa4;config[9]=4;MiniPacket.checksum(config);SoundSettings settings=SoundSettings.read(config);ok(settings!=null&&settings.enabled&&settings.modes[1]==1&&settings.modes[2]==2&&settings.file(2),"actual board settings decode");config[4]++;ok(SoundSettings.read(config)==null,"corrupt settings rejected");
  MiniBleTransportTest.Env e=new MiniBleTransportTest.Env();BluetoothDevice d=MiniBleTransportTest.device();BluetoothGatt g=MiniBleTransportTest.open(e,d,true,false,true);MiniBleTransportTest.finish(e,g);ok(e.ble.audioSupported(),"audio capability detected");ok(e.ble.uploadAudio(2,new byte[13]),"upload accepted");ok(!e.ble.uploadAudio(3,new byte[1]),"parallel upload refused");
  byte[] first=g.writes.get(0);MiniBleTransportTest.writeDone(g);Handler.advance(5000);ok(g.writes.size()==2&&Arrays.equals(first,g.writes.get(1)),"lost begin ACK retries same bytes and sequence");MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(first));Handler.advance(80);
  byte[] chunk=g.writes.get(2);ok(chunk[2]==2&&le(chunk,3)==0,"first data follows acknowledged begin");MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(first));ok(g.writes.size()==3,"duplicate ACK cannot advance upload");MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(chunk));ok(g.writes.size()==3,"early ACK waits for native ATT completion");MiniBleTransportTest.writeDone(g);Handler.advance(80);
  byte[] tail=g.writes.get(3);ok(le(tail,3)==12,"partial last chunk offset");MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(tail));Handler.advance(80);byte[] commit=g.writes.get(4);ok(commit[2]==3&&e.ble.audioBusy(),"UI remains busy through commit");MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,MiniBleTransportTest.ack(commit));ok(!e.ble.audioBusy()&&e.ble.connected(),"complete upload retains connection");
  Handler.advance(80);g.cb.onCharacteristicRead(g,g.reading,MiniBleTransportTest.readValue(g.reading.getUuid()),0);Handler.advance(0);ok(e.ble.uploadAudio(0,new byte[100]),"second upload");byte[] rejected=g.writes.get(5);MiniBleTransportTest.writeDone(g);MiniBleTransportTest.changed(g,new byte[]{0x45,4,rejected[17],rejected[18],1});ok(!e.ble.audioBusy()&&e.ble.connected()&&!e.ble.audioError().isEmpty(),"audio NACK keeps BLE connected and reports failure");
  Handler.advance(80);ok(e.ble.uploadAudio(0,new byte[100]),"retry after NACK");e.ble.disconnect();ok(!e.ble.audioBusy()&&!e.ble.audioError().isEmpty(),"disconnect discards partial transfer");e.ble.close();
  e=new MiniBleTransportTest.Env();d=MiniBleTransportTest.device();g=MiniBleTransportTest.open(e,d,true);MiniBleTransportTest.finish(e,g);ok(!e.ble.audioSupported()&&!e.ble.uploadAudio(0,new byte[1]),"old firmware never receives audio commands");e.ble.close();
  System.out.println("PASS "+checks+" audio protocol and BLE checks");
 }
}
