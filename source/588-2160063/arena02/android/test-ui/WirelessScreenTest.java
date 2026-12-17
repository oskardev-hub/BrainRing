package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.widget.TextView;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35}) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WirelessScreenTest {
 ActivityController<MainActivity> controller;MainActivity a;
 @Before public void before(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.mini.ready=true;}
 @After public void after(){if(a.wirelessScreen.dialog!=null)a.wirelessScreen.dialog.dismiss();a.mini.ready=false;controller.pause().stop().destroy();}
 @Test public void parkedButtonReturnsWithoutRebinding(){
  WirelessScreen s=a.wirelessScreen;a.game.resize(2);s.show();
  byte[] row=MiniPacket.packet(0x6b,0);row[2]=3;row[6]=3;row[7]=1;row[8]=2;MiniPacket.checksum(row);
  s.receive(row);int commands=a.mini.commands.size();
  assertTrue(s.labels[3].getText().toString().contains("у резерві"));
  assertTrue(s.labels[3].getText().toString().contains("На зв’язку"));
  assertTrue(s.countLabel.getText().toString().contains("У резерві: 1"));
  a.game.resize(4);s.updateLabel(3);s.updateEmpty();
  assertTrue(s.labels[3].getText().toString().contains(a.game.names[3]));
  assertFalse(s.labels[3].getText().toString().contains("у резерві"));
  assertEquals(commands,a.mini.commands.size());assertArrayEquals(row,s.rows[3]);
 }
 @Test public void voltagePresenceAndPairingUpdateWithoutReplacingRows(){
  WirelessScreen s=a.wirelessScreen;s.show();assertTrue(s.dialog.isShowing());TextView label=s.labels[15];
  byte[]p=new byte[20];p[0]=0x6b;p[1]=4;p[2]=15;p[3]=1;p[4]=15;p[5]=32;p[6]=32;p[7]=1;p[8]=2;p[14]=(byte)0x22;p[15]=0x10;MiniPacket.checksum(p);
  assertTrue(WirelessScreen.response(p));s.receive(p);assertSame(label,s.labels[15]);assertTrue(label.getText().toString().contains("4,1 В"));assertTrue(s.pairing.getText().toString().contains("Ведучий"));
  p[3]=2;p[7]=0;MiniPacket.checksum(p);s.receive(p);assertTrue(label.getText().toString().contains("Не на зв’язку"));assertTrue(s.pairing.getText().toString().contains("прив’язано"));
  p[14]^=1;assertFalse(WirelessScreen.response(p));
 }
 @Test public void protocolAndOfflineControls(){a.mini.ready=false;byte[]p=WirelessScreen.packet(1,255,3);assertEquals(0x6a,p[0]);int sum=0;for(byte b:p)sum^=b&255;assertEquals(0,sum);assertFalse(a.wirelessScreen.send(1,255,0));assertFalse(a.mini.wirelessCommand(p));}
 @Test public void estimatedPercentSleepAndAgedDataAreExplicit(){
  a.mini.ready=true;WirelessScreen s=a.wirelessScreen;s.show();byte[]p=new byte[20];p[0]=0x6b;p[1]=4;p[2]=0;p[6]=0;p[14]=(byte)(3500&255);p[15]=(byte)(3500>>8);p[17]=10;p[18]=(byte)131;MiniPacket.checksum(p);s.receive(p);
  String text=s.labels[0].getText().toString();assertTrue(text.contains("≈10%"));assertTrue(text.contains("3,5 В"));assertTrue(text.contains("Сон"));assertTrue(text.contains("Еко"));assertTrue(text.contains("10 с тому"));
  p[17]=31;MiniPacket.checksum(p);s.receive(p);text=s.labels[0].getText().toString();assertFalse(text.contains("Сон"));assertTrue(text.contains("Не на зв’язку"));
  p[14]=p[15]=0;MiniPacket.checksum(p);s.receive(p);assertTrue(s.labels[0].getText().toString().contains("заряд невідомий"));assertFalse(s.labels[0].getText().toString().contains("≈0%"));
 }
 @Test public void batteryCurveIsMonotonicAndUnknownIsNotZero(){assertEquals(-1,BatteryLevel.percent(0));assertEquals(10,BatteryLevel.percent(3500));assertEquals(100,BatteryLevel.percent(4200));int last=-1;for(int mv=2500;mv<=4500;mv++){int value=BatteryLevel.percent(mv);assertTrue(value>=last);last=value;}}
 @Test public void optionsDialogSavesValidatedThirteenByteProfile(){
  a.mini.ready=true;WirelessScreen s=a.wirelessScreen;s.show();s.rows[0]=new byte[20];s.rows[0][8]=2;byte[]p=new byte[20];p[0]=0x6d;p[1]=4;p[2]=0;int[]n={1,0,2,4,35,50,10,1,10,60,255,0,0};for(int i=0;i<13;i++)p[i+3]=(byte)n[i];MiniPacket.checksum(p);assertTrue(WirelessScreen.response(p));s.openOptions(0);s.receive(p);
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();a.mini.commands.clear();d.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertFalse(a.mini.commands.isEmpty());byte[]sent=a.mini.commands.peekLast();assertEquals(4,sent[2]);assertEquals(35,sent[8]);assertEquals(10,sent[12]);
 }
 @Test public void pendingOptionsDoNotOpenForAReplacementButton(){
  WirelessScreen s=a.wirelessScreen;s.show();s.rows[0]=new byte[20];s.rows[0][8]=2;s.openOptions(0);assertEquals(0,s.awaiting);
  s.rows[0][8]=3;byte[]p=MiniPacket.packet(0x6d,0);int[]n={1,0,2,4,35,50,10,1,10,10,255,0,0};for(int i=0;i<13;i++)p[i+3]=(byte)n[i];MiniPacket.checksum(p);s.receive(p);
  assertEquals(-1,s.awaiting);assertNull(s.optionsDialog);
 }
 @Test public void buttonMenuHasOnlyButtonActions(){
  WirelessScreen s=a.wirelessScreen;s.show();byte[] p=new byte[20];p[0]=0x6b;p[1]=4;p[6]=1;p[7]=1;p[18]=(byte)132;MiniPacket.checksum(p);s.receive(p);
  assertNull(s.dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL)==null?null: s.dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).getVisibility()==android.view.View.VISIBLE?s.dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL):null);
  assertFalse(s.description(0).contains("OTA"));a.mini.commands.clear();s.labels[0].performClick();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());
  android.widget.ListView list=d.getListView();assertEquals(4,list.getCount());
  assertEquals("Налаштування кнопки",list.getItemAtPosition(0));assertEquals("Змінити роль / замінити",list.getItemAtPosition(1));assertEquals("Діагностика кнопки",list.getItemAtPosition(2));assertEquals("Відв’язати",list.getItemAtPosition(3));assertTrue(a.mini.commands.isEmpty());d.dismiss();
 }
 @Test public void disconnectedTransportCannotKeepShowingOnline(){WirelessScreen s=a.wirelessScreen;s.show();byte[]p=new byte[20];p[0]=0x6b;p[1]=4;p[2]=0;p[6]=0;p[7]=1;p[14]=(byte)(4000&255);p[15]=(byte)(4000>>8);p[18]=(byte)136;MiniPacket.checksum(p);s.receive(p);assertTrue(s.description(0).contains("На зв’язку"));a.mini.ready=false;s.transportStatus("Відключено");assertFalse(s.description(0).contains("На зв’язку"));org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(7));assertFalse(s.description(0).contains("На зв’язку"));}
 @Test public void configuredLongSleepRemainsSleepUntilItsWindowExpires(){a.mini.ready=true;WirelessScreen s=a.wirelessScreen;byte[]p=new byte[20];p[0]=0x6b;p[1]=4;p[2]=0;p[6]=0;p[16]=(byte)0xc6;p[17]=(byte)200;p[18]=(byte)137;MiniPacket.checksum(p);s.receive(p);assertTrue(s.description(0).contains("Сон"));p[17]=(byte)200;p[18]=(byte)136;MiniPacket.checksum(p);s.receive(p);assertFalse(s.description(0).contains("Сон"));}
 @Test public void saveWaitsForMatchingReadbackAndRetainsTheEditorOnLinkLoss(){
  a.mini.ready=true;
  a.mini.physicalConnected=true;
  WirelessScreen screen=a.wirelessScreen;
  screen.show();
  screen.rows[0]=new byte[20];screen.rows[0][8]=2;
  screen.options[0]=new byte[]{1,0,2,4,35,50,10,1,10,10,(byte)255,0,0};
  screen.editOptions(0);
  android.app.AlertDialog editor=screen.optionsDialog;
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  editor.getButton(-1).performClick();
  assertTrue(editor.isShowing());
  assertFalse(editor.getButton(-1).isEnabled());

  byte[] sent=a.mini.commands.peekLast();
  byte[] readback=MiniPacket.packet(0x6d,0);
  System.arraycopy(sent,4,readback,3,13);
  readback[8]=30;
  MiniPacket.checksum(readback);
  screen.receive(readback);
  assertTrue(editor.isShowing());

  a.mini.ready=false;
  a.mini.physicalConnected=false;
  screen.transportStatus("Контролер не підключено");
  assertTrue(editor.isShowing());
  assertTrue(editor.getButton(-1).isEnabled());

  a.mini.ready=true;
  a.mini.physicalConnected=true;
  editor.getButton(-1).performClick();
  sent=a.mini.commands.peekLast();
  System.arraycopy(sent,4,readback,3,13);
  MiniPacket.checksum(readback);
  screen.receive(readback);
  assertTrue(editor.isShowing()); // Readback alone must not close before the matching write ACK.
  a.mini.commands.clear();a.mini.awaitingAck=false;screen.transportStatus("Збережено");
  assertFalse(editor.isShowing());
 }

  private byte[] roster(int slot,int role,int mac) {
    byte[] p=MiniPacket.packet(0x6b,0);
    p[2]=(byte)slot;p[6]=(byte)role;p[7]=1;p[8]=(byte)mac;
    MiniPacket.checksum(p);return p;
  }
  private void configureSlot(int mac) {
    WirelessScreen s=a.wirelessScreen;
    a.mini.physicalConnected=true;
    a.mini.firmwareVersion="BrainRing_Arena_0.2.16_ACCESS_USB_2160041";
    s.show();s.receive(roster(0,0,mac));
    byte[] v=MiniPacket.packet(0x72,0);
    v[3]=(byte)mac;
    for(int i=0;i<4;i++)v[9+i]=(byte)(2160041>>(8*i));
    MiniPacket.checksum(v);s.receive(v);
    s.options[0]=new byte[]{1,0,2,4,35,50,10,1,10,10,(byte)255,0,0};
  }
  @Test public void reopeningUnchangedRosterDoesNotMakeVisibleButtonsBlank() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);
    String first=s.labels[0].getText().toString();
    assertTrue(first.contains(a.game.names[0]));
    s.close();s.show();
    assertEquals(first,s.labels[0].getText().toString());
    assertTrue(s.labels[0].getContentDescription().toString().startsWith(first));
  }
  @Test public void clearedSlotCannotRetainThePreviousButtonsFirmwareOrProfile() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);
    s.receive(roster(0,255,0));
    assertEquals(android.view.View.GONE,s.labels[0].getVisibility());
    assertNull(s.options[0]);assertNull(s.versions[0]);
    assertEquals(0,s.versionAt[0]);
    s.receive(roster(3,0,2));
    assertEquals(1,s.updateEmpty());
    assertEquals("Версія невідома",s.versionText(3));
  }
  @Test public void oldButtonProfileCannotOpenStyleControlForAReplacement() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);s.editOptions(0);
    android.app.AlertDialog original=s.optionsDialog;
    TextView choose=ActivitySmokeTest.findText(original.getWindow().getDecorView(),"Вибрати етап гри");
    assertNotNull(choose);
    s.receive(roster(0,0,4));a.mini.commands.clear();
    choose.performClick();
    assertSame(original,org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());
    assertTrue(a.mini.commands.isEmpty());
    assertNull(s.options[0]);assertNull(s.versions[0]);
    s.close();
  }
  @Test public void retiringControllerClearsIndicatorsWithoutForgettingTheKit() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);
    a.mini.status("Лампа на зв’язку");
    a.mini.disconnect();
    assertNull(s.rows[0]);assertNull(s.options[0]);assertNull(s.versions[0]);
    assertEquals(android.view.View.GONE,s.labels[0].getVisibility());
    assertEquals(0,s.updateEmpty());
  }
  @Test public void versionCanLeadRosterAndAnOldEditorCannotFollowTheSameMacBack() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);s.editOptions(0);
    android.app.AlertDialog original=s.optionsDialog;
    byte[] version=s.versions[0].clone();
    version[3]=4;MiniPacket.checksum(version);
    s.receive(version);
    assertEquals("Версія невідома",s.versionText(0));
    s.receive(roster(0,0,4));assertArrayEquals(version,s.versions[0]);
    assertNotEquals("Версія невідома",s.versionText(0));
    s.receive(roster(0,0,2));a.mini.commands.clear();
    org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
    original.getButton(-1).performClick();
    assertTrue(a.mini.commands.isEmpty());
    assertTrue(original.isShowing());
    s.close();
  }
  @Test public void obsoleteOptionReadbackIsIgnoredAfterUnbinding() {
    WirelessScreen s=a.wirelessScreen;
    configureSlot(2);s.openOptions(0);assertEquals(0,s.awaiting);
    byte[] profile=MiniPacket.packet(0x6d,0);
    System.arraycopy(s.options[0],0,profile,3,13);MiniPacket.checksum(profile);
    s.receive(roster(0,255,0));s.receive(profile);
    assertNull(s.options[0]);
    assertNull(s.optionsDialog);
    assertEquals(-1,s.awaiting);
    s.close();
  }
}
