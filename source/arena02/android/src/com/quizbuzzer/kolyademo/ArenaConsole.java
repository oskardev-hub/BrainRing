package com.quizbuzzer.kolyademo;
import android.app.Activity;
import android.app.Dialog;
import android.app.Presentation;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.hardware.display.DisplayManager;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Base64;
import android.view.Display;
import android.view.KeyEvent;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.*;
import java.io.*;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * The full Bible Arena console inside the app: the same web console the
 * lamp serves, bundled in the APK (assets/arena), so it opens without a network
 * and always matches this app. The page talks to the lamp only through the
 * BRNative bridge:
 *  - Wi‑Fi first: plain HTTP to the lamp's private LAN address with this phone's
 *    own operator token (minted once over the trusted BLE channel, revocable in
 *    "Пристрої"); the token never goes to a public address;
 *  - Bluetooth fallback: the same request through ArenaTunnel when Wi‑Fi is
 *    unavailable (other network, router down) — slower, but the game goes on.
 * The lamp stays the only authority; this class only carries bytes.
 * An external display (HDMI or wireless display) gets the public screen as an
 * Android Presentation whose bridge can read nothing but /arena/api/v2/public.
 */
final class ArenaConsole {
 static final String HOST="brainring.app",ORIGIN="https://"+HOST,API="/arena/api/v2/";
 static final int PICK_FILE=91,SAVE_FILE=92;
 static final long LAN_RETRY_MS=15000;
 final MainActivity host;
 Dialog dialog;WebView web,screenWeb;Presentation screen;DisplayManager.DisplayListener displays;
 ValueCallback<Uri[]> chooser;byte[] pendingSave;
 volatile String address="",token="",lamp="";volatile long lanDownUntil;volatile boolean lanVerified;
 boolean minting;final ArrayList<Runnable> afterMint=new ArrayList<>();
 ExecutorService pool;

 ArenaConsole(MainActivity h){host=h;}
 SharedPreferences prefs(){return host.getSharedPreferences("arena",Context.MODE_PRIVATE);}

 boolean bleReady(){return host.mini!=null&&host.mini.connected()&&ArenaTunnel.available(host.mini);}
 String bleLamp(){try{return host.mini.gatt.getDevice().getAddress();}catch(Exception e){return "";}}
 boolean open(){return dialog!=null&&dialog.isShowing();}
 boolean remembered(){SharedPreferences p=prefs();return !p.getString("addr","").isEmpty()&&!p.getString("token","").isEmpty();}

 /** Opens the console. Works over Bluetooth, over Wi‑Fi with a remembered lamp, or both. */
 void show(){
  if(open())return;
  SharedPreferences prefs=prefs();address=prefs.getString("addr","");token=prefs.getString("token","");lamp=prefs.getString("lamp","");
  boolean ble=bleReady();
  if(ble){
   String now=bleLamp();
   if(!now.isEmpty()&&!now.equals(lamp)){address="";token="";lamp=now;lanVerified=false;}
  }
  if(!ble&&(address.isEmpty()||token.isEmpty())){
   new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Пульт Arena")
    .setMessage(host.mini!=null&&host.mini.connected()?"Прошивка лампи ще не підтримує Arena. Оновіть лампу до збірки Arena і підключіться знову."
     :"Підключіть лампу на головному екрані. Після першого відкриття пульт пам’ятає лампу й працює через Wi‑Fi навіть без Bluetooth.")
    .setPositiveButton("Зрозуміло",null).show();
   return;
  }
  if(pool==null)pool=Executors.newFixedThreadPool(3,r->{Thread t=new Thread(r,"arena-lan");t.setDaemon(true);return t;});
  lanDownUntil=0;
  if(ble)learnAddress();
  build();
 }

 /** Ask the lamp (over BLE) where it is on Wi‑Fi; mint our token if we have none. */
 void learnAddress(){
  ArenaTunnel.call(host.mini,"GET",API+"hello",null,(code,body)->{
   if(code!=200)return;
   try{String a=new JSONObject(body).optString("address","");
    if(!a.equals(address)){address=a;lanVerified=false;lanDownUntil=0;remember();}
    if(token.isEmpty()&&lanAddress()!=null)mint(null);
   }catch(Exception ignored){}
  });
 }
 void remember(){prefs().edit().putString("addr",address).putString("token",token).putString("lamp",lamp).apply();}
 /** One token per phone and lamp; a new one only when the lamp rejected ours. */
 void mint(Runnable then){
  if(then!=null)afterMint.add(then);
  if(minting)return;
  if(!bleReady()){runAfterMint();return;}
  minting=true;
  ArenaTunnel.call(host.mini,"POST",API+"token","{}",(code,body)->{
   minting=false;
   try{if(code==200){String t=new JSONObject(body).getString("token");if(t.matches("[0-9a-f]{64}")){token=t;lanVerified=false;lanDownUntil=0;remember();}}}catch(Exception ignored){}
   runAfterMint();
  });
 }
 void runAfterMint(){ArrayList<Runnable> run=new ArrayList<>(afterMint);afterMint.clear();for(Runnable r:run)r.run();}

 /** The lamp's address only if it is a private or link-local IPv4/IPv6 literal (no DNS, never a public host). */
 InetAddress lanAddress(){
  String a=address;
  if(a==null||a.isEmpty()||!a.matches("[0-9.]{7,15}|[0-9a-fA-F:]{2,39}"))return null;
  try{InetAddress ip=InetAddress.getByName(a);return ip.isSiteLocalAddress()||ip.isLinkLocalAddress()?ip:null;}catch(Exception e){return null;}
 }
 boolean lanUsable(){return !token.isEmpty()&&lanAddress()!=null&&SystemClock.elapsedRealtime()>=lanDownUntil;}
 String transport(){return lanUsable()&&(lanVerified||!bleReady())?"lan":"ble";}

 // ------------------------------------------------------------------ UI
 void build(){
  dialog=new Dialog(host,android.R.style.Theme_Material_NoActionBar);
  Window w=dialog.getWindow();
  if(w!=null){
   w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
   w.setStatusBarColor(0xff0f1211);w.setNavigationBarColor(0xff0f1211);
   w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0xff0f1211));
   w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
  }
  web=page(false);
  dialog.setContentView(web,new ViewGroup.LayoutParams(-1,-1));
  dialog.setOnKeyListener((d,key,e)->{
   if(key!=KeyEvent.KEYCODE_BACK||e.getAction()!=KeyEvent.ACTION_UP)return key==KeyEvent.KEYCODE_BACK;
   // Back first closes an open in-page dialog, then the console.
   web.evaluateJavascript("(function(){if(document.querySelector('.modal')){document.dispatchEvent(new KeyboardEvent('keydown',{key:'Escape'}));return 1}return 0})()",v->{if(!"1".equals(v))close();});
   return true;
  });
  dialog.setOnDismissListener(d->released());
  // The console is responsive: let a tablet or a phone on a stand turn it sideways.
  host.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
  dialog.show();
  web.loadUrl(ORIGIN+"/arena");
 }

 @android.annotation.SuppressLint({"SetJavaScriptEnabled","AddJavascriptInterface"})
 WebView page(boolean audience){
  Context ctx=audience&&screen!=null?screen.getContext():host;
  WebView v=new WebView(ctx);
  v.setBackgroundColor(0xff0f1211);
  WebSettings s=v.getSettings();
  s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setDatabaseEnabled(true);
  s.setAllowFileAccess(false);s.setAllowContentAccess(false);
  s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  s.setSupportZoom(false);s.setMediaPlaybackRequiresUserGesture(!audience);
  s.setTextZoom(100);
  v.addJavascriptInterface(new Bridge(v,audience),"BRNative");
  v.setWebViewClient(new WebViewClient(){
   @Override public WebResourceResponse shouldInterceptRequest(WebView view,WebResourceRequest r){return asset(r.getUrl());}
   @Override public boolean shouldOverrideUrlLoading(WebView view,WebResourceRequest r){return !HOST.equals(r.getUrl().getHost());}
  });
  if(!audience)v.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> callback,FileChooserParams params){
    if(chooser!=null)chooser.onReceiveValue(null);
    chooser=callback;
    try{host.startActivityForResult(params.createIntent(),PICK_FILE);}
    catch(ActivityNotFoundException e){chooser=null;callback.onReceiveValue(null);host.toast("На телефоні немає вибору файлів");}
    return true;
   }
  });
  return v;
 }

 /** Serves the bundled console; nothing outside the virtual origin is loaded. */
 WebResourceResponse asset(Uri u){
  if(!HOST.equals(u.getHost()))return blocked(403);
  String path=u.getPath()==null?"":u.getPath();
  String file=path.equals("/arena")||path.equals("/arena/")?"arena/index.html":(path.equals("/arena/public")||path.equals("/arena/public/"))?"arena/public.html":
   path.matches("/arena/(examples/)?[A-Za-z0-9_.-]+")&&!path.contains("..")?path.substring(1):null;
  if(file==null||path.startsWith(API))return blocked(404);
  try{
   InputStream in=host.getAssets().open(file);
   String ext=file.substring(file.lastIndexOf('.')+1).toLowerCase(Locale.ROOT);
   String type=ext.equals("html")?"text/html":ext.equals("js")?"text/javascript":ext.equals("css")?"text/css":ext.equals("json")?"application/json":ext.equals("md")?"text/markdown":"application/octet-stream";
   WebResourceResponse r=new WebResourceResponse(type,"utf-8",in);
   java.util.HashMap<String,String> h=new java.util.HashMap<>();h.put("Cache-Control","no-store");h.put("X-Content-Type-Options","nosniff");
   r.setResponseHeaders(h);return r;
  }catch(IOException e){return blocked(404);}
 }
 static WebResourceResponse blocked(int code){
  return new WebResourceResponse("text/plain","utf-8",code,code==404?"Not Found":"Forbidden",new java.util.HashMap<String,String>(),new ByteArrayInputStream(new byte[0]));
 }

 void close(){if(dialog!=null)dialog.dismiss();}
 void released(){
  closeScreen();
  if(web!=null){ViewGroup p=(ViewGroup)web.getParent();if(p!=null)p.removeView(web);web.destroy();web=null;}
  dialog=null;
  if(chooser!=null){chooser.onReceiveValue(null);chooser=null;}
  if(!host.destroyed)host.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
 }
 void destroy(){close();if(pool!=null){pool.shutdownNow();pool=null;}}

 /** Activity results routed from MainActivity; true when it was ours. */
 boolean result(int request,int result,Intent data){
  if(request==PICK_FILE){
   if(chooser!=null)chooser.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result,data));
   chooser=null;return true;
  }
  if(request==SAVE_FILE){
   byte[] bytes=pendingSave;pendingSave=null;
   if(result!=Activity.RESULT_OK||data==null||data.getData()==null||bytes==null)return true;
   try(OutputStream o=host.getContentResolver().openOutputStream(data.getData(),"wt")){
    if(o==null)throw new IOException();o.write(bytes);host.toast("Файл збережено");
   }catch(Exception e){host.toast("Не вдалося зберегти файл");}
   return true;
  }
  return false;
 }

 // ------------------------------------------------------------------ public screen on an external display
 Display presentationDisplay(){
  DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  if(dm==null)return null;
  Display[] list=dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
  return list.length==0?null:list[0];
 }
 void showScreen(Display d){
  if(screen!=null&&screen.getDisplay().getDisplayId()==d.getDisplayId())return;
  closeScreen();
  screen=new Presentation(host,d);
  screenWeb=page(true);
  screen.setContentView(screenWeb,new ViewGroup.LayoutParams(-1,-1));
  screen.setOnDismissListener(x->{if(screenWeb!=null){screenWeb.destroy();screenWeb=null;}screen=null;});
  try{screen.show();}catch(WindowManager.InvalidDisplayException e){closeScreen();host.toast("Другий екран недоступний");return;}
  screenWeb.loadUrl(ORIGIN+"/arena/public?auto=1");
  final DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  if(displays==null&&dm!=null){
   displays=new DisplayManager.DisplayListener(){
    public void onDisplayAdded(int id){}
    public void onDisplayChanged(int id){}
    public void onDisplayRemoved(int id){if(screen!=null&&screen.getDisplay().getDisplayId()==id){closeScreen();host.toast("Другий екран від’єднано");}}
   };
   dm.registerDisplayListener(displays,null);
  }
 }
 void closeScreen(){
  if(screen!=null){Presentation p=screen;screen=null;try{p.dismiss();}catch(Exception ignored){}}
  if(screenWeb!=null){screenWeb.destroy();screenWeb=null;}
  if(displays!=null){DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);if(dm!=null)dm.unregisterDisplayListener(displays);displays=null;}
 }

 // ------------------------------------------------------------------ transport
 /** One request from a page. The audience page may only read the public projection. */
 void request(final WebView target,final boolean audience,final int id,final String method,final String url,final byte[] body){
  boolean okMethod=method.equals("GET")||method.equals("POST")||method.equals("PUT")||method.equals("DELETE");
  boolean okUrl=url.startsWith(API)&&url.length()<600&&url.indexOf('\n')<0&&url.indexOf('\r')<0&&url.indexOf(' ')<0;
  if(audience)okUrl&=method.equals("GET")&&url.matches("/arena/api/v2/public(\\?rev=-?[0-9]{1,10})?");
  if(!okMethod||!okUrl){reply(target,id,0,null,null,"Запит заборонено");return;}
  if(lanUsable()&&pool!=null)pool.execute(()->lan(target,id,method,url,body,true));
  else host.runOnUiThread(()->ble(target,id,method,url,body));
 }
 void ble(final WebView target,final int id,String method,String url,byte[] body){
  if(!bleReady()){reply(target,id,0,null,null,lanAddress()==null?"Лампа не підключена":"Лампа недоступна ні через Wi‑Fi, ні через Bluetooth");return;}
  ArenaTunnel.call(host.mini,method,url,body,(code,data,err)->reply(target,id,code,null,data,err));
 }
 void lan(final WebView target,final int id,final String method,final String url,final byte[] body,final boolean retry){
  try{
   Http r=http(method,url,body);
   // A revoked or stale token: get a fresh one over BLE (owner of the lamp) and retry once.
   boolean denied=r.status==401||(url.startsWith(API+"hello")&&r.status==200&&new String(r.body,StandardCharsets.UTF_8).contains("\"authorized\":false"));
   if(denied&&retry&&bleReady()){host.runOnUiThread(()->mint(()->{if(pool!=null)pool.execute(()->lan(target,id,method,url,body,false));}));return;}
   if(!denied)lanVerified=true;
   reply(target,id,r.status,r.headers,r.body,null);
  }catch(IOException e){
   lanVerified=false;lanDownUntil=SystemClock.elapsedRealtime()+LAN_RETRY_MS;
   host.runOnUiThread(()->ble(target,id,method,url,body));
  }
 }
 static final class Http{int status;final JSONObject headers=new JSONObject();byte[] body=new byte[0];}
 /** Minimal HTTP/1.1 client for the lamp's private address (one request per connection). */
 Http http(String method,String path,byte[] body)throws IOException{
  InetAddress ip=lanAddress();if(ip==null)throw new IOException("no lan");
  Socket s=new Socket();
  try{
   s.connect(new InetSocketAddress(ip,80),1500);s.setSoTimeout(6000);s.setTcpNoDelay(true);
   StringBuilder h=new StringBuilder(256);
   h.append(method).append(' ').append(path).append(" HTTP/1.1\r\nHost: ").append(address)
    .append("\r\nAuthorization: Bearer ").append(token).append("\r\nX-BrainRing: 1\r\nCache-Control: no-store\r\nConnection: close\r\n");
   if(body!=null)h.append("Content-Type: application/octet-stream\r\nContent-Length: ").append(body.length).append("\r\n");
   h.append("\r\n");
   OutputStream o=new BufferedOutputStream(s.getOutputStream());
   o.write(h.toString().getBytes(StandardCharsets.ISO_8859_1));if(body!=null)o.write(body);o.flush();
   InputStream in=new BufferedInputStream(s.getInputStream());
   Http r=new Http();
   String status=line(in);String[] parts=status.split(" ");
   if(parts.length<2||!parts[0].startsWith("HTTP/"))throw new IOException("bad status");
   r.status=Integer.parseInt(parts[1]);
   int length=-1;boolean chunked=false;
   for(String l;!(l=line(in)).isEmpty();){
    int c=l.indexOf(':');if(c<1)continue;
    String k=l.substring(0,c).trim(),v=l.substring(c+1).trim(),lk=k.toLowerCase(Locale.ROOT);
    if(lk.equals("content-length"))length=Integer.parseInt(v);
    else if(lk.equals("transfer-encoding")&&v.toLowerCase(Locale.ROOT).contains("chunked"))chunked=true;
    else if(lk.equals("content-type")||lk.startsWith("x-"))try{r.headers.put(k,v);}catch(Exception ignored){}
   }
   ByteArrayOutputStream out=new ByteArrayOutputStream(length>0?length:1024);
   if(r.status==204||r.status==304||method.equals("HEAD")){}
   else if(chunked){for(int n;(n=Integer.parseInt(line(in).split(";")[0].trim(),16))>0;){copy(in,out,n);line(in);}}
   else if(length>=0)copy(in,out,length);
   else{byte[] b=new byte[4096];for(int n;(n=in.read(b))>0;){out.write(b,0,n);if(out.size()>512*1024)throw new IOException("too large");}}
   r.body=out.toByteArray();return r;
  }finally{try{s.close();}catch(IOException ignored){}}
 }
 static String line(InputStream in)throws IOException{
  StringBuilder b=new StringBuilder();
  for(int c;(c=in.read())!='\n';){if(c<0)throw new EOFException();if(c!='\r')b.append((char)c);if(b.length()>4096)throw new IOException("header too long");}
  return b.toString();
 }
 static void copy(InputStream in,OutputStream out,int n)throws IOException{
  if(n>512*1024)throw new IOException("too large");
  byte[] b=new byte[Math.min(8192,Math.max(1,n))];
  while(n>0){int r=in.read(b,0,Math.min(b.length,n));if(r<0)throw new EOFException();out.write(b,0,r);n-=r;}
 }
 /** Delivers a reply to the page that asked (base64 keeps every byte of chunked transfers). */
 void reply(final WebView target,int id,int status,JSONObject headers,byte[] body,String error){
  final String js="window.BRNativeReply&&BRNativeReply("+id+","+status+","+(headers==null?"{}":headers.toString())+","
   +JSONObject.quote(status==0?(error==null?"":error):Base64.encodeToString(body==null?new byte[0]:body,Base64.NO_WRAP))+")";
  host.runOnUiThread(()->{if(target!=null&&(target==web||target==screenWeb))target.evaluateJavascript(js,null);});
 }

 /** What the page may call. Runs on the WebView bridge thread. */
 final class Bridge{
  final WebView page;final boolean audience;
  Bridge(WebView p,boolean a){page=p;audience=a;}
  @JavascriptInterface public void request(int id,String method,String url,String data,boolean binary){
   byte[] body=null;
   if(!audience&&data!=null&&!(data.isEmpty()&&method.equals("GET"))){
    try{body=binary?Base64.decode(data,Base64.DEFAULT):data.getBytes(StandardCharsets.UTF_8);}catch(IllegalArgumentException e){reply(page,id,0,null,null,"Пошкоджені дані");return;}
   }
   ArenaConsole.this.request(page,audience,id,method==null?"":method,url==null?"":url,body);
  }
  @JavascriptInterface public String transport(){return ArenaConsole.this.transport();}
  @JavascriptInterface public boolean hasPublicDisplay(){return !audience&&presentationDisplay()!=null;}
  @JavascriptInterface public String openPublic(){
   if(audience)return "";
   final Display d=presentationDisplay();
   if(d==null)return "Другий екран не знайдено. Підключіть телевізор чи проектор кабелем (USB‑C → HDMI) або як бездротовий екран Android і натисніть ще раз.";
   host.runOnUiThread(()->{if(open())showScreen(d);});
   return "Публічний екран — на «"+d.getName()+"»";
  }
  @JavascriptInterface public void save(final String name,final String mime,final String text){
   if(audience||text==null)return;
   host.runOnUiThread(()->{
    pendingSave=text.getBytes(StandardCharsets.UTF_8);
    Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType(mime==null||mime.isEmpty()?"application/octet-stream":mime).putExtra(Intent.EXTRA_TITLE,name==null?"brainring.txt":name);
    try{host.startActivityForResult(i,SAVE_FILE);}catch(ActivityNotFoundException e){pendingSave=null;host.toast("На телефоні немає вибору місця для файлу");}
   });
  }
  @JavascriptInterface public void close(){if(!audience)host.runOnUiThread(ArenaConsole.this::close);}
 }
}
