package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.*;import android.view.*;import android.widget.*;import android.app.AlertDialog;
import java.time.Duration;
import org.robolectric.shadows.ShadowSystemClock;
import java.nio.charset.StandardCharsets;

/** Lamp Wi-Fi window (530): password window, no needless password, step/reason status, sorted list, auto search. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WifiRework530Test {
 ActivityController<MainActivity> controller;MainActivity a;WifiScreen w;
 @Before public void start(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.mini.ready=true;a.wifiScreen.show();w=a.wifiScreen;a.mini.commands.clear();}
 @After public void end(){w.close();a.mini.ready=false;controller.pause().stop().destroy();}

 static byte[] status(int state,int enabled,int reason){byte[]p=WifiScreenTest.status(state);p[4]=(byte)enabled;p[18]=(byte)reason;MiniPacket.checksum(p);return p;}
 void network(int index,String name,int rssi,boolean secured){
  byte[] n=name.getBytes(StandardCharsets.UTF_8);
  for(int part=0;part<3;part++){byte[]p=new byte[20];p[0]=0x67;p[1]=4;p[2]=1;p[3]=(byte)index;p[4]=(byte)part;p[5]=(byte)n.length;p[6]=(byte)(rssi+128);p[7]=(byte)(secured?1:0);
   int off=part*11;if(off<n.length)System.arraycopy(n,off,p,8,Math.min(11,n.length-off));MiniPacket.checksum(p);w.receive(p);}
 }
 void saved(String name,int state,int reason){
  w.receive(status(state,1,reason));byte[]n=name.getBytes(StandardCharsets.UTF_8);
  for(int part=0;part<3;part++){byte[]p=new byte[20];p[0]=0x67;p[1]=4;p[2]=2;p[3]=(byte)part;p[4]=(byte)n.length;int off=part*14;if(off<n.length)System.arraycopy(n,off,p,5,Math.min(14,n.length-off));MiniPacket.checksum(p);w.receive(p);}
 }
 boolean sent(int op){for(byte[]p:a.mini.commands)if(p[0]==0x66&&(p[2]&255)==op)return true;return false;}
 void listResults(int count){listResults(count,0,0,0);}
 /** Scan results arrive with the lamp still in its current router state. */
 void listResults(int count,int state,int enabled,int reason){w.scanRequested=true;w.scanBaseline=1;byte[]p=status(state,enabled,reason);p[11]=(byte)count;p[12]=2;MiniPacket.checksum(p);w.receive(p);}

 @Test public void securedNetworkOpensPasswordWindowAndValidatesBeforeSending(){
  listResults(1);network(0,"Office",-60,true);
  w.list.getChildAt(0).performClick();
  assertNotNull(w.passwordDialog);assertTrue(w.passwordDialog.isShowing());assertEquals("Office",w.ssid.getText().toString());
  a.mini.commands.clear();w.dialogPassword.setText("short");w.submitPassword(w.passwordDialog);
  assertTrue(w.passwordDialog.isShowing());assertEquals(View.VISIBLE,w.passwordError.getVisibility());assertFalse(sent(1));
  w.dialogPassword.setText("correct-horse");w.submitPassword(w.passwordDialog);
  assertNull(w.passwordDialog);assertTrue(w.saving);assertTrue(sent(1)&&sent(3));
 }
 @Test public void connectedSavedNetworkIsNotAskedForPasswordAgain(){
  saved("Home",3,0);listResults(1,3,1,0);network(0,"Home",-50,true);
  a.mini.commands.clear();w.list.getChildAt(0).performClick();
  assertNull(w.passwordDialog);assertTrue(a.mini.commands.isEmpty());assertTrue(w.feedback.getText().toString().contains("вже підключена"));
 }
 @Test public void legacyAuthenticationFailureRemainsActionableWithoutClaimingWrongPassword(){
  saved("Home",4,0x01);w.buttons();
  assertEquals("Не вдалося пройти автентифікацію Wi-Fi",w.status.getText().toString());
  assertEquals(View.VISIBLE,w.newPasswordButton.getVisibility());assertEquals(View.VISIBLE,w.retryButton.getVisibility());
  listResults(1,4,1,0x01);network(0,"Home",-50,true);w.list.getChildAt(0).performClick();
  assertNotNull("an older lamp's password error still offers entry",w.passwordDialog);
 }
 @Test public void negotiationFailureAllowsRetryWithStoredPassword(){
  a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160048";
  saved("Home",4,0x06);w.buttons();
  assertEquals("Не вдалося пройти автентифікацію Wi-Fi",w.status.getText().toString());
  assertTrue(w.detail.getText().toString().contains("параметри захисту"));
  assertEquals(View.VISIBLE,w.newPasswordButton.getVisibility());assertEquals(View.VISIBLE,w.retryButton.getVisibility());
  listResults(1,4,1,0x06);network(0,"Home",-50,true);a.mini.commands.clear();
  w.list.getChildAt(0).performClick();
  assertNull(w.passwordDialog);assertTrue(sent(8));
 }
 @Test public void observedJoinBecomesSlowBeforeLampAttemptDeadline(){
  a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";
  saved("Home",2,0x10);
  assertTrue(w.detail.getText().toString().contains("з’єднується"));
  ShadowSystemClock.advanceBy(Duration.ofMillis(9000));
  w.receive(status(2,1,0x20));
  assertTrue(w.status.getText().toString().contains("затягнулося"));
  assertTrue(w.detail.getText().toString().contains("DHCP"));
  assertEquals(View.VISIBLE,w.retryButton.getVisibility());
  assertEquals(View.GONE,w.newPasswordButton.getVisibility());
 }
 @Test public void saveConfirmationDoesNotRestartAnObservedAttempt(){
  a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";
  saved("Home",4,0x02);
  // The window looks for networks by itself; its buttons wait for that search.
  w.scanRequested=false;w.buttons();a.mini.commands.clear();
  w.retryButton.performClick();
  assertTrue(w.saving);
  a.mini.commands.clear();
  w.receive(status(2,1,0x10));
  long attemptStart=w.joinSince;
  ShadowSystemClock.advanceBy(Duration.ofMillis(9000));
  saved("Home",2,0x20);
  assertFalse(w.saving);
  assertEquals(attemptStart,w.joinSince);
  assertTrue(w.status.getText().toString().contains("затягнулося"));
 }
 @Test public void deferredJoinAndNewAttemptDoNotInheritPreviousTimer(){
  a.mini.firmwareVersion="BrainRing_Arena_0.4.0_ACCESS_USB_2160047";
  saved("Home",2,0x00);
  ShadowSystemClock.advanceBy(Duration.ofSeconds(13));
  w.updateStatus();
  assertTrue(w.status.getText().toString().contains("Очікуємо"));
  w.receive(status(2,1,0x10));
  assertFalse(w.status.getText().toString().contains("затягнулося"));
  ShadowSystemClock.advanceBy(Duration.ofSeconds(9));
  w.receive(status(4,1,0x03));
  assertTrue(w.detail.getText().toString().contains("DHCP"));
  assertEquals(View.GONE,w.newPasswordButton.getVisibility());
  w.receive(status(2,1,0x10));
  assertFalse(w.status.getText().toString().contains("затягнулося"));
 }
 @Test public void cannotSelectPartialScanResultAndLosePasswordSubmission(){
  listResults(2);network(0,"Office",-55,true);
  assertEquals(1,w.list.getChildCount());assertFalse(w.list.getChildAt(0).isEnabled());
  network(1,"Home",-65,true);
  assertTrue(w.list.getChildAt(0).isEnabled());
  w.list.getChildAt(0).performClick();
  assertNotNull(w.passwordDialog);
 }
 @Test public void queueRejectionKeepsPasswordDialogOpenForRetry(){
  listResults(1);network(0,"Office",-55,true);
  w.list.getChildAt(0).performClick();
  AlertDialog dialog=w.passwordDialog;
  w.dialogPassword.setText("valid-password");
  a.mini.ready=false;
  w.submitPassword(dialog);
  assertTrue(dialog.isShowing());assertFalse(sent(1));
  assertEquals("valid-password",w.dialogPassword.getText().toString());
  assertEquals("",w.password.getText().toString());
  assertEquals(View.VISIBLE,w.passwordError.getVisibility());
  a.mini.ready=true;w.submitPassword(dialog);
  assertFalse(dialog.isShowing());assertTrue(sent(3));
 }
 @Test public void missingNetworkAndLostSignalHaveSpecificReasons(){
  saved("Home",4,0x02);assertTrue(w.detail.getText().toString().contains("не знайдено"));
  saved("Home",1,0x04);assertEquals("Зв’язок із роутером втрачено",w.status.getText().toString());
  assertTrue(w.detail.getText().toString().contains("сама підключиться"));
 }
 @Test public void disconnectedLampSearchesOnceByItself(){
  w.receive(status(0,0,0));assertTrue(sent(5));assertTrue(w.scanRequested);
  a.mini.commands.clear();w.scanRequested=false;w.receive(status(0,0,0));assertFalse("only once per opening",sent(5));
 }
 @Test public void connectedLampDoesNotStartASearch(){
  w.receive(status(3,1,0));assertFalse(sent(5));
 }
 @Test public void duplicateNamesCollapseAndStrongestComesFirst(){
  listResults(3);network(0,"Weak",-85,true);network(1,"Strong",-45,true);network(2,"Weak",-60,true);
  assertEquals(2,w.list.getChildCount());
  assertNotNull(ActivitySmokeTest.findText(w.list.getChildAt(0),"Strong"));
  assertTrue(w.list.getChildAt(0).getContentDescription().toString().startsWith("Strong."));
  assertEquals(-60,w.networks.get(1).rssi);
 }
 @Test public void closingEraseTypedPasswordInBothWindows(){
  listResults(1);network(0,"Office",-60,true);w.list.getChildAt(0).performClick();
  EditText typed=w.dialogPassword;typed.setText("secret-123");AlertDialog d=w.passwordDialog;
  w.close();assertFalse(d.isShowing());assertEquals("",typed.getText().toString());assertEquals("",w.password.getText().toString());
 }
}
