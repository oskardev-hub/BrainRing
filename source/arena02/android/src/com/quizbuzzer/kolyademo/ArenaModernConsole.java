package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.app.Presentation;
import android.content.Context;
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
 private WebView operator,audience;
 private String ip="",origin="";
 private boolean looking;
 private long lookupUntil;
 private final ThreadPoolExecutor io=new ThreadPoolExecutor(2,2,5,TimeUnit.SECONDS,new ArrayBlockingQueue<Runnable>(8));
 ArenaModernConsole(MainActivity host){this.host=host;io.allowCoreThreadTimeOut(true);}

 private final Runnable lookup=new Runnable(){public void run(){
  if(!looking||host.destroyed)return;
  if(SystemClock.uptimeMillis()>=lookupUntil||host.mini==null||!host.mini.connected()){
   looking=false;addressPrompt();return;
  }
  host.mini.readWifiStatus();
  host.handler.postDelayed(this,300);
 }};

 boolean remembered(){return ArenaOperatorLan.privateAddress(host.getSharedPreferences(PREF,0).getString("ip",""));}
 void show(){
  if(looking||dialog!=null||connectDialog!=null)return;
  if(host.mini!=null&&host.mini.connected()){
   looking=true;lookupUntil=SystemClock.uptimeMillis()+1800;lookup.run();
  }else{
   String last=host.getSharedPreferences(PREF,0).getString("ip","");
   if(ArenaOperatorLan.privateAddress(last))open(last,-1);
   else addressPrompt();
  }
 }

 void wifiStatus(byte[] p){
  if(!looking)return;
  String address=ArenaOperatorLan.addressFromStatus(p);
  if(!address.isEmpty()){
   looking=false;host.handler.removeCallbacks(lookup);open(address,(p[17]&255)|((p[18]&255)<<8));
  }
 }

 private void addressPrompt(){
  if(host.destroyed)return;
  EditText field=new EditText(host);
  field.setSingleLine(true);field.setInputType(InputType.TYPE_CLASS_PHONE);
  field.setHint("192.168.1.42");field.setText(host.getSharedPreferences(PREF,0).getString("ip",""));
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(8),host.dp(16),0);box.addView(field);
  AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("IP-адреса лампи")
    .setMessage("Телефон і лампа мають бути в одній мережі. IP та код підключення: «Налаштування → Wi‑Fi». Без Wi‑Fi користуйтеся звичайним пультом у застосунку через Bluetooth.")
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
  ip=address;origin="https://arena-"+ip.replace('.','-')+".invalid";
  host.getSharedPreferences(PREF,0).edit().putString("ip",ip).apply();
  Dialog d=new Dialog(host,android.R.style.Theme_Material_NoActionBar);dialog=d;
  if(d.getWindow()!=null)d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  LinearLayout column=host.col(),bar=new LinearLayout(host);
  // Code is displayed to the operator only; it stays out of browser storage and the public view.
  bar.addView(host.button("Закрити",host.WHITE,host.INK,v->d.dismiss()));
  bar.addView(host.button("IP: "+ip,host.WHITE,host.INK,v->{d.dismiss();addressPrompt();}));
  if(code>=1000)bar.addView(host.text("Код: "+code,13,host.INK));
  column.addView(bar);
  operator=page(host,false);
  column.addView(operator,new LinearLayout.LayoutParams(-1,0,1));
  d.setContentView(column,new ViewGroup.LayoutParams(-1,-1));
  d.setOnDismissListener(x->{if(dialog!=d)return;dialog=null;closeAudience();detach(operator);operator=null;});
  d.show();operator.loadUrl(origin+"/arena");
 }

 @android.annotation.SuppressLint({"SetJavaScriptEnabled","AddJavascriptInterface"})
 private WebView page(Context context,boolean publicPage){
  WebView view=new WebView(context);
  WebSettings settings=view.getSettings();settings.setJavaScriptEnabled(true);settings.setDomStorageEnabled(true);
  settings.setAllowFileAccess(false);settings.setAllowContentAccess(false);settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  settings.setMediaPlaybackRequiresUserGesture(!publicPage);
  view.addJavascriptInterface(new Bridge(view,ip,publicPage),"BRArenaLocal");
  final String ownHost=Uri.parse(origin).getHost();
  view.setWebViewClient(new WebViewClient(){
   @Override public boolean shouldOverrideUrlLoading(WebView web,WebResourceRequest r){return true;}
   @Override public WebResourceResponse shouldInterceptRequest(WebView web,WebResourceRequest r){
    Uri u=r.getUrl();
    if(!"GET".equals(r.getMethod())||!"https".equals(u.getScheme())||!ownHost.equals(u.getAuthority()))return ArenaConsole.blocked(403);
    String path=u.getPath();
    if("/arena/android-local.js".equals(path))return asset("operator/android-local.js","text/javascript");
    if((publicPage?"/arena/public":"/arena").equals(path))return asset(publicPage?"operator/public.html":"operator/console.html","text/html");
    return ArenaConsole.blocked(404);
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
  private final WebView view;private final String target;private final boolean readonly;
  Bridge(WebView view,String target,boolean readonly){this.view=view;this.target=target;this.readonly=readonly;}
  @JavascriptInterface public void request(int id,String method,String path,String token,String body){
   if(id<=0||!ArenaOperatorLan.allowed(readonly,method,path,token,body)){reply(view,id,null);return;}
   try{io.execute(()->{try{reply(view,id,ArenaOperatorLan.call(target,readonly,method,path,token,body));}catch(IOException e){reply(view,id,null);}});}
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
  v.removeJavascriptInterface("BRArenaLocal");
  if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
  v.destroy();
 }
 void destroy(){looking=false;host.handler.removeCallbacks(lookup);if(connectDialog!=null)connectDialog.dismiss();if(dialog!=null)dialog.dismiss();io.shutdownNow();}
}
