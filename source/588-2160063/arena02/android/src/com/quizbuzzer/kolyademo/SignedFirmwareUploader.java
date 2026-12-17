package com.quizbuzzer.kolyademo;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.lang.ref.WeakReference;
import android.widget.TextView;
import java.io.*;
import java.util.*;

final class SignedFirmwareUploader {
 static final int PICK=95;
 UpdateCoordinator.Ticket ticket;
 static SignedFirmwareUploader get(MainActivity h){
  SignedFirmwareUploader u=UpdateCoordinator.processOwner(h,SignedFirmwareUploader.class);
  return u!=null&&u.mini==h.mini&&h.ownsSession()&&!h.destroyed?u:null;
 }
 static boolean retained(MainActivity h){
  SignedFirmwareUploader u=UpdateCoordinator.processOwner(h,SignedFirmwareUploader.class);
  return u!=null&&u.mini==h.mini&&u.retained();
 }
 static void attach(MainActivity h){
  SignedFirmwareUploader u=get(h);
  if(u!=null&&u.retained()&&u.screen.get()!=h){u.detachUi();u.screen=new WeakReference<>(h);u.transferDialog();}
 }
 static void disconnect(MainActivity h){
  SignedFirmwareUploader u=get(h);if(u!=null)u.finish("Зв’язок припинено користувачем. Перевірте стан лампи.");
 }
 static void observeReceipt(MainActivity h){
  if(h.destroyed||!h.ownsSession()||!h.mini.connected()||h.mini.userDetached||get(h)!=null)return;
  String key="signedStageReceipt:"+h.mini.reconnectAddress();
  android.content.SharedPreferences prefs=h.getSharedPreferences("demo",0);String message=prefs.getString(key,"");
  if(!message.isEmpty()&&prefs.edit().remove(key).commit())h.otaNotice.preparationProblem(message);
 }
 boolean register(){
  MainActivity h=ui();if(ticket!=null||h==null)return false;
  ticket=UpdateCoordinator.claim(app,UpdateCoordinator.Kind.SIGNED_UPLOAD,this,null,address,0);
  return ticket!=null;
 }
 final Context app;final MiniBle mini;final SessionRepository repository;
 final Handler work=new Handler(Looper.getMainLooper());
 final String address,version;
 WeakReference<MainActivity> screen;
 SignedFirmwareFile file;FirmwareBleLink link;AlertDialog dialog;TextView label;
 int role=1,at=0;volatile boolean cancelled=false,closed=false;
 boolean metadataOwned=false,staged=false,aborting=false;
 String progressText="Готуємо Bluetooth…";
 Thread loader;
 volatile InputStream documentInput;
 boolean loadingFile;
 SignedFirmwareUploader(MainActivity h){
  app=h.getApplicationContext();mini=h.mini;repository=h.updateSessionLease().repository;
  screen=new WeakReference<>(h);address=mini.reconnectAddress();version=mini.firmwareVersion;
 }
 MainActivity ui(){MainActivity h=screen.get();return h!=null&&!h.destroyed&&h.ownsSession()?h:null;}
 boolean retained(){return repository.ownsStage(ticket);}
 boolean sameController(){return address!=null&&address.equals(mini.reconnectAddress())&&version.equals(mini.firmwareVersion)&&mini.connected()&&!mini.userDetached;}
 void detachUi(){if(dialog!=null){dialog.setOnCancelListener(null);dialog.dismiss();}dialog=null;label=null;screen.clear();}
 void progress(String text){progressText=text;if(label!=null)label.setText(text);}
 final Runnable deadline=new Runnable(){public void run(){if(current())finish("Час передавання вичерпано. Стан запису не підтверджено.");}};
 final Runnable fileReadDeadline=new Runnable(){public void run(){if(current()&&loadingFile)finish("Файл не відповів вчасно. Передавання не починалося; виберіть пакет знову.");}};
 static String fileProblem(MainActivity h){
  if(h.destroyed||!h.ownsSession()||!h.mini.connected())return "Підключіть лампу перед передаванням файлу";
  if(PhoneOtaCatalog.installed(h.mini.firmwareVersion)<=0)return FirmwareVersion.usb(h.mini.firmwareVersion)
    ?"Ця прошивка оновлюється через USB. Файл .brota не відкриває для неї OTA-канал."
    :"Підписаний OTA-канал лампи не підтверджено";
  if(!FirmwareBleLink.available(h.mini))return "Лампа не підтримує передавання підписаного файлу";
  if(android.os.Build.VERSION.SDK_INT<26)return "Передавання файлу через локальну мережу потребує Android 8 або новішої версії";
  if(h.otaNotice.appRequired())return "Спочатку встановіть доступне оновлення застосунку";
  if(!LocalWifiUpdater.idle(h))return "Завершіть питання перед підготовкою прошивки";
  return null;
 }
 static void pick(MainActivity h){
  String problem=fileProblem(h);if(problem!=null){h.toast(problem);return;}
  if(UpdateCoordinator.busy(h)){h.toast("Дочекайтеся завершення поточного оновлення");return;}
  SignedFirmwareUploader u=new SignedFirmwareUploader(h);if(!u.register())return;
  try{h.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),PICK);}
  catch(Exception e){u.finish(null);h.toast("Вибір файлу недоступний");}
 }
 static void download(MainActivity h){
  if(!h.requireEsp()||UpdateCoordinator.busy(h))return;
  SignedFirmwareUploader u=new SignedFirmwareUploader(h);if(!u.register())return;u.download();
 }
 void download(){
  MainActivity host=ui();if(host==null)return;
  label=new TextView(host);label.setTextSize(16);label.setPadding(32,24,32,24);
  label.setText("Завантажуємо підписаний пакет через інтернет телефону…");
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Оновлення через телефон").setView(label).setNegativeButton("Скасувати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){finish(null);}}).setOnCancelListener(new DialogInterface.OnCancelListener(){public void onCancel(DialogInterface d){finish(null);}}).create();dialog.show();
  loader=new Thread(new Runnable(){public void run(){
   Exception last=null;
   for(int attempt=0;attempt<3&&!closed;attempt++){
    javax.net.ssl.HttpsURLConnection conn=null;
    try{
     conn=(javax.net.ssl.HttpsURLConnection)new java.net.URL("https://brainring-ota.oskarpp.pp.ua/v2/current/package.brota").openConnection();
     conn.setConnectTimeout(12000);conn.setReadTimeout(12000);conn.setInstanceFollowRedirects(false);conn.setUseCaches(false);conn.setRequestProperty("Accept-Encoding","identity");
     int code=conn.getResponseCode();
     if(code==204)throw new IllegalStateException("Схвалених пакетів на сервері немає");
     if(code!=200)throw new IOException("HTTP "+code);
     int length=conn.getContentLength();
     if(length<266||length>0x300000)throw new IllegalStateException("Некоректний розмір серверного пакета");
     byte[] bytes;
     try(InputStream in=conn.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream(length)){
      byte[] block=new byte[8192];int n;
      while(!closed&&(n=in.read(block))!=-1){
       if(out.size()+n>length)throw new IllegalStateException("Пакет завеликий");
       out.write(block,0,n);
      }
      if(closed)return;
      if(out.size()!=length)throw new IOException("Неповне завантаження");
      bytes=out.toByteArray();
     }
     final SignedFirmwareFile checked=new SignedFirmwareFile(bytes);checked.verifyServerSignature();
     work.post(new Runnable(){public void run(){if(!current())return;MainActivity host=ui();if(host==null||!host.foreground){finish(null);return;}file=checked;if(dialog!=null){dialog.dismiss();dialog=null;}choose();}});
     return;
    }catch(Exception e){last=e;if(e instanceof IllegalStateException||e instanceof SecurityException||e instanceof IllegalArgumentException)break;}
    finally{if(conn!=null)conn.disconnect();}
    if(!closed)try{Thread.sleep(700L*(attempt+1));}catch(InterruptedException e){break;}
   }
   final String why=last==null?"Не вдалося завантажити пакет":last.getMessage();
   work.post(new Runnable(){public void run(){if(current())finish("Завантаження через телефон: "+why);}});
  }},"signed-network-package");loader.start();
 }
 static void destroy(MainActivity h){
  SignedFirmwareUploader u=UpdateCoordinator.processOwner(h,SignedFirmwareUploader.class);
  if(u==null||u.screen.get()!=h)return;
  if(u.retained())u.detachUi();else u.finish(null);
 }
 static void result(MainActivity h,int result,Intent data){
  SignedFirmwareUploader u=get(h);if(u==null){if(result==Activity.RESULT_OK&&!h.destroyed&&h.ownsSession())h.toast("Сеанс вибору файлу завершився. Виберіть пакет знову");return;}
  if(result!=Activity.RESULT_OK||data==null||data.getData()==null){u.finish(null);return;}u.load(data.getData());
 }
 boolean current(){return !closed&&UpdateCoordinator.owns(ticket)&&(retained()||ui()!=null);}
 void load(final Uri uri){
  MainActivity host=ui();if(!current()||host==null){finish(null);return;}
  if(loadingFile||file!=null||link!=null)return;
  if(!sameController()){finish("Лампа змінилася. Виберіть пакет знову.");return;}
  loadingFile=true;
  label=host.text("Читаємо й перевіряємо підписаний пакет. На лампу ще нічого не передається…",16,host.INK);
  label.setPadding(host.dp(24),host.dp(18),host.dp(24),host.dp(18));
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Файл оновлення").setView(label)
   .setNegativeButton("Скасувати",(d,w)->finish(null)).setOnCancelListener(d->finish(null)).show();
  work.postDelayed(fileReadDeadline,20000);
  loader=new Thread(new Runnable(){public void run(){try{
  byte[] bytes;try(InputStream in=app.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
   documentInput=in;
   if(closed||Thread.currentThread().isInterrupted())return;
   if(in==null)throw new IOException("Файл недоступний");byte[]block=new byte[8192];int n;while(!closed&&!Thread.currentThread().isInterrupted()&&(n=in.read(block))!=-1){if(out.size()+n>0x300000)throw new IOException("Пакет завеликий");out.write(block,0,n);}bytes=out.toByteArray();
  }
  if(closed)return;final SignedFirmwareFile checked=new SignedFirmwareFile(bytes);checked.verifyServerSignature();work.post(new Runnable(){public void run(){
   if(!current())return;loadingFile=false;work.removeCallbacks(fileReadDeadline);
   if(!sameController()){finish("Лампа змінилася. Виберіть пакет знову.");return;}
   if(dialog!=null){dialog.setOnCancelListener(null);dialog.dismiss();dialog=null;}
   file=checked;choose();
  }});
 }catch(final Exception e){work.post(new Runnable(){public void run(){if(current())finish(e.getMessage());}});}
 finally{documentInput=null;}}},"signed-package");loader.start();}
 void choose(){MainActivity host=ui();if(host==null||!host.foreground){finish(null);return;}dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Підписаний пакет")
  .setMessage("Підпис і контрольні суми підтверджено. Телефон передасть вибраний файл через тимчасову локальну мережу Wi-Fi. Лампа окремо перевірить допуск випуску. Встановлення та перезапуск будуть окремою дією.")
  .setPositiveButton("Підготувати лампу",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){role=1;startFile();}})
  .setNeutralButton("Підготувати оновлення кнопок",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){role=2;startFile();}})
  .setNegativeButton("Скасувати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){finish(null);}}).setOnCancelListener(new DialogInterface.OnCancelListener(){public void onCancel(DialogInterface d){finish(null);}}).create();dialog.show();}
 void startFile(){
  MainActivity host=ui();
  if(!current()||host==null||!host.foreground||file==null||!sameController()){finish("Лампа змінилася. Виберіть пакет знову.");return;}
  String problem=fileProblem(host);if(problem!=null){finish(problem);return;}
  SignedFirmwareFile selected=file;int selectedRole=role;
  // The live firmware accepts local Wi-Fi staging (38/33/39/40). Its
  // retired BLE image opcodes (32/34/35/36) are deliberately rejected.
  finish(null);LocalWifiUpdater.startFile(host,selectedRole,selected);
 }
 void start(){
  MainActivity host=ui();if(!current()||host==null||!host.foreground||file==null||!sameController()||fileProblem(host)!=null){finish("Лампа не готова до передавання");return;}
  // Verify imported packages too; the controller independently verifies
  // the exact envelope, image role and authorization before any install.
  try{file.verifyServerSignature();}catch(Exception e){finish("Підпис пакета не підтверджено");return;}
  link=FirmwareBleLink.acquire(mini,new FirmwareBleLink.Failure(){public void failed(String why){finish(why);}});
  if(link==null){finish("Дочекайтеся завершення поточної операції Bluetooth");return;}
  if(!repository.pinStage(host.updateSessionLease(),ticket)){finish("Не вдалося зберегти сеанс передавання");return;}
  ConnectionService.start(host);work.postDelayed(deadline,30*60*1000L);
  if(dialog!=null)dialog.dismiss();transferDialog();
  link.mtu(new Runnable(){public void run(){
   byte[] hello=new byte[4];FirmwareFile.word(hello,0,link.nonce);
   send(16,hello,()->send(32,new byte[]{(byte)role},()->{metadataOwned=true;at=0;metadata();}));
  }});
 }
 void transferDialog(){
  MainActivity host=ui();if(host==null)return;
  label=new TextView(host);label.setTextSize(16);label.setPadding(32,24,32,24);label.setText(progressText);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Запис без перезапуску").setView(label).setNegativeButton("Скасувати",null).create();dialog.setCancelable(false);
  ProductDialog.onShow(dialog,d->{dialog.getButton(-2).setEnabled(!cancelled&&!aborting);dialog.getButton(-2).setOnClickListener(v->{cancelled=true;progress("Скасування після поточного пакета…");dialog.getButton(-2).setEnabled(false);});});dialog.show();
 }
 void abort(String why){
  if(!current()||aborting)return;aborting=true;
  if(!metadataOwned||link==null||!link.active){finish(why);return;}
  link.exchange(37,new byte[0],s->finish((s[4]&255)==0?why:why+" Скасування не підтверджено · код "+(s[4]&255)));
 }
 void send(final int op,byte[]data,final Runnable next){send(op,data,-1,next);}
 void send(final int op,byte[]data,final int expectedOffset,final Runnable next){
  if(!current()||link==null||!link.active)return;
  if(!sameController()){finish("Лампа змінилася. Стан запису не підтверджено.");return;}
  if(cancelled){abort("Передавання скасовано. Поточну прошивку не замінено.");return;}
  link.exchange(op,data,s->{
   if(!current())return;
   if((s[4]&255)!=0){
    abort(op==32&&s[4]==5?FirmwareBleLink.LEGACY_OTA_REFUSED:"Лампа відхилила пакет · код "+(s[4]&255));
    return;
   }
   if(expectedOffset>=0&&FirmwareFile.word(s,9)!=expectedOffset){abort("Зміщення запису не збігається. Передавання зупинено.");return;}
   if(expectedOffset>=0)at=expectedOffset;
   next.run();
  });
 }
 void metadata(){
  if(at==266){send(34,new byte[0],()->{at=0;image();});return;}
  int n=Math.min(link.chunk(),266-at);int end=at+n;
  send(33,Arrays.copyOfRange(file.envelope,at,end),end,()->metadata());
 }
 void image(){
  final byte[] data=role==1?file.lamp:file.button;
  if(at==data.length){send(36,new byte[0],()->{
   staged=true;finish("Образ записано. Перевірте стан лампи перед окремим встановленням.");
  });return;}
  progress("Запис перевіреного APP · "+(at*100L/data.length)+"%\n"+at+" / "+data.length+" байт\nПоточна прошивка ще запущена.");
  int n=Math.min(link.chunk(),data.length-at),end=at+n;
  send(35,Arrays.copyOfRange(data,at,end),end,()->image());
 }
 void finish(String message){
  if(closed)return;MainActivity host=ui();boolean own=UpdateCoordinator.owns(ticket),pinned=retained();
  closed=true;loadingFile=false;work.removeCallbacksAndMessages(null);if(loader!=null)loader.interrupt();
  final InputStream input=documentInput;documentInput=null;
  if(input!=null)new Thread(()->{try{input.close();}catch(Exception ignored){}},"signed-package-close").start();
  if(link!=null)link.release();link=null;
  repository.unpinStage(ticket);UpdateCoordinator.release(ticket);detachUi();
  if(!own)return;
  if(host!=null&&message!=null)host.otaNotice.preparationProblem(message);
  else if(pinned&&address!=null)app.getSharedPreferences("demo",0).edit().putString("signedStageReceipt:"+address,message==null?"Передавання припинено. Перевірте стан лампи.":message).apply();
  if(host==null&&pinned)repository.finishDetachedUpdate();
  else if(pinned&&host!=null&&host.foreground){ConnectionService.stop(host);repository.refreshAfterStage();}
 }
}
