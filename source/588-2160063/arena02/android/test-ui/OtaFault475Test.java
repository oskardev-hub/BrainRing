package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import org.json.JSONObject;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class OtaFault475Test {
 ActivityController<MainActivity> c;MainActivity a;ManualUpdatePlan m;
 @Before public void setup(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();a.otaNotice.stop();m=a.otaNotice.manual;a.foreground=false;}
 @After public void close(){m.finish("test");c.pause().stop().destroy();}
 void record(int phase,int app,int lamp,int button,int controller,String addr,String mac,long expires)throws Exception{
  JSONObject j=new JSONObject();j.put("phase",phase);j.put("app",app);j.put("lamp",lamp);j.put("button",button);j.put("controller",controller);j.put("address",addr);j.put("mac",mac);j.put("expires",expires);
  assertTrue(m.prefs().edit().putString(ManualUpdatePlan.KEY,j.toString()).commit());m.restore();
 }
 @Test public void negativeTargetsMustNeverAuthorize(){assertFalse(m.begin(null,-1,-1,null));assertFalse(m.active());}
 @Test public void selectedButtonWithoutReleaseMustBeRejected(){assertFalse(m.begin(null,-1,0,new byte[]{2,3,4,5,6,7}));assertFalse(m.active());}
 @Test public void restoredPlanWithMissingTargetRejected()throws Exception{record(ManualUpdatePlan.LAMP_WAIT,0,0,0,2160029,"AA:BB:CC:DD:EE:FF","",System.currentTimeMillis()+60000);assertFalse(m.active());}
 @Test public void restoredPlanWithWrongControllerIdentityRejected()throws Exception{record(ManualUpdatePlan.LAMP_WAIT,0,2160032,0,2160032,"invalid","",System.currentTimeMillis()+60000);assertFalse(m.active());}
 @Test public void restoredPlanWithNegativeAppTargetRejected()throws Exception{record(ManualUpdatePlan.APP_WAIT,-1,2160032,0,2160032,"AA:BB:CC:DD:EE:FF","",System.currentTimeMillis()+60000);assertFalse(m.active());}
 @Test public void restoredPlanWithUnboundedExpiryRejected()throws Exception{record(ManualUpdatePlan.LAMP_WAIT,0,2160032,0,2160032,"AA:BB:CC:DD:EE:FF","",System.currentTimeMillis()+86400000);assertFalse(m.active());}
 @Test public void staleAppCatalogueMustNotGrantFirmwarePermission(){m.phase=ManualUpdatePlan.LAMP;m.appTarget=0; m.lampTarget=2160032;assertFalse(m.firmwareAuthorized());}
 @Test public void validRecoveryPlanRestores()throws Exception{record(ManualUpdatePlan.LAMP_WAIT,0,2160032,2160032,2160032,"AA:BB:CC:DD:EE:FF","",System.currentTimeMillis()+60000);assertEquals(ManualUpdatePlan.LAMP_WAIT,m.phase);}
 @Test public void activationPlanPersistedBeforeCommit()throws Exception{
  m.phase=ManualUpdatePlan.LAMP_INSTALL;m.lampTarget=m.controllerRelease=2160032;m.address="AA:BB:CC:DD:EE:FF";m.expires=System.currentTimeMillis()+60000;
  assertTrue(m.armLampRestart());
  ManualUpdatePlan restored=new ManualUpdatePlan(a);restored.restore();assertEquals(ManualUpdatePlan.LAMP_WAIT,restored.phase);assertEquals(2160032,restored.lampTarget);
 }
 @Test public void rejectedCommitClearsAuthorization(){
  m.phase=ManualUpdatePlan.LAMP_WAIT;m.lampCommitRejected(12);assertFalse(m.active());assertFalse(m.prefs().contains(ManualUpdatePlan.KEY));
 }
 @Test public void failedDurableWriteCannotAuthorizeCommit()throws Exception{
  android.content.SharedPreferences original=m.prefs();
  android.content.SharedPreferences failing=(android.content.SharedPreferences)java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{android.content.SharedPreferences.class},(proxy,method,args)->{
   Object value=method.invoke(original,args);if(!method.getName().equals("edit"))return value;
   android.content.SharedPreferences.Editor editor=(android.content.SharedPreferences.Editor)value;
   return java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),new Class[]{android.content.SharedPreferences.Editor.class},(ep,em,ea)->{
    if(em.getName().equals("commit"))return false;Object result=em.invoke(editor,ea);return result==editor?ep:result;
   });
  });
  ManualUpdatePlan fault=new ManualUpdatePlan(a,failing);
  fault.phase=ManualUpdatePlan.LAMP_INSTALL;fault.lampTarget=fault.controllerRelease=2160032;fault.address="AA:BB:CC:DD:EE:FF";fault.expires=System.currentTimeMillis()+60000;
  assertFalse(fault.armLampRestart());assertFalse(fault.active());
 }
 @Test public void malformedPersistedPlansCannotResume()throws Exception{
  java.util.Random rng=new java.util.Random(475);int count=0;
  for(int i=0;i<500;i++){
   ManualUpdatePlan candidate=new ManualUpdatePlan(a);int bad=rng.nextInt(5);
   JSONObject j=new JSONObject();j.put("phase",ManualUpdatePlan.LAMP_WAIT);j.put("app",bad==0?-1:0);j.put("lamp",bad==1?0:2160032);j.put("button",bad==2?-1:2160032);j.put("controller",2160032);j.put("address",bad==3?"invalid":"AA:BB:CC:DD:EE:FF");j.put("mac","");j.put("expires",System.currentTimeMillis()+(bad==4?86400000:60000));
   if(bad==1)j.put("button",0);
   candidate.prefs().edit().putString(ManualUpdatePlan.KEY,j.toString()).commit();candidate.restore();assertFalse("invalid plan "+i,candidate.active());count++;
  }
  System.out.println("PASS "+count+" seeded malformed OTA recovery plans");
 }
}
