package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import org.robolectric.util.ReflectionHelpers;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,shadows=TeamRemovalAndSystemBars398Test.DragViewShadow.class) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class TeamRemovalAndSystemBars398Test {
 org.robolectric.android.controller.ActivityController<MainActivity> controller;
 MainActivity open(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();return controller.get();}
 @After public void cleanup(){if(controller!=null){MainActivity a=controller.get();a.mini.ready=false;a.finish();controller.pause().stop().destroy();}DragViewShadow.localState=null;}

 @Implements(View.class)
 public static class DragViewShadow extends org.robolectric.shadows.ShadowView {
  static Object localState;
  @Implementation
  protected static boolean startDragAndDrop(android.content.ClipData data,View.DragShadowBuilder shadow,Object state,int flags){
   assertEquals(0,flags);assertNull(data);localState=state;return true;
  }
  @Implementation
  protected static void cancelDragAndDrop(){localState=null;}
 }
 static DragEvent dragEvent(int action,Object state){
  DragEvent e=ReflectionHelpers.callConstructor(DragEvent.class);
  ReflectionHelpers.setField(e,"mAction",action);
  ReflectionHelpers.setField(e,"mLocalState",state);
  return e;
 }
 static boolean dispatch(View trash,int action,Object state,boolean overTrash){
  DragEvent event=dragEvent(action,state);
  ReflectionHelpers.setField(event,"mX",trash.getLeft()+trash.getWidth()*.5f);
  ReflectionHelpers.setField(event,"mY",overTrash?trash.getTop()+trash.getHeight()*.5f:trash.getBottom()+10f);
  return ((View)trash.getParent()).dispatchDragEvent(event);
 }
 static View measureAndGetTrash(MainActivity a){
  View chrome=(View)a.root.getParent();
  chrome.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));
  chrome.layout(0,0,360,800);
  ViewGroup header=(ViewGroup)a.body.getChildAt(0);
  View trash=header.getChildAt(1);
  assertEquals(a.dp(48),trash.getWidth());
  assertEquals(a.dp(48),trash.getHeight());
  assertTrue(header.getChildAt(0).getRight()<=trash.getLeft());
  return trash;
 }
 static void lift(View row,View trash){
  assertEquals(View.INVISIBLE,trash.getVisibility());
  assertTrue("long press starts drag",row.performLongClick());
  assertNotNull(DragViewShadow.localState);
  assertEquals(View.VISIBLE,trash.getVisibility());
  assertEquals(.4f,row.getAlpha(),.001f);
  assertFalse("no dialog on long press",ProductDialog.hasOpen((MainActivity)row.getContext()));
  assertTrue(dispatch(trash,DragEvent.ACTION_DRAG_STARTED,DragViewShadow.localState,true));
 }
 @Test public void releaseOutsideAndBackCancelWithoutDeleting(){
  MainActivity a=open();
  a.localMode=true;a.page=1;a.game.names[1]="Аліна";a.build();
  View row=findRow(a.root,"Команда Аліна,");View trash=measureAndGetTrash(a);
  lift(row,trash);
  assertFalse(dispatch(trash,DragEvent.ACTION_DROP,DragViewShadow.localState,false));
  assertTrue(dispatch(trash,DragEvent.ACTION_DRAG_ENDED,null,false));
  assertEquals(View.INVISIBLE,trash.getVisibility());assertEquals(1f,row.getAlpha(),.001f);
  assertFalse(ProductDialog.hasOpen(a));assertEquals(4,a.game.teamCount);
  lift(row,trash);a.onBackPressed();
  assertEquals(1,a.page);assertEquals(View.INVISIBLE,trash.getVisibility());assertEquals(4,a.game.teamCount);
 }
 @Test public void accessibilityConfirmsAndRechecksTeamBeforeDeleting(){
  MainActivity a=open();
  a.localMode=true;a.page=1;a.game.names[1]="Аліна";a.build();
  View row=findRow(a.root,"Команда Аліна,");
  assertTrue(row.performAccessibilityAction(AccessibilityNodeInfo.ACTION_DISMISS,null));
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  assertTrue(d.isShowing());
  a.game.names[1]="Інша команда";
  d.getButton(-1).performClick();
  assertEquals(4,a.game.teamCount);assertEquals("Інша команда",a.game.names[1]);
 }

 @Test public void statusBarIsTransparentAndInsetsPreserveTop(){
  MainActivity a=open();
  assertEquals(android.graphics.Color.TRANSPARENT,a.getWindow().getStatusBarColor());
  int flags=a.getWindow().getDecorView().getSystemUiVisibility();
  assertTrue((flags&View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN)!=0);
  View chrome=(View)a.root.getParent();chrome.dispatchApplyWindowInsets(new WindowInsets.Builder().setSystemWindowInsets(android.graphics.Insets.of(0,32,0,24)).build());
  for(int pass=0;pass<2;pass++){
   chrome.measure(View.MeasureSpec.makeMeasureSpec(a.dp(360),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(a.dp(800),View.MeasureSpec.EXACTLY));chrome.layout(0,0,a.dp(360),a.dp(800));
   android.widget.FrameLayout.LayoutParams margins=(android.widget.FrameLayout.LayoutParams)a.root.getLayoutParams();assertEquals(0,margins.topMargin);assertEquals(0,margins.bottomMargin);assertEquals(0,chrome.getPaddingTop());assertEquals(32+a.dp(12),a.body.getPaddingTop());
   View dock=a.root.getChildAt(a.root.getChildCount()-1);assertEquals(a.dp(800)-24-a.dp(8),dock.getBottom());if(pass==0)a.build();
  }
 }
 @Test public void firstLaunchOffersJustFindingTheLamp(){
  MainActivity a=open();
  assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));
  assertNotNull(ActivitySmokeTest.findText(a.root,"Знайти лампу"));
  assertFalse(a.localMode);
 }
 @Test public void deletionHasConfirmationAndKeepsClientRosterUntilAck(){
  MainActivity a=open();a.mini.ready=true;a.mini.suiteAvailable=true;a.mini.firmwareVersion="BrainRing_Arena_0.2.16_OTA2_LOCAL_2160005";
  a.game.resize(6);a.game.phase=Game.READING;a.game.names[2]="Remove";a.game.names[3]="Keep";a.game.scores[3]=99;a.page=1;a.build();
  assertNull(ActivitySmokeTest.findText(a.root,"− Видалити останню команду"));assertNull(ActivitySmokeTest.findText(a.root,"Безпроводові кнопки"));
  View row=findRow(a.root,"Команда Remove,");assertNotNull(row);
  View trash=measureAndGetTrash(a);lift(row,trash);
  assertTrue(dispatch(trash,DragEvent.ACTION_DRAG_LOCATION,DragViewShadow.localState,true));
  assertTrue(dispatch(trash,DragEvent.ACTION_DROP,DragViewShadow.localState,true));
  assertEquals(View.INVISIBLE,trash.getVisibility());
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());assertNotNull(ActivitySmokeTest.findText(d.getWindow().getDecorView(),"Видалити команду?"));
  assertTrue(((TextView)d.findViewById(android.R.id.message)).getText().toString().contains("«Remove»"));
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();a.mini.commands.clear();d.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(6,a.game.teamCount);assertEquals("Remove",a.game.names[2]);
  byte[] command=a.mini.commands.peekLast();assertNotNull(command);assertEquals(4,command[2]);assertEquals(2,command[3]);assertEquals(6,command[4]);
  byte[] roster=new byte[20];roster[0]=0x70;roster[1]=4;roster[2]=0;roster[3]=5;roster[4]=1;roster[6]=(byte)255;MiniPacket.checksum(roster);a.teamExtension.receive(roster);
  assertEquals(5,a.game.teamCount);assertEquals("Keep",a.game.names[2]);assertEquals(99,a.game.scores[2]);a.mini.ready=false;
 }
 static View findRow(View v,String prefix){if(v.getContentDescription()!=null&&v.getContentDescription().toString().startsWith(prefix))return v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){View child=findRow(g.getChildAt(i),prefix);if(child!=null)return child;}}return null;}
 @Test public void exactDeviceMenuOrderAndNoFooter(){
  MainActivity a=open();a.page=2;a.settingsSection=1;a.build();
  java.util.List<String> labels=new java.util.ArrayList<>();collect(a.body,labels);
  assertTrue(labels.contains("Підключити лампу"));
  assertFalse(labels.contains("Індикатори команд"));
  View wifi=ActivitySmokeTest.findText(a.body,"Wi‑Fi лампи");
  for(View at=wifi;at!=a.body;at=(View)at.getParent())assertFalse("named, but not a button without a lamp",at.isClickable());
  a.mini.ready=true;a.build();
  ActivitySmokeTest.findText(a.body,"Технічні налаштування").performClick();
  labels.clear();collect(a.body,labels);
  String[] expected={"Пульт ведучого на телефоні","Гра на ноутбуці","Кнопки команд і ведучого","Оновлення","Світло гри","Звуки","Wi‑Fi лампи","Історія гри","Індикатори команд","MagicQ / Art‑Net"};
  int previous=-1;for(String name:expected){int at=labels.indexOf(name);assertTrue(name,at>previous);previous=at;}
  assertFalse(labels.contains("BrainRing "+BuildInfo.VERSION));
 }
 static void collect(View v,java.util.List<String> texts){if(v instanceof TextView)texts.add(((TextView)v).getText().toString());if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)collect(g.getChildAt(i),texts);}}
}
