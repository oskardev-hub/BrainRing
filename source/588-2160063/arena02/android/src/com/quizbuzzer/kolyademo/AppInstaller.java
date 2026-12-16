package com.quizbuzzer.kolyademo;
import android.content.*;
import android.content.pm.*;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import java.io.*;
import javax.net.ssl.HttpsURLConnection;
import java.security.MessageDigest;
import java.util.*;
import java.lang.ref.WeakReference;

/** Process-owned APK transaction. Worker never captures an Activity or dialog.
 * Installation always uses Android's user-confirmed package installer. */
final class AppInstaller {
 static final int MAX_BYTES=32*1024*1024, PERMISSION_REQUEST=883;
 private static final String KEY="pendingAppUpdate";
 private static final Handler main=new Handler(Looper.getMainLooper());
 private static ApkUpdateJob job=new ApkUpdateJob();
 private static UpdateCoordinator.Ticket ticket;
 private static Context context;
 private static WeakReference<MainActivity> ui=new WeakReference<>(null);
 static ApkUpdateJob.State state(){return job.state();}
 static boolean busy(){return state().busy();}
 static boolean needsService(){return state().worker();}
 private static Context bind(MainActivity h){
  Context app=h.getApplicationContext();
  if(context!=app){
   context=app;job=new ApkUpdateJob();ticket=null;ui.clear();
   cleanInstallerCache(app);
  }
  ui=new WeakReference<>(h);return app;
 }
 // Only at process initialization, before a new worker can own either path.
 static void cleanInstallerCache(Context app){
  File part=new File(app.getCacheDir(),"brainring-update-part.apk");
  if(part.exists())part.delete();
  File apk=AppUpdateProvider.file(app);
  if(!apk.exists()||app.getSharedPreferences("demo",0).contains(KEY))return;
  try{
   // Handoff consumes KEY. Keep the APK while Android may still be reading it.
   long updated=app.getPackageManager().getPackageInfo(app.getPackageName(),0).lastUpdateTime;
   long cached=apk.lastModified();
   if(cached>0&&cached<updated)apk.delete();
  }catch(PackageManager.NameNotFoundException ignored){/* Leave the cache intact. */}
 }
 static void detach(MainActivity h){if(ui.get()==h)ui.clear();}
 private static void publish(boolean terminal){
  MainActivity h=ui.get();
  if(h!=null&&!h.destroyed)h.apkUpdateChanged(state(),terminal);
 }
 static boolean start(MainActivity h,AppUpdateCatalog release){
  if(h.destroyed||!h.ownsSession()||!h.foreground||release==null||busy()||UpdateCoordinator.busy(h)||h.mini.ota!=null)return false;
  final Context app=bind(h);
  ticket=UpdateCoordinator.claim(app,UpdateCoordinator.Kind.APK,job,null,null,release.code);
  if(ticket==null)return false;
  if(!job.begin(release,false)){UpdateCoordinator.release(ticket);return false;}
  final long id=state().id;
  publish(false);
  new Thread(new Runnable(){public void run(){download(app,id,release);}},"br-apk-download").start();
  return true;
 }
 private static void postProgress(Context app,long id,int progress){
  main.post(new Runnable(){public void run(){if(context==app&&job.progress(id,"Завантаження · "+progress+"%"))publish(false);}});
 }
 private static void download(Context app,long id,AppUpdateCatalog release){
  String error=null;File tmp=new File(app.getCacheDir(),"brainring-update-part.apk");
  try{
    if(release.code<=AppUpdateCatalog.installed(app))throw new IOException("У вас актуальна версія");
    HttpsURLConnection c=ReleaseAssetSource.open(release.path,15000,15000);
    try{
     if(c.getResponseCode()!=200)throw new IOException("Сервер не надав APK");
     int total=c.getContentLength();if(total<=0||total>MAX_BYTES)throw new IOException("Некоректний розмір APK");
     MessageDigest md=MessageDigest.getInstance("SHA-256");int at=0,last=-1;long deadline=android.os.SystemClock.elapsedRealtime()+120000;
     try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(tmp)){
      byte[] buf=new byte[8192];int n;while((n=in.read(buf))!=-1){
       if(android.os.SystemClock.elapsedRealtime()>deadline)throw new IOException("Час завантаження APK вичерпано");
       if(n>total-at)throw new IOException("Зайві дані APK");out.write(buf,0,n);md.update(buf,0,n);at+=n;
       int percent=(int)(at*100L/total);if(percent!=last){last=percent;final int progress=percent;postProgress(app,id,progress);}
      }
      out.getFD().sync();
     }
     if(at!=total||!hex(md.digest()).equals(release.sha256))throw new IOException("Контрольна сума APK не збігається");
    }finally{c.disconnect();}
    validate(app,tmp,release);
    File dest=AppUpdateProvider.file(app);
    if(!tmp.renameTo(dest))throw new IOException("Не вдалося зберегти оновлення");
    org.json.JSONObject saved=new org.json.JSONObject();
    saved.put("schema",1);saved.put("package",app.getPackageName());saved.put("versionCode",release.code);saved.put("versionName",release.version);saved.put("path",release.path);saved.put("sha256",release.sha256);
    if(!app.getSharedPreferences("demo",0).edit().putString("pendingAppUpdate",saved.toString()).commit())throw new IOException("Не вдалося зберегти план встановлення");

  }catch(Exception e){error=e.getMessage()==null?"Не вдалося завантажити оновлення":e.getMessage();}
  finally{tmp.delete();}
  final String result=error;main.post(new Runnable(){public void run(){
   if(context!=app||!job.current(id,ApkUpdateJob.Phase.DOWNLOAD))return;
   if(result!=null){fail(app,id,ApkUpdateJob.Phase.DOWNLOAD,result);return;}
   job.move(id,ApkUpdateJob.Phase.DOWNLOAD,ApkUpdateJob.Phase.READY,"Оновлення завантажено. Відкрийте BrainRing, щоб встановити.");
   publish(false);advance();releaseServiceIfIdle(app);
  }});
 }
 static String hex(byte[] bytes){StringBuilder b=new StringBuilder();for(byte x:bytes)b.append(String.format(Locale.ROOT,"%02x",x&255));return b.toString();}
 @SuppressWarnings("deprecation")
 static void validate(Context h,File apk,AppUpdateCatalog release)throws Exception{
  PackageManager pm=h.getPackageManager();int flags=Build.VERSION.SDK_INT>=28?PackageManager.GET_SIGNING_CERTIFICATES:PackageManager.GET_SIGNATURES;
  PackageInfo installed=pm.getPackageInfo(h.getPackageName(),flags);
  long installedCode=Build.VERSION.SDK_INT>=28?installed.getLongVersionCode():installed.versionCode;
  Signature[] trusted=Build.VERSION.SDK_INT>=28?(installed.signingInfo==null?null:installed.signingInfo.getApkContentsSigners()):installed.signatures;
  PackageInfo next=pm.getPackageArchiveInfo(apk.getAbsolutePath(),flags);
  if(next!=null){
   long code=Build.VERSION.SDK_INT>=28?next.getLongVersionCode():next.versionCode;
   ApkIdentity.check(h.getPackageName(),installedCode,release.code,release.version,next.packageName,code,next.versionName);
   Signature[] signers=Build.VERSION.SDK_INT>=28?(next.signingInfo==null?null:next.signingInfo.getApkContentsSigners()):next.signatures;
   if(signers!=null&&signers.length>0){checkSigners(trusted,signers);return;}
  }
  // Android 17: archive parsing and certificate extraction are distinct public APIs.
  // Fall back only when archive information/certificates are unavailable, never on a mismatch.
  if(Build.VERSION.SDK_INT>=37){
   try{Api37.validate(pm,apk,h.getPackageName(),installedCode,release,trusted);return;}
   catch(LinkageError|UnsupportedOperationException e){throw new IOException("Android не надав API перевірки APK",e);}
  }
  throw new IOException(next==null?"Android не зміг прочитати APK":"Android не надав підпис APK");
 }
 private static void checkSigners(Signature[] expected,Signature[] actual)throws IOException{
  if(expected==null||actual==null||expected.length==0||actual.length==0||!new HashSet<Signature>(Arrays.asList(expected)).equals(new HashSet<Signature>(Arrays.asList(actual))))throw new IOException("Підпис APK не збігається з установленим застосунком");
 }
 private static final class Api37 {
  static void validate(PackageManager pm,File apk,String own,long installed,AppUpdateCatalog release,Signature[] trusted)throws Exception{
   SigningInfo verified=PackageManager.getVerifiedSigningInfo(apk.getAbsolutePath(),SigningInfo.VERSION_SIGNING_BLOCK_V2);
   checkSigners(trusted,verified==null?null:verified.getApkContentsSigners());
   final String ns="http://schemas.android.com/apk/res/android";
   String[] identity=pm.parseAndroidManifest(apk,parser->{
    try{
     int event=parser.getEventType();
     while(event!=org.xmlpull.v1.XmlPullParser.START_TAG&&event!=org.xmlpull.v1.XmlPullParser.END_DOCUMENT)event=parser.next();
     if(event!=org.xmlpull.v1.XmlPullParser.START_TAG||!"manifest".equals(parser.getName()))return null;
     android.util.AttributeSet attrs=android.util.Xml.asAttributeSet(parser);
     int minor=attrs.getAttributeIntValue(ns,"versionCode",-1);
     int major=attrs.getAttributeIntValue(ns,"versionCodeMajor",0);
     if(minor==-1)return null;
     return new String[]{parser.getAttributeValue(null,"package"),Long.toString(((long)major<<32)|(minor&0xffffffffL)),parser.getAttributeValue(ns,"versionName")};
    }catch(Exception e){return null;}
   });
   if(identity==null)throw new IOException("Android не зміг прочитати маніфест APK");
   ApkIdentity.check(own,installed,release.code,release.version,identity[0],Long.parseLong(identity[1]),identity[2]);
  }
 }
 static void verifyCached(Context h,File apk,AppUpdateCatalog release)throws Exception{
  if(!apk.isFile()||apk.length()<=0||apk.length()>MAX_BYTES)throw new IOException("Файл оновлення відсутній або пошкоджений");
  MessageDigest digest=MessageDigest.getInstance("SHA-256");
  try(InputStream in=new FileInputStream(apk)){byte[] data=new byte[8192];int n;while((n=in.read(data))!=-1)digest.update(data,0,n);}
  if(!hex(digest.digest()).equals(release.sha256))throw new IOException("Контрольна сума APK не збігається");
  validate(h,apk,release);
 }

 private static void releaseServiceIfIdle(Context app){
  if(!needsService()&&!SessionRepository.hasLiveTransport())app.stopService(new Intent(app,ConnectionService.class));
 }
 private static void fail(Context app,long id,ApkUpdateJob.Phase from,String error){
  if(context!=app||!job.move(id,from,ApkUpdateJob.Phase.FAILED,error))return;
  app.getSharedPreferences("demo",0).edit().remove(KEY).apply();
  UpdateCoordinator.release(ticket);
  publish(true);releaseServiceIfIdle(app);
 }
 private static void advance(){
  MainActivity h=ui.get();if(h==null||h.destroyed||!h.foreground)return;
  ApkUpdateJob.State s=state();final Context app=context;
  if(s.phase==ApkUpdateJob.Phase.READY){
   if(Build.VERSION.SDK_INT>=26&&!h.getPackageManager().canRequestPackageInstalls()){
    if(!job.move(s.id,s.phase,ApkUpdateJob.Phase.PERMISSION,"Дозвольте встановлення оновлень"))return;
    publish(false);
    try{h.startActivityForResult(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+h.getPackageName())),PERMISSION_REQUEST);}
    catch(Exception e){fail(app,s.id,ApkUpdateJob.Phase.PERMISSION,"Не вдалося відкрити дозвіл встановлення");}
    return;
   }
   if(!job.move(s.id,s.phase,ApkUpdateJob.Phase.VERIFY,"Перевіряємо файл оновлення…"))return;
   publish(false);
   new Thread(new Runnable(){public void run(){
    String error=null;
    try{verifyCached(app,AppUpdateProvider.file(app),s.target);}catch(Exception e){error=e.getMessage()==null?"Не вдалося перевірити APK":e.getMessage();}
    final String result=error;main.post(new Runnable(){public void run(){
     if(context!=app||!job.current(s.id,ApkUpdateJob.Phase.VERIFY))return;
     if(result!=null){fail(app,s.id,ApkUpdateJob.Phase.VERIFY,result);return;}
     job.move(s.id,ApkUpdateJob.Phase.VERIFY,ApkUpdateJob.Phase.VERIFIED,"Файл перевірено");
     publish(false);advance();releaseServiceIfIdle(app);
    }});
   }},"br-apk-verify").start();
   return;
  }
  if(s.phase!=ApkUpdateJob.Phase.VERIFIED)return;
  try{
   if(Build.VERSION.SDK_INT>=26&&!h.getPackageManager().canRequestPackageInstalls())throw new IOException("Дозвіл на встановлення оновлень не надано");
   Intent intent=new Intent(Intent.ACTION_VIEW);
   intent.setDataAndType(AppUpdateProvider.URI,"application/vnd.android.package-archive");
   intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
   intent.setClipData(ClipData.newRawUri("BrainRing",AppUpdateProvider.URI));
   h.startActivity(intent);
   app.getSharedPreferences("demo",0).edit().remove(KEY).apply();
   job.move(s.id,s.phase,ApkUpdateJob.Phase.HANDED_OFF,"Підтвердіть встановлення в Android");
   UpdateCoordinator.release(ticket);
   publish(true);
  }catch(Exception e){fail(app,s.id,s.phase,e.getMessage()==null?"Не вдалося відкрити встановлення":e.getMessage());}
 }
 static void retryRestore(MainActivity h){if(!h.destroyed&&h.foreground&&state().phase==ApkUpdateJob.Phase.IDLE&&!UpdateCoordinator.busy(h)&&h.mini.ota==null&&h.getSharedPreferences("demo",0).contains(KEY))resume(h);}
 static void resume(MainActivity h){
  boolean replacement=ui.get()!=h;
  Context app=bind(h);
  ApkUpdateJob.State prior=state();
  if(prior.phase==ApkUpdateJob.Phase.PERMISSION){
   if(Build.VERSION.SDK_INT<26||h.getPackageManager().canRequestPackageInstalls())job.move(prior.id,prior.phase,ApkUpdateJob.Phase.READY,"Дозвіл надано");
   else if(replacement){fail(app,prior.id,prior.phase,"Дозвіл на встановлення оновлень не надано");return;}
  }
  if(state().phase==ApkUpdateJob.Phase.IDLE){
   String saved=app.getSharedPreferences("demo",0).getString(KEY,"");
   if(!saved.isEmpty())try{
    AppUpdateCatalog candidate=AppUpdateCatalog.parse(saved.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    if(candidate.code<=AppUpdateCatalog.installed(app)){
     // No installer still needs the cached payload once this version is installed.
     File apk=AppUpdateProvider.file(app);
     if(!apk.exists()||apk.delete())app.getSharedPreferences("demo",0).edit().remove(KEY).apply();
    }
    else if(!UpdateCoordinator.busy(app)&&h.mini.ota==null){ticket=UpdateCoordinator.claim(app,UpdateCoordinator.Kind.APK,job,null,null,candidate.code);if(ticket!=null&&!job.begin(candidate,true))UpdateCoordinator.release(ticket);}
   }catch(Exception e){app.getSharedPreferences("demo",0).edit().remove(KEY).apply();}
  }
  publish(false);advance();
 }
 static void permissionResult(MainActivity h){
  if(h.destroyed||!h.ownsSession())return;
  bind(h);
  ApkUpdateJob.State s=state();
  if(s.phase!=ApkUpdateJob.Phase.PERMISSION)return;
  if(Build.VERSION.SDK_INT>=26&&!h.getPackageManager().canRequestPackageInstalls()){fail(context,s.id,s.phase,"Дозвіл на встановлення оновлень не надано");return;}
  job.move(s.id,s.phase,ApkUpdateJob.Phase.READY,"Дозвіл надано");publish(false);advance();
 }
}
