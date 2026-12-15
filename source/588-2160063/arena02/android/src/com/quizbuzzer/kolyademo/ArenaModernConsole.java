package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Base64;
import android.view.Display;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.*;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** The same operator page as Chrome, bundled locally with a native private-LAN transport. */
final class ArenaModernConsole {
 private static final String PREF="arena-local";
 private static final String ORIGINAL="/arena/og";
 private final MainActivity host;
 private Dialog dialog,hallPreview;
 private boolean original;
 private AlertDialog connectDialog;
 private Presentation presentation;
 // R5: the hall follows a second display by itself. When a projector/HDMI
 // adapter appears while the game console is open, the hall is shown on it;
 // when the cable is pulled the Presentation closes and returns on reconnect.
 private DisplayManager.DisplayListener displayWatch;
 private volatile WebView operator,audience;
 private final OperatorMediaPicker mediaPicker;
 private final OperatorDocumentFiles documentFiles;
 private static final class Document {
  final boolean original;
  Document(boolean original){this.original=original;}
  volatile long revision,pageRevision;volatile boolean scenarios;
  final java.util.concurrent.ConcurrentHashMap<Integer,FutureTask<Void>> requests=new java.util.concurrent.ConcurrentHashMap<>();
 }
 private final java.util.concurrent.ConcurrentHashMap<WebView,Document> documents=new java.util.concurrent.ConcurrentHashMap<>();
 private String origin="",originalAddress="";
 private volatile String target="";
 private final java.util.concurrent.ConcurrentHashMap<String,String> browserCookies=new java.util.concurrent.ConcurrentHashMap<>();
 /** Session tokens the phone obtained by itself (native sign-in), per lamp address. */
 private final java.util.concurrent.ConcurrentHashMap<String,String> nativeTokens=new java.util.concurrent.ConcurrentHashMap<>();
 private TextView networkLabel;
 private boolean looking;
 private long lookupUntil;
 private final ThreadPoolExecutor io=new ThreadPoolExecutor(2,2,5,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8));
 private static final long[] WEB_PACK_RETRY_MS={3000,5000,8000};
 private final ThreadPoolExecutor webPackIo=new ThreadPoolExecutor(1,1,5,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(1));
 private volatile WebPackJob webPackJob;
 private static final class WebPackJob {
  final String address,cookie;
  WebPackJob(String address,String cookie){this.address=address;this.cookie=cookie;}
 }
 ArenaModernConsole(MainActivity host){this.host=host;mediaPicker=new OperatorMediaPicker(host,host::toast);documentFiles=new OperatorDocumentFiles(host);io.allowCoreThreadTimeOut(true);webPackIo.allowCoreThreadTimeOut(true);}

 private final Runnable lookup=new Runnable(){public void run(){
  if(host.destroyed||!host.foreground)return;
  if(looking){
   if(connectionReady())return;
   if(SystemClock.uptimeMillis()>=lookupUntil||host.mini==null||!host.mini.connected()){
    finishLookup();
    showNetworkHelp();
    return;
   }
  }else if(dialog==null)return;
  if(host.mini!=null&&host.mini.connected())host.mini.readWifiStatus();
  host.handler.postDelayed(this,looking?550:3500);
 }};

 boolean originalOpen(){return original&&dialog!=null&&dialog.isShowing();}
 boolean remembered(){return ArenaOperatorLan.privateAddress(lastAddress());}
 boolean visible(){return looking||connectDialog!=null||dialog!=null;}
 private String lastAddress(){return host.getSharedPreferences(PREF,0).getString("ip","");}
 private LampNetwork network(){return host.mini==null?null:host.mini.lampNetwork;}

 void show(){if(!lampOn())return;show(false);}
 /** The question game is always the user's own game in the lamp's universal engine. */
 /** CI screenshot tour only: open the console against a simulated lamp without Bluetooth. */
 void openForTour(String address,int code){if(BuildInfo.TOUR)open(address,code);}
 private boolean lampOn(){if(host.mini.connected())return true;host.toast("Підключіть лампу, щоб відкрити цей розділ");return false;}
 private void show(boolean original){
  if(visible())return;
  this.original=original;
  LampNetwork current=network();
  if(current!=null&&current.fresh(SystemClock.elapsedRealtime())&&!current.configured&&current.address.isEmpty()){
    host.wifiScreen.showForArena();return;
  }
  if(host.mini!=null&&host.mini.connected()){
   if(connectionReady())return;
   looking=true;lookupUntil=SystemClock.uptimeMillis()+6000;
   AlertDialog wait=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Відкриваємо пульт гри")
       .setMessage("Отримуємо адресу лампи в мережі Wi‑Fi. Телефон і лампа мають бути в одній мережі.")
       .setNegativeButton("Скасувати",null).setNeutralButton("Ввести IP вручну",(d,w)->{
        finishLookup();addressPrompt();
       }).create();
   connectDialog=wait;
   wait.setOnDismissListener(d->{if(connectDialog==wait){connectDialog=null;looking=false;host.handler.removeCallbacks(lookup);}});
   wait.show();
   lookup.run();
  }else if(remembered()){
   open(lastAddress(),-1);
  }else showNetworkHelp();
 }

 private boolean connectionReady(){
  LampNetwork lan=network();
  if(lan==null||!lan.fresh(SystemClock.elapsedRealtime())||lan.address.isEmpty())return false;
  finishLookup();
  open(lan.address,lan.code);
  return true;
 }
 private void finishLookup(){
  looking=false;host.handler.removeCallbacks(lookup);
  AlertDialog current=connectDialog;connectDialog=null;
  if(current!=null)current.dismiss();
 }
 private void showNetworkHelp(){
  if(host.destroyed||!host.foreground)return;
  LampNetwork lan=network();
  boolean offline=host.mini!=null&&host.mini.connected()&&lan!=null&&lan.known&&lan.address.isEmpty();
  AlertDialog prompt=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Лампа поза мережею Wi‑Fi")
      .setMessage(offline?"Гра з питаннями працює через Wi‑Fi. Підключіть лампу до тієї ж мережі, що й телефон. Гра «Лише кнопки» працює і без Wi‑Fi.":"Підключіть лампу по Bluetooth, і застосунок сам дізнається її адресу в мережі Wi‑Fi.")
      .setPositiveButton("Налаштувати Wi‑Fi",(d,w)->host.wifiScreen.showForArena())
      .setNeutralButton("Ввести IP вручну",(d,w)->addressPrompt())
      .setNegativeButton("Закрити",null).create();
  connectDialog=prompt;
  prompt.setOnDismissListener(d->{if(connectDialog==prompt)connectDialog=null;});
  prompt.show();
 }
 void networkChanged(){
  if(looking&&host.foreground){connectionReady();return;}
  LampNetwork lan=network();
  if(dialog!=null&&lan!=null&&lan.known){
   if(original&&!lan.address.isEmpty()&&!lan.address.equals(originalAddress)){
    // Do not send a show document or command from this open controller to a different IP.
    switchTarget("");stopWebPackSync();
    if(networkLabel!=null)networkLabel.setText("Адреса лампи змінилася · натисніть, щоб перепідключити");
   }else selectAddress(lan.address,lan.code);
  }
 }
 // A reconnected IP can be identical. Invalidate the old work even then.
 private void switchTarget(String address){
  if(address.equals(target))return;
  target="";
  for(java.util.Map.Entry<WebView,Document> item:documents.entrySet()){
   Document doc=item.getValue();
   ++doc.revision;
   retireRequests(doc);
   item.getKey().evaluateJavascript("window.brAndroidLinkReset&&window.brAndroidLinkReset()",null);
  }
  target=address;
 }
 private void selectAddress(String address,int code){
  switchTarget(address);
  if(!address.isEmpty())host.getSharedPreferences(PREF,0).edit().putString("ip",address).apply();
  if(networkLabel!=null)networkLabel.setText(address.isEmpty()?"Лампа поза Wi‑Fi · відновлюємо зв’язок…":
      host.mini!=null&&host.mini.connected()?"Лампа на зв’язку":"Wi‑Fi · Bluetooth відновлюється");
  scheduleWebPackSync();
 }
 void foregrounded(){
  host.handler.removeCallbacks(lookup);
  if(looking){lookupUntil=SystemClock.uptimeMillis()+6000;lookup.run();}
  else if(dialog!=null){networkChanged();lookup.run();scheduleWebPackSync();}
 }
 void backgrounded(){host.handler.removeCallbacks(lookup);stopWebPackSync();}

 private void addressPrompt(){
  if(host.destroyed)return;
  EditText field=new EditText(host);
  field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_PHONE);
  field.setHint("Локальна IPv4-адреса лампи");
  String last=lastAddress();
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(8),host.dp(16),0);box.addView(field);
  if(remembered())box.addView(host.button("Остання відома: "+last,host.SOFT,host.INK,v->field.setText(last)));
  AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("IP-адреса лампи")
    .setMessage("Телефон і лампа мають бути в одній мережі. Адреса та підтвердження: «Доступ комп’ютера». Турнірний пульт потребує Wi‑Fi; окремий класичний пульт працює через Bluetooth.")
    .setView(box).setNegativeButton("Скасувати",null).setPositiveButton("Відкрити",null).create();
  connectDialog=d;d.setOnDismissListener(x->{if(connectDialog==d)connectDialog=null;});d.show();
  d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
   String address=field.getText().toString().trim();
   if(!ArenaOperatorLan.privateAddress(address)){field.setError("Введіть локальну IPv4-адресу");return;}
   d.dismiss();open(address,-1);
  });
 }

 private void open(String address,int code){
  if(host.destroyed||dialog!=null||!ArenaOperatorLan.privateAddress(address))return;
  originalAddress=original?address:"";
  origin="https://arena-"+address.replace('.','-')+".invalid";
  Dialog d=new Dialog(host,android.R.style.Theme_Material_NoActionBar);dialog=d;
  if(d.getWindow()!=null){
   d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
   d.getWindow().setStatusBarColor(host.BG);d.getWindow().setNavigationBarColor(host.BG);
  }
  LinearLayout column=host.col();column.setBackgroundColor(host.BG);
  // One slim native bar: back to the app, live link state, hall screen. No IPs or codes:
  // the phone signs in by itself with the code it reads from the lamp over Bluetooth.
  LinearLayout bar=host.row();bar.setGravity(android.view.Gravity.CENTER_VERTICAL);
  bar.setPadding(host.dp(8),host.dp(6),host.dp(8),host.dp(6));
  TextView back=host.button("‹ Назад",host.SOFT,host.INK,v->d.dismiss());
  back.setMinHeight(host.dp(44));back.setPadding(host.dp(14),0,host.dp(14),0);back.setContentDescription("Повернутися до застосунку");
  bar.addView(back,new LinearLayout.LayoutParams(-2,-2));
  networkLabel=host.text("",13,host.MUTED);
  networkLabel.setPadding(host.dp(12),0,host.dp(8),0);
  networkLabel.setMaxLines(2);
  networkLabel.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
  networkLabel.setOnClickListener(v->{d.dismiss();addressPrompt();});
  bar.addView(networkLabel,new LinearLayout.LayoutParams(0,-2,1));
  TextView hall=host.button("Екран залу",host.ACC,host.ON_ACC,v->openAudience());
  hall.setMinHeight(host.dp(44));hall.setPadding(host.dp(14),0,host.dp(14),0);
  bar.addView(hall,new LinearLayout.LayoutParams(-2,-2));
  selectAddress(address,code);
  column.addView(bar);
  operator=page(host,false);
  column.addView(operator,new LinearLayout.LayoutParams(-1,0,1));
  d.setContentView(column,new ViewGroup.LayoutParams(-1,-1));
  d.setOnDismissListener(x->{if(dialog!=d)return;dialog=null;unwatchDisplays();host.handler.removeCallbacks(lookup);networkLabel=null;target="";originalAddress="";stopWebPackSync();closeAudience();detach(operator);operator=null;});
  d.show();if(d.getWindow()!=null)d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  final WebView page=operator;
  final String entry=origin+(original?ORIGINAL:"/arena/scenarios");
  signIn(address,code,()->{if(operator==page&&dialog==d)page.loadUrl(entry);});
  watchDisplays();
  if(host.foreground)lookup.run();
  scheduleWebPackSync();
 }
 /**
  * The lamp's Bluetooth owner already knows the lamp's access code, so the phone
  * pairs over Wi‑Fi on its own and the web console never shows its login screen.
  * A failed or unsupported sign-in simply falls back to the console's own prompt.
  */
 private void signIn(String address,int code,Runnable then){
  if(code<1000||code>9999||browserCookies.containsKey(address)||nativeTokens.containsKey(address)){then.run();return;}
  if(networkLabel!=null)networkLabel.setText("Входимо в пульт…");
  try{io.execute(()->{
   try{
    ArenaOperatorLan.Reply r=ArenaOperatorLan.call(address,false,"POST",ArenaOperatorLan.API+"pair","","code="+code,"");
    if(r.status==200){
     String token="";
     try{token=new JSONObject(new String(r.body,StandardCharsets.UTF_8)).optString("token","");}catch(org.json.JSONException ignored){}
     if(token.matches("[0-9a-f]{32}"))nativeTokens.put(address,token);
     if(r.cookie!=null&&!r.cookie.isEmpty())pairedCookie(address,r.cookie);
    }
   }catch(IOException ignored){}
   host.runOnUiThread(()->{if(!host.destroyed){selectAddress(address,code);then.run();}});
  });}catch(java.util.concurrent.RejectedExecutionException busy){then.run();}
 }

 // Web entries share the paired browser cookie, but only the native operator lifecycle
 // can sync a fixed bundled asset. No bridge method can initiate a sync with arbitrary data.
 private void scheduleWebPackSync(){
  // Build 572: the one game is built into the lamp firmware; no web pack upload any more.
  if(true){stopWebPackSync();return;}
  if(dialog==null||operator==null||host.destroyed||!host.foreground)return;
  final String address=target,cookie=browserCookies.get(address);
  if(!ArenaOperatorLan.privateAddress(address)||cookie==null||!cookie.matches("[0-9a-f]{32}")){
   stopWebPackSync();return;
  }
  final WebPackJob previous=webPackJob;
  if(previous!=null&&address.equals(previous.address)&&cookie.equals(previous.cookie))return;
  final WebPackJob job=new WebPackJob(address,cookie);webPackJob=job;
  runWebPackSync(job,0);
 }
 private void stopWebPackSync(){webPackJob=null;}
 private boolean currentWebPack(WebPackJob job){
  return webPackJob==job&&job.address.equals(target)&&job.cookie.equals(browserCookies.get(job.address));
 }
 private void runWebPackSync(WebPackJob job,int attempt){
  if(!currentWebPack(job))return;
  try{webPackIo.execute(()->{
   if(!currentWebPack(job))return;
   ArenaWebPackSync.Result result;
   try{
    byte[] pack=ArenaWebPackSync.read(host.getAssets().open(ArenaWebPackSync.ASSET));
    byte[][] candidates={pack,readOptionalPack(ArenaWebPackSync.RELEASE53_ASSET),
     readOptionalPack(ArenaWebPackSync.PREVIOUS_ASSET),readOptionalPack(ArenaWebPackSync.OLDEST_ASSET)};
    result=ArenaWebPackSync.sync(candidates,new ArenaWebPackSync.Lamp(){
     @Override public ArenaOperatorLan.Reply status()throws IOException{return ArenaOperatorLan.webPackStatus(job.address);}
     @Override public ArenaOperatorLan.Reply upload(byte[] bytes)throws IOException{return ArenaOperatorLan.uploadWebPack(job.address,job.cookie,bytes);}
    },()->currentWebPack(job));
   }catch(IOException ignored){return;}
   if((result==ArenaWebPackSync.Result.BUSY||result==ArenaWebPackSync.Result.RETRY)&&
      attempt<WEB_PACK_RETRY_MS.length&&currentWebPack(job)){
    host.handler.postDelayed(()->runWebPackSync(job,attempt+1),WEB_PACK_RETRY_MS[attempt]);
   }
  });}catch(java.util.concurrent.RejectedExecutionException busy){
   if(attempt<WEB_PACK_RETRY_MS.length&&currentWebPack(job))
    host.handler.postDelayed(()->runWebPackSync(job,attempt+1),WEB_PACK_RETRY_MS[attempt]);
  }
 }
 private byte[] readOptionalPack(String name){
  try{return ArenaWebPackSync.read(host.getAssets().open(name));}catch(IOException missing){return null;}
 }
 private void pairedCookie(String address,String cookie){
  if(cookie.isEmpty())browserCookies.remove(address);else browserCookies.put(address,cookie);
  host.handler.post(this::scheduleWebPackSync);
 }

 @android.annotation.SuppressLint({"SetJavaScriptEnabled","AddJavascriptInterface"})
 private WebView page(Context context,boolean publicPage){
  WebView view=new WebView(context);
  Document document=new Document(original);documents.put(view,document);
  WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
  settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  settings.setMediaPlaybackRequiresUserGesture(!publicPage);
  view.addJavascriptInterface(new Bridge(view,publicPage,document),"BRArenaLocal");
  final String ownHost=Uri.parse(origin).getHost();
  view.setWebViewClient(new WebViewClient(){
   @Override public void onPageStarted(WebView web,String url,android.graphics.Bitmap icon){
    ++document.pageRevision;++document.revision;retireRequests(document);document.scenarios=url!=null&&Uri.parse(url).getPath()!=null&&Uri.parse(url).getPath().startsWith("/arena/scenarios");mediaPicker.cancel(web);documentFiles.cancel(web);
   }
   @Override public boolean shouldOverrideUrlLoading(WebView web,String url){return !navigation(Uri.parse(url),publicPage,ownHost,document.original);}
   @Override public boolean shouldOverrideUrlLoading(WebView web,WebResourceRequest r){return !"GET".equals(r.getMethod())||!navigation(r.getUrl(),publicPage,ownHost,document.original);}
   @Override public WebResourceResponse shouldInterceptRequest(WebView web,WebResourceRequest r){
    Uri u=r.getUrl();
    if(!"GET".equals(r.getMethod())||!"https".equals(u.getScheme())||!ownHost.equals(u.getAuthority()))return ArenaConsole.blocked(403);
    String path=u.getPath();
    if("/arena/android-local.js".equals(path))return asset("operator/android-local.js","text/javascript");
    if(document.original){
     if(!publicPage&&(ORIGINAL.equals(path)||(ORIGINAL+"/").equals(path))||
        publicPage&&((ORIGINAL+"/hall").equals(path)||(ORIGINAL+"/hall/").equals(path)))
      return asset("original/index.html","text/html",true);
     if((ORIGINAL+"/app.css").equals(path))return asset("original/app.css","text/css",true);
     if((ORIGINAL+"/app.js").equals(path))return asset("original/app.js","text/javascript",true);
     return ArenaConsole.blocked(404);
    }
    String page=publicPage?"/arena/public":"/arena";
    if(page.equals(path)||(page+"/").equals(path))return asset(publicPage?"operator/public.html":"operator/console.html","text/html");
    if("/arena/scenarios".equals(path)||"/arena/scenarios/".equals(path))return publicPage?ArenaConsole.blocked(403):asset("scenarios/index.html","text/html");
    if("/arena/scenarios/public".equals(path)||"/arena/scenarios/public/".equals(path))return asset("scenarios/public.html","text/html");
    if(path!=null&&path.matches("/arena/scenarios/(?:examples/)?[A-Za-z0-9_.-]+")&&!path.contains("..")){
     String name=path.substring("/arena/scenarios/".length());
     if(publicPage&&!java.util.Arrays.asList("api.js","public.js","public.css","public-renderer.js","sha256.js").contains(name))return ArenaConsole.blocked(403);
     String mime=name.endsWith(".js")?"text/javascript":name.endsWith(".css")?"text/css":name.endsWith(".json")?"application/json":name.endsWith(".md")?"text/markdown":null;
     if(mime!=null)return asset("scenarios/"+name,mime);
    }
    return ArenaConsole.blocked(404);
   }
  });
  view.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView web,ValueCallback<Uri[]> callback,FileChooserParams params){
    if((publicPage?web!=audience||!scenarioDocument(web):web!=operator)||dialog==null||host.destroyed||documentFiles.busy()){callback.onReceiveValue(null);return true;}
    return mediaPicker.choose(web,callback,params,scenarioDocument(web),document.original);
   }
   // WebView shows no JavaScript dialogs on its own and answers every confirm()
   // with "cancel", which would make "finish the game" and "new game" silently do
   // nothing on the phone. Only the operator page may ask, and only natively.
   @Override public boolean onJsAlert(WebView web,String url,String message,JsResult result){return jsDialog(web,message,result,null,null,false);}
   @Override public boolean onJsConfirm(WebView web,String url,String message,JsResult result){return jsDialog(web,message,result,null,null,true);}
   @Override public boolean onJsPrompt(WebView web,String url,String message,String preset,JsPromptResult result){return jsDialog(web,message,result,result,preset,true);}
  });
  return view;
 }
 private boolean jsDialog(WebView web,String message,JsResult result,JsPromptResult prompt,String preset,boolean cancelable){
  if(web!=operator||dialog==null||host.destroyed||host.isFinishing()||message==null){result.cancel();return true;}
  final boolean[] answered={false};
  final EditText field=prompt==null?null:new EditText(host);
  AlertDialog.Builder builder=new AlertDialog.Builder(host).setMessage(message.length()>500?message.substring(0,500):message);
  if(field!=null){field.setInputType(InputType.TYPE_CLASS_TEXT);field.setSingleLine(true);field.setText(preset==null?"":preset);builder.setView(field);}
  builder.setPositiveButton("OK",(d,w)->{
   if(answered[0])return;answered[0]=true;
   if(prompt!=null)prompt.confirm(field.getText().toString());else result.confirm();
  });
  if(cancelable)builder.setNegativeButton("Скасувати",(d,w)->{if(!answered[0]){answered[0]=true;result.cancel();}});
  builder.setOnCancelListener(d->{if(!answered[0]){answered[0]=true;result.cancel();}});
  builder.show();
  return true;
 }

 private static boolean navigation(Uri uri,boolean publicPage,String ownHost,boolean original){
  if(uri==null||!"https".equals(uri.getScheme())||!ownHost.equals(uri.getAuthority()))return false;
  String path=uri.getPath();
  if(original){String entry=publicPage?ORIGINAL+"/hall":ORIGINAL;return entry.equals(path)||(entry+"/").equals(path);}
  return publicPage?"/arena/public".equals(path)||"/arena/scenarios/public".equals(path):
      "/arena".equals(path)||"/arena/scenarios".equals(path)||"/arena/scenarios/".equals(path);
 }
 private static boolean scenarioDocument(WebView view){
  if(view==null||view.getUrl()==null)return false;
  String path=Uri.parse(view.getUrl()).getPath();return path!=null&&path.startsWith("/arena/scenarios");
 }
 private boolean current(WebView view,Document document,long revision){
  return document!=null&&documents.get(view)==document&&document.revision==revision&&(view==operator||view==audience)&&!host.destroyed;
 }
 private void submit(Document document,int id,Runnable action){
  FutureTask<Void> task=new FutureTask<Void>(action,null){
   @Override protected void done(){document.requests.remove(id,this);}
  };
  if(document.requests.putIfAbsent(id,task)!=null)throw new java.util.concurrent.RejectedExecutionException();
  try{io.execute(task);}catch(java.util.concurrent.RejectedExecutionException error){task.cancel(false);throw error;}
 }
 private void cancelRequest(Document document,int id){
  FutureTask<Void> task=document.requests.remove(id);
  if(task!=null){
   // A queued command must not run after its caller reports cancellation. An
   // already transmitted command remains unconfirmed; never retry it here.
   task.cancel(false);io.remove(task);
  }
 }
 private void retireRequests(Document document){
  if(document!=null)for(Integer id:document.requests.keySet())cancelRequest(document,id);
 }

 private WebResourceResponse asset(String name,String mime){return asset(name,mime,false);}
 private WebResourceResponse asset(String name,String mime,boolean strict){
  try{
   InputStream in=host.getAssets().open(name);
   WebResourceResponse result=new WebResourceResponse(mime,"UTF-8",in);
   java.util.Map<String,String> headers=new java.util.HashMap<>();
   headers.put("Cache-Control","no-store");headers.put("X-Content-Type-Options","nosniff");
   headers.put("Content-Security-Policy","default-src 'none'; script-src 'self'"+(strict?"":" 'unsafe-inline'")+
       "; style-src 'self' 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
   result.setResponseHeaders(headers);return result;
  }catch(IOException e){return ArenaConsole.blocked(404);}
 }

 private void reply(WebView view,Document document,long revision,String address,int id,ArenaOperatorLan.Reply response){
  String data=response==null?"":Base64.encodeToString(response.body,Base64.NO_WRAP);
  String headers=response==null?"{}":new JSONObject(response.headers).toString();
  String js="window.brAndroidReply&&window.brAndroidReply("+id+","+(response==null?0:response.status)+","+JSONObject.quote(data)+","+headers+")";
  host.runOnUiThread(()->{if(current(view,document,revision)&&address.equals(target))view.evaluateJavascript(js,null);});
 }
 private boolean currentPage(WebView view,Document document,long revision){
  return document!=null&&documents.get(view)==document&&document.pageRevision==revision&&view==operator&&!host.destroyed;
 }
 private void fileReply(WebView view,Document document,long revision,int id,int status,String text){
  if(!currentPage(view,document,revision)||view!=operator)return;
  String data=Base64.encodeToString(text.getBytes(StandardCharsets.UTF_8),Base64.NO_WRAP);
  view.evaluateJavascript("window.brAndroidFileReply&&window.brAndroidFileReply("+id+","+status+","+JSONObject.quote(data)+")",null);
 }
 private String sessionToken(String address,String pageToken,boolean readonly){
  if(readonly||pageToken==null||!pageToken.isEmpty())return pageToken==null?"":pageToken;
  String own=nativeTokens.get(address);return own==null?"":own;
 }
 public final class Bridge{
  private final WebView view;private final boolean readonly;private final Document document;
  Bridge(WebView view,boolean readonly,Document document){this.view=view;this.readonly=readonly;this.document=document;}
  @JavascriptInterface public void request(int id,String method,String path,String pageToken,String body){
   final long revision=document.revision;final String address=target;
   final String token=sessionToken(address,pageToken,readonly);
   if(!current(view,document,revision)||(readonly?view!=audience||document.scenarios:view!=operator)||
      id<=0||address.isEmpty()||document.original&&(!(ArenaOperatorLan.API+"pair").equals(path)||!"".equals(token))||
      !ArenaOperatorLan.allowed(readonly,method,path,token,body)){reply(view,document,revision,address,id,null);return;}
   try{submit(document,id,()->{
    if(!current(view,document,revision)||!address.equals(target)){reply(view,document,revision,address,id,null);return;}
    try{
     String savedCookie=readonly?null:browserCookies.get(address);
     String cookie=savedCookie==null?"":savedCookie;
     ArenaOperatorLan.Reply response=ArenaOperatorLan.call(address,readonly,method,path,token,body,cookie);
     if(!readonly&&current(view,document,revision)&&address.equals(target)&&response.cookie!=null&&
         (path.equals(ArenaOperatorLan.API+"pair")||path.equals(ArenaOperatorLan.API+"logout"))){
      pairedCookie(address,response.cookie);
     }
     reply(view,document,revision,address,id,address.equals(target)?response:null);
    }catch(IOException e){reply(view,document,revision,address,id,null);}
   });}
   catch(java.util.concurrent.RejectedExecutionException e){reply(view,document,revision,address,id,null);}
  }
  @JavascriptInterface public void requestBytes(int id,String method,String path,String pageToken,String contentType,String base64){
   final long revision=document.revision;final String address=target;
   final String token=document.original?pageToken:sessionToken(address,pageToken,readonly);
   byte[] decoded;
   int maxBase64=document.original?56000:12000; // 40 KiB game copy as Base64
   try{if(base64==null||base64.length()>maxBase64)throw new IllegalArgumentException();decoded=Base64.decode(base64,Base64.NO_WRAP);}
   catch(IllegalArgumentException error){reply(view,document,revision,address,id,null);return;}
   boolean allowed=document.original?"".equals(token)&&ArenaOperatorLan.originalAllowed(readonly,method,path,contentType,decoded):
       (!readonly||document.scenarios)&&ArenaOperatorLan.scenarioAllowed(readonly,method,path,token,contentType,decoded);
   if(!current(view,document,revision)||address.isEmpty()||id<=0||!allowed){reply(view,document,revision,address,id,null);return;}
   final byte[] bytes=decoded;
   try{submit(document,id,()->{
    if(!current(view,document,revision)||!address.equals(target))return;
    try{
     String saved=readonly?null:browserCookies.get(address);
     String cookie=saved==null?"":saved;
     ArenaOperatorLan.Reply response=document.original?
         ArenaOperatorLan.callOriginal(address,readonly,method,path,contentType,bytes,cookie):
         ArenaOperatorLan.callScenario(address,readonly,method,path,token,contentType,bytes,cookie);
     if(!readonly&&current(view,document,revision)&&address.equals(target)&&response.cookie!=null&&
         (path.equals(ArenaOperatorLan.SCENARIOS+"pair")||path.equals(ArenaOperatorLan.SCENARIOS+"logout"))){
      pairedCookie(address,response.cookie);
     }
     reply(view,document,revision,address,id,response);
    }catch(IOException error){reply(view,document,revision,address,id,null);}
   });}catch(java.util.concurrent.RejectedExecutionException error){reply(view,document,revision,address,id,null);}
  }
  @JavascriptInterface public void cancelRequest(int id){ArenaModernConsole.this.cancelRequest(document,id);}
  @JavascriptInterface public void openDocument(int id){
   final long revision=document.pageRevision;
   host.runOnUiThread(()->{
    if(readonly||id<=0||!currentPage(view,document,revision))return;
    if(mediaPicker.busy()){fileReply(view,document,revision,id,400,"Завершіть попередній вибір медіафайлів");return;}
    documentFiles.open(view,(status,text)->fileReply(view,document,revision,id,status,text));
   });
  }
  @JavascriptInterface public void saveDocument(int id,String name,String mime,String text){
   final long revision=document.pageRevision;
   host.runOnUiThread(()->{
    if(readonly||id<=0||!currentPage(view,document,revision))return;
    if(mediaPicker.busy()){fileReply(view,document,revision,id,400,"Завершіть попередній вибір медіафайлів");return;}
    documentFiles.save(view,name,mime,text,(status,value)->fileReply(view,document,revision,id,status,value));
   });
  }
  @JavascriptInterface public void showApproval(){
   final long revision=document.pageRevision;
   if(!readonly&&document.original)host.runOnUiThread(()->{
    if(currentPage(view,document,revision)&&host.foreground)host.arenaScreen.openPending();
   });
  }
  @JavascriptInterface public void showPublic(){
   final long revision=document.pageRevision;
   if(!readonly)host.runOnUiThread(()->{if(currentPage(view,document,revision))openAudience();});
  }
 }

 private void openAudience(){
  final String url=origin+(original?ORIGINAL+"/hall":scenarioDocument(operator)?"/arena/scenarios/public?auto=1":"/arena/public?stage=1");
  if(hallPreview!=null)return;
  if(presentation!=null){if(audience!=null&&!url.equals(audience.getUrl()))audience.loadUrl(url);return;}
  DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  Display[] external=dm==null?new Display[0]:dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
  if(external.length==0){
   Dialog preview=new Dialog(host,android.R.style.Theme_Material_NoActionBar);hallPreview=preview;
   LinearLayout content=host.col();
   content.setBackgroundColor(host.BG);content.setPadding(host.dp(12),host.dp(12),host.dp(12),0);
   content.addView(host.text("Так екран залу виглядатиме на проекторі. Підключіть другий екран до телефона або відкрийте адресу залу на комп’ютері.",13,host.MUTED));
   content.addView(host.button("Назад до пульта",host.SOFT,host.INK,v->preview.dismiss()));
   audience=page(host,true);
   content.addView(audience,new LinearLayout.LayoutParams(-1,0,1));
   preview.setContentView(content,new ViewGroup.LayoutParams(-1,-1));
   preview.setOnDismissListener(x->{if(hallPreview==preview)closeAudience();});
   preview.show();audience.loadUrl(url);return;
  }
  Presentation p=new Presentation(host,external[0]);presentation=p;
  audience=page(p.getContext(),true);p.setContentView(audience,new ViewGroup.LayoutParams(-1,-1));
  p.setOnDismissListener(x->{if(presentation==p)closeAudience();});
  try{p.show();}catch(WindowManager.InvalidDisplayException e){closeAudience();host.toast("Другий екран недоступний");return;}
  audience.loadUrl(url);
 }
 private void watchDisplays(){
  final DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  if(dm==null||displayWatch!=null)return;
  displayWatch=new DisplayManager.DisplayListener(){
   @Override public void onDisplayAdded(int id){autoAudience();}
   @Override public void onDisplayChanged(int id){}
   @Override public void onDisplayRemoved(int id){
    // Presentation dismisses itself with its display; nothing else to do.
   }
  };
  dm.registerDisplayListener(displayWatch,host.handler);
  // A projector that was already connected: show the hall after the console loads.
  host.handler.postDelayed(this::autoAudience,1500);
 }
 private void unwatchDisplays(){
  final DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  if(dm!=null&&displayWatch!=null)dm.unregisterDisplayListener(displayWatch);
  displayWatch=null;
 }
 private void autoAudience(){
  if(dialog==null||presentation!=null||hallPreview!=null||host.destroyed)return;
  final DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  if(dm==null||dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).length==0)return;
  openAudience();
  if(presentation!=null)host.toast("Екран залу виведено на другий дисплей");
 }
 private void closeAudience(){
  if(hallPreview!=null){Dialog preview=hallPreview;hallPreview=null;preview.dismiss();}
  if(presentation!=null){Presentation p=presentation;presentation=null;p.dismiss();}
  detach(audience);audience=null;
 }
 private void detach(WebView v){
  if(v==null)return;
  retireRequests(documents.remove(v));documentFiles.cancel(v);
  mediaPicker.cancel(v);
  v.removeJavascriptInterface("BRArenaLocal");
  if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
  v.destroy();
 }
 boolean result(int request,int result,Intent data){return documentFiles.result(request,result,data)||mediaPicker.result(request,result,data);}
 void destroy(){looking=false;stopWebPackSync();webPackIo.shutdownNow();documentFiles.close();mediaPicker.close();host.handler.removeCallbacks(lookup);if(connectDialog!=null)connectDialog.dismiss();if(dialog!=null)dialog.dismiss();io.shutdownNow();}
}
