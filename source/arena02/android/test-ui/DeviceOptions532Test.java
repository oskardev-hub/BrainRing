package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.os.Looper;
import android.view.*;
import android.widget.*;
import java.time.Duration;
import org.junit.*;import static org.junit.Assert.*;
import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import org.robolectric.shadows.ShadowAlertDialog;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class DeviceOptions532Test {
 ActivityController<MainActivity> controller;MainActivity a;
 @Before public void start(){controller=Robolectric.buildActivity(MainActivity.class).setup();a=controller.get();a.mini.ready=true;a.mini.profilesAvailable=true;a.mini.commands.clear();}
 @After public void finish(){a.mini.ready=false;controller.pause().stop().destroy();}
 static TextView find(View root,String text){if(root instanceof TextView&&((TextView)root).getText().toString().contains(text))return(TextView)root;if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){TextView v=find(((ViewGroup)root).getChildAt(i),text);if(v!=null)return v;}return null;}
 @Test public void lampEntryIsReachableAndSaveDoesNotSwitchMode(){
  a.getSharedPreferences("demo",0).edit().putBoolean("advancedOpen",true).commit();a.page=2;a.settingsSection=1;a.build();TextView entry=find(a.root,"Світильник · WLED");assertNotNull(entry);View action=entry;while(!action.hasOnClickListeners()&&action.getParent() instanceof View)action=(View)action.getParent();assertTrue(action.performClick());
  EffectEditor e=a.lampScreen.editor;assertNotNull(e);assertFalse(a.controllerLampMode);e.profile().brightness=61;e.save();
  assertTrue(e.dialog.isShowing());assertNotNull(e.pending);assertEquals(0,a.mini.newLamp[2]);assertNull(a.mini.newRules);assertNull(a.mini.newEffects);assertNull(a.mini.newColors);assertFalse(a.lamp.brightness==61);
 }
 @Test public void gameProfileSaveStagesOnlyChangedSceneAndAwaitsReadback(){
  EffectEditor e=new EffectEditor(a,false);e.show();e.profile().palette=3;e.save();assertNotNull(e.pending);
  assertNotNull(a.mini.newProfiles[0]);assertNotNull(a.mini.newProfiles[1]);assertNull(a.mini.newProfiles[2]);assertNull(a.mini.newRules);assertNull(a.mini.newLamp);
  assertEquals(0,e.pending.poll());for(int i=0;i<2;i++)a.mini.lastProfiles[i]=a.mini.newProfiles[i].clone();assertEquals(0,e.pending.poll());
  e.pending.readRevision=a.mini.configReadRevision[11];a.mini.configReadRevision[11]++;assertEquals(1,e.pending.poll());e.dialog.dismiss();
 }
 @Test public void oldEffectEditorCannotApplyAfterReconnect(){EffectEditor e=new EffectEditor(a,false);e.show();e.profile().brightness=42;a.mini.connectionGeneration++;e.save();assertNull(e.pending);assertNull(a.mini.newProfiles[0]);assertTrue(e.dialog.isShowing());}
 @Test public void inactiveEffectDraftRemainsLocalWithoutRewritingControllerScene(){
  EffectEditor e=new EffectEditor(a,false);e.show();int selected=e.leds.effects[0],other=selected==0?1:0;e.leds.profiles[0][other].speed=13;e.save();
  assertEquals(13,a.led.profiles[0][other].speed);assertEquals(selected,a.led.effects[0]);assertNull(a.mini.newProfiles[0]);assertNull(a.mini.newRules);assertNull(e.pending);
 }
 @Test public void indicatorPacketDoesNotContainRulesOrScores(){
  a.mini.indicatorCharacteristic=a.mini.indicatorCapability=true;byte[] p=MiniPacket.packet(0x74,0);p[2]=1;p[3]=2;p[4]=81;p[5]=100;MiniPacket.checksum(p);
  assertTrue(MiniPacket.configValid(p,0x74));DeviceSettingsRequest request=DeviceSettingsRequest.begin(a.mini,null,p,null);assertNotNull(request);assertEquals(0x74,a.mini.commands.peekFirst()[0]);assertNull(a.mini.newRules);assertNull(a.mini.newColors);
  p[6]=1;MiniPacket.checksum(p);assertFalse(MiniPacket.configValid(p,0x74));
 }
 @Test public void explicitRetryMayRepeatRejectedIndicatorAfterOperatorResolvesCause(){
  a.mini.indicatorCharacteristic=a.mini.indicatorCapability=true;byte[] p=MiniPacket.packet(0x74,0);p[2]=1;p[3]=2;p[4]=81;p[5]=100;MiniPacket.checksum(p);
  a.mini.lastRejectedBody=p.clone();a.mini.lastRejectedKind=4;
  assertNotNull(DeviceSettingsRequest.begin(a.mini,null,p,null));assertNull(a.mini.lastRejectedBody);assertEquals(-1,a.mini.lastRejectedKind);assertArrayEquals(p,a.mini.commands.peekFirst());
 }
 @Test public void storageNackIsTerminalEvenWhenIndicatorCacheAlreadyMatches(){
  a.mini.indicatorCharacteristic=a.mini.indicatorCapability=true;byte[] p=MiniPacket.packet(0x74,0);p[2]=1;p[3]=2;p[4]=81;p[5]=100;MiniPacket.checksum(p);
  a.mini.lastIndicator=p.clone();DeviceSettingsRequest request=DeviceSettingsRequest.begin(a.mini,null,p,null);assertNotNull(request);
  a.mini.inFlight=p.clone();a.mini.inFlightKind=4;a.mini.lastSent=84;a.mini.awaitingAck=true;
  a.mini.notifyAck(new byte[]{0x45,4,84,0,2});
  assertEquals(-1,request.poll());assertTrue(request.error.contains("не підтвердила"));
 }
 @Test public void realArenaZeroPointAndShortTimerReadbackRemainsDecodable(){
  Game arena=new Game();arena.points=0;arena.seconds=3;
  assertTrue(MiniPacket.configValid(MiniPacket.rules(arena),0x47));assertTrue(MiniPacket.configValid(MiniPacket.effects(arena,new LedSettings()),0x46));
  arena.seconds=2;assertFalse(MiniPacket.configValid(MiniPacket.effects(arena,new LedSettings()),0x46));arena.points=21;assertFalse(MiniPacket.configValid(MiniPacket.rules(arena),0x47));
 }
 @Test public void staleRoleDialogCannotBindReplacementButton(){
  WirelessScreen screen=a.wirelessScreen;screen.rows[0]=new byte[20];screen.rows[0][8]=2;screen.chooseRole(0);AlertDialog picker=ShadowAlertDialog.getLatestAlertDialog();a.mini.commands.clear();screen.rows[0][8]=3;ListView list=picker.getListView();list.performItemClick(list.getAdapter().getView(0,null,list),0,0);assertTrue(a.mini.commands.isEmpty());
 }
 @Test public void teamRenameIsPublishedOnlyAfterControllerReadback(){
  a.mini.suiteAvailable=a.mini.namesAvailable=true;String original=a.game.names[0];a.teamOptions(0);AlertDialog d=ShadowAlertDialog.getLatestAlertDialog();Shadows.shadowOf(Looper.getMainLooper()).idle();EditText input=SoundUi532Test.first(d.getWindow().getDecorView(),EditText.class);input.setText("Updated team");d.getButton(-1).performClick();
  assertEquals(original,a.game.names[0]);assertTrue(d.isShowing());assertFalse(d.getButton(-1).isEnabled());
  byte[] name="Updated team".getBytes(java.nio.charset.StandardCharsets.UTF_8),frame=new byte[name.length+2];frame[0]=0x4e;frame[1]=0;System.arraycopy(name,0,frame,2,name.length);new ControllerEvents(a).settings(frame);a.mini.commands.clear();Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(350));assertEquals("Updated team",a.game.names[0]);assertFalse(d.isShowing());
 }
}
