package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.content.*;
import android.os.*;
import java.lang.reflect.Proxy;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi",shadows=ReadableGattShadow.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class OtaCommandJournalTest {
 static final String A="AA:BB:CC:DD:EE:FF",B="AA:BB:CC:DD:EE:01";
 static final int VERSION=2160036,TARGET=2160037;
 static byte[] status(int state,int pending,int phase){
  byte[] b=new byte[20];b[0]=(byte)0xb8;b[1]=1;b[5]=(byte)(16+state);b[6]=2;b[8]=(byte)pending;b[19]=(byte)phase;return b;
 }
 @Test public void writeAheadUnknownSurvivesReopenAndCannotBeBlindlyResent()throws Exception{
  Context c=RuntimeEnvironment.getApplication();OtaCommandJournal j=new OtaCommandJournal(c);
  OtaCommandJournal.Entry first=j.beforeSend(OtaCommandJournal.Kind.BUTTON_START,A,TARGET,null);assertNotNull(first);
  j=new OtaCommandJournal(c);assertEquals(first.id,j.read(first.kind,A).id);assertNull(j.beforeSend(first.kind,A,TARGET,null));
  j.observe(B,VERSION,status(3,0,0));assertTrue(j.read(first.kind,A).unresolved());
  j.observe(A,VERSION,status(6,2,42));assertTrue(j.read(first.kind,A).unresolved());
  j.observe(A,VERSION,status(3,2,48));assertTrue(j.read(first.kind,A).unresolved());
  j.observe(A,VERSION,status(3,2,46));assertEquals(OtaCommandJournal.Phase.OBSERVED,j.read(first.kind,A).phase);
  assertEquals(2,j.read(first.kind,A).pending);
  OtaCommandJournal.Entry next=j.beforeSend(first.kind,A,TARGET,null);assertNotNull(next);assertNotEquals(first.id,next.id);
  assertFalse(j.mark(first,OtaCommandJournal.Phase.ACCEPTED,0));assertTrue(j.read(first.kind,A).unresolved());
 }
 @Test public void acceptedActivationIsNotInstallationAndHeldBootIsNotQuiet()throws Exception{
  OtaCommandJournal j=new OtaCommandJournal(RuntimeEnvironment.getApplication());
  OtaCommandJournal.Entry entry=j.beforeSend(OtaCommandJournal.Kind.ACTIVATE,A,TARGET,null);assertNotNull(entry);
  assertTrue(j.mark(entry,OtaCommandJournal.Phase.ACCEPTED,0));
  j.observe(A,VERSION,status(7,0,0));j.observe(A,TARGET,status(8,0,0));
  assertEquals(OtaCommandJournal.Phase.ACCEPTED,j.read(entry.kind,A).phase);
  j.observe(A,TARGET,status(4,0,0));OtaCommandJournal.Entry observed=j.read(entry.kind,A);
  assertEquals(OtaCommandJournal.Phase.OBSERVED,observed.phase);assertEquals(TARGET,observed.observedRelease);
 }
 @Test public void storageFailureDoesNotAuthorizeExternalCommand()throws Exception{
  SharedPreferences original=RuntimeEnvironment.getApplication().getSharedPreferences("fault",0);
  SharedPreferences failing=(SharedPreferences)Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.class},(p,m,a)->{
   Object v=m.invoke(original,a);if(!m.getName().equals("edit"))return v;
   SharedPreferences.Editor e=(SharedPreferences.Editor)v;
   return Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{SharedPreferences.Editor.class},(ep,em,ea)->{if(em.getName().equals("commit"))return false;Object result=em.invoke(e,ea);return result==e?ep:result;});
  });
  assertNull(new OtaCommandJournal(failing).beforeSend(OtaCommandJournal.Kind.BUTTON_START,A,TARGET,null));
  assertFalse(original.contains("BUTTON_START:"+A));
 }
 static void connect(MainActivity h){
  MiniBle m=h.mini;BluetoothDevice device=BluetoothAdapter.getDefaultAdapter().getRemoteDevice(A);
  BluetoothGatt g=device.connectGatt(h.getApplicationContext(),false,m.callbacks);
  BluetoothGattService s=new BluetoothGattService(MiniBle.SERVICE,BluetoothGattService.SERVICE_TYPE_PRIMARY);
  s.addCharacteristic(new BluetoothGattCharacteristic(FirmwareBleLink.ID,BluetoothGattCharacteristic.PROPERTY_READ|BluetoothGattCharacteristic.PROPERTY_WRITE,BluetoothGattCharacteristic.PERMISSION_READ|BluetoothGattCharacteristic.PERMISSION_WRITE));
  Shadows.shadowOf(g).addDiscoverableService(s);g.discoverServices();
  // This fixture injects every ATT completion explicitly; do not echo writes
  // as notifications from Robolectric's synchronous generic GATT callback.
  Shadows.shadowOf(g).setGattCallback(new BluetoothGattCallback(){});
  m.gatt=g;m.retryDevice=device;m.ready=true;m.physicalConnected=true;m.userDetached=false;m.firmwareVersion="BrainRing_Arena_0.2.16_OTA2_LOCAL_"+VERSION;
  h.game.phase=Game.READING;
 }
 static void respond(MainActivity h,int op,int state,int pending,int phase){
  FirmwareBleLink l=h.mini.ota;assertNotNull("expected BLE op "+op,l);assertNotNull(l.sent);assertEquals(op,l.sent[1]&255);
  respondFrame(h,op,status(state,pending,phase));
 }
 static void respondFrame(MainActivity h,int op,byte[] b){
  FirmwareBleLink l=h.mini.ota;assertNotNull("expected BLE op "+op,l);assertEquals(op,l.sent[1]&255);
  b[2]=(byte)l.seq;b[3]=(byte)(l.seq>>8);b[14]=1;FirmwareFile.word(b,15,l.nonce);l.wrote(0);l.readDone(b,0);
 }
 static void capability(MainActivity h){respond(h,16,3,0,0xe1);}
 static byte[] identity(String mac){byte[] b=status(0,0,0);System.arraycopy(ManualUpdatePlan.decodeMac(mac),0,b,5,6);return b;}
 static byte[] evidence(boolean bound,int release,int boot){byte[] b=status(0,0,0);b[5]=(byte)(bound?1:0);FirmwareFile.word(b,6,release);FirmwareFile.word(b,10,boot);return b;}

 @Test public void actualButtonStartPersistsBeforeWriteAndAfterLostAckOnlyReads()throws Exception{
  ActivityController<MainActivity> one=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=one.get();a.otaNotice.stop();connect(a);
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_SEND;p.buttonTarget=TARGET;p.controllerRelease=VERSION;p.address=A;p.expires=System.currentTimeMillis()+120000;
  p.sendButtons();respond(a,16,3,2,49);respond(a,17,3,2,49);
  assertEquals(ManualUpdatePlan.BUTTON_WAIT,p.phase);assertEquals(27,a.mini.ota.sent[1]&255);
  OtaCommandJournal j=new OtaCommandJournal(a);
  assertEquals(OtaCommandJournal.Phase.SUBMITTED_UNKNOWN,j.read(OtaCommandJournal.Kind.BUTTON_START,A).phase);
  assertEquals(ManualUpdatePlan.BUTTON_WAIT,new org.json.JSONObject(p.prefs().getString(ManualUpdatePlan.KEY,"")).getInt("phase"));
  // Simulate a disconnect after the command was submitted, before its acknowledgement.
  a.mini.ota.disconnected();
  assertEquals(ManualUpdatePlan.BUTTON_WAIT,p.phase);assertFalse(p.sending);
  Bundle saved=new Bundle();one.saveInstanceState(saved).pause().stop().destroy();
  ActivityController<MainActivity> two=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=two.get();b.otaNotice.stop();connect(b);
  try{
   ManualUpdatePlan restored=b.otaNotice.manual;assertEquals(ManualUpdatePlan.BUTTON_WAIT,restored.phase);
   restored.notBefore=0;restored.pollButtons();respond(b,16,6,2,42);respond(b,17,6,2,42);
   assertEquals(ManualUpdatePlan.BUTTON_WAIT,restored.phase);assertNull(b.mini.ota);
   restored.pollButtons();respond(b,16,3,1,46);respond(b,17,3,1,46);
   assertFalse(restored.active());assertTrue(restored.message.contains("не підтверджено"));
   assertEquals(OtaCommandJournal.Phase.OBSERVED,j.read(OtaCommandJournal.Kind.BUTTON_START,A).phase);
   assertEquals(1,j.read(OtaCommandJournal.Kind.BUTTON_START,A).pending);
  }finally{b.finish();two.pause().stop().destroy();}
 }

 @Test public void actualActivationWritesJournalBeforeCommitAndAckIsNotSuccess()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  try{
   ManagedUpdateScreen screen=new ManagedUpdateScreen(a);screen.expectedRelease=TARGET;screen.open();
   respond(a,16,10,0,0);respond(a,17,10,0,0);
   screen.attemptedToken=123;
   screen.command(24);respond(a,16,10,0,0);
   assertEquals(24,a.mini.ota.sent[1]&255);
   OtaCommandJournal j=new OtaCommandJournal(a);
   assertEquals(OtaCommandJournal.Phase.SUBMITTED_UNKNOWN,j.read(OtaCommandJournal.Kind.ACTIVATE,A).phase);
   respond(a,24,7,0,0);
   assertTrue(screen.committed);assertEquals(OtaCommandJournal.Phase.ACCEPTED,j.read(OtaCommandJournal.Kind.ACTIVATE,A).phase);
   assertEquals(0,j.read(OtaCommandJournal.Kind.ACTIVATE,A).observedRelease);
   screen.closeOperation();screen.dialog.dismiss();
  }finally{a.finish();c.pause().stop().destroy();}
 }
 @Test public void restoredButtonWaitRequiresExactPositiveTarget()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();
  try{
   ManualUpdatePlan m=a.otaNotice.manual;m.phase=ManualUpdatePlan.BUTTON_WAIT;m.address=A;m.controllerRelease=VERSION;m.buttonTarget=0;m.appTarget=500;m.expires=System.currentTimeMillis()+60000;m.save();
   ManualUpdatePlan r=new ManualUpdatePlan(a);r.restore();assertFalse(r.active());
  }finally{a.finish();c.pause().stop().destroy();}
 }

 @Test public void exactTargetSetAndEvidenceSurviveRecreationWithoutResubmission()throws Exception{
  String m1="020304050607",m2="020304050608",m3="020304050609";
  ActivityController<MainActivity> one=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=one.get();a.otaNotice.stop();connect(a);
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_SEND;p.buttonTarget=TARGET;p.controllerRelease=VERSION;p.address=A;p.expires=System.currentTimeMillis()+120000;
  p.sendButtons();capability(a);respond(a,17,3,3,49);
  assertEquals(255,a.mini.ota.sent[4]&255);byte[] header=status(0,0,0);header[5]=1;header[6]=3;respondFrame(a,41,header);
  for(String mac:new String[]{m1,m2,m3})respondFrame(a,41,identity(mac));
  OtaCommandJournal j=new OtaCommandJournal(a);OtaCommandJournal.Entry before=j.read(OtaCommandJournal.Kind.BUTTON_START,A);
  assertEquals(m1+","+m2+","+m3,before.targets);assertEquals(before.id,p.buttonJournalId);assertEquals(27,a.mini.ota.sent[1]&255);
  a.mini.ota.disconnected();Bundle saved=new Bundle();one.saveInstanceState(saved).pause().stop().destroy();
  ActivityController<MainActivity> two=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=two.get();b.otaNotice.stop();connect(b);
  try{
   ManualUpdatePlan restored=b.otaNotice.manual;assertEquals(before.id,restored.buttonJournalId);assertEquals(ManualUpdatePlan.BUTTON_WAIT,restored.phase);
   restored.pollButtons();capability(b);respond(b,17,3,1,46);
   assertArrayEquals(ManualUpdatePlan.decodeMac(m1),java.util.Arrays.copyOfRange(b.mini.ota.sent,4,10));respondFrame(b,41,evidence(true,TARGET,123));
   assertArrayEquals(ManualUpdatePlan.decodeMac(m2),java.util.Arrays.copyOfRange(b.mini.ota.sent,4,10));respondFrame(b,41,evidence(true,TARGET+1,-1));
   assertArrayEquals(ManualUpdatePlan.decodeMac(m3),java.util.Arrays.copyOfRange(b.mini.ota.sent,4,10));respondFrame(b,41,evidence(false,0,0));
   assertFalse(restored.active());assertTrue(restored.message.contains("1 із 3"));assertTrue(restored.message.contains("новіші: 1"));assertTrue(restored.message.contains("невідомі: 1"));
   OtaCommandJournal.Entry result=j.read(before.kind,A);assertEquals(before.id,result.id);
   assertEquals(m1+":"+TARGET+":123,"+m2+":"+(TARGET+1)+":4294967295,"+m3+":0:0",result.evidence);
  }finally{b.finish();two.pause().stop().destroy();}
 }
 @Test public void duplicateOrInvalidRosterDoesNotAuthorizeStart()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  try{
   ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_SEND;p.buttonTarget=TARGET;p.controllerRelease=VERSION;p.address=A;p.expires=System.currentTimeMillis()+120000;
   p.sendButtons();capability(a);respond(a,17,3,2,49);byte[] header=status(0,0,0);header[5]=1;header[6]=2;respondFrame(a,41,header);
   respondFrame(a,41,identity("020304050607"));respondFrame(a,41,identity("020304050607"));
   assertFalse(p.active());assertNull(a.mini.ota);assertNull(new OtaCommandJournal(a).read(OtaCommandJournal.Kind.BUTTON_START,A));
  }finally{a.finish();c.pause().stop().destroy();}
 }
 @Test public void targetValidationSupportsFullCapacityWithoutDuplicateOrMulticast(){
  StringBuilder b=new StringBuilder();for(int i=0;i<128;i++){if(i>0)b.append(',');b.append(String.format(java.util.Locale.ROOT,"0203040506%02x",i));}
  assertTrue(ButtonOtaTargets.validTargets(b.toString()));assertFalse(ButtonOtaTargets.validTargets(b+",020304050680"));assertFalse(ButtonOtaTargets.validTargets("020304050607,020304050607"));assertFalse(ButtonOtaTargets.validTargets("030304050607"));
 }

 @Test public void activationAckAfterScreenDestroyedIsRecordedWithoutResubmit()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  ManagedUpdateScreen screen=new ManagedUpdateScreen(a);screen.expectedRelease=TARGET;screen.open();
  respond(a,16,10,0,0);respond(a,17,10,0,0);screen.attemptedToken=123;
  screen.command(24);respond(a,16,10,0,0);assertEquals(24,a.mini.ota.sent[1]&255);
  assertTrue(screen.retained());MiniBle transport=a.mini;
  OtaCommandJournal j=new OtaCommandJournal(a);
  assertEquals(OtaCommandJournal.Phase.SUBMITTED_UNKNOWN,j.read(OtaCommandJournal.Kind.ACTIVATE,A).phase);
  a.finish();c.pause().stop().destroy();
  assertTrue(screen.current());assertNull(screen.host);assertNull(screen.dialog);assertNotNull(transport.ota);
  respond(a,24,7,0,0);
  assertTrue(screen.closed);assertFalse(screen.retained());assertNull(transport.gatt);assertFalse(SessionRepository.hasLiveTransport());
  assertEquals(OtaCommandJournal.Phase.ACCEPTED,j.read(OtaCommandJournal.Kind.ACTIVATE,A).phase);
  assertEquals(0,j.read(OtaCommandJournal.Kind.ACTIVATE,A).observedRelease);
  assertTrue(a.getSharedPreferences("demo",0).getString("otaActivationReceipt:"+A,"").contains("Перевірте версію"));
 }
 @Test public void activationLostAckAfterRecreationRemainsUnknown()throws Exception{
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=first.get();a.otaNotice.stop();connect(a);
  // ShadowBluetoothGatt echoes outgoing bytes as a synthetic read. This fixture
  // delivers controller responses explicitly; suppress the synthetic callbacks.
  Shadows.shadowOf(a.mini.gatt).setGattCallback(new BluetoothGattCallback(){});
  ManagedUpdateScreen screen=new ManagedUpdateScreen(a);screen.expectedRelease=TARGET;screen.open();
  respond(a,16,10,0,0);respond(a,17,10,0,0);screen.attemptedToken=123;
  screen.command(24);respond(a,16,10,0,0);FirmwareBleLink link=a.mini.ota;
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();assertTrue(screen.current());
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=second.get();b.otaNotice.stop();
  try{
   assertSame(a.mini,b.mini);assertSame(screen,ManagedUpdateScreen.get(b));assertSame(b.mini.diagnostics(),link,b.mini.ota);
   assertSame(b,screen.host);assertFalse(screen.dialog.getButton(-1).isEnabled());
   Shadows.shadowOf(Looper.getMainLooper()).idleFor(11,java.util.concurrent.TimeUnit.SECONDS);
   assertFalse(screen.retained());assertFalse(screen.committed);assertNull(b.mini.ota);
   OtaCommandJournal j=new OtaCommandJournal(b);
   assertEquals(OtaCommandJournal.Phase.SUBMITTED_UNKNOWN,j.read(OtaCommandJournal.Kind.ACTIVATE,A).phase);
   assertNull(j.beforeSend(OtaCommandJournal.Kind.ACTIVATE,A,TARGET,null));
   assertTrue(screen.label.getText().toString().contains("не підтверджено"));
  }finally{screen.closeOperation();screen.dialog.dismiss();b.finish();second.pause().stop().destroy();}
 }
 @Test public void exactLiveStagePlanSurvivesRecreationButCannotRestoreWithoutRunner(){
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=first.get();a.otaNotice.stop();connect(a);
  org.robolectric.Shadows.shadowOf((android.app.Application)a.getApplicationContext()).grantPermissions(android.Manifest.permission.NEARBY_WIFI_DEVICES);
  ManualUpdatePlan plan=a.otaNotice.manual;plan.phase=ManualUpdatePlan.LAMP_DOWNLOAD;plan.address=A;plan.lampTarget=TARGET;plan.controllerRelease=TARGET;plan.expires=System.currentTimeMillis()+120000;plan.save();
  LocalWifiUpdater stage=new LocalWifiUpdater(a,1,TARGET);assertTrue(stage.register());stage.confirmed=true;assertTrue(stage.promote());
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();assertTrue(stage.current());
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=second.get();b.otaNotice.stop();
  try{
   assertSame(stage,LocalWifiUpdater.get(b));assertEquals(ManualUpdatePlan.LAMP_DOWNLOAD,b.otaNotice.manual.phase);
   String persisted=plan.prefs().getString(ManualUpdatePlan.KEY,"");stage.finish("cancel");
   b.otaNotice.manual.prefs().edit().putString(ManualUpdatePlan.KEY,persisted).commit();
   ManualUpdatePlan restored=new ManualUpdatePlan(b);restored.restore();assertFalse(restored.active());
  }finally{b.finish();second.pause().stop().destroy();}
 }

 // Exact historical signed archive bytes; never generate a test signature or change trust.
 static SignedFirmwareFile signedFixture()throws Exception{
  SignedFirmwareFile f=new SignedFirmwareFile(PublicUpdateFixtures.signedPackage());f.verifyServerSignature();return f;
 }
 static SignedFirmwareUploader signedStart(MainActivity a)throws Exception{
  a.otaNotice.stop();connect(a);
  Shadows.shadowOf(a.mini.gatt).setGattCallback(new BluetoothGattCallback(){});
  SignedFirmwareUploader u=new SignedFirmwareUploader(a);u.file=signedFixture();assertTrue(u.register());u.role=2;u.start();
  assertTrue(u.retained());assertNotNull(u.link);
  u.link.mtuDone(247,0);respond(a,16,3,0,0);assertEquals(32,u.link.sent[1]&255);return u;
 }
 static void signedOffset(MainActivity a,int op,int offset,int error){
  byte[] reply=status(3,0,0);reply[4]=(byte)error;FirmwareFile.word(reply,9,offset);respondFrame(a,op,reply);
 }
 static LocalWifiUpdater localStart(MainActivity a)throws Exception{
  a.otaNotice.stop();connect(a);
  LocalWifiUpdater u=new LocalWifiUpdater(a,1,TARGET);
  u.file=signedFixture();u.config=new byte[113];assertTrue(u.register());
  u.link=FirmwareBleLink.acquire(a.mini,u::recoverBle);assertNotNull(u.link);
  u.link.mtu=247;u.sendMetadata();capability(a);return u;
 }
 @Test public void localMetadataRejectsUnexpectedCursorBeforeSendingWifi()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=c.get();LocalWifiUpdater u=null;
  try{
   u=localStart(a);signedOffset(a,38,0,0);
   int n=u.link.sent.length-4;signedOffset(a,33,n,0);
   n+=u.link.sent.length-4;signedOffset(a,33,n,0);
   assertEquals(n,u.confirmedMeta);
   assertEquals(266,n+u.link.sent.length-4);
   signedOffset(a,33,n,0); // current nonce/sequence, final envelope chunk not committed
   assertEquals("stop before sending credentials",37,a.mini.ota.sent[1]&255);
   assertTrue(u.closed);assertFalse(u.launchIssued);assertEquals(n,u.confirmedMeta);assertEquals(n,u.at);
   signedOffset(a,37,0,0);
   assertNull(a.mini.ota);assertTrue(a.mini.connected());
  }finally{if(u!=null)u.finish(null);a.finish();c.pause().stop().destroy();}
 }
 @Test public void localWifiProgressWaitsForMatchingReplies()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=c.get();LocalWifiUpdater u=null;
  try{
   u=localStart(a);signedOffset(a,38,0,0);
   for(int at=0;at<266;){
    assertEquals(at,u.at);assertEquals(at,u.confirmedMeta);
    at+=u.link.sent.length-4;signedOffset(a,33,at,0);
   }
   assertEquals(0,u.at);assertEquals(266,u.confirmedMeta);assertFalse(u.launchIssued);
   // Field 9 stays at the envelope length during op 39, not the Wi-Fi cursor.
   signedOffset(a,39,266,0);
   assertEquals(379,u.confirmedMeta);assertTrue(u.launchIssued);assertEquals(40,u.link.sent[1]&255);
   signedOffset(a,40,0,5);assertTrue(u.closed);assertFalse(u.started);
   signedOffset(a,37,0,0);assertNull(a.mini.ota);assertTrue(a.mini.connected());
  }finally{if(u!=null)u.finish(null);a.finish();c.pause().stop().destroy();}
 }
 @Test public void localPreparationRefusalExplainsNextStepAndDoesNotCancelAnotherOwner()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
  MainActivity a=c.get();LocalWifiUpdater u=null;
  try{
   u=localStart(a);signedOffset(a,38,0,5);
   assertTrue(u.closed);assertFalse(u.ownsMetadata);assertFalse(u.launchIssued);
   assertNull(a.mini.ota);assertTrue(a.mini.connected());assertFalse(UpdateCoordinator.busy(a));
   assertTrue(a.otaNotice.preparationMessage.contains("код 5"));
   assertTrue(a.otaNotice.preparationMessage.contains("Перепідключіть"));
  }finally{if(u!=null)u.finish(null);a.finish();c.pause().stop().destroy();}
 }
 @Test public void signedBleUnsupportedReceiverStopsWithoutCancelOrActivation()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();SignedFirmwareUploader u=null;
  try{
   u=signedStart(a);signedOffset(a,32,0,5);
   assertTrue(u.closed);assertFalse(u.staged);assertFalse(u.retained());assertFalse(UpdateCoordinator.busy(a));assertNull(a.mini.ota);
   assertTrue(a.otaNotice.preparationMessage.contains("код 5"));
   assertTrue(a.otaNotice.preparationMessage.contains(".brota"));
  }finally{if(u!=null)u.finish(null);a.finish();c.pause().stop().destroy();}
 }
 @Test public void signedBleAcknowledgedCursorAndCancelSurviveActivityRecreation()throws Exception{
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=first.get();
  SignedFirmwareUploader u=signedStart(a);signedOffset(a,32,0,0);
  assertEquals(0,u.at);assertEquals(33,u.link.sent[1]&255);
  int end=u.link.sent.length-4;signedOffset(a,33,end,0);assertEquals(end,u.at);
  FirmwareBleLink link=u.link;
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  assertTrue(u.current());assertNull(u.ui());assertNull(u.dialog);
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=second.get();b.otaNotice.stop();
  try{
   assertSame(u,SignedFirmwareUploader.get(b));assertSame(link,b.mini.ota);assertSame(b,u.ui());assertEquals(end,u.at);
   int next=end+link.sent.length-4;u.cancelled=true;signedOffset(b,33,next,0);
   assertEquals(next,u.at);assertEquals(37,link.sent[1]&255);assertTrue(u.aborting);
   signedOffset(b,37,0,0);assertTrue(u.closed);assertFalse(u.staged);assertFalse(u.retained());assertNull(b.mini.ota);
  }finally{u.finish(null);b.finish();second.pause().stop().destroy();}
 }
 @Test public void signedBleOffsetMismatchDoesNotAdvanceAndDetachedCompletionRetires()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  SignedFirmwareUploader u=signedStart(a);signedOffset(a,32,0,0);
  a.finish();c.pause().stop().destroy();assertTrue(u.current());
  signedOffset(a,33,1,0);assertEquals(0,u.at);assertEquals(37,u.link.sent[1]&255);
  signedOffset(a,37,0,0);
  assertTrue(u.closed);assertFalse(u.staged);assertFalse(u.retained());assertNull(a.mini.gatt);
  assertTrue(a.getSharedPreferences("demo",0).getString("signedStageReceipt:"+A,"").contains("Зміщення"));
 }
 @Test public void importedTamperedSignatureNeverOpensBleLane()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  SignedFirmwareUploader u=new SignedFirmwareUploader(a);u.file=signedFixture();u.file.envelope[200]^=1;
  try{
   assertTrue(u.register());u.start();assertTrue(u.closed);assertNull(a.mini.ota);assertFalse(UpdateCoordinator.busy(a));
  }finally{u.finish(null);a.finish();c.pause().stop().destroy();}
 }

 @Test public void processPlanKeepsExactIdentityAndDeadlinesAcrossRecreation()throws Exception{
  ActivityController<MainActivity> first=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=first.get();a.otaNotice.stop();connect(a);
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_WAIT;p.address=A;p.controllerRelease=VERSION;p.buttonTarget=TARGET;p.expires=System.currentTimeMillis()+120000;p.phaseUntil=a.now()+30000;p.notBefore=a.now()+18000;p.save();
  String id=p.planId;long until=p.phaseUntil,earliest=p.notBefore,oldEpoch=p.operation.capture();
  Bundle saved=new Bundle();first.saveInstanceState(saved).pause().stop().destroy();
  assertNull(p.h);assertTrue(p.active());assertFalse(p.operation.current(oldEpoch));
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(3,java.util.concurrent.TimeUnit.SECONDS);
  ActivityController<MainActivity> second=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();MainActivity b=second.get();b.otaNotice.stop();
  try{
   assertSame(p,b.otaNotice.manual);assertSame(b,p.h);assertEquals(id,p.planId);assertEquals(until,p.phaseUntil);assertEquals(earliest,p.notBefore);assertFalse(p.current(oldEpoch,ManualUpdatePlan.BUTTON_WAIT));
   assertNotSame(p,a.otaNotice.manual);assertEquals(TARGET,p.buttonTarget);
  }finally{p.finish("test");b.finish();second.pause().stop().destroy();}
 }
 @Test public void expiredDetachedPlanCannotStartOnReturn()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_WAIT;p.address=A;p.controllerRelease=VERSION;p.buttonTarget=TARGET;p.expires=System.currentTimeMillis()+2000;p.phaseUntil=a.now()+1000;p.save();
  a.finish();c.pause().stop().destroy();assertNull(p.h);
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(3,java.util.concurrent.TimeUnit.SECONDS);
  assertFalse(p.active());assertFalse(a.getSharedPreferences("demo",0).contains(ManualUpdatePlan.KEY));
 }
 @Test public void detachedStageCompletionScopedToOriginalPlanId()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.LAMP_DOWNLOAD;p.address=A;p.lampTarget=p.controllerRelease=TARGET;p.expires=System.currentTimeMillis()+120000;p.save();
  String id=p.planId;
  a.finish();c.pause().stop().destroy();assertNull(p.h);
  ManualUpdatePlan.detachedStageResult(a,java.util.UUID.randomUUID().toString(),A,1,TARGET);assertTrue(p.active());
  ManualUpdatePlan.detachedStageResult(a,id,A,2,TARGET);assertTrue(p.active());
  ManualUpdatePlan.detachedStageResult(a,id,A,1,TARGET-1);assertTrue(p.active());
  ManualUpdatePlan.detachedStageResult(a,id,A,1,TARGET);assertFalse(p.active());assertFalse(a.getSharedPreferences("demo",0).contains(ManualUpdatePlan.KEY));
 }
 @Test public void persistedPhaseDeadlineCannotBeExtendedByRestore()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();
  try{
   ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_WAIT;p.address=A;p.controllerRelease=VERSION;p.buttonTarget=TARGET;p.expires=System.currentTimeMillis()+120000;p.phaseUntil=a.now()+20000;p.notBefore=a.now()+8000;p.save();
   String id=p.planId;long until=p.phaseUntil;
   ManualUpdatePlan restored=new ManualUpdatePlan(a);restored.restore();assertTrue(restored.active());assertEquals(id,restored.planId);assertTrue(restored.phaseUntil<=until+100);
   org.json.JSONObject raw=new org.json.JSONObject(p.prefs().getString(ManualUpdatePlan.KEY,""));raw.put("phaseExpires",System.currentTimeMillis()-1);p.prefs().edit().putString(ManualUpdatePlan.KEY,raw.toString()).commit();
   ManualUpdatePlan expired=new ManualUpdatePlan(a);expired.restore();assertFalse(expired.active());
  }finally{a.otaNotice.manual.finish("test");a.finish();c.pause().stop().destroy();}
 }
 @Test public void preflightRetirementDoesNotSendButtonStart()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  Shadows.shadowOf(a.mini.gatt).setGattCallback(new BluetoothGattCallback(){});
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_SEND;p.address=A;p.controllerRelease=VERSION;p.buttonTarget=TARGET;p.expires=System.currentTimeMillis()+120000;p.save();
  p.sendButtons();respond(a,16,3,2,49);assertEquals(17,a.mini.ota.sent[1]&255);assertTrue(p.sending);
  FirmwareBleLink old=a.mini.ota;a.finish();c.pause().stop().destroy();
  assertFalse(p.active());assertFalse(old.active);assertNull(new OtaCommandJournal(a).read(OtaCommandJournal.Kind.BUTTON_START,A));
 }

 @Test public void lateStageResultCannotAdvanceOrCancelNewPlan()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  try{
   ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.LAMP_DOWNLOAD;p.address=A;p.lampTarget=p.controllerRelease=TARGET;p.expires=System.currentTimeMillis()+120000;p.save();
   LocalWifiUpdater old=new LocalWifiUpdater(a,1,TARGET);assertTrue(old.register());
   String previous=p.planId;p.finish("old plan");
   p.phase=ManualUpdatePlan.LAMP_DOWNLOAD;p.address=A;p.lampTarget=p.controllerRelease=TARGET;p.expires=System.currentTimeMillis()+120000;p.save();
   assertNotEquals(previous,p.planId);old.finish("old failure");
   assertEquals(ManualUpdatePlan.LAMP_DOWNLOAD,p.phase);
   p.stageResult(previous,A,1,TARGET,TARGET,true,null);assertEquals(ManualUpdatePlan.LAMP_DOWNLOAD,p.phase);
   p.stageResult(p.planId,B,1,TARGET,TARGET,true,null);assertEquals(ManualUpdatePlan.LAMP_DOWNLOAD,p.phase);
   p.stageResult(p.planId,A,1,TARGET-1,TARGET,true,null);assertEquals(ManualUpdatePlan.LAMP_DOWNLOAD,p.phase);
   p.stageResult(p.planId,A,1,TARGET,TARGET,true,null);assertEquals(ManualUpdatePlan.LAMP_INSTALL,p.phase);
  }finally{a.otaNotice.manual.finish("test");a.finish();c.pause().stop().destroy();}
 }
 @Test public void expiredPreparationCannotAuthorizeNextMutation()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  try{
   ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.LAMP_DOWNLOAD;p.address=A;p.lampTarget=p.controllerRelease=TARGET;p.expires=System.currentTimeMillis()+120000;p.phaseUntil=a.now()+1000;p.save();
   Shadows.shadowOf(Looper.getMainLooper()).idleFor(2,java.util.concurrent.TimeUnit.SECONDS);
   p.stageResult(p.planId,A,1,TARGET,TARGET,true,null);assertFalse(p.active());assertNull(ManagedUpdateScreen.get(a));
  }finally{a.otaNotice.manual.finish("test");a.finish();c.pause().stop().destroy();}
 }
 @Test public void detachedPhaseExpiryPrecedesWholePlanExpiry()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.otaNotice.stop();connect(a);
  ManualUpdatePlan p=a.otaNotice.manual;p.phase=ManualUpdatePlan.BUTTON_WAIT;p.address=A;p.buttonTarget=TARGET;p.controllerRelease=VERSION;p.expires=System.currentTimeMillis()+120000;p.phaseUntil=a.now()+1000;p.save();
  a.finish();c.pause().stop().destroy();assertTrue(p.active());
  Shadows.shadowOf(Looper.getMainLooper()).idleFor(2,java.util.concurrent.TimeUnit.SECONDS);
  assertFalse(p.active());
 }
}
