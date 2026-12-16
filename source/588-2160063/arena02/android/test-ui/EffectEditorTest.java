package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;import android.app.AlertDialog;import android.os.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35}) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class EffectEditorTest {
 ActivityController<MainActivity> controller;MainActivity a;
 @Before public void before(){controller=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=controller.get();}
 @After public void after(){a.mini.ready=false;controller.pause().stop().destroy();}
 static TextView find(View root,String part){if(root instanceof TextView&&((TextView)root).getText().toString().contains(part))return (TextView)root;if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){TextView v=find(((ViewGroup)root).getChildAt(i),part);if(v!=null)return v;}return null;}
 @Test public void editableGameScenesAndNativeControls(){EffectEditor e=new EffectEditor(a,false);e.show();assertTrue(e.dialog.isShowing());e.choose();AlertDialog catalog=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();ListView catalogList=findList(catalog.getWindow().getDecorView());assertNotNull(catalogList);assertArrayEquals(new int[]{0,1,9,10,12,25,69},WledCatalog.ARENA_IDS);for(int id:new LedSettings().effects)assertTrue(WledCatalog.available(id));assertEquals(7,catalogList.getAdapter().getCount());for(int i=0;i<WledCatalog.ARENA_IDS.length;i++)assertEquals(WledCatalog.NAMES[WledCatalog.ARENA_IDS[i]],catalogList.getAdapter().getItem(i));catalog.dismiss();for(int sc:new int[]{0,2,3,4,7,8,9}){e.scene=sc;e.leds.effects[sc]=1;e.render();assertNotNull(find(e.body,"Blink"));assertNotNull(find(e.body,"Яскравість"));assertNotNull(find(e.body,"Колір 1"));}e.scene=2;e.profile().speed=0;e.scene=3;e.profile().speed=255;e.scene=2;assertEquals(0,e.profile().speed);e.dialog.dismiss();}
 @Test public void solidHidesUnusedMovementAndColorDialogIsStyled(){EffectEditor e=new EffectEditor(a,false);e.leds.effects[0]=0;e.show();assertNull(find(e.body,"Швидкість"));assertNotNull(find(e.body,"Колір 1"));e.pickColor(e.profile(),0);AlertDialog picker=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertTrue(picker.isShowing());assertNotNull(picker.getButton(AlertDialog.BUTTON_POSITIVE));assertEquals("Вибрати",picker.getButton(AlertDialog.BUTTON_POSITIVE).getText().toString());picker.dismiss();e.dialog.dismiss();}
 @Test public void lampUsesShortListAndPreservesOldSelectionUntilChanged(){
  EffectEditor e=new EffectEditor(a,true);
  e.lamp.effect=100;
  e.show();
  assertNull(e.scenes);
  assertNotNull(find(e.body,"Старий ефект"));
  assertEquals(100,e.lamp.effect);
  e.choose();
  AlertDialog picker=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
  ListView list=findList(picker.getWindow().getDecorView());
  assertEquals(7,list.getAdapter().getCount());
  list.performItemClick(list.getAdapter().getView(1,null,list),1,1);
  assertEquals(1,e.lamp.effect);
  assertNotNull(find(e.body,"Blink"));
  assertNotNull(find(e.body,"Світло ввімкнене"));
  assertNotEquals(View.VISIBLE,e.dialog.getButton(AlertDialog.BUTTON_NEUTRAL).getVisibility());
  e.dialog.dismiss();
 }
 static ListView findList(View v){if(v instanceof ListView)return (ListView)v;if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++){ListView r=findList(((ViewGroup)v).getChildAt(i));if(r!=null)return r;}return null;}
}
