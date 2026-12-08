package com.quizbuzzer.kolyademo;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.nio.charset.StandardCharsets;
final class WifiScreen {
 final MainActivity host;AlertDialog dialog,confirmation;EditText ssid,password;TextView status,feedback;LinearLayout list;Switch enabled;CheckBox openNetwork;View saveButton,scanButton,forgetButton,webButton;String webUrl="",consoleUrl="";int consoleCode=-1;LinearLayout manual;TextView manualButton;boolean autoScan,resultsLoading,manualOpen;int scanRetries;
 final byte[][] names=new byte[8][32];final int[] lengths=new int[8],parts=new int[8],rssis=new int[8];final boolean[] secured=new boolean[8],listed=new boolean[8];
 byte[]saved=new byte[32];String savedName="",submittedName="";boolean savedEnabled=false,submittedEnabled=false,haveStatus=false;long saveDeadline=0;int savedParts=0,savedLength=0,lastGeneration=-1,scanBaseline=-1;byte[][] pendingResults;long scanDeadline;boolean scanWhenReady=false,sawScanning=false;boolean scanRequested=false,editing=false,saving=false,applying=false;
 final Runnable poll=new Runnable(){public void run(){if(dialog!=null&&dialog.isShowing()){
  long now=android.os.SystemClock.uptimeMillis();
  if((scanRequested||scanWhenReady||resultsLoading)&&now>scanDeadline){scanRequested=false;scanWhenReady=false;resultsLoading=false;pendingResults=null;resultCount=0;notice("Не вдалося отримати список мереж. Спробуйте ще раз.");}
  if(saving&&now>saveDeadline){saving=false;notice("Не вдалося підтвердити збереження. Перевірте стан мережі та повторіть.");}
  if(!host.mini.connected()){if(haveStatus){haveStatus=false;savedParts=0;lastGeneration=-1;scanRequested=false;scanWhenReady=false;resultsLoading=false;pendingResults=null;resultCount=0;list.removeAllViews();autoScan=true;}host.put(status,"Контролер від’єднано.");buttons();host.handler.postDelayed(this,1500);return;}
  if(autoScan&&haveStatus&&savedParts==7&&!saving&&!editing&&!scanRequested&&!scanWhenReady&&!resultsLoading&&!host.mini.busy&&!host.mini.pendingChanges()&&lastGeneration>=0){autoScan=false;startScan();}
  else if(!host.mini.busy&&!host.mini.pendingChanges()){
   if(pendingResults!=null)pumpResults();
   else if(scanRequested||scanWhenReady)host.mini.readWifiStatus();
   else if(savedParts!=7){for(int i=0;i<3;i++)if((savedParts&(1<<i))==0){host.mini.wifiCommands(new byte[][]{WifiSettings.packet(7,i,0)});break;}}
   else if(!scanRequested&&!scanWhenReady){boolean missing=false;for(int i=0;i<resultCount&&!missing;i++)for(int j=0;j<3;j++)if((parts[i]&(1<<j))==0){host.mini.wifiCommands(new byte[][]{WifiSettings.packet(6,i,j)});missing=true;break;}if(!missing)host.mini.readWifiStatus();}
   else host.mini.readWifiStatus();
  }
  confirmSave();buttons();host.handler.postDelayed(this,700);
 }}};
 int resultCount=0;
 void notice(String text){if(feedback!=null){host.put(feedback,text);feedback.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);}}
 void buttons(){boolean available=host.mini!=null&&host.mini.connected()&&!saving&&!scanRequested&&!scanWhenReady&&!resultsLoading;if(saveButton!=null)saveButton.setEnabled(available);if(webButton!=null){webButton.setVisibility(haveStatus&&!webUrl.isEmpty()?View.VISIBLE:View.GONE);webButton.setEnabled(haveStatus&&host.mini.connected()&&!webUrl.isEmpty());}if(forgetButton!=null){forgetButton.setVisibility(haveStatus&&savedParts==7&&!savedName.isEmpty()?View.VISIBLE:View.GONE);forgetButton.setEnabled(available);}if(scanButton!=null){scanButton.setEnabled(available);if(scanButton instanceof TextView)host.put((TextView)scanButton,scanRequested||scanWhenReady||resultsLoading?"Пошук мереж…":"Знайти мережі");}if(ssid!=null)ssid.setEnabled(!saving);if(password!=null)password.setEnabled(!saving&&(openNetwork==null||!openNetwork.isChecked()));if(enabled!=null)enabled.setEnabled(!saving);if(openNetwork!=null)openNetwork.setEnabled(!saving);}
 void confirmSave(){
  if(!saving||writesPending()||savedParts!=7||!haveStatus||!submittedName.equals(savedName)||submittedEnabled!=savedEnabled)return;
  saving=false;editing=false;applying=true;password.setText("");applying=false;notice("Налаштування збережено.");buttons();
 }
 WifiScreen(MainActivity h){host=h;}
 void startScan(){scanWhenReady=false;autoScan=false;resultsLoading=false;if(send(new byte[][]{WifiSettings.packet(5,0,0),WifiSettings.packet(0,0,0)})){scanRequested=true;scanBaseline=lastGeneration;sawScanning=false;pendingResults=null;scanDeadline=android.os.SystemClock.uptimeMillis()+25000;list.removeAllViews();java.util.Arrays.fill(parts,0);java.util.Arrays.fill(listed,false);resultCount=0;notice("Шукаємо мережі поблизу контролера…");buttons();}}
 boolean writesPending(){if(host.mini.inFlight!=null&&host.mini.inFlight[0]==0x66&&((host.mini.inFlight[2]&255)>=1&&(host.mini.inFlight[2]&255)<=4||host.mini.inFlight[2]==8)&&host.mini.awaitingAck)return true;for(byte[] command:host.mini.commands)if(command[0]==0x66&&((command[2]&255)>=1&&(command[2]&255)<=4||command[2]==8))return true;return false;}
 void pumpResults(){if(pendingResults!=null&&host.mini!=null&&host.mini.wifiCommands(pendingResults)){pendingResults=null;scanRequested=false;resultsLoading=true;notice("Отримуємо список мереж…");buttons();}}
 boolean send(byte[][]p){if(host.mini==null||!host.mini.wifiCommands(p)){notice("Bluetooth зайнятий або контролер не підключено. Повторіть після завершення передачі.");return false;}return true;}
 EditText field(LinearLayout box,String label,boolean secret){box.addView(host.text(label,13,host.MUTED));EditText f=new EditText(host);f.setSingleLine();f.setTextColor(host.INK);f.setInputType(secret?InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD:InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);box.addView(f);return f;}
 void show(){if(!host.requireEsp())return;close();webUrl="";consoleUrl="";consoleCode=-1;savedParts=0;savedLength=0;savedName="";haveStatus=false;resultCount=0;lastGeneration=-1;editing=false;scanRequested=false;saving=false;pendingResults=null;scanWhenReady=false;sawScanning=false;autoScan=true;resultsLoading=false;manualOpen=false;scanRetries=0;java.util.Arrays.fill(parts,0);java.util.Arrays.fill(listed,false);
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));
  box.addView(host.text("Мережі 2,4 ГГц",13,host.MUTED));
  status=host.text("Перевіряємо підключення контролера…",13,host.ACC);box.addView(status);feedback=host.text("",12,host.MUTED);box.addView(feedback);feedback.setVisibility(View.GONE);
  webButton=host.button("Пульт на комп’ютері та екран залу",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){
   if(!haveStatus||!host.mini.connected()||webUrl.isEmpty())return;
   final String ip=android.net.Uri.parse(webUrl).getHost();final int code=consoleCode;
   new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Пульт на комп’ютері та екран залу")
    .setMessage(BrowserGuide.text(ip,code))
    .setNegativeButton("Копіювати адресу",(d,w)->{android.content.ClipboardManager clip=(android.content.ClipboardManager)host.getSystemService(android.content.Context.CLIPBOARD_SERVICE);if(clip!=null){clip.setPrimaryClip(android.content.ClipData.newPlainText("Bible Arena",ip));host.toast("Адресу лампи скопійовано");}})
    .setPositiveButton("Готово",null).show();
  }});box.addView(webButton);webButton.setVisibility(View.GONE);
  enabled=new Switch(host);enabled.setText("Підключатися до роутера");enabled.setTextColor(host.INK);enabled.setChecked(false);box.addView(enabled);host.gap(box,8);enabled.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){if(!applying)editing=true;}});
  manual=host.col();ssid=field(manual,"Назва мережі",false);password=field(manual,"Пароль мережі",true);password.setHint("Введіть пароль Wi-Fi");
  openNetwork=new CheckBox(host);openNetwork.setText("Мережа без пароля");manual.addView(openNetwork);openNetwork.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton b,boolean checked){password.setEnabled(!checked&&!saving);if(checked)password.setText("");}});
  saveButton=host.button("Зберегти та підключити",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
   if(saving||scanRequested||scanWhenReady||resultsLoading)return;
   String name=ssid.getText().toString(),pass=password.getText().toString();
   boolean toggleOnly=haveStatus&&savedParts==7&&name.equals(savedName)&&!name.isEmpty()&&pass.isEmpty()&&!openNetwork.isChecked()&&PhoneOtaCatalog.installed(host.mini.firmwareVersion)>=2160015&&enabled.isChecked()!=savedEnabled;
   if(!toggleOnly&&pass.isEmpty()&&!openNetwork.isChecked()){notice("Введіть пароль. Для відкритої мережі позначте «Мережа без пароля».");return;}
   if(openNetwork.isChecked()&&!pass.isEmpty()){notice("Для відкритої мережі очистьте пароль.");return;}
   try{if(send(toggleOnly?new byte[][]{WifiSettings.packet(8,enabled.isChecked()?1:0,0),WifiSettings.packet(0,0,0),WifiSettings.packet(7,0,0),WifiSettings.packet(7,1,0),WifiSettings.packet(7,2,0)}:WifiSettings.save(name,pass,enabled.isChecked()))){editing=true;saving=true;submittedName=name;submittedEnabled=enabled.isChecked();savedParts=0;haveStatus=false;saveDeadline=android.os.SystemClock.uptimeMillis()+45000;notice("Зберігаємо налаштування…");buttons();}}catch(IllegalArgumentException e){notice(e.getMessage());}
  }});manual.addView(saveButton);
  scanButton=host.button("Знайти мережі",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){if(scanRequested||scanWhenReady||saving||resultsLoading)return;scanRetries=0;if(lastGeneration<0){if(send(new byte[][]{WifiSettings.packet(0,0,0)})){scanWhenReady=true;scanDeadline=android.os.SystemClock.uptimeMillis()+25000;notice("Готуємо пошук мереж…");buttons();}}else startScan();}});box.addView(scanButton);host.gap(box,8);
  android.text.TextWatcher draftWatcher=new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int d){}public void onTextChanged(CharSequence s,int a,int b,int c){if(!applying)editing=true;}public void afterTextChanged(android.text.Editable e){}};
  ssid.addTextChangedListener(draftWatcher);password.addTextChangedListener(draftWatcher);
  list=host.col();box.addView(list);
  manualButton=host.textAction("Ввести назву вручну",new View.OnClickListener(){public void onClick(View v){autoScan=false;setManual(true);if(savedName.isEmpty())enabled.setChecked(true);ProductDialog.resize(dialog,true);}});box.addView(manualButton);box.addView(manual);setManual(false);host.gap(box,12);
  forgetButton=host.button("Забути мережу",host.WHITE,UiPalette.DANGER,new View.OnClickListener(){public void onClick(View v){confirmation=new ProductDialog.Builder(host,R.style.ProductDialog).setMessage("Видалити збережену мережу з контролера? Гра та Bluetooth залишаться доступними.").setNegativeButton("Скасувати",null).setPositiveButton("Забути",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){if(send(new byte[][]{WifiSettings.packet(4,0,0),WifiSettings.packet(0,0,0),WifiSettings.packet(7,0,0),WifiSettings.packet(7,1,0),WifiSettings.packet(7,2,0)})){editing=true;saving=true;submittedName="";submittedEnabled=false;savedParts=0;haveStatus=false;saveDeadline=android.os.SystemClock.uptimeMillis()+45000;ssid.setText("");password.setText("");enabled.setChecked(false);notice("Видаляємо збережену мережу…");buttons();}}}).show();}});box.addView(forgetButton);forgetButton.setVisibility(View.GONE);
  ScrollView scroll=new ProductScrollView(host);scroll.addView(box);dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Wi-Fi").setView(scroll).setPositiveButton("Закрити",null).create();dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){if(dialog!=d)return;host.handler.removeCallbacks(poll);if(confirmation!=null){confirmation.dismiss();confirmation=null;}if(password!=null)password.setText("");dialog=null;}});dialog.show();
  send(new byte[][]{WifiSettings.packet(0,0,0),WifiSettings.packet(7,0,0),WifiSettings.packet(7,1,0),WifiSettings.packet(7,2,0)});host.handler.postDelayed(poll,1200);buttons();
 }
 void setManual(boolean open){manualOpen=open;manual.setVisibility(open?View.VISIBLE:View.GONE);manualButton.setVisibility(open?View.GONE:View.VISIBLE);}
 void receive(byte[]p){if(dialog==null||!WifiSettings.response(p))return;int kind=p[2]&255;
  if(kind==0){int state=p[3]&255;if(state>5||p[14]!=(byte)0xa7)return;
   String[]states={"Wi-Fi вимкнено","Немає з’єднання","Підключення до роутера…","Підключено","Не вдалося підключитися — перевірте мережу і пароль","Сканування мереж…"};
   String ip=(p[6]&255)+"."+(p[7]&255)+"."+(p[8]&255)+"."+(p[9]&255);
   status.setText((state==0?"Не підключено до роутера":states[state])+(state==3?"\nIP-адреса: "+ip+" · сигнал "+((p[10]&255)-128)+" dBm":""));
   webUrl=state==3&&p[15]==1&&!ip.equals("0.0.0.0")?"http://"+ip+"/arena/public":"";
   // 0xC1 marks lamps that serve the PC operator console; older lamps leave 16..18 zero.
   consoleCode=!webUrl.isEmpty()&&p[16]==(byte)0xC1?((p[17]&255)|((p[18]&255)<<8)):-1;consoleUrl=consoleCode>=1000&&consoleCode<=9999?"http://"+ip+"/arena":"";haveStatus=true;savedEnabled=p[4]!=0;if(!editing){applying=true;enabled.setChecked(savedEnabled);applying=false;}confirmSave();
   int gen=p[12]&255,count=p[11]&255;
   lastGeneration=gen;
   if(scanWhenReady){startScan();return;}
   if(scanRequested && pendingResults==null){
    if(state==5)sawScanning=true;
    if(scanBaseline<0 && !sawScanning)scanBaseline=gen;
    if(state!=5 && (p[13]&255)==3 && (sawScanning || gen!=scanBaseline)){scanRequested=false;pendingResults=null;if(scanRetries++==0){notice("Повторюємо пошук мереж…");final AlertDialog owner=dialog;host.handler.postDelayed(new Runnable(){public void run(){if(dialog==owner&&owner.isShowing()&&!saving&&!scanRequested)startScan();}},1200);}else notice("Лампа повідомила про помилку сканування (код 3). Можна ввести назву вручну.");buttons();return;}
    if(state!=5 && count<=8 && ((scanBaseline>=0 && gen!=scanBaseline)||sawScanning)){
     list.removeAllViews();java.util.Arrays.fill(parts,0);java.util.Arrays.fill(listed,false);
     resultCount=count;pendingResults=new byte[count*3][];
     for(int i=0;i<count;i++)for(int j=0;j<3;j++)pendingResults[i*3+j]=WifiSettings.packet(6,i,j);
     if(count==0){list.addView(host.text("Мереж не знайдено. Введіть назву вручну.",13,host.MUTED));pendingResults=null;scanRequested=false;buttons();}
     else pumpResults();
    }
   }
  }else if(kind==1){final int index=p[3]&255,part=p[4]&255,len=p[5]&255;if(index>=8||part>=3||len>32)return;lengths[index]=len;rssis[index]=(p[6]&255)-128;secured[index]=p[7]!=0;int off=part*11;if(off<len)System.arraycopy(p,8,names[index],off,Math.min(11,len-off));parts[index]|=1<<part;if(parts[index]==7&&!listed[index]){listed[index]=true;final String name=new String(names[index],0,len,StandardCharsets.UTF_8);list.addView(host.button(name+"  ·  "+rssis[index]+" dBm"+(secured[index]?"  🔒":"  відкрита"),host.WHITE,host.INK,new View.OnClickListener(){public void onClick(View v){if(saving)return;setManual(true);ssid.setText(name);password.setText("");openNetwork.setChecked(!secured[index]);enabled.setChecked(true);editing=true;}}));ProductDialog.spaceContent(list);if(resultsLoading){boolean done=true;for(int j=0;j<resultCount;j++)done&=listed[j];if(done){resultsLoading=false;notice("Оберіть мережу зі списку.");buttons();}}}
  }else{int part=p[3]&255,len=p[4]&255;if(part>=3||len>32)return;savedLength=len;int off=part*14;if(off<len)System.arraycopy(p,5,saved,off,Math.min(14,len-off));savedParts|=1<<part;if(savedParts==7){savedName=new String(saved,0,savedLength,StandardCharsets.UTF_8);confirmSave();if(!editing){applying=true;ssid.setText(savedName);applying=false;setManual(manualOpen||!savedName.isEmpty());}buttons();}}

 }
 void transportStatus(String message) {
  if (dialog == null || !(saving || scanRequested || scanWhenReady || resultsLoading))
    return;
  boolean disconnected = !host.mini.linkEstablished();
  boolean rejected = message != null && (message.contains("відхил") ||
      message.contains("не прийняв") || message.contains("Не вдалося") || message.contains("ESP не"));
  if (!disconnected && !rejected)
    return;
  saving = scanRequested = scanWhenReady = resultsLoading = false;
  pendingResults = null;
  resultCount = 0;
  notice(disconnected ? "Зв’язок втрачено. Введені параметри залишено."
                      : "Контролер відхилив дію. Перевірте стан гри та повторіть.");
  buttons();
 }
 void close(){host.handler.removeCallbacks(poll);if(confirmation!=null){confirmation.dismiss();confirmation=null;}AlertDialog previous=dialog;dialog=null;if(previous!=null)previous.dismiss();if(password!=null)password.setText("");}
}
