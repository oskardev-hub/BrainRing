package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.app.Dialog;
import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.view.*;
import android.webkit.*;
import java.util.ArrayList;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;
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
   public boolean onCreate(){return true;}public String getType(Uri uri){return uri.getPath().equals("/image")?"image/png":uri.getPath().equals("/video")?"video/mp4":uri.getPath().equals("/audio")?"audio/ogg":uri.getPath().equals("/text")?"text/plain":"application/octet-stream";}
   public Cursor query(Uri u,String[] p,String s,String[] args,String sort){return null;}public Uri insert(Uri u,ContentValues v){return null;}
   public int delete(Uri u,String s,String[] args){return 0;}public int update(Uri u,ContentValues v,String s,String[] args){return 0;}
  });
  a.getSharedPreferences("arena-local",0).edit().putString("ip","192.168.1.42").commit();open();
 }
 @After public void stop(){a.arenaModernConsole.destroy();controller.pause().stop().destroy();}
 void open(){a.arenaModernConsole.show();dialog=ShadowDialog.getLatestDialog();assertTrue(dialog.isShowing());view=find(dialog.getWindow().getDecorView());assertNotNull(view);}
 WebView find(View item){if(item instanceof WebView)return (WebView)item;if(item instanceof ViewGroup){ViewGroup group=(ViewGroup)item;for(int i=0;i<group.getChildCount();i++){WebView got=find(group.getChildAt(i));if(got!=null)return got;}}return null;}
 WebChromeClient.FileChooserParams params(final int mode){return params(mode,new String[]{"image/*","video/*"});}
 WebChromeClient.FileChooserParams params(final int mode,final String[] types){return new WebChromeClient.FileChooserParams(){
  public int getMode(){return mode;}public String[] getAcceptTypes(){return types;}public boolean isCaptureEnabled(){return false;}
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
 @Test public void genericAudioAndTextRequireTheScenarioDocumentAndExplicitAccept(){
  String[] types={"image/*,audio/*,video/*,text/plain,.txt"};Uri audio=Uri.parse("content://media-test/audio"),text=Uri.parse("content://media-test/text");
  ArrayList<Uri[]> calls=new ArrayList<>();view.getWebChromeClient().onShowFileChooser(view,calls::add,params(1,types));
  assertArrayEquals(new String[]{"image/*","video/*"},Shadows.shadowOf(a).getNextStartedActivityForResult().intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
  a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(audio));assertNull(calls.get(0));
  String url="https://arena-192-168-1-42.invalid/arena/scenarios";view.loadUrl(url);view.getWebViewClient().onPageStarted(view,url,null);
  calls.clear();view.getWebChromeClient().onShowFileChooser(view,calls::add,params(1,types));
  assertArrayEquals(new String[]{"image/*","video/*","audio/*","text/plain"},Shadows.shadowOf(a).getNextStartedActivityForResult().intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES));
  ClipData clips=new ClipData("media",new String[]{"audio/ogg","text/plain"},new ClipData.Item(audio));clips.addItem(new ClipData.Item(text));Intent result=new Intent();result.setClipData(clips);
  a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,result);assertArrayEquals(new Uri[]{audio,text},calls.get(0));
  calls.clear();view.getWebChromeClient().onShowFileChooser(view,calls::add,params(0));a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(text));assertNull(calls.get(0));
 }
 @Test public void scenarioAudienceCanPrepareMediaWithoutDocumentWriteAccess()throws Exception{
  java.lang.reflect.Method page=ArenaModernConsole.class.getDeclaredMethod("page",android.content.Context.class,boolean.class);page.setAccessible(true);
  WebView stage=(WebView)page.invoke(a.arenaModernConsole,a,true);
  org.robolectric.util.ReflectionHelpers.setField(a.arenaModernConsole,"audience",stage);
  String url="https://arena-192-168-1-42.invalid/arena/scenarios/public";stage.loadUrl(url);stage.getWebViewClient().onPageStarted(stage,url,null);
  ArrayList<Uri[]> calls=new ArrayList<>();stage.getWebChromeClient().onShowFileChooser(stage,calls::add,params(0,new String[]{"audio/*"}));
  assertEquals(OperatorMediaPicker.REQUEST,Shadows.shadowOf(a).getNextStartedActivityForResult().requestCode);
  Uri audio=Uri.parse("content://media-test/audio");a.onActivityResult(OperatorMediaPicker.REQUEST,Activity.RESULT_OK,new Intent().setData(audio));assertArrayEquals(new Uri[]{audio},calls.get(0));
  ArenaModernConsole.Bridge readonly=(ArenaModernConsole.Bridge)Shadows.shadowOf(stage).getJavascriptInterface("BRArenaLocal");readonly.saveDocument(501,"private.json","application/json","{}");
  assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
  // A replacement with the classic audience does not inherit generic media permissions.
  url="https://arena-192-168-1-42.invalid/arena/public";stage.loadUrl(url);stage.getWebViewClient().onPageStarted(stage,url,null);
  calls.clear();stage.getWebChromeClient().onShowFileChooser(stage,calls::add,params(0,new String[]{"audio/*"}));assertNull(calls.get(0));assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
 }
 ArenaModernConsole.Bridge bridge(){return (ArenaModernConsole.Bridge)Shadows.shadowOf(view).getJavascriptInterface("BRArenaLocal");}
 String evaluated(){String js=Shadows.shadowOf(view).getLastEvaluatedJavascript();return js==null?"":js;}
 void awaitReply(int id)throws Exception{RehearsalScreenTest.await(()->evaluated().contains("brAndroidFileReply("+id+","));}
 @Test public void documentExportWritesExactUtf8AndReportsSuccessOnlyAfterClose()throws Exception{
  String text="{\"title\":\"Весняний кубок 🎯\"}";AtomicBoolean closed=new AtomicBoolean();
  ByteArrayOutputStream bytes=new ByteArrayOutputStream(){public void close()throws IOException{closed.set(true);super.close();}};
  Uri uri=Uri.parse("content://media-test/scenario");Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStream(uri,bytes);
  bridge().saveDocument(101,"cup.json","application/json",text);
  org.robolectric.shadows.ShadowActivity.IntentForResult intent=Shadows.shadowOf(a).getNextStartedActivityForResult();
  assertEquals(OperatorDocumentFiles.SAVE,intent.requestCode);assertEquals(Intent.ACTION_CREATE_DOCUMENT,intent.intent.getAction());
  assertEquals("cup.json",intent.intent.getStringExtra(Intent.EXTRA_TITLE));assertFalse(evaluated().contains("101,200"));
  a.onActivityResult(OperatorDocumentFiles.SAVE,Activity.RESULT_OK,new Intent().setData(uri));awaitReply(101);
  assertTrue(closed.get());assertEquals(text,new String(bytes.toByteArray(),StandardCharsets.UTF_8));assertTrue(evaluated().contains("101,200,"));
 }
 @Test public void documentProviderCloseFailureIsNotExportSuccess()throws Exception{
  Uri uri=Uri.parse("content://media-test/failure");
  Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStream(uri,new ByteArrayOutputStream(){public void close()throws IOException{throw new IOException("provider close failed");}});
  bridge().saveDocument(102,"cup.json","application/json","{}");
  a.onActivityResult(OperatorDocumentFiles.SAVE,Activity.RESULT_OK,new Intent().setData(uri));awaitReply(102);
  assertTrue(evaluated().contains("102,400,"));assertFalse(evaluated().contains("102,200,"));
 }
 @Test public void cancelledDocumentExportDoesNotWriteOrReportSuccess(){
  bridge().saveDocument(103,"cup.json","application/json","{}");
  a.onActivityResult(OperatorDocumentFiles.SAVE,Activity.RESULT_CANCELED,null);
  assertTrue(evaluated().contains("103,0,"));
 }
 @Test public void documentImportIsBoundedAndRetainsUtf8Bytes()throws Exception{
  Uri uri=Uri.parse("content://media-test/scenario");String text="{\"format\":\"brainring.arena\",\"title\":\"Їжачки 🎯\"}";
  Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerInputStream(uri,new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
  bridge().openDocument(104);a.onActivityResult(OperatorDocumentFiles.OPEN,Activity.RESULT_OK,new Intent().setData(uri));awaitReply(104);
  assertTrue(evaluated().contains("104,200,"));
  String encoded=evaluated().substring(evaluated().indexOf("104,200,")+8);encoded=encoded.substring(0,encoded.length()-1);
  String decoded=new String(android.util.Base64.decode(new org.json.JSONTokener(encoded).nextValue().toString(),android.util.Base64.DEFAULT),StandardCharsets.UTF_8);
  assertEquals(text,new org.json.JSONObject(decoded).getString("text"));
 }
 @Test public void reloadRetiresPendingExportAndDoesNotWriteSelectedUri()throws Exception{
  Uri uri=Uri.parse("content://media-test/scenario");ByteArrayOutputStream bytes=new ByteArrayOutputStream();
  Shadows.shadowOf(a.getApplicationContext().getContentResolver()).registerOutputStream(uri,bytes);
  bridge().saveDocument(105,"cup.json","application/json","must not write");
  view.getWebViewClient().onPageStarted(view,view.getUrl(),null);
  a.onActivityResult(OperatorDocumentFiles.SAVE,Activity.RESULT_OK,new Intent().setData(uri));
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(0,bytes.size());assertFalse(evaluated().contains("105,200"));
  bridge().saveDocument(106,"new.json","application/json","new");
  a.onActivityResult(OperatorDocumentFiles.SAVE,Activity.RESULT_OK,new Intent().setData(uri));awaitReply(106);assertEquals("new",bytes.toString("UTF-8"));
 }
 @Test public void exportCannotChoosePrivatePathOrUnboundedDocument(){
  bridge().saveDocument(107,"../private.json","application/json","{}");assertTrue(evaluated().contains("107,400,"));
  assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
  bridge().saveDocument(108,"cup.json","application/json",new String(new char[OperatorTextDocument.MAX_EXPORT_BYTES+1]));assertTrue(evaluated().contains("108,400,"));
  assertNull(Shadows.shadowOf(a).getNextStartedActivityForResult());
 }
 @Test public void pendingNetworkReplyCannotEnterReloadedDocumentWithReusedRequestId()throws Exception{
  Object document=org.robolectric.util.ReflectionHelpers.getField(bridge(),"document");
  long revision=org.robolectric.util.ReflectionHelpers.getField(document,"revision");
  java.lang.reflect.Method method=null;for(java.lang.reflect.Method item:ArenaModernConsole.class.getDeclaredMethods())if(item.getName().equals("reply"))method=item;
  assertNotNull(method);method.setAccessible(true);final java.lang.reflect.Method reply=method;
  Thread worker=new Thread(()->{try{reply.invoke(a.arenaModernConsole,view,document,revision,"192.168.1.42",1,new ArenaOperatorLan.Reply(200,"old".getBytes(StandardCharsets.UTF_8)));}catch(Exception error){throw new RuntimeException(error);}});
  worker.start();worker.join();view.getWebViewClient().onPageStarted(view,view.getUrl(),null);
  Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertFalse(evaluated().contains("brAndroidReply(1,"));
  long next=org.robolectric.util.ReflectionHelpers.getField(document,"revision");
  reply.invoke(a.arenaModernConsole,view,document,next,"192.168.1.42",1,new ArenaOperatorLan.Reply(200,"new".getBytes(StandardCharsets.UTF_8)));
  assertTrue(evaluated().contains("brAndroidReply(1,200,"));
 }
 @Test public void cancelledAndReloadedQueuedCommandsCannotBeSentLater()throws Exception{
  java.util.concurrent.ThreadPoolExecutor io=org.robolectric.util.ReflectionHelpers.getField(a.arenaModernConsole,"io");
  java.util.concurrent.CountDownLatch started=new java.util.concurrent.CountDownLatch(2),release=new java.util.concurrent.CountDownLatch(1);
  Runnable hold=()->{started.countDown();try{release.await();}catch(InterruptedException error){Thread.currentThread().interrupt();}};
  io.execute(hold);io.execute(hold);
  try{
   assertTrue(started.await(2,java.util.concurrent.TimeUnit.SECONDS));
   bridge().request(601,"POST",ArenaOperatorLan.API+"cmd","","cmd=next");
   bridge().requestBytes(602,"POST",ArenaOperatorLan.SCENARIOS+"cmd","","application/json","e30=");
   assertEquals(2,io.getQueue().size());
   Runnable[] queued=io.getQueue().toArray(new Runnable[0]);
   bridge().cancelRequest(601);
   assertEquals(1,io.getQueue().size());assertTrue(((java.util.concurrent.Future<?>)queued[0]).isCancelled());
   view.getWebViewClient().onPageStarted(view,view.getUrl(),null);
   assertTrue(io.getQueue().isEmpty());assertTrue(((java.util.concurrent.Future<?>)queued[1]).isCancelled());
   // Even a worker that already dequeued these tasks may only observe cancellation.
   for(Runnable command:queued)command.run();
   Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
   assertFalse(evaluated().contains("brAndroidReply(60"));
  }finally{release.countDown();}
 }
}
