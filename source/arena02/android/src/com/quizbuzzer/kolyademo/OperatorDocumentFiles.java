package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.webkit.WebView;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import org.json.JSONObject;

/** One explicitly chosen text document. Never reads a path supplied by a page.
 * A picker result belongs to its original document; reload/close retires it.
 * Success is emitted only after the provider's stream has flushed and closed. */
final class OperatorDocumentFiles {
 static final int OPEN=0xA31,SAVE=0xA32;
 static final long DEADLINE_MS=20000;
 interface Completion {void done(int status,String text);}
 private final MainActivity host;
 private Job current;
 private int picker;
 private boolean closed;
 private static final class Job {
  final WebView owner;final Completion completion;final byte[] bytes;
  volatile boolean cancelled;volatile Closeable stream;Thread worker;Runnable deadline;
  Job(WebView owner,Completion completion,byte[] bytes){this.owner=owner;this.completion=completion;this.bytes=bytes;}
 }
 OperatorDocumentFiles(MainActivity host){this.host=host;}
 boolean busy(){return picker!=0||current!=null;}
 void open(WebView owner,Completion done){start(owner,done,null,null,null);}
 void save(WebView owner,String name,String mime,String text,Completion done){
  try{start(owner,done,OperatorTextDocument.name(name),OperatorTextDocument.mime(mime),OperatorTextDocument.encode(text,OperatorTextDocument.MAX_EXPORT_BYTES));}
  catch(IOException error){done.done(400,error.getMessage());}
 }
 private void start(WebView owner,Completion done,String name,String mime,byte[] bytes){
  if(closed||host.destroyed||host.isFinishing()||owner==null){done.done(0,"");return;}
  if(busy()){done.done(400,"Завершіть попередній вибір файлу");return;}
  Job job=new Job(owner,done,bytes);current=job;picker=bytes==null?OPEN:SAVE;
  Intent intent=new Intent(bytes==null?Intent.ACTION_OPEN_DOCUMENT:Intent.ACTION_CREATE_DOCUMENT)
      .addCategory(Intent.CATEGORY_OPENABLE).setType(bytes==null?"*/*":mime);
  if(bytes==null){
   intent.putExtra(Intent.EXTRA_MIME_TYPES,new String[]{"application/json","application/x-ndjson","application/jsonl","text/plain","application/octet-stream"});
   intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
  }else intent.putExtra(Intent.EXTRA_TITLE,name);
  try{host.startActivityForResult(intent,picker);}
  catch(RuntimeException error){picker=0;finish(job,400,"На телефоні немає доступного вибору файлів");}
 }
 boolean result(int request,int result,Intent data){
  if(request!=OPEN&&request!=SAVE)return false;
  if(request!=picker)return true;
  picker=0;Job job=current;
  if(job==null)return true;
  if(result!=Activity.RESULT_OK){finish(job,0,"");return true;}
  Uri uri=data==null?null:data.getData();
  if(!external(uri)||data.getClipData()!=null&&data.getClipData().getItemCount()!=1){
   finish(job,400,"Оберіть один документ через системний вибір файлів");return true;
  }
  final Context app=host.getApplicationContext();
  job.deadline=()->cancel(job,400,"Файл не відповів вчасно. Повторіть вибір файлу");
  host.handler.postDelayed(job.deadline,DEADLINE_MS);
  job.worker=new Thread(()->{
   int status=200;String reply="";
   try{
    check(job);
    if(job.bytes==null){
     String name="scenario.json",mime="application/json";
     String reported=app.getContentResolver().getType(uri);if(reported!=null)mime=reported;
     try(Cursor cursor=app.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)){
      if(cursor!=null&&cursor.moveToFirst()){
       int index=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);if(index>=0&&!cursor.isNull(index))name=cursor.getString(index);
      }
     }
     check(job);
     String text;
     try(InputStream input=app.getContentResolver().openInputStream(uri)){
      job.stream=input;check(job);text=OperatorTextDocument.read(input);
     }finally{job.stream=null;}
     reply=new JSONObject().put("name",name).put("mime",mime).put("text",text).toString();
    }else{
     try(OutputStream output=app.getContentResolver().openOutputStream(uri,"wt")){
      if(output==null)throw new IOException("Файл недоступний");
      job.stream=output;check(job);
      for(int at=0;at<job.bytes.length;at+=8192){check(job);output.write(job.bytes,at,Math.min(8192,job.bytes.length-at));}
      check(job);output.flush();
     }finally{job.stream=null;}
    }
    check(job);
   }catch(Exception failure){status=400;reply="Не вдалося "+(job.bytes==null?"прочитати":"зберегти")+" файл";
    if(failure instanceof IOException&&failure.getMessage()!=null){String why=failure.getMessage();reply+=": "+why.substring(0,Math.min(200,why.length()));}
   }
   final int code=status;final String text=reply;
   host.handler.post(()->{if(!job.cancelled)finish(job,code,text);});
  },"br-operator-document");
  job.worker.start();return true;
 }
 private boolean external(Uri uri){
  if(uri==null||!"content".equals(uri.getScheme())||uri.getAuthority()==null)return false;
  try{
   ProviderInfo provider=host.getPackageManager().resolveContentProvider(uri.getAuthority(),0);
   return provider==null||provider.applicationInfo==null||provider.applicationInfo.uid!=host.getApplicationInfo().uid;
  }catch(RuntimeException invalid){return false;}
 }
 private static void check(Job job)throws java.io.InterruptedIOException{
  if(job.cancelled||Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
 }
 private void finish(Job job,int status,String text){
  if(current!=job)return;
  current=null;if(job.deadline!=null)host.handler.removeCallbacks(job.deadline);
  job.completion.done(status,text);
 }
 private void cancel(Job job,int status,String text){
  if(current!=job)return;
  job.cancelled=true;
  if(job.worker!=null)job.worker.interrupt();
  final Closeable stream=job.stream;
  if(stream!=null)new Thread(()->{try{stream.close();}catch(Exception ignored){}},"br-document-close").start();
  finish(job,status,text);
  // Keep an outstanding picker reserved until Android returns its result.
  // A new document cannot receive the previous document's URI.
 }
 void cancel(WebView owner){if(current!=null&&current.owner==owner)cancel(current,0,"");}
 void close(){closed=true;if(current!=null)cancel(current,0,"");}
}
