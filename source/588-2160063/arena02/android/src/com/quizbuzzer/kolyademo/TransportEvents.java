package com.quizbuzzer.kolyademo;
import android.bluetooth.BluetoothDevice;
import java.util.List;
import java.util.ArrayDeque;
/** One listener per physical client. Bounded UI-gap journal; never replay UI actions. Main thread only. */
final class TransportEvents implements MiniBle.Listener {
 private static final int CAPACITY=150;
 private MiniBle.Listener subscriber;
 private final Runnable transportStatus;
 interface AccessListener{void accept(BrowserAccessFrame frame);}
 private final AccessListener access;
 private boolean retired,gap;
 private int phase=-1, dropped;
 private ControllerSnapshot latest;
 private byte[] wideScores;
 final TeamRosterState roster=new TeamRosterState();
 ControllerSnapshot latest(){return latest;}
 private final ArrayDeque<ControllerHardwareEvent> history=new ArrayDeque<>();
 TransportEvents(MiniBle.Listener subscriber){this(subscriber,null,null);}
 TransportEvents(MiniBle.Listener subscriber,Runnable transportStatus){this(subscriber,transportStatus,null);}
 TransportEvents(MiniBle.Listener subscriber,Runnable transportStatus,AccessListener access){
  this.subscriber=subscriber;this.transportStatus=transportStatus;this.access=access;
 }
 void attach(MiniBle.Listener next){if(!retired)subscriber=next;}
 void beginGap(){subscriber=null;gap=true;}
 void detach(){subscriber=null;}
 void retire(){retired=true;subscriber=null;history.clear();gap=false;dropped=0;latest=null;wideScores=null;roster.reset();}
 public void status(String value){
  if(retired)return;
  MiniBle.Listener s=subscriber;
  if(s!=null)s.status(value);
  if(!retired&&transportStatus!=null)transportStatus.run();
 }
 public void snapshot(int[] values){
  if(retired)return;
  ControllerSnapshot next=ControllerSnapshot.decode(values);
  if(next!=null){latest=next;phase=values[0];roster.observeSnapshot(values);}
  MiniBle.Listener s=subscriber;if(s!=null)s.snapshot(values);
 }
 public void hydrationComplete(){
  MiniBle.Listener s=subscriber;if(retired||s==null)return;boolean uiGap=gap;gap=false;
  if(uiGap){
   if(wideScores!=null)s.settings(wideScores.clone());
   for(TeamRosterState.Update u:roster.drain())s.roster(u,true);
  }
  while(!history.isEmpty()){
   ControllerHardwareEvent e=history.removeFirst().withSnapshot(latest);
   if(!uiGap && latest!=null && e.observedQuestion>0 && latest.questionFor(e.token)==e.observedQuestion && (e.phase<0||e.phase==phase))
    s.hardware(e.team,e.down,e.token,e.action);
   else s.historicalHardware(e);
  }
  if(dropped>0)s.historyGap(dropped);dropped=0;
 }
 public void wifiCommandRejected(int op,int reason){if(!retired&&subscriber!=null)subscriber.wifiCommandRejected(op,reason);}
 public void lampNetworkChanged(){if(!retired&&subscriber!=null)subscriber.lampNetworkChanged();}
 public void scoreHistoryChanged(){if(!retired&&subscriber!=null)subscriber.scoreHistoryChanged();}
 public void sessionReset(){latest=null;wideScores=null;phase=-1;roster.reset();if(!history.isEmpty()){dropped+=history.size();history.clear();}if(!retired&&subscriber!=null)subscriber.sessionReset();}
 public void settings(byte[] frame){
  if(retired)return;
  MiniBle.Listener s=subscriber;
  if(frame!=null&&frame.length>0&&frame[0]==0x53)roster.observeScores(frame);
  if(MiniPacket.configValid(frame,0x73))wideScores=frame.clone();
  if(TeamRosterState.response(frame)){
   TeamRosterState.Update u=roster.receive(frame);
   if(u!=null){if(gap)roster.defer(u);else if(s!=null)s.roster(u,false);}
   return;
  }
  BrowserAccessFrame browser=BrowserAccessFrame.parse(frame);
  if(browser!=null&&access!=null)access.accept(browser);
  if(s!=null)s.settings(frame);
 }
 public void devices(List<BluetoothDevice> devices){MiniBle.Listener s=subscriber;if(!retired&&s!=null)s.devices(devices);}
 public void pendingHardware(ControllerHardwareEvent e){
  if(retired||!e.relevant())return;
  if(history.size()==CAPACITY){history.removeFirst();dropped++;}
  history.addLast(e);
 }
 public void hardware(int team,boolean down,int token,int action){
  if(retired)return;
  if(gap){pendingHardware(new ControllerHardwareEvent(team,down,token,action,phase,latest==null?0:latest.questionFor(token)));return;}
  MiniBle.Listener s=subscriber;if(s!=null)s.hardware(team,down,token,action);
 }
}
