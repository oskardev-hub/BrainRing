package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.*;import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WifiScreenTest {
 ActivityController<MainActivity> controller;MainActivity a;
 @Before public void start(){controller=Robolectric.buildActivity(MainActivity.class).setup();a=controller.get();a.mini.ready=true;}
 @After public void end(){a.wifiScreen.close();a.artNetScreen.close();a.lampScreen.close();a.mini.ready=false;controller.pause().stop().destroy();}
 static byte[] status(int state){byte[]p=new byte[20];p[0]=0x67;p[1]=4;p[3]=(byte)state;p[4]=1;p[6]=(byte)192;p[7]=(byte)168;p[8]=1;p[9]=20;p[10]=78;p[14]=(byte)0xa7;MiniPacket.checksum(p);return p;}
 static void savedNetwork(WifiScreen w,String ssid){w.receive(status(3));byte[]name=ssid.getBytes(java.nio.charset.StandardCharsets.UTF_8);for(int part=0;part<3;part++){byte[]p=new byte[20];p[0]=0x67;p[1]=4;p[2]=2;p[3]=(byte)part;p[4]=(byte)name.length;int off=part*14;if(off<name.length)System.arraycopy(name,off,p,5,Math.min(14,name.length-off));MiniPacket.checksum(p);w.receive(p);}}
 static TextView find(View v,String text){if(v instanceof TextView&&((TextView)v).getText().toString().contains(text))return (TextView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){TextView found=find(((ViewGroup)v).getChildAt(i),text);if(found!=null)return found;}return null;}
 @Test public void browserSectionStaysAvailableWithoutAdvertisingAFakeAddress(){
  a.wifiScreen.show();WifiScreen w=a.wifiScreen;
  w.receive(status(3));w.buttons();
  assertEquals("",w.webUrl);assertEquals(View.VISIBLE,w.webButton.getVisibility());
  byte[]p=status(3);p[15]=1;MiniPacket.checksum(p);w.receive(p);w.buttons();
  assertEquals("http://192.168.1.20/arena/public",w.webUrl);
  assertEquals(View.VISIBLE,w.webButton.getVisibility());
  p=status(1);p[15]=1;MiniPacket.checksum(p);w.receive(p);w.buttons();
  assertEquals("",w.webUrl);assertEquals(View.VISIBLE,w.webButton.getVisibility());
 }
 @Test public void hydrateStatusAndCloseErasesPassword(){a.wifiScreen.show();assertTrue(a.wifiScreen.dialog.isShowing());a.mini.listener.settings(status(3));assertTrue((a.wifiScreen.status.getText().toString()+a.wifiScreen.detail.getText()).contains("192.168.1.20"));a.wifiScreen.password.setText("secret123");a.wifiScreen.close();assertEquals("",a.wifiScreen.password.getText().toString());assertFalse(a.getSharedPreferences("demo",0).getAll().containsValue("secret123"));}
 @Test public void utf8ScanSelectionAndNestedDialogCleanup(){a.wifiScreen.show();a.wifiScreen.resultsLoading=true;a.wifiScreen.resultCount=1;byte[]name="Київ WiFi".getBytes(java.nio.charset.StandardCharsets.UTF_8);for(int part=0;part<3;part++){byte[]p=new byte[20];p[0]=0x67;p[1]=4;p[2]=1;p[4]=(byte)part;p[5]=(byte)name.length;p[6]=78;p[7]=1;int off=part*11;if(off<name.length)System.arraycopy(name,off,p,8,Math.min(11,name.length-off));MiniPacket.checksum(p);a.wifiScreen.receive(p);}assertEquals(1,a.wifiScreen.list.getChildCount());a.wifiScreen.list.getChildAt(0).performClick();assertEquals("Київ WiFi",a.wifiScreen.ssid.getText().toString());assertEquals(View.GONE,a.wifiScreen.forgetButton.getVisibility());savedNetwork(a.wifiScreen,"Київ WiFi");assertEquals(View.VISIBLE,a.wifiScreen.forgetButton.getVisibility());a.wifiScreen.forgetButton.performClick();assertTrue(a.wifiScreen.confirmation.isShowing());android.app.AlertDialog nested=a.wifiScreen.confirmation;a.wifiScreen.close();assertFalse(nested.isShowing());}
 @Test public void savePacketsAndRetryAfterReject(){byte[][]ps=WifiSettings.save("TestSSID","password123",true);assertTrue(ps.length<16);for(byte[]p:ps){assertEquals(20,p.length);int sum=0;for(byte b:p)sum^=b&255;assertEquals(0,sum);}assertEquals(1,ps[0][2]);assertEquals(3,ps[ps.length-5][2]);a.wifiScreen.show();a.mini.commands.clear();a.wifiScreen.ssid.setText("TestSSID");a.wifiScreen.password.setText("password123");find(a.wifiScreen.dialog.getWindow().getDecorView(),"Зберегти та підключити").performClick();assertTrue(a.mini.commands.size()>=ps.length);a.wifiScreen.transportStatus("Лампа не прийняла зміну");assertFalse(a.wifiScreen.saving);}
 @Test public void blankPasswordDoesNotOverwriteExistingNetwork(){
  a.wifiScreen.show();a.mini.commands.clear();a.wifiScreen.ssid.setText("Home");a.wifiScreen.password.setText("");
  find(a.wifiScreen.dialog.getWindow().getDecorView(),"Зберегти та підключити").performClick();
  assertTrue(a.mini.commands.isEmpty());assertFalse(a.wifiScreen.saving);assertTrue(a.wifiScreen.feedback.getText().toString().contains("Введіть пароль"));
 }
 @Test public void disabledRouterStatusDoesNotRepeatOldScanError(){
  a.wifiScreen.show();byte[]p=status(0);p[4]=0;p[13]=3;MiniPacket.checksum(p);a.wifiScreen.receive(p);
  assertEquals("Лампа не підключена до Wi-Fi",a.wifiScreen.status.getText().toString());assertFalse(a.wifiScreen.enabled.isChecked());
 }
 @Test public void staleScanPartDoesNotPopulateANewDialog(){
  a.wifiScreen.show();WifiScreen w=a.wifiScreen;
  byte[]q=new byte[20];q[0]=0x67;q[1]=4;q[2]=1;q[5]=1;q[6]=80;q[8]='X';MiniPacket.checksum(q);
  w.receive(q);assertEquals(0,w.list.getChildCount());
 }
 @Test public void scanKeepsBusyUntilAllNetworkPartsArrive(){
  a.wifiScreen.show();WifiScreen w=a.wifiScreen;a.mini.commands.clear();w.scanRequested=true;w.scanBaseline=1;
  byte[]p=status(0);p[4]=0;p[11]=1;p[12]=2;MiniPacket.checksum(p);w.receive(p);
  assertTrue(w.resultsLoading);assertFalse(w.scanButton.isEnabled());
  byte[]name="Home".getBytes(java.nio.charset.StandardCharsets.UTF_8);
  for(int i=0;i<3;i++){byte[]q=new byte[20];q[0]=0x67;q[1]=4;q[2]=1;q[4]=(byte)i;q[5]=(byte)name.length;q[6]=80;q[7]=1;if(i==0)System.arraycopy(name,0,q,8,name.length);MiniPacket.checksum(q);w.receive(q);}
  assertFalse(w.resultsLoading);assertTrue(w.scanButton.isEnabled());assertEquals(1,w.list.getChildCount());
 }
 @Test public void metadataAndStatusTrackAddressLossAndDhcpChange(){
  LampNetwork network=new LampNetwork();
  assertFalse(network.known);
  org.json.JSONObject metadata=new org.json.JSONObject();
  try{
   metadata.put("wifiConfigured",true).put("wifiSta",true).put("ip","192.168.0.208");
   assertTrue(network.update(metadata,10));
   assertEquals("192.168.0.208",network.address);
   assertEquals(-1,network.code);
   byte[] scan=status(5);scan[5]=4;scan[16]=(byte)0xc1;scan[17]=(byte)0xd2;scan[18]=4;MiniPacket.checksum(scan);
   assertTrue(network.update(scan,20));
   assertEquals("192.168.1.20",network.address);
   assertEquals(1234,network.code);
   metadata.put("wifiSta",false).put("ip","0.0.0.0");
   assertTrue(network.update(metadata,30));
   assertTrue(network.configured);
   assertEquals("",network.address);
   metadata.put("wifiSta",true).put("ip","192.168.0.209");
   assertTrue(network.update(metadata,40));
   assertEquals("192.168.0.209",network.address);
   assertFalse(network.fresh(18041));
  }catch(org.json.JSONException e){throw new AssertionError(e);}
 }
 @Test public void openingWifiDoesNotLaunchScanAndOnlineScanKeepsWebAddress(){
  a.wifiScreen.show();WifiScreen w=a.wifiScreen;
  for(byte[] p:a.mini.commands)assertFalse(p[0]==0x66&&p[2]==5);
  byte[] p=status(5);p[15]=1;MiniPacket.checksum(p);w.receive(p);
  assertEquals("http://192.168.1.20/arena/public",w.webUrl);
  w.scanRequested=true;w.commandRejected(5,0);
  assertFalse(w.scanRequested);assertTrue(w.feedback.getText().toString().contains("пошук"));
  assertTrue(a.mini.connected());
 }
 @Test public void reopeningDoesNotCloseNewDialog(){
  a.wifiScreen.show();a.wifiScreen.show();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertNotNull(a.wifiScreen.dialog);assertTrue(a.wifiScreen.dialog.isShowing());
 }
 @Test public void nativeLampControlsUseBleAndValidate(){a.mini.firmwareVersion="3.81 Suite";a.mini.profilesAvailable=true;a.lampScreen.show();EffectEditor editor=a.lampScreen.editor;assertTrue(editor.dialog.isShowing());editor.lamp.effect=0;editor.profile().color=0xffff000f;editor.profile().brightness=70;editor.profile().speed=0;editor.save();assertNotNull(a.mini.newLamp);assertEquals(0x48,a.mini.newLamp[0]);assertEquals(0,a.mini.newLamp[2]);assertEquals(70,a.mini.newLamp[5]);assertEquals((byte)255,a.mini.newLamp[8]);assertNotNull(a.mini.newProfiles[20]);assertNotNull(a.mini.newProfiles[21]);assertEquals(0,a.mini.newProfiles[20][4]);a.lampScreen.close();}

 @Test public void packetValidationAndBroadcastReadback(){try{WifiSettings.save("x","short",true);fail();}catch(IllegalArgumentException expected){}StringBuilder s=new StringBuilder();for(int i=0;i<17;i++)s.append("ї");try{WifiSettings.save(s.toString(),"password",true);fail();}catch(IllegalArgumentException expected){}byte[]p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)255;p[4]=(byte)192;p[5]=(byte)168;p[6]=1;p[7]=100;p[8]=64;p[10]=44;p[11]=1;p[18]=(byte)64;MiniPacket.checksum(p);ArtNetSettings settings=new ArtNetSettings();assertTrue(settings.read(p));assertTrue(settings.broadcast);assertEquals(0,settings.error);a.artNetScreen.show();a.artNetScreen.receive(p);assertNull(find(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView(),"Спосіб адресування"));}
 @Test public void manualEntryOpensASeparateSsidField(){
  a.wifiScreen.show();WifiScreen w=a.wifiScreen;
  assertEquals(View.GONE,w.manual.getVisibility());assertEquals(View.VISIBLE,w.manualButton.getVisibility());
  w.manualButton.performClick();assertEquals(View.VISIBLE,w.manual.getVisibility());assertEquals(View.VISIBLE,w.ssid.getVisibility());
 }
 @Test public void unconfiguredLampIsOfferedWifiExactlyOnce(){
  a.mini.physicalConnected=true;a.mini.lampNetwork.known=true;a.mini.lampNetwork.configured=false;a.mini.lampNetwork.address="";
  a.mini.listener.lampNetworkChanged();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  assertNotNull(d);assertTrue(d.isShowing());assertNotNull(find(d.getWindow().getDecorView(),"Підключити лампу до Wi‑Fi?"));
  d.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
  a.mini.listener.lampNetworkChanged();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()==null||!org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().isShowing()?null:"again");
 }
}
