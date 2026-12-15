package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.content.SharedPreferences;
import android.bluetooth.BluetoothAdapter;
import org.json.JSONObject;
import java.util.UUID;
import java.util.Locale;

/** Durable write-ahead record for the two externally consequential OTA commands.
 * Acknowledged means accepted, never installed. Only fresh controller telemetry
 * can reconcile an uncertain result; it never authorizes automatic resubmission. */
final class OtaCommandJournal {
 enum Kind { ACTIVATE, BUTTON_START }
 enum Phase { SUBMITTED_UNKNOWN, ACCEPTED, REJECTED, NOT_SENT, OBSERVED }
 static final class Entry {
  final String id,address,selected,targets,evidence;final Kind kind;final int release;final Phase phase;
  final int status,pending,observedRelease;
  Entry(String id,String address,Kind kind,int release,String selected,Phase phase,int status,int pending,int observedRelease,String targets,String evidence){
   this.targets=targets;this.evidence=evidence;this.id=id;this.address=address;this.kind=kind;this.release=release;this.selected=selected;this.phase=phase;this.status=status;this.pending=pending;this.observedRelease=observedRelease;
  }
  boolean unresolved(){return phase==Phase.SUBMITTED_UNKNOWN||phase==Phase.ACCEPTED;}
  Entry change(Phase next,int status,int pending,int observedRelease){return new Entry(id,address,kind,release,selected,next,status,pending,observedRelease,targets,evidence);}
 }
 private final SharedPreferences prefs;
 OtaCommandJournal(Context c){this(c.getApplicationContext().getSharedPreferences("otaCommandJournalV2",0));}
 OtaCommandJournal(SharedPreferences p){prefs=p;}
 static boolean addressValid(String a){return a!=null&&BluetoothAdapter.checkBluetoothAddress(a);}
 private static String key(Kind k,String a){return k.name()+":"+a.toUpperCase(Locale.ROOT);}
 Entry read(Kind k,String a)throws Exception{
  if(!addressValid(a))return null;
  String raw=prefs.getString(key(k,a),"");if(raw.isEmpty())return null;
  JSONObject j=new JSONObject(raw);
  if(j.getInt("schema")!=1||!a.equalsIgnoreCase(j.getString("address"))||!k.name().equals(j.getString("kind")))throw new IllegalArgumentException("journal identity");
  String id=j.getString("id"),selected=j.getString("selected");UUID.fromString(id);
  int release=j.getInt("release");
  if(release<0||k==Kind.BUTTON_START&&release==0||!selected.isEmpty()&&!selected.matches("[0-9a-f]{12}"))throw new IllegalArgumentException("journal target");
  String targets=j.optString("targets",""),evidence=j.optString("evidence","");
  if(!ButtonOtaTargets.validTargets(targets)||!selected.isEmpty()&&!targets.isEmpty()&&!selected.equals(targets)||evidence.length()>8192)throw new IllegalArgumentException("journal targets");
  return new Entry(id,a,k,release,selected,Phase.valueOf(j.getString("phase")),j.getInt("status"),j.getInt("pending"),j.getInt("observedRelease"),targets,evidence);
 }
 private boolean write(Entry e){
  try{
   JSONObject j=new JSONObject();j.put("schema",1);j.put("id",e.id);j.put("address",e.address);j.put("kind",e.kind.name());j.put("release",e.release);j.put("selected",e.selected);j.put("phase",e.phase.name());j.put("status",e.status);j.put("pending",e.pending);j.put("observedRelease",e.observedRelease);j.put("targets",e.targets);j.put("evidence",e.evidence);j.put("updated",System.currentTimeMillis());
   return prefs.edit().putString(key(e.kind,e.address),j.toString()).commit();
  }catch(Exception failure){return false;}
 }
 Entry beforeSend(Kind k,String address,int release,byte[] mac){return beforeSend(k,address,release,mac,"");}
 Entry beforeSend(Kind k,String address,int release,byte[] mac,String targets){
  if(!ButtonOtaTargets.validTargets(targets)||mac!=null&&!targets.isEmpty()&&!AppInstaller.hex(mac).equals(targets))return null;
  if(!addressValid(address)||release<0||k==Kind.BUTTON_START&&release==0||mac!=null&&!ManualUpdatePlan.validMac(mac))return null;
  try{
   Entry old=read(k,address);if(old!=null&&old.unresolved())return null;
   Entry e=new Entry(UUID.randomUUID().toString(),address,k,release,mac==null?"":AppInstaller.hex(mac),Phase.SUBMITTED_UNKNOWN,-1,-1,0,targets,"");
   return write(e)?e:null;
  }catch(Exception invalid){return null;}
 }
 boolean mark(Entry expected,Phase next,int status){
  if(expected==null||next!=Phase.ACCEPTED&&next!=Phase.REJECTED&&next!=Phase.NOT_SENT)return false;
  try{Entry current=read(expected.kind,expected.address);if(current==null||!current.id.equals(expected.id)||current.phase!=Phase.SUBMITTED_UNKNOWN)return false;
   return write(current.change(next,status,current.pending,current.observedRelease));
  }catch(Exception invalid){return false;}
 }
 boolean recordEvidence(Entry expected,String evidence){
  if(expected==null||evidence==null||evidence.length()>8192)return false;
  try{Entry current=read(expected.kind,expected.address);if(current==null||!current.id.equals(expected.id)||current.phase!=Phase.OBSERVED)return false;
   return write(new Entry(current.id,current.address,current.kind,current.release,current.selected,current.phase,current.status,current.pending,current.observedRelease,current.targets,evidence));
  }catch(Exception invalid){return false;}
 }
 static boolean validStatus(byte[] b){return b!=null&&b.length==20&&(b[0]&255)==0xb8&&b[1]==1&&b[4]==0&&(b[5]&255)>=16&&(b[5]&255)<=29;}
 static boolean buttonQuiet(byte[] b){
  if(!validStatus(b)||(b[6]&1)!=0)return false;
  int st=(b[5]&255)-16;
  return (st==0||st==3||st==4||st==5||st==9||st==11)&&(b[19]&255)!=48;
 }
 static boolean activationQuiet(byte[] b){
  if(!validStatus(b)||(b[6]&1)!=0)return false;
  int st=(b[5]&255)-16;return st==0||st==3||st==4||st==5||st==9||st==10||st==11;
 }
 /** Called only from a verified read response on the current controller. */
 void observe(String address,int installed,byte[] b){
  if(!addressValid(address)||!validStatus(b))return;
  for(Kind k:Kind.values())try{
   Entry e=read(k,address);if(e==null||!e.unresolved())continue;
   boolean quiet=k==Kind.ACTIVATE?activationQuiet(b):buttonQuiet(b);
   if(quiet)write(e.change(Phase.OBSERVED,(b[5]&255)-16,b[8]&255,installed));
  }catch(Exception ignored){/* malformed record remains fail-closed */}
 }
 static void observe(MainActivity h,byte[] b){
  if(!h.destroyed&&h.ownsSession()&&h.mini.connected()&&!h.mini.userDetached)
   new OtaCommandJournal(h).observe(h.mini.reconnectAddress(),PhoneOtaCatalog.installed(h.mini.firmwareVersion),b);
 }
}
