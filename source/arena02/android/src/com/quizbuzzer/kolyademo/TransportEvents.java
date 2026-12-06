package com.quizbuzzer.kolyademo;
import android.bluetooth.BluetoothDevice;
import java.util.List;
import java.util.ArrayDeque;
/** One listener per physical client. Bounded UI-gap journal; never replay UI actions. Main thread only. */
final class TransportEvents implements MiniBle.Listener {
 private static final int CAPACITY=150;
 private MiniBle.Listener subscriber;
 private final Runnable orphanStatus;
 private boolean retired,gap;
 private int phase=-1, dropped;
 private ControllerSnapshot latest;
 final TeamRosterState roster=new TeamRosterState();
 ControllerSnapshot latest(){return latest;}
 private final ArrayDeque<ControllerHardwareEvent> history=new ArrayDeque<>();
 TransportEvents(MiniBle.Listener subscriber){this(subscriber,null);}
 TransportEvents(MiniBle.Listener subscriber,Runnable orphanStatus){this.subscriber=subscriber;this.orphanStatus=orphanStatus;}
 void attach(MiniBle.Listener next){if(!retired)subscriber=next;}
 void beginGap(){subscriber=null;gap=true;}
 void detach(){subscriber=null;}
 void retire(){retired=true;subscriber=null;history.clear();gap=false;dropped=0;latest=null;roster.reset();}
 public void status(String value){if(retired)return;MiniBle.Listener s=subscriber;if(s!=null)s.status(value);else if(orphanStatus!=null)orphanStatus.run();}
 public void snapshot(int[] values){
  if(retired)return;
  ControllerSnapshot next=ControllerSnapshot.decode(values);
  if(next!=null){latest=next;phase=values[0];}
  MiniBle.Listener s=subscriber;if(s!=null)s.snapshot(values);
 }
 public void hydrationComplete(){
  MiniBle.Listener s=subscriber;if(retired||!gap||s==null)return;gap=false;
  for(TeamRosterState.Update u:roster.drain())s.roster(u,true);
  while(!history.isEmpty())s.historicalHardware(history.removeFirst());
  if(dropped>0)s.historyGap(dropped);dropped=0;
 }
 public void scoreHistoryChanged(){if(!retired&&subscriber!=null)subscriber.scoreHistoryChanged();}
 public void sessionReset(){latest=null;phase=-1;roster.reset();if(gap){dropped+=history.size();history.clear();}}
 public void settings(byte[] frame){
  if(retired)return;
  MiniBle.Listener s=subscriber;
  if(TeamRosterState.response(frame)){
   TeamRosterState.Update u=roster.receive(frame);
   if(u!=null){if(gap)roster.defer(u);else if(s!=null)s.roster(u,false);}
   return;
  }
  if(s!=null)s.settings(frame);
 }
 public void devices(List<BluetoothDevice> devices){MiniBle.Listener s=subscriber;if(!retired&&s!=null)s.devices(devices);}
 public void hardware(int team,boolean down,int token,int action){
  if(retired)return;
  if(gap){ControllerHardwareEvent e=new ControllerHardwareEvent(team,down,token,action,phase);if(!e.relevant())return;if(history.size()==CAPACITY){history.removeFirst();dropped++;}history.addLast(e);return;}
  MiniBle.Listener s=subscriber;if(s!=null)s.hardware(team,down,token,action);
 }
}
