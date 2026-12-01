package com.quizbuzzer.kolyademo;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothGatt;
import android.content.*;
import android.net.Uri;
import android.os.SystemClock;
import android.widget.*;
import java.io.*;
import java.util.*;
/** Native file picker -> one BLE link -> lamp / existing ESP-NOW button updater. */
final class SuiteUpdater {
 static final int PICK=94;
 UpdateCoordinator.Ticket ticket;
 static SuiteUpdater get(MainActivity h){return UpdateCoordinator.get(h,SuiteUpdater.class);}
 final MainActivity host;int kind;byte[] mac=new byte[6];FirmwareFile file;FirmwareBleLink link;
 AlertDialog dialog;TextView label;boolean cancelled=false;int at=0;long began=0;
 BluetoothGatt beforeReboot;String lampAddress;long verifyUntil;
 final Runnable verifyBoot=new Runnable(){public void run(){checkLampBoot();}};
 SuiteUpdater(MainActivity h){host=h;}
 boolean current(){return !host.destroyed&&host.ownsSession()&&UpdateCoordinator.owns(ticket);}
 static boolean canStart(MainActivity h){
  if(!h.requireEsp())return false;
  if(!FirmwareBleLink.available(h.mini)){h.toast("На лампі ще немає Bluetooth-оновлення. Перший перехід — APP лампи через USB, без стирання налаштувань");return false;}
  if(h.mini.ota!=null){h.toast("Оновлення вже триває");return false;}
  if(h.game.phase!=Game.READING&&h.game.phase!=Game.DONE&&h.game.phase!=Game.GAME_OVER){h.toast("Завершіть поточне питання перед оновленням");return false;}return true;
 }
 static void show(final MainActivity h){
  ManagedUpdateScreen.show(h);
 }
 static void legacyPicker(final MainActivity h){
  if(!canStart(h))return;
  final ArrayList<String> names=new ArrayList<>();
  final ArrayList<byte[]> buttons=new ArrayList<>();
  names.add("Лампа · APP .bin");names.add("Увесь комплект · .brupd");
  WirelessScreen w=h.wirelessScreen;
  for(int i=0;i<w.rows.length;i++){
   byte[] row=w.rows[i];
   if(row==null||(row[6]&255)==255)continue;
   names.add("Кнопка "+(i+1)+" · "+w.roleName(row[6]&255)+" · APP .bin");
   buttons.add(Arrays.copyOfRange(row,8,14));
  }
  new ProductDialog.Builder(h,R.style.ProductDialog).setTitle("Оновлення через Bluetooth").setItems(names.toArray(new String[0]),new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int i){
   SuiteUpdater u=new SuiteUpdater(h);u.kind=i==0?1:i==1?3:2;
   if(i>=2)u.mac=buttons.get(i-2);
   u.pick();
  }}).setNegativeButton("Скасувати",null).show();
 }
 static void showButton(MainActivity h,int slot){ManagedUpdateScreen.show(h);}

 void pick(){
  if(UpdateCoordinator.busy(host)){host.toast("Оновлення вже триває");return;}
  ticket=UpdateCoordinator.claim(host,UpdateCoordinator.Kind.LEGACY_UPLOAD,this,host,host.mini.reconnectAddress(),0);if(ticket==null)return;
  Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
  try{host.startActivityForResult(intent,PICK);}catch(ActivityNotFoundException e){clear();host.toast("На телефоні немає вибору файлів");}
 }
 static void fileResult(MainActivity h,int result,Intent data){SuiteUpdater u=get(h);if(u==null)return;if(result!=Activity.RESULT_OK||data==null||data.getData()==null){u.clear();return;}u.load(data.getData());}
 void load(final Uri uri){
  new Thread(new Runnable(){public void run(){try{
   final byte[]data;try(InputStream in=host.getContentResolver().openInputStream(uri);ByteArrayOutputStream out=new ByteArrayOutputStream()){
    if(in==null)throw new IOException("Файл недоступний");byte[]b=new byte[8192];int n;while((n=in.read(b))!=-1){if(out.size()+n>0x300000)throw new IOException("Файл завеликий. Виберіть APP BIN або .brupd");out.write(b,0,n);}data=out.toByteArray();
   }
   final FirmwareFile parsed=new FirmwareFile(data,kind);
   host.handler.post(new Runnable(){public void run(){if(!current())return;file=parsed;confirm();}});
  }catch(final Exception e){host.handler.post(new Runnable(){public void run(){error(e.getMessage());}});}}},"BrainRing-file-check").start();
 }
 void confirm(){
  String older=file.bundle&&(FirmwareFile.word(file.header,20)&0xffffffffL)<BuildInfo.BUNDLE_BUILD
      ?"\n\nЦе старіший комплект. Він може замінити новішу прошивку лампи та кнопок.":"";
  String target=kind==1?"лампи":kind==2?"вибраної кнопки":"всіх прив’язаних кнопок, потім лампи";
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Оновити прошивку?")
   .setMessage("Оновлення "+target+" через поточне Bluetooth-підключення. Wi-Fi телефону перемикати не потрібно.\n\nЗалиште застосунок відкритим. Розбудіть кнопки, заряд від 20%. Не вимикайте живлення. Після перезапуску лампи застосунок перевірить запущений образ."+older)
    .setNegativeButton("Скасувати",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface d,int w){clear();}
   })
    .setOnCancelListener(new DialogInterface.OnCancelListener(){
    public void onCancel(DialogInterface d){clear();}
   })
    .setPositiveButton("Оновити",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface d,int w){start();}
   }).create();
  dialog.show();
 }
 void start(){
  if(!current())return;
  if(!canStart(host)){clear();return;}
  link=FirmwareBleLink.acquire(host.mini,new FirmwareBleLink.Failure(){public void failed(String why){error(why);}});
  if(link==null){error("Дочекайтеся збереження поточних змін і повторіть оновлення");return;}
  lampAddress=host.mini.reconnectAddress();
  began=SystemClock.elapsedRealtime();label=new TextView(host);label.setTextSize(17);label.setPadding(32,24,32,24);label.setText("Підготовка Bluetooth…");
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Оновлення прошивки").setView(label).setNegativeButton("Скасувати",null).create();dialog.setCancelable(false);
  ProductDialog.onShow(dialog,new DialogInterface.OnShowListener(){public void onShow(DialogInterface d){dialog.getButton(-2).setOnClickListener(new android.view.View.OnClickListener(){public void onClick(android.view.View v){cancelled=true;label.setText("Скасування після поточного пакета…");dialog.getButton(-2).setEnabled(false);}});}});dialog.show();
  link.mtu(new Runnable(){public void run(){byte[]start=new byte[11];start[0]=(byte)kind;System.arraycopy(mac,0,start,1,6);FirmwareFile.word(start,7,link.nonce);send(1,start,new FirmwareBleLink.Reply(){public void received(byte[]b){at=0;metadata();}});}});
 }
 void send(int op,byte[]p,FirmwareBleLink.Reply r){if(link==null||!link.active)return;if(cancelled&&op!=7){cancel();return;}link.exchange(op,p,r);}
 void metadata(){if(at==160){send(3,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]b){at=0;image(kind==1?file.lamp:file.button);}});return;}
  int n=Math.min(link.chunk(),160-at);byte[]b=Arrays.copyOfRange(file.header,at,at+n);at+=n;send(2,b,new FirmwareBleLink.Reply(){public void received(byte[]s){metadata();}});
 }
 void image(final byte[]data){
  if(cancelled){cancel();return;}
  if(at==data.length){
   if(data==file.lamp){
    dialog.getButton(-2).setEnabled(false);
    label.setText("Перевіряємо записаний образ лампи…");
   }
   send(5,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]s){poll(s);}});
   return;
  }
  int n=Math.min(link.chunk(),data.length-at);final int next=at+n;
  label.setText((data==file.lamp?"Передавання лампи":"Передавання образу кнопки")+" · "+(at*100L/data.length)+"%\n"+at+" / "+data.length+" байт\nМинуло: "+((SystemClock.elapsedRealtime()-began)/1000)+" с"+transferRate(data.length));
  send(4,Arrays.copyOfRange(data,at,next),new FirmwareBleLink.Reply(){public void received(byte[]s){if(FirmwareFile.word(s,9)!=next){if(!current())return;SessionRepository repository=host.updateSessionLease().repository;BluetoothGatt session=link==null?null:link.session;int generation=host.mini.connectionGeneration;error("Зміщення запису не збігається. Передавання зупинено");repository.retireUncertainExchange(host.mini,session,generation);return;}at=next;image(data);}});
 }
 String transferRate(int total){
  long elapsed=SystemClock.elapsedRealtime()-began;
  if(at<=0||elapsed<5000)return "";
  long rate=at*1000L/Math.max(1,elapsed);if(rate<=0)return "";
  long remaining=(total-at+rate-1)/rate;
  return "\n"+rate+" Б/с · залишилось ≈ "+((remaining+59)/60)+" хв";
 }
 void poll(byte[]s){
  int phase=s[5]&255;
  if(phase==5){success();return;}
  if(cancelled){cancel();return;}
  if(phase==4){at=0;image(file.lamp);return;}
  if(phase==3){
   label.setText("Кнопка "+((s[7]&255)+1)+" не підтвердила оновлення. Розбудіть або зарядіть її. Уже перевірені кнопки збережено.");
   new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Кнопка недоступна").setMessage("Відновіть живлення/радіозв’язок і повторіть цей крок.").setNegativeButton("Скасувати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){cancelled=true;cancel();}}).setPositiveButton("Повторити",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){send(6,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]b){poll(b);}});}}).setCancelable(false).show();return;
  }
  label.setText("Оновлення й перевірка кнопок · "+(s[7]&255)+" / "+(s[8]&255)+"\nПоточна кнопка: "+((s[7]&255)+1)+"\nПередано "+FirmwareFile.word(s,9)+" байт. Розбудіть кнопку, якщо вона спить.");
  host.handler.postDelayed(new Runnable(){public void run(){send(8,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]b){poll(b);}});}},500);
 }
 void success(){
  if(kind==2){
   send(7,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]b){complete("Кнопка після перезапуску підтвердила контрольну суму прошивки.");}});
   return;
  }
  if(!file.supportsLampBootId()||lampAddress==null){
   written("Лампа перезапускається. Цей образ не надає підтвердження запущеної версії.");
   return;
  }
  beforeReboot=link.session;
  link.release();link=null;
  dialog.getButton(-2).setEnabled(false);
  label.setText("Образ записано. Очікуємо перезапуск лампи та підтвердження прошивки…");
  verifyUntil=SystemClock.elapsedRealtime()+65000;
  host.handler.postDelayed(verifyBoot,1000);
 }
 void checkLampBoot(){
  if(!current())return;
  if(SystemClock.elapsedRealtime()>=verifyUntil){
   written("Bluetooth не підтвердив запущений образ після перезапуску. Перевірте лампу й підключення.");
   return;
  }
  MiniBle mini=host.mini;
  if(mini.gatt!=beforeReboot&&mini.connected()&&lampAddress.equals(mini.reconnectAddress())){
   link=FirmwareBleLink.acquire(mini,new FirmwareBleLink.Failure(){
    public void failed(String why){
     link=null;
     if(current())host.handler.postDelayed(verifyBoot,1000);
    }
   });
   if(link!=null){
    link.readBootIdentity(new FirmwareBleLink.Reply(){public void received(byte[] status){
     link.release();link=null;
     if(file.matchesLampBootId(status)){complete("Лампа перезапустилася й підтвердила запущений образ.");return;}
     if(status!=null&&status.length==20&&(status[0]&255)==0xb9){
      written("Лампа запустила інший образ. Перевірте встановлену версію.");return;
     }
     host.handler.postDelayed(verifyBoot,1000);
    }});
    return;
   }
  }
  host.handler.postDelayed(verifyBoot,1000);
 }
 void written(String message){finish("Запис лампи завершено",message);}
 void complete(String message){finish("Оновлення завершено",message);}
 void finish(String title,String message){
  if(!current())return;
  if(link!=null)link.release();
  clear();
  new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(title).setMessage(message).setPositiveButton("Готово",null).show();
 }
 void cancel(){if(link==null||!link.active){clear();return;}link.exchange(7,new byte[0],new FirmwareBleLink.Reply(){public void received(byte[]b){link.release();clear();host.toast("Оновлення скасовано. Уже завершені кнопки залишаються оновленими");}});}
 void error(String why){
  if(!current())return;
  if(link!=null)link.release();
  clear();
  new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Оновлення зупинено").setMessage(why==null?"Не вдалося прочитати прошивку":why).setPositiveButton("Зрозуміло",null).show();
 }
 void clear(){host.handler.removeCallbacks(verifyBoot);if(dialog!=null){dialog.dismiss();dialog=null;} UpdateCoordinator.release(ticket);}
 static void close(MainActivity h){SuiteUpdater u=get(h);if(u!=null){u.cancelled=true;if(u.link!=null)u.link.release();u.clear();}}
}
