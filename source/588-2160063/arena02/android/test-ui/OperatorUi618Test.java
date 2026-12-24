package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import static org.junit.Assert.*;

/** Operator's real Android entry points with a simulated lamp; no radio or OTA writes. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w360dp-h800dp-mdpi",instrumentedPackages={"com.quizbuzzer.kolyademo"},
        shadows=OperatorUi618Test.CatalogueFixture.class)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class OperatorUi618Test {
 private ActivityController<MainActivity> c;
 private MainActivity a;
 @Before public void open(){CatalogueFixture.offline=true;CatalogueFixture.reads.set(0);c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();a.otaNotice.stop();}
 @After public void close(){a.mini.ready=a.mini.physicalConnected=false;c.pause().stop().destroy();}
 private static TextView find(View v,String label){return ActivitySmokeTest.findText(v,label);}
 private TextView must(View v,String label){TextView result=find(v,label);assertNotNull(label,result);return result;}
 private void devices(){a.selectTab(3);assertEquals(1,a.settingsSection);}
 @Test public void phoneSearchCopySharesTheIndicatorCenter(){
  a.mini.scanning=true;a.build();
  for(TextView t:new TextView[]{must(a.root,"Шукаємо лампу"),must(a.root,"Тримайте телефон поруч із увімкненою лампою."),a.miniStatus})
   assertEquals(Gravity.CENTER_HORIZONTAL,t.getGravity()&Gravity.HORIZONTAL_GRAVITY_MASK);
  assertNotNull(find(a.root,"Скасувати пошук"));
  String kit="AA:BB:CC:DD:EE:FA";
  a.getSharedPreferences("demo",0).edit().putString("controllerAddress",kit).putBoolean("rememberController",true).commit();
  a.mini.retryDevice=android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice(kit);a.build();
  assertEquals(Gravity.CENTER_HORIZONTAL,must(a.root,"Відновлюємо зв’язок").getGravity()&Gravity.HORIZONTAL_GRAVITY_MASK);
  a.mini.scanning=false;
 }
 @Test public void oldSavedDisclosureNeverReopensAndBackgroundResetsIt(){
  a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();
  devices();
  assertNull(find(a.root,"Діагностика"));assertTrue(must(a.root,"Технічні налаштування").performClick());
  assertNotNull(find(a.root,"Діагностика"));
  a.build();assertNotNull(find(a.root,"Діагностика")); // status redraw in the foreground
  c.pause().stop().restart().start().resume();
  devices();assertNull(find(a.root,"Діагностика"));assertNotNull(find(a.root,"Технічні налаштування"));
 }
 @Test public void helpCanBeOpenedFromDevicesAndSearchesTheNewSafetyArticle(){
  devices();View entry=HelpPreviewTest.byDescription(a.root,"Довідка");assertNotNull(entry);entry.performClick();
  android.app.Dialog help=org.robolectric.shadows.ShadowDialog.getLatestDialog();assertTrue(help.isShowing());
  View tree=help.getWindow().getDecorView();View tile=must(tree,"Запит доступу від браузера");
  while(!tile.isClickable()&&tile.getParent() instanceof View)tile=(View)tile.getParent();
  assertTrue(tile.performClick());Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertTrue(HelpPreviewTest.shows(tree,"не надає доступу"));help.dismiss();
  KnowledgeBase kb=HelpScreen.load(a);assertFalse(kb.search("brota").isEmpty());
  assertTrue(kb.find("Оновлення ПЗ").plain().contains("З файлу .brota"));
  assertFalse(kb.find("Оновлення ПЗ").plain().contains("Додаткові параметри"));
 }
 static View tapLabel(View root,String text){
  View view=find(root,text);assertNotNull(text,view);
  while(!view.isClickable()&&view.getParent() instanceof View)view=(View)view.getParent();
  assertTrue(text,view.performClick());return view;
 }
 @Test public void opensFromDevicesAndRetriesOfflineSafely() throws Exception {
  devices();tapLabel(a.root,"Оновлення");SoftwareUpdateScreen s=a.softwareUpdates;assertNotNull(s);
  View tree=s.dialog.getWindow().getDecorView();
  RehearsalScreenTest.await(()->!s.appChecking&&s.appError);
  assertEquals("Не вдалося перевірити",s.status.getText().toString());
  assertTrue(s.statusHint.getText().toString().contains("інтернет"));
  assertFalse(s.appVersion.getText().toString().contains("актуально"));
  assertNull(find(tree,"Додаткові параметри"));assertNull(find(tree,"З файлу .brota"));
  assertNotNull(find(tree,"Компоненти"));
  assertTrue(CatalogueFixture.reads.get()>0);

  CatalogueFixture.offline=false;
  assertTrue(must(tree,"Перевірити оновлення").performClick());
  RehearsalScreenTest.await(()->!s.appChecking&&s.appNew());
  assertEquals("Доступне оновлення застосунку",s.status.getText().toString());
  assertEquals("Оновити застосунок",s.primary.getText().toString());
  assertNull(a.mini.ota);assertFalse(a.otaNotice.manual.active());s.close();
 }
 /** The actual view entry checks the catalogue, but never contacts OTA. */
 @Implements(value=ReleaseAssetSource.class,isInAndroidSdk=false)
 public static class CatalogueFixture {
  static volatile boolean offline=true;
  static final java.util.concurrent.atomic.AtomicInteger reads=new java.util.concurrent.atomic.AtomicInteger();
  @Implementation protected static javax.net.ssl.HttpsURLConnection open(String route,int connect,int read) throws java.io.IOException {
   if(!AppUpdateCatalog.ROUTE.equals(route))throw new java.io.IOException("Only the test app catalogue is available");
   reads.incrementAndGet();
   if(offline)throw new java.io.IOException("Offline fixture");
   int next=AppUpdateCatalog.installed(org.robolectric.RuntimeEnvironment.getApplication())+1;
   final byte[] json=("{\"schema\":1,\"package\":\""+LegacyBrainRing.CURRENT_PACKAGE+"\",\"versionCode\":"+next+",\"versionName\":\"0.8.0\","
     +"\"path\":\"/bootstrap/BrainRing_0.8.0_Android"+next+".apk\",\"sha256\":\""+new String(new char[64]).replace('\0','0')+"\"}")
     .getBytes(java.nio.charset.StandardCharsets.UTF_8);
   return new javax.net.ssl.HttpsURLConnection(new java.net.URL("https://fixture.invalid/catalogue")) {
    @Override public int getResponseCode(){return 200;}
    @Override public int getContentLength(){return json.length;}
    @Override public java.io.InputStream getInputStream(){return new java.io.ByteArrayInputStream(json);}
    @Override public String getCipherSuite(){return "TEST";}
    @Override public java.security.cert.Certificate[] getLocalCertificates(){return null;}
    @Override public java.security.cert.Certificate[] getServerCertificates(){return null;}
    @Override public void connect(){}
    @Override public void disconnect(){}
    @Override public boolean usingProxy(){return false;}
   };
  }
 }
 @Test public void tappingTheNotificationNeverGrantsButExplicitMatchingApprovalDoes() throws android.app.PendingIntent.CanceledException {
  a.mini.ready=a.mini.physicalConnected=true;
  Shadows.shadowOf(a.getApplication()).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
  a.updateSessionLease().repository.accessNotifications.pending(25);
  android.app.NotificationManager manager=a.getSystemService(android.app.NotificationManager.class);
  android.app.PendingIntent open=null;
  for(android.service.notification.StatusBarNotification item:manager.getActiveNotifications())
   if(AccessNotifications.CHANNEL.equals(item.getNotification().getChannelId()))open=item.getNotification().contentIntent;
  assertNotNull(open);
  open.send();android.content.Intent tap=Shadows.shadowOf(a.getApplication()).getNextStartedActivity();
  assertNotNull(tap);assertEquals(AccessNotifications.OPEN,tap.getAction());
  a.mini.commands.clear();c.newIntent(tap);
  byte[] approve=BrowserAccessFrame.decision(BrowserAccessFrame.APPROVE,25);
  for(byte[] command:a.mini.commands)assertFalse(java.util.Arrays.equals(command,approve));
  byte[] frame=WifiSettings.packet(0,0,0);frame[0]=0x67;frame[2]=3;frame[3]=(byte)BrowserAccessFrame.SUMMARY;
  frame[4]=1;frame[5]=25;frame[9]=(byte)0x6d;frame[10]=0x16;frame[11]=1;MiniPacket.checksum(frame);
  a.mini.listener.settings(frame);AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();assertTrue(prompt.isShowing());
  must(prompt.getWindow().getDecorView(),"Дозволити").performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertArrayEquals(approve,a.mini.commands.peekLast());
 }
 @Test public void accessPanelShowsOneReadableCodeAndLaterDoesNotAuthorize(){
  a.mini.ready=a.mini.physicalConnected=true;
  byte[] frame=WifiSettings.packet(0,0,0);frame[0]=0x67;frame[2]=3;frame[3]=(byte)BrowserAccessFrame.SUMMARY;
  frame[4]=1;frame[5]=12;frame[9]=(byte)0x6d;frame[10]=0x16;MiniPacket.checksum(frame); // 5741
  a.mini.listener.settings(frame);AlertDialog prompt=ShadowAlertDialog.getLatestAlertDialog();assertTrue(prompt.isShowing());
  View tree=prompt.getWindow().getDecorView();TextView code=must(tree,"5741");assertEquals("Код: 5, 7, 4, 1",code.getContentDescription());
  a.mini.commands.clear();must(tree,"Пізніше").performClick();Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertFalse(prompt.isShowing());
  for(byte[] command:a.mini.commands)assertFalse(java.util.Arrays.equals(command,BrowserAccessFrame.decision(BrowserAccessFrame.APPROVE,12)));
 }
}
