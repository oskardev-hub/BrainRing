package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.view.*;
import android.webkit.*;
import java.util.ArrayList;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowDialog;

@RunWith(RobolectricTestRunner.class) @Config(sdk=35) @LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class ArenaModernConsoleTest {
 ActivityController<MainActivity> controller;MainActivity a;Dialog dialog;WebView view;
 final Uri image=Uri.parse("content://media-test/image"),video=Uri.parse("content://media-test/video");
 @Before public void start(){
  controller=Robolectric.buildActivity(MainActivity.class).setup();a=controller.get();a.otaNotice.stop();a.mini.ready=false;
  ShadowContentResolver.registerProviderInternal("media-test",new ContentProvider(){
   public boolean onCreate(){return true;}public String getType(Uri uri){return uri.getPath().equals("/image")?"image/png":uri.getPath().equals("/video")?"video/mp4":"application/octet-stream";}
   public Cursor query(Uri u,String[] p,String s,String[] args,String sort){return null;}public Uri insert(Uri u,ContentValues v){return null;}
   public int delete(Uri u,String s,String[] args){return 0;}public int update(Uri u,ContentValues v,String s,String[] args){return 0;}
  });
  a.getSharedPreferences("arena-local",0).edit().putString("ip","192.168.1.42").commit();open();
 }
 @After public void stop(){a.arenaModernConsole.destroy();controller.pause().stop().destroy();}
 void open(){a.arenaModernConsole.show();dialog=ShadowDialog.getLatestDialog();assertTrue(dialog.isShowing());view=find(dialog.getWindow().getDecorView());assertNotNull(view);}
 WebView find(View item){if(item instanceof WebView)return (WebView)item;if(item instanceof ViewGroup){ViewGroup group=(ViewGroup)item;for(int i=0;i<group.getChildCount();i++){WebView got=find(group.getChildAt(i));if(got!=null)return got;}}return null;}
 WebChromeClient.FileChooserParams params(final int mode){return new WebChromeClient.FileChooserParams(){
  public int getMode(){return mode;}public String[] getAcceptTypes(){return new String[]{"image/*","video/*"};}public boolean isCaptureEnabled(){return false;}
  public CharSequence getTitle(){return "Media";}public String getFilenameHint(){return "";}public Intent createIntent(){throw new AssertionError("The host must constrain the picker itself");}
 };}
 ArrayList<Uri[]> choose(int mode){ArrayList<Uri[]> calls=new ArrayList<>();assertNotNull(view.getWebChromeClient());assertTrue(view.getWebChromeClient().onShowFileChooser(view,calls::add,params(mode)));return calls;}
 @Test public void reachableConsoleUsesRestrictedSystemPickerAndDeliversSelectedMedia(){
  ArrayList<Uri[]> calls=choose(WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE);
  org.robolectric.shadows.ShadowActivity.IntentForResult started=Shadows.shadowOf(a).getNextStartedActivityForResult();
  assertEquals(OperatorMediaPicker.REQUEST,started.requestCode);assertEquals(Intent.ACTION_OPEN_DOCUMENT,started.intent.getAction());
  assertTrue(started.intent.hasCategory(Intent.CATEGORY_OPENABLE));assertArrayEquals(new String[]{"image/*","video/*"},started.intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
  assertEquals(0,started.intent.getFlags()&Intent.FLAG_GRANT_WRITE_URI_PERMISSION);assertFalse(view.getSettings().getAllowFileAccess());assertFalse(view.getSettings().getAllowContentAccess());
  ClipData clips=new ClipData("media",new String[]{"image/png","video/mp4"},new ClipData.Item(image));clips.addItem(new ClipData.Item(video));
  Intent result=new Intent();result.setClipData(clips);a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,result);
  assertEquals(1,calls.size());assertArrayEquals(new Uri[]{image,video},calls.get(0));
 }
 @Test public void cancellationCompletesExactlyOnce(){ArrayList<Uri[]> calls=choose(0);a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_CANCELED,null);a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(image));assertEquals(1,calls.size());assertNull(calls.get(0));}
 @Test public void nonMediaAndFileOrRemoteUrisNeverReachWebView(){
  for(Uri uri:new Uri[]{Uri.parse("file:///data/private.jpg"),Uri.parse("https://example.com/image.jpg"),Uri.parse("content://media-test/document")}){
   ArrayList<Uri[]> calls=choose(0);a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(uri));assertEquals(1,calls.size());assertNull(calls.get(0));
  }
 }
 @Test public void reloadingDocumentCancelsItsOutstandingCallback(){ArrayList<Uri[]> calls=choose(0);view.getWebViewClient().onPageStarted(view,view.getUrl(),null);assertEquals(1,calls.size());assertNull(calls.get(0));a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(image));assertEquals(1,calls.size());}
 @Test public void lateResultCannotReachReopenedConsole(){
  ArrayList<Uri[]> first=choose(0);WebView old=view;WebChromeClient chrome=old.getWebChromeClient();dialog.dismiss();
  // Dialog posts its OnDismissListener; complete that lifecycle before reopening.
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(1,first.size());assertNull(first.get(0));open();
  ArrayList<Uri[]> second=choose(0);assertEquals(1,second.size());assertNull(second.get(0));
  a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(image));assertEquals(1,first.size());assertEquals(1,second.size());
  ArrayList<Uri[]> stale=new ArrayList<>();chrome.onShowFileChooser(old,stale::add,params(0));assertEquals(1,stale.size());assertNull(stale.get(0));
  ArrayList<Uri[]> current=choose(0);a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(image));assertArrayEquals(new Uri[]{image},current.get(0));
 }
 @Test public void destroyingConsoleCancelsPicker(){ArrayList<Uri[]> calls=choose(0);a.arenaModernConsole.destroy();assertEquals(1,calls.size());assertNull(calls.get(0));a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(image));assertEquals(1,calls.size());}
 @Test public void saveModeCannotRequestAnOutputFile(){ArrayList<Uri[]> calls=choose(WebChromeClient.FileChooserParams.MODE_SAVE);assertEquals(1,calls.size());assertNull(calls.get(0));assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());}
}
