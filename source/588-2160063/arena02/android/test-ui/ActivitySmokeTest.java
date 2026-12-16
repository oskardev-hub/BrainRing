package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.os.*;import android.view.*;import android.widget.*;import java.util.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk={23,32,35})
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ActivitySmokeTest {
 static int nodes(View v){int n=1;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)n+=nodes(g.getChildAt(i));}return n;}
 static void layout(MainActivity a){a.root.measure(View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY));a.root.layout(0,0,1080,1920);assertTrue(nodes(a.root)>15);}
 static void noHardwareText(View v) {
  if(v instanceof TextView) {
   String t=((TextView)v).getText().toString();
   assertFalse("technical hardware text visible: "+t, java.util.regex.Pattern.compile("(?i)\\b(?:BOOT|RESET|GPIO|ESP(?:32)?(?:-S3)?)\\b|[Пп]лат[аиу]").matcher(t).find());
  }
  if(v instanceof ViewGroup) for(int i=0;i<((ViewGroup)v).getChildCount();i++)noHardwareText(((ViewGroup)v).getChildAt(i));
 }
 @Test public void friendlyConnectionAndRetryControls() {
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  a.page=0;a.build();layout(a);noHardwareText(a.root);
  a.mini.scanning=true;a.build();layout(a);
  assertNull(findText(a.root,"Підключення триває…"));assertNotNull(a.connectionProgress);assertNull(findText(a.root,"Спробувати знову"));
  assertNotNull(findText(a.root,"Скасувати пошук"));noHardwareText(a.root);a.mini.scanning=false;
  a.page=2;a.settingsSection=2;a.build();layout(a);noHardwareText(a.root);
  a.mini.ready=true;a.mini.audioAvailable=true;a.soundUi.show();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();noHardwareText(d.getWindow().getDecorView());
  a.soundUi.close();a.mini.ready=false;c.pause().stop().destroy();
 }
 @Test public void launchPagesAndLifecycle(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();layout(a);
  for(int page=0;page<4;page++){a.page=page;a.build();layout(a);a.render();}
  for(int section=0;section<3;section++){a.page=2;a.settingsSection=section;a.build();layout(a);}
  Bundle saved=new Bundle();c.saveInstanceState(saved);c.pause().stop().destroy();
  c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).create(saved).start().resume()).visible();a=c.get();layout(a);c.pause().stop().destroy();
  System.out.println("PASS Activity actual Android views/pages/settings/save/recreate API"+Build.VERSION.SDK_INT);
 }
 @Test public void gameScreensAndDialogs(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.autoAdvance=false;
  for(int phase=0;phase<8;phase++){a.game.phase=phase;a.game.winner=(phase==3||phase==6)?0:-1;a.game.pausedPhase=3;a.page=0;a.build();layout(a);a.render();}
  a.game.newGame();a.build();a.primary.performClick();assertEquals(Game.OPEN,a.game.phase);a.tap(1);assertEquals(1,a.game.winner);a.judge(true);assertEquals(1,a.game.scores[1]);a.build();layout(a);
  a.teamOptions(0);dismiss();a.colorPicker(0);dismiss();a.ledOptions();dismiss();a.indicatorOptions();dismiss();a.hostOptions();dismiss();a.playGuide();dismiss();
  c.pause().stop().destroy();System.out.println("PASS actual game views all8 phases, click open/team/verdict and dialogs API"+Build.VERSION.SDK_INT);
 }

 @Test public void validationAndAudioDialogLifecycle(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.page=1;a.build();
  a.teamOptions(0);org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertNotNull(d);assertTrue(d.isShowing());
  EditText name=findEdit(d.getWindow().getDecorView());assertNotNull(name);String before=a.game.names[0];name.setText("");d.getButton(-1).performClick();assertTrue(d.isShowing());assertEquals(before,a.game.names[0]);
  name.setText("UI test team");d.getButton(-1).performClick();assertFalse(d.isShowing());assertEquals("UI test team",a.game.names[0]);
  a.mini.ready=true;a.mini.audioAvailable=true;a.soundUi.show();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());
  a.soundUi.close();assertFalse("sound dialog must close with its Activity owner",d.isShowing());a.mini.ready=false;
  c.pause().stop().destroy();System.out.println("PASS validation OnShow retained, invalid input stays open, rename saves, audio dialog releases window API"+Build.VERSION.SDK_INT);
 }
 @Test public void controllerHydrationDiscardsPhoneDraft(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  a.getSharedPreferences("demo",0).edit().putBoolean("userRulesPending",true).putString("userRules","{\"points\":17}").commit();
  a.page=2;a.dPoints=17;a.draftLoaded=true;a.mini.hydrating=true;
  Game device=new Game();device.points=3;device.falseStartBlock=true;
  a.mini.listener.settings(MiniPacket.rules(device,new LedSettings()));
  assertEquals(3,a.game.points);assertEquals(3,a.dPoints);assertTrue(a.dFalseBlock);
  assertFalse(a.getSharedPreferences("demo",0).getBoolean("userRulesPending",false));
  a.mini.hydrating=false;c.pause().stop().destroy();
 }
 @Test public void obsoleteInstallerCacheOnlyAfterUpdate() throws Exception {
  android.content.Context app=RuntimeEnvironment.getApplication();
  android.content.pm.PackageInfo info=org.robolectric.Shadows.shadowOf(app.getPackageManager()).getInternalMutablePackageInfo(app.getPackageName());
  java.io.File apk=AppUpdateProvider.file(app),part=new java.io.File(app.getCacheDir(),"brainring-update-part.apk");
  assertTrue(apk.createNewFile());assertTrue(part.createNewFile());
  long time=apk.lastModified();info.lastUpdateTime=time;
  AppInstaller.cleanInstallerCache(app);
  assertTrue(apk.exists());assertFalse(part.exists());
  info.lastUpdateTime=time+5000;
  app.getSharedPreferences("demo",0).edit().putString("pendingAppUpdate","pending").commit();
  AppInstaller.cleanInstallerCache(app);assertTrue(apk.exists());
  app.getSharedPreferences("demo",0).edit().remove("pendingAppUpdate").commit();
  AppInstaller.cleanInstallerCache(app);assertFalse(apk.exists());
 }
 @Test public void simplifiedNavigationAndSkip(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.page=0;a.build();layout(a);
  assertSame(a.finish,findText(a.root,"Пропустити питання"));assertNull(findText(a.root,"Питання"));assertNull(findText(a.root,"Перейти до WLED"));
  assertEquals("Дії гри",a.gameActions.getContentDescription());assertNull(findText(a.root,"Нова гра"));
  a.game.scores[0]=7;chooseGameAction(a,"Пропустити питання");org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());d.getButton(-1).performClick();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(2,a.game.round);assertEquals(7,a.game.scores[0]);
  for(int page=1;page<4;page++){a.page=page;a.build();layout(a);assertNull(findText(a.root,"Нова гра"));}
  a.page=2;a.settingsSection=0;a.build();layout(a);assertNotNull(a.ruleInputs[1]);a.ruleInputs[1].setText("3");assertEquals(3,a.dAttempts);a.ruleInputs[1].setText("0");assertEquals(0,a.dAttempts);
  a.settingsSection=1;a.build();layout(a);assertNotNull(findText(a.root,"Кнопки команд і ведучого"));assertNotNull(findText(a.root,"Швидкий доступ"));assertNotNull(findText(a.root,"Оновлення"));
  a.ledOptions(true);org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertNull(findText(d.getWindow().getDecorView(),"Підключення"));dismiss();
  a.page=0;a.mini.ready=true;a.remoteMode=true;a.localMode=false;a.game.externalControl=true;a.build();layout(a);a.render();assertEquals(View.VISIBLE,a.finish.getVisibility());assertNotSame(a.utilityRow,a.finish.getParent());a.mini.ready=false;
  a.miniOptions();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertNull(findText(d.getWindow().getDecorView(),"Копіювати діагностику"));dismiss();
  c.pause().stop().destroy();
 }
 @Test public void questionLimitOnDashboard(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.page=0;a.build();layout(a);a.render();
  assertNotNull(a.questionLimit);assertEquals("без ліміту",a.questionLimit.getText().toString());
  assertTrue("question title and limit must not overlap",a.questionLimit.getTop()>=a.questionTitle.getBottom()||a.questionLimit.getLeft()>=a.questionTitle.getRight());
  a.questionLimit.performClick();org.robolectric.Shadows.shadowOf(Looper.getMainLooper()).idle();
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();EditText input=findEdit(d.getWindow().getDecorView());
  input.setText("501");d.getButton(-1).performClick();assertTrue(d.isShowing());assertEquals(0,a.game.maxQuestions);
  input.setText("12");d.getButton(-1).performClick();assertFalse(d.isShowing());assertEquals(12,a.game.maxQuestions);assertEquals(12,a.dQuestions);
  assertEquals("з 12",a.questionLimit.getText().toString());
  a.game.open(a.now());a.render();assertFalse(a.questionLimit.isEnabled());
  a.page=2;a.settingsSection=0;a.build();assertNotNull(findText(a.root,"Питань у грі"));assertNotNull(a.ruleInputs[4]);assertEquals(12,a.dQuestions);
  c.pause().stop().destroy();
 }
 @Test public void resultWinnerAndTie(){
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.game.scores[0]=5;a.game.colors[0]=0xffff0000;a.game.endGame(a.now());a.page=0;a.build();layout(a);a.render();
  assertNotNull(findText(a.root,"Перемога: "+a.game.names[0]));assertEquals(Integer.valueOf(0xffff0000),a.signal.getTag());
  a.game.scores[1]=5;a.build();layout(a);a.render();assertNotNull(findText(a.root,"Нічия"));assertEquals(3,a.game.leadingTeams());
  a.localMode=false;a.mini.ready=true;a.game.externalControl=true;a.build();a.render();assertEquals(View.VISIBLE,a.hint.getVisibility());
  a.mini.ready=false;c.pause().stop().destroy();
 }
 static void chooseGameAction(MainActivity a,String label){
  View menu=a.gameActions;assertNotNull(menu);assertTrue(menu.performClick());
  android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(d.isShowing());
  ListView l=d.getListView();for(int i=0;i<l.getCount();i++)if(label.equals(l.getAdapter().getItem(i).toString())){assertTrue(l.performItemClick(null,i,i));return;}fail("Missing game action: "+label);
 }
 static TextView findText(View v,String text){
  if(v.getVisibility()!=View.VISIBLE)return null;
  if(v instanceof TextView && ((TextView)v).getText().toString().equals(text))return (TextView)v;
  if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){TextView found=findText(g.getChildAt(i),text);if(found!=null)return found;}}return null;
 }
 static EditText findEdit(View v){if(v instanceof EditText)return (EditText)v;if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++){EditText e=findEdit(g.getChildAt(i));if(e!=null)return e;}}return null;}
 static void dismiss(){android.app.AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();if(d!=null&&d.isShowing())d.dismiss();}
}
