package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.net.Uri;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import java.util.LinkedHashSet;

/** One user-initiated document request, owned by the WebView that opened it. */
final class OperatorMediaPicker {
 static final int REQUEST=0xA30,MAX_FILES=32;
 interface Notice{void show(String message);}
 private final Activity host;
 private final Notice notice;
 private ValueCallback<Uri[]> callback;
 private WebView owner;
 private boolean pending,multiple,audio,text;
 OperatorMediaPicker(Activity host,Notice notice){this.host=host;this.notice=notice;}
 boolean choose(WebView view,ValueCallback<Uri[]> next,WebChromeClient.FileChooserParams params){
  return choose(view,next,params,false);
 }
 boolean choose(WebView view,ValueCallback<Uri[]> next,WebChromeClient.FileChooserParams params,boolean scenarioMedia){
  if(next==null)return false;
  int mode=params==null?-1:params.getMode();
  if(pending||host.isFinishing()||host.isDestroyed()||mode!=WebChromeClient.FileChooserParams.MODE_OPEN&&mode!=WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE){next.onReceiveValue(null);return true;}
  owner=view;callback=next;multiple=mode==WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE;pending=true;
  audio=false;text=false;
  if(scenarioMedia&&params.getAcceptTypes()!=null)for(String accept:params.getAcceptTypes())if(accept!=null)for(String type:accept.split(",")){
   type=type.trim();if(type.startsWith("audio/"))audio=true;if(type.equals("text/plain")||type.equalsIgnoreCase(".txt"))text=true;
  }
  // Do not use a page-supplied capture/output Intent or persist broad grants.
  Intent pick=new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
  java.util.ArrayList<String> types=new java.util.ArrayList<>();types.add("image/*");types.add("video/*");if(audio)types.add("audio/*");if(text)types.add("text/plain");
  pick.putExtra(Intent.EXTRA_MIME_TYPES,types.toArray(new String[0]));
  pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE,multiple);pick.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  try{host.startActivityForResult(pick,REQUEST);}
  catch(ActivityNotFoundException|SecurityException e){pending=false;finish(null);notice.show("На телефоні немає доступного вибору медіафайлів");}
  return true;
 }
 void cancel(WebView view){if(owner==view)finish(null);}
 boolean busy(){return pending;}
 void close(){finish(null);}
 private void finish(Uri[] selected){
  ValueCallback<Uri[]> done=callback;callback=null;owner=null;
  if(done!=null)done.onReceiveValue(selected);
 }
 private boolean media(Uri uri){
  if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)return false;
  try{
   ProviderInfo provider=host.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
   // An external picker must not expose this application's own private provider.
   if(provider!=null&&provider.applicationInfo!=null&&provider.applicationInfo.uid==host.getApplicationInfo().uid)return false;
   String type=host.getContentResolver().getType(uri);
   return type!=null&&(type.startsWith("image/")||type.startsWith("video/")||audio&&type.startsWith("audio/")||text&&type.equals("text/plain"));
  }catch(RuntimeException invalid){return false;}
 }
 boolean result(int request,int result,Intent data){
  if(request!=REQUEST)return false;
  if(!pending)return true;
  pending=false;
  if(callback==null||host.isFinishing()||host.isDestroyed()||result!=Activity.RESULT_OK||data==null){finish(null);return true;}
  LinkedHashSet<Uri> selected=new LinkedHashSet<>();
  ClipData clips=data.getClipData();
  if(clips!=null){
   if(clips.getItemCount()>MAX_FILES){finish(null);notice.show("Оберіть не більше "+MAX_FILES+" медіафайлів за раз");return true;}
   for(int i=0;i<clips.getItemCount();i++)selected.add(clips.getItemAt(i).getUri());
  }else if(data.getData()!=null)selected.add(data.getData());
  if(selected.isEmpty()||!multiple&&selected.size()!=1){finish(null);return true;}
  for(Uri uri:selected)if(!media(uri)){finish(null);notice.show(text?"Оберіть зображення, аудіо, відео або текстовий файл через системний вибір файлів":audio?"Оберіть зображення, аудіо або відео через системний вибір файлів":"Оберіть зображення або відео через системний вибір файлів");return true;}
  finish(selected.toArray(new Uri[0]));return true;
 }
}
