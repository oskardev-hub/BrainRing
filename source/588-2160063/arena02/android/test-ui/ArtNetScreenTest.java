package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.*;import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=32)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ArtNetScreenTest {
 ActivityController<MainActivity> controller;MainActivity a;View root;
 static TextView find(View v,String text){if(v instanceof TextView&&((TextView)v).getText().toString().equals(text))return (TextView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){TextView r=find(((ViewGroup)v).getChildAt(i),text);if(r!=null)return r;}return null;}
 static byte[] global(){byte[]p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)255;p[3]=1;p[4]=(byte)192;p[5]=(byte)168;p[6]=1;p[7]=50;p[8]=64;p[10]=100;p[12]=1;p[13]=(byte)192;p[14]=(byte)168;p[15]=1;p[16]=80;MiniPacket.checksum(p);return p;}
 static byte[] rgb(){byte[]p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)254;p[3]=12;p[4]=(byte)0xa5;p[5]=1;MiniPacket.checksum(p);return p;}
 void hydrate(){a.artNetScreen.receive(global());a.artNetScreen.receive(rgb());for(int i=0;i<16;i++){byte[]p=new byte[20];p[0]=0x65;p[1]=4;p[2]=(byte)i;p[3]=(byte)(i+1);p[5]=(byte)255;MiniPacket.checksum(p);a.artNetScreen.receive(p);}Shadows.shadowOf(Looper.getMainLooper()).idle();a.mini.commands.clear();}
 @Before public void setup(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();a.mini.ready=true;a.mini.physicalConnected=true;a.mini.newest=a.mini.newColors=a.mini.newEffects=a.mini.newRules=a.mini.newLamp=null;a.artNetScreen.show();Shadows.shadowOf(Looper.getMainLooper()).idle();root=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getWindow().getDecorView();}
 @After public void end(){a.artNetScreen.close();a.wifiScreen.close();a.mini.ready=false;controller.pause().stop().destroy();}
 @Test public void directOnlyAndSaveWaitsForReadback(){assertNull(find(root,"Спосіб адресування"));assertNull(find(root,"Broadcast — режим сумісності"));assertNull(find(root,"Автопошук за universe (ArtPoll)"));assertFalse(find(root,"Зберегти налаштування").isEnabled());assertEquals(18,a.mini.commands.size());hydrate();assertTrue(find(root,"Зберегти налаштування").isEnabled());((EditText)find(root,"192.168.1.50")).setText("192.168.1.60");((EditText)find(root,"12")).setText("20");find(root,"Зберегти налаштування").performClick();assertEquals(2,a.mini.commands.size());byte[]cmd=a.mini.commands.peekFirst();assertEquals(1,cmd[2]);assertEquals(0,cmd[12]);assertEquals(60,cmd[7]);assertEquals(20,cmd[13]);}
 @Test public void zeroSubnetAddressEditableAndConfirmed(){
  hydrate();a.game.phase=3;EditText ip=(EditText)find(root,"192.168.1.50");
  ip.setText("192.168.0.58");a.artNetScreen.receive(global());
  assertEquals("192.168.0.58",ip.getText().toString());
  find(root,"Зберегти налаштування").performClick();
  byte[] cmd=a.mini.commands.peekFirst();assertEquals(0,cmd[6]);assertEquals(58,cmd[7]);
  byte[] result=global();result[6]=0;result[7]=58;MiniPacket.checksum(result);
  a.artNetScreen.receive(result);a.artNetScreen.receive(rgb());
  assertEquals("192.168.0.58",ip.getText().toString());assertEquals(3,a.game.phase);
 }
 static Spinner spinner(View v){if(v instanceof Spinner)return (Spinner)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){Spinner found=spinner(((ViewGroup)v).getChildAt(i));if(found!=null)return found;}return null;}
 @Test public void broadcastChoiceSavedAndReadBack(){hydrate();Spinner choice=spinner(root);assertNotNull(choice);choice.setSelection(1);Shadows.shadowOf(Looper.getMainLooper()).idle();find(root,"Зберегти налаштування").performClick();assertEquals(1,a.mini.commands.peekFirst()[12]);byte[] status=global();status[18]=64;MiniPacket.checksum(status);a.artNetScreen.receive(rgb());a.artNetScreen.receive(status);assertEquals(1,choice.getSelectedItemPosition());}
 @Test public void pulseSavesWithVisibleGlobalSettings(){hydrate();EditText duration=(EditText)find(root,"100");assertEquals(View.VISIBLE,((View)duration.getParent()).getVisibility());duration.setText("500");find(root,"Зберегти налаштування").performClick();byte[] cmd=a.mini.commands.peekFirst();assertEquals(500,(cmd[10]&255)|((cmd[11]&255)<<8));byte[] result=global();result[10]=(byte)500;result[11]=1;MiniPacket.checksum(result);a.artNetScreen.receive(result);a.artNetScreen.receive(rgb());assertEquals("500",duration.getText().toString());}
 @Test public void statusCannotOverwriteGlobalOrEventDrafts(){hydrate();EditText ip=(EditText)find(root,"192.168.1.50");ip.setText("192.168.1.61");a.artNetScreen.receive(global());assertEquals("192.168.1.61",ip.getText().toString());find(root,"Показати налаштування подій").performClick();EditText value=(EditText)find(root,"255");value.setText("123");a.artNetScreen.receive(global());assertEquals("123",value.getText().toString());}
 @Test public void testDoesNotChangeGameAndCloseStopsPoll(){hydrate();int phase=a.game.phase,score=a.game.scores[0];find(root,"Показати налаштування подій").performClick();find(root,"Тест збереженої події").performClick();assertEquals(3,a.mini.commands.peekFirst()[2]);assertEquals(phase,a.game.phase);assertEquals(score,a.game.scores[0]);a.mini.commands.clear();a.artNetScreen.close();Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(3));
  // Other live screens still use the shared queue. The Art-Net poll must stop.
  for(byte[] cmd : a.mini.commands)
    assertFalse("Art-Net request after closing", cmd.length>=2 && cmd[0]==0x64 && cmd[1]==4);
  assertEquals(phase,a.game.phase); assertEquals(score,a.game.scores[0]);
 }
 @Test public void rejectedSavePreservesDraft(){hydrate();EditText ip=(EditText)find(root,"192.168.1.50");ip.setText("192.168.1.62");find(root,"Зберегти налаштування").performClick();a.artNetScreen.transportStatus("Контролер не прийняв зміну");a.artNetScreen.receive(global());a.artNetScreen.receive(rgb());assertEquals("192.168.1.62",ip.getText().toString());}
 @Test public void openWifiClosesArtNet(){hydrate();android.app.AlertDialog art=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();find(root,"Wi-Fi лампи").performClick();assertFalse(art.isShowing());assertTrue(a.wifiScreen.dialog.isShowing());a.wifiScreen.close();}
 @Test public void staleEventReadbackCannotErasePendingMappingOrCommitItsLabel(){
  hydrate();find(root,"Показати налаштування подій").performClick();EditText value=(EditText)find(root,"255");value.setText("123");
  find(root,"Зберегти подію").performClick();byte[] stale=MiniPacket.packet(0x65,0);stale[2]=0;stale[3]=1;stale[5]=(byte)255;MiniPacket.checksum(stale);a.artNetScreen.receive(stale);
  assertEquals("123",value.getText().toString());assertFalse(find(root,"Зберегти подію").isEnabled());
  a.artNetScreen.transportStatus("Контролер не прийняв зміну");assertEquals("123",value.getText().toString());assertTrue(find(root,"Зберегти подію").isEnabled());
 }
 @Test public void reconnectCannotApplyOldArtNetDraftToAnotherSession(){hydrate();EditText ip=(EditText)find(root,"192.168.1.50");ip.setText("192.168.1.61");a.mini.connectionGeneration++;find(root,"Зберегти налаштування").performClick();assertTrue(a.mini.commands.isEmpty());assertEquals("192.168.1.61",ip.getText().toString());}
 private void pollNow(){
  Runnable poll=org.robolectric.util.ReflectionHelpers.getField(a.artNetScreen,"poll");
  a.handler.removeCallbacks(poll);poll.run();
 }
 private void expectOnlyRead(int index){
  assertEquals("one idempotent read, never a repeated write",1,a.mini.commands.size());byte[] p=a.mini.commands.getFirst();
  assertEquals(0x64,p[0]&255);assertEquals(0,p[2]);assertEquals(index,p[3]&255);
 }
 private byte[] event(int index,int channel,int value){
  byte[] p=MiniPacket.packet(0x65,0);p[2]=(byte)index;p[3]=(byte)channel;p[4]=(byte)(channel>>>8);p[5]=(byte)value;MiniPacket.checksum(p);return p;
 }
 @Test public void lostEventDetailIsReadOnceWithoutResettingGlobalDraft(){
  a.artNetScreen.receive(global());a.artNetScreen.receive(rgb());
  for(int i=0;i<16;i++)if(i!=7)a.artNetScreen.receive(event(i,i+1,255));
  a.mini.commands.clear();EditText address=(EditText)find(root,"192.168.1.50");address.setText("192.168.1.91");
  pollNow();expectOnlyRead(7);pollNow();expectOnlyRead(7);
  a.mini.commands.clear();a.artNetScreen.receive(event(7,8,255));pollNow();expectOnlyRead(255);
  assertEquals("192.168.1.91",address.getText().toString());
 }
 @Test public void lostRgbConfirmationRetriesReadNotSave(){
  hydrate();((EditText)find(root,"12")).setText("13");find(root,"Зберегти налаштування").performClick();
  assertEquals(1,a.mini.commands.getFirst()[2]);a.mini.commands.clear();
  a.artNetScreen.receive(global());pollNow();expectOnlyRead(254);
  a.mini.commands.clear();byte[] confirmed=rgb();confirmed[3]=13;MiniPacket.checksum(confirmed);a.artNetScreen.receive(confirmed);
  assertTrue(find(root,"Зберегти налаштування").isEnabled());
 }
 @Test public void lostEventConfirmationRetriesOnlyTheEventBeforeSavingItsNote(){
  hydrate();find(root,"Показати налаштування подій").performClick();
  EditText amount=(EditText)find(root,"255");amount.setText("99");EditText label=org.robolectric.util.ReflectionHelpers.getField(a.artNetScreen,"label");label.setText("Фінал");
  find(root,"Зберегти подію").performClick();assertEquals(2,a.mini.commands.getFirst()[2]);a.mini.commands.clear();
  pollNow();expectOnlyRead(0);
  a.mini.commands.clear();find(root,"Перечитати з лампи").performClick();expectOnlyRead(0);
  assertFalse(a.getSharedPreferences("demo",0).contains("artnetLabel0"));
  a.mini.commands.clear();a.artNetScreen.receive(event(0,1,99));
  assertEquals("Фінал",a.getSharedPreferences("demo",0).getString("artnetLabel0",""));
 }
 @Test public void newlyCoveredEventGetsAnActionableErrorAndCanBeReread(){
  hydrate();a.artNetScreen.receive(event(4,53,255));EditText count=(EditText)find(root,"12");count.setText("13");
  find(root,"Зберегти налаштування").performClick();expectOnlyRead(4);
  assertNotNull(count.getError());String error=count.getError().toString();assertTrue(error.contains("53"));assertTrue(error.contains(SoundSettings.EVENTS[4]));
  a.mini.commands.clear();a.artNetScreen.receive(event(4,56,255));find(root,"Зберегти налаштування").performClick();
  assertEquals(1,a.mini.commands.getFirst()[2]);assertEquals(13,a.mini.commands.getFirst()[13]);
 }
 @Test public void unknownRowDoesNotPreventFirmwareValidationAnd512IsOutside165Fixtures(){
  a.artNetScreen.receive(global());a.artNetScreen.receive(rgb());a.artNetScreen.receive(event(15,512,255));
  a.mini.commands.clear();((EditText)find(root,"12")).setText("165");find(root,"Зберегти налаштування").performClick();
  assertEquals(1,a.mini.commands.getFirst()[2]);assertEquals(165,a.mini.commands.getFirst()[13]&255);
 }
 @Test public void preexistingOverlapDoesNotBlockUnrelatedSettingsOrReducedFixtureCount(){
  hydrate();a.artNetScreen.receive(event(4,52,255));EditText count=(EditText)find(root,"12");count.setText("11");
  find(root,"Зберегти налаштування").performClick();assertEquals(1,a.mini.commands.getFirst()[2]);assertEquals(11,a.mini.commands.getFirst()[13]);
 }

 @Test public void staleEditorCannotIssuePreflightOrRefreshReadsAgainstAnotherKit(){
  hydrate();a.artNetScreen.receive(event(4,53,255));((EditText)find(root,"12")).setText("13");
  a.mini.connectionGeneration++;find(root,"Зберегти налаштування").performClick();find(root,"Перечитати з лампи").performClick();
  assertTrue(a.mini.commands.isEmpty());
 }

}
