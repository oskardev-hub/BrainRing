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
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;

/** The same operator page as Chrome, bundled locally with a native private-LAN transport. */
final class ArenaModernConsole {
 private static final String PREF="arena-local";
 private final MainActivity host;
 private Dialog dialog;
 private AlertDialog connectDialog;
 private Presentation presentation;
 private volatile WebView operator,audience;
 private final OperatorMediaPicker mediaPicker;
 private String origin="";
 private volatile String target="";
 private final java.util.concurrent.ConcurrentHashMap<String,String> browserCookies=new java.util.concurrent.ConcurrentHashMap<>();
 private TextView networkLabel;
 private boolean looking;
 private long lookupUntil;
 private final ThreadPoolExecutor io=new ThreadPoolExecutor(2,2,5,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8));
 ArenaModernConsole(MainActivity host){this.host=host;mediaPicker=new OperatorMediaPicker(host,host::toast);io.allowCoreThreadTimeOut(true);}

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

 boolean remembered(){return ArenaOperatorLan.privateAddress(lastAddress());}
 boolean visible(){return looking||connectDialog!=null||dialog!=null;}
 private String lastAddress(){return host.getSharedPreferences(PREF,0).getString("ip","");}
 private LampNetwork network(){return host.mini==null?null:host.mini.lampNetwork;}

 void show(){
  if(visible())return;
  if(host.mini!=null&&host.mini.connected()){
   if(connectionReady())return;
   looking=true;lookupUntil=SystemClock.uptimeMillis()+6000;
   AlertDialog wait=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Адреса лампи")
       .setMessage("Отримуємо актуальну адресу лампи через Bluetooth…")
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
  AlertDialog prompt=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Адреса лампи недоступна")
      .setMessage(offline?"Лампа зараз без Wi-Fi. Гра на лампі триває. Для турнірного пульта й табло відновіть з’єднання з роутером. Класичний Bluetooth-пульт доступний окремо.":"Підключіть лампу й телефон до одного роутера. Після підключення Bluetooth адресу можна отримати автоматично.")
      .setPositiveButton("Налаштування Wi-Fi",(d,w)->host.wifiScreen.show())
      .setNeutralButton("Ввести IP вручну",(d,w)->addressPrompt())
      .setNegativeButton("Закрити",null).create();
  connectDialog=prompt;
  prompt.setOnDismissListener(d->{if(connectDialog==prompt)connectDialog=null;});
  prompt.show();
 }
 void networkChanged(){
  if(looking&&host.foreground){connectionReady();return;}
  LampNetwork lan=network();
  if(dialog!=null&&lan!=null&&lan.known)selectAddress(lan.address,lan.code);
 }
 private void selectAddress(String address,int code){
  target=address;
  if(!address.isEmpty())host.getSharedPreferences(PREF,0).edit().putString("ip",address).apply();
  if(networkLabel!=null)networkLabel.setText(address.isEmpty()?"Лампа без Wi-Fi · відновлюємо…":
      "IP: "+address+(code>=1000?" · Код: "+code:""));
 }
 void foregrounded(){
  host.handler.removeCallbacks(lookup);
  if(looking){lookupUntil=SystemClock.uptimeMillis()+6000;lookup.run();}
  else if(dialog!=null){networkChanged();lookup.run();}
 }
 void backgrounded(){host.handler.removeCallbacks(lookup);}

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
  origin="https://arena-"+address.replace('.','-')+".invalid";
  Dialog d=new Dialog(host,android.R.style.Theme_Material_NoActionBar);dialog=d;
  if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  LinearLayout column=host.col(),bar=new LinearLayout(host);
  // Code is displayed to the operator only; it stays out of browser storage and the public view.
  bar.addView(host.button("Закрити",host.WHITE,host.INK,v->d.dismiss()),new LinearLayout.LayoutParams(0,-2,1));
  bar.addView(host.button("Адреса",host.WHITE,host.INK,v->{d.dismiss();addressPrompt();}),new LinearLayout.LayoutParams(0,-2,1));
  networkLabel=host.text("",13,host.INK);
  networkLabel.setPadding(host.dp(12),host.dp(4),host.dp(12),host.dp(4));
  networkLabel.setMinLines(2);
  networkLabel.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
  selectAddress(address,code);
  column.addView(bar);
  column.addView(networkLabel);
  operator=page(host,false);
  column.addView(operator,new LinearLayout.LayoutParams(-1,0,1));
  d.setContentView(column,new ViewGroup.LayoutParams(-1,-1));
  d.setOnDismissListener(x->{if(dialog!=d)return;dialog=null;host.handler.removeCallbacks(lookup);networkLabel=null;target="";closeAudience();detach(operator);operator=null;});
  d.show();operator.loadUrl(origin+"/arena");
  if(host.foreground)lookup.run();
 }

 @android.annotation.SuppressLint({"SetJavaScriptEnabled","AddJavascriptInterface"})
 private WebView page(Context context,boolean publicPage){
  WebView view=new WebView(context);
  WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
  settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  settings.setMediaPlaybackRequiresUserGesture(!publicPage);
  view.addJavascriptInterface(new Bridge(view,publicPage),"BRArenaLocal");
  final String ownHost=Uri.parse(origin).getHost();
  view.setWebViewClient(new WebViewClient(){
   @Override public void onPageStarted(WebView web,String url,android.graphics.Bitmap icon){mediaPicker.cancel(web);}
   @Override public boolean shouldOverrideUrlLoading(WebView web,String url){return true;}
   @Override public boolean shouldOverrideUrlLoading(WebView web,WebResourceRequest r){return true;}
   @Override public WebResourceResponse shouldInterceptRequest(WebView web,WebResourceRequest r){
    Uri u=r.getUrl();
    if(!"GET".equals(r.getMethod())||!"https".equals(u.getScheme())||!ownHost.equals(u.getAuthority()))return ArenaConsole.blocked(403);
    String path=u.getPath();
    if("/arena/android-local.js".equals(path))return asset("operator/android-local.js","text/javascript");
    String page=publicPage?"/arena/public":"/arena";
    if(page.equals(path)||(page+"/").equals(path))return asset(publicPage?"operator/public.html":"operator/console.html","text/html");
    return ArenaConsole.blocked(404);
   }
  });
  if(!publicPage)view.setWebChromeClient(new WebChromeClient(){
   @Override public boolean onShowFileChooser(WebView web,ValueCallback<Uri[]> callback,FileChooserParams params){
    if(web!=operator||dialog==null||host.destroyed){callback.onReceiveValue(null);return true;}
    return mediaPicker.choose(web,callback,params);
   }
  });
  return view;
 }

 private WebResourceResponse asset(String name,String mime){
  try{
   InputStream in=host.getAssets().open(name);
   WebResourceResponse result=new WebResourceResponse(mime,"UTF-8",in);
   java.util.Map<String,String> headers=new java.util.HashMap<>();
   headers.put("Cache-Control","no-store");headers.put("X-Content-Type-Options","nosniff");
   headers.put("Content-Security-Policy","default-src 'none'; script-src 'self' 'unsafe-inline'; style-src 'unsafe-inline'; img-src blob:; media-src blob:; connect-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
   result.setResponseHeaders(headers);return result;
  }catch(IOException e){return ArenaConsole.blocked(404);}
 }

 private void reply(WebView view,int id,ArenaOperatorLan.Reply response){
  String data=response==null?"":Base64.encodeToString(response.body,Base64.NO_WRAP);
  String js="window.brAndroidReply&&window.brAndroidReply("+id+","+(response==null?0:response.status)+","+JSONObject.quote(data)+")";
  host.runOnUiThread(()->{if(view==operator||view==audience)view.evaluateJavascript(js,null);});
 }
 public final class Bridge{
  private final WebView view;private final boolean readonly;
  Bridge(WebView view,boolean readonly){this.view=view;this.readonly=readonly;}
  @JavascriptInterface public void request(int id,String method,String path,String token,String body){
   final String address=target;
   if((readonly?view!=audience:view!=operator)||id<=0||address.isEmpty()||!ArenaOperatorLan.allowed(readonly,method,path,token,body)){reply(view,id,null);return;}
   try{io.execute(()->{
    if((readonly?view!=audience:view!=operator)||!address.equals(target)){reply(view,id,null);return;}
    try{
     String savedCookie=readonly?null:browserCookies.get(address);
     String cookie=savedCookie==null?"":savedCookie;
     ArenaOperatorLan.Reply response=ArenaOperatorLan.call(address,readonly,method,path,token,body,cookie);
     if(!readonly&&address.equals(target)&&response.cookie!=null&&
         (path.equals(ArenaOperatorLan.API+"pair")||path.equals(ArenaOperatorLan.API+"logout"))){
      if(response.cookie.isEmpty())browserCookies.remove(address);else browserCookies.put(address,response.cookie);
     }
     reply(view,id,address.equals(target)?response:null);
    }catch(IOException e){reply(view,id,null);}
   });}
   catch(java.util.concurrent.RejectedExecutionException e){reply(view,id,null);}
  }
  @JavascriptInterface public void showPublic(){
   if(!readonly)host.runOnUiThread(()->{if(operator==view)openAudience();});
  }
 }

 private void openAudience(){
  if(presentation!=null)return;
  DisplayManager dm=(DisplayManager)host.getSystemService(Context.DISPLAY_SERVICE);
  Display[] external=dm==null?new Display[0]:dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
  if(external.length==0){host.toast("Підключіть другий екран Android або відкрийте табло на комп’ютері.");return;}
  Presentation p=new Presentation(host,external[0]);presentation=p;
  audience=page(p.getContext(),true);p.setContentView(audience,new ViewGroup.LayoutParams(-1,-1));
  p.setOnDismissListener(x->{if(presentation==p)closeAudience();});
  try{p.show();}catch(WindowManager.InvalidDisplayException e){closeAudience();host.toast("Другий екран недоступний");return;}
  audience.loadUrl(origin+"/arena/public?stage=1");
 }
 private void closeAudience(){
  if(presentation!=null){Presentation p=presentation;presentation=null;p.dismiss();}
  detach(audience);audience=null;
 }
 private void detach(WebView v){
  if(v==null)return;
  mediaPicker.cancel(v);
  v.removeJavascriptInterface("BRArenaLocal");
  if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
  v.destroy();
 }
 boolean result(int request,int result,Intent data){return mediaPicker.result(request,result,data);}
 void destroy(){looking=false;mediaPicker.close();host.handler.removeCallbacks(lookup);if(connectDialog!=null)connectDialog.dismiss();if(dialog!=null)dialog.dismiss();io.shutdownNow();}
}
