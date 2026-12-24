package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.SystemClock;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Lamp Wi-Fi: one status card (state, step, reason, next action), a network list
 * sorted by signal, and a separate password window for secured networks.
 * The BLE protocol (0x66 requests / 0x67 replies) is unchanged.
 */
final class WifiScreen {
 private static final int LIMIT=8, PARTS=3;
 // The lamp gives each join attempt 12 seconds. Show the measured step before it times out.
 private static final long SLOW_JOIN_MS=8000;
 private static final int WIFI_PROGRESS_RELEASE=2160047;
 private static final int LEGACY_AUTH_FAILURE=1, AUTH_NEGOTIATION_FAILURE=6;
 final MainActivity host;
 AlertDialog dialog,confirmation,passwordDialog;
 EditText ssid,password,dialogPassword;
 TextView status,detail,feedback,manualButton,passwordLabel,selectedLabel,ssidLabel,listTitle,passwordError,stateTag;
 LinearLayout list,manual,actions;
 ProductScrollView scroll;
 Switch enabled;
 CheckBox openNetwork,showPassword;
 LinearLayout content,networksHead;boolean webOnTop=true;
 WifiArt.Glyph glyph;View badge,findButton;
 View saveButton,scanButton,forgetButton,webButton,retryButton,disableButton,changePassword,newPasswordButton;
 String webUrl="",actualIp="";
 int wifiState=-1,failure,step,rssi;

 final byte[][] names=new byte[LIMIT][32];
 final int[] parts=new int[LIMIT];
 final boolean[] listed=new boolean[LIMIT];
 final byte[] saved=new byte[32];
 /** Complete scan results; the list shows them deduplicated and sorted by signal. */
 final ArrayList<Network> networks=new ArrayList<>();
 String savedName="",submittedName="";
 boolean savedEnabled,submittedEnabled,haveStatus,editing,saving,applying,manualOpen,reuseSelected,changingPassword,autoScanned;
 int savedParts,lastGeneration=-1,scanBaseline=-1,resultCount;
 boolean scanRequested,scanWhenReady,resultsLoading,sawScanning;
 long scanDeadline,saveDeadline,lastStatusAt,joinSince;
 int editorGeneration;

 static final class Network {
  final String name;final boolean secured;final int rssi;
  Network(String name,boolean secured,int rssi){this.name=name;this.secured=secured;this.rssi=rssi;}
 }

 WifiScreen(MainActivity host){this.host=host;}

 private boolean scanning(){return scanRequested||scanWhenReady||resultsLoading;}
 private final Runnable poll=new Runnable(){public void run(){
  if(dialog==null||!dialog.isShowing()||!host.foreground)return;
  if(editorGeneration!=host.mini.connectionGeneration){headline("Підключення змінилося","Закрийте це вікно та відкрийте Wi-Fi знову для поточної лампи.");buttons();return;}
  long now=SystemClock.uptimeMillis();
  if(scanning()&&now>=scanDeadline)scanFailed("Лампа не завершила пошук. Повторіть або введіть назву мережі вручну.");
  if(saving&&now>=saveDeadline){saving=false;notice("Лампа не підтвердила збереження. Перевірте Bluetooth і повторіть.");}
  if(!host.mini.connected()){
   if(!host.mini.linkEstablished())clearStatus();
   headline(host.mini.linkEstablished()?"Оновлюємо дані лампи…":"Лампа від’єднана від Bluetooth",
       host.mini.linkEstablished()?"":"Wi-Fi лампи налаштовується через Bluetooth. Підключіть лампу на головному екрані.");
   buttons();host.handler.postDelayed(this,1200);return;
  }
  if(!host.mini.busy&&!host.mini.pendingChanges()){
   if(resultsLoading)readNextNetworkPart();
   else if(scanning()||!haveStatus||now-lastStatusAt>=1800)host.mini.readWifiStatus();
   else if(savedParts!=7){
    for(int i=0;i<PARTS;i++)if((savedParts&(1<<i))==0){request(7,i,0);break;}
   }
  }
  confirmSave();updateStatus();buttons();host.handler.postDelayed(this,scanning()?400:700);
 }};

 void backgrounded(){host.handler.removeCallbacks(poll);}
 void foregrounded(){if(dialog!=null){backgrounded();lastStatusAt=0;host.handler.post(poll);}}

 void notice(String text){
  if(feedback==null)return;
  host.put(feedback,text);feedback.setVisibility(text.isEmpty()?View.GONE:View.VISIBLE);
 }
 private void headline(String title,String hint){
  if(status==null)return;
  host.put(status,title);
  if(detail!=null){host.put(detail,hint);detail.setVisibility(hint.isEmpty()?View.GONE:View.VISIBLE);}
 }
 private boolean savedNetwork(){return haveStatus&&savedParts==7&&!savedName.isEmpty();}
 void buttons(){
  boolean available=host.mini!=null&&editorGeneration==host.mini.connectionGeneration&&host.mini.connected()&&!saving&&!scanning();
  if(saveButton!=null)saveButton.setEnabled(available);
  if(list!=null)for(int i=0;i<list.getChildCount();i++)list.getChildAt(i).setEnabled(available);
  if(webButton!=null){
   webButton.setEnabled(available && canContinue());
   String next=destination==Destination.REMOTE ? "Відкрити пульт" :
       destination==Destination.PROJECTOR ? "Далі: ноутбук і проєктор" :
       actualIp.isEmpty() ? "Доступ комп’ютера" : "Пульт і екран залу";
   host.put((TextView)webButton,canContinue()?next:"Спершу підключіть Wi-Fi");
   restyle((TextView)webButton,!actualIp.isEmpty());
   placeWebButton(!actualIp.isEmpty());
  }
  boolean known=savedNetwork();
  if(forgetButton!=null){forgetButton.setVisibility(known?View.VISIBLE:View.GONE);forgetButton.setEnabled(available);}
  if(retryButton!=null){
   boolean retry=known&&(wifiState==0||wifiState==1||wifiState==4||slowJoin());
   retryButton.setVisibility(retry?View.VISIBLE:View.GONE);retryButton.setEnabled(available);
  }
  if(newPasswordButton!=null){
   boolean legacyHelp=!reportsWifiProgress()&&(wifiState==4||slowJoin());
   boolean ask=known&&savedEnabled&&wifiState!=3&&(authFailure()||legacyHelp);
   newPasswordButton.setVisibility(ask?View.VISIBLE:View.GONE);newPasswordButton.setEnabled(available);
  }
  if(disableButton!=null){disableButton.setVisibility(known&&savedEnabled?View.VISIBLE:View.GONE);disableButton.setEnabled(available);}
  if(scanButton!=null){
   scanButton.setEnabled(available);
   host.put((TextView)scanButton,scanning()?"Пошук…":"Оновити");
  }
  if(findButton!=null){
   boolean has=!networks.isEmpty()||scanning();
   findButton.setVisibility(has?View.GONE:View.VISIBLE);findButton.setEnabled(available);
   restyle((TextView)findButton,actualIp.isEmpty());
   if(networksHead!=null)networksHead.setVisibility(has?View.VISIBLE:View.GONE);
  }
  if(ssid!=null)ssid.setEnabled(!saving);
  if(password!=null)password.setEnabled(!saving&&(openNetwork==null||!openNetwork.isChecked()));
  if(enabled!=null)enabled.setEnabled(!saving);
  if(openNetwork!=null)openNetwork.setEnabled(!saving);
 }

 /** Online: the computer console is the next step, so it sits under the status. Otherwise it moves below the networks. */
 private void placeWebButton(boolean top){
  if(content==null||webButton==null||top==webOnTop)return;
  int at=top?content.indexOfChild(actions)+1:content.indexOfChild((View)disableButton.getParent());
  if(at<=0)return;
  content.removeView(webButton);
  if(!top)at--;
  content.addView(webButton,Math.min(at,content.getChildCount()));
  LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)webButton.getLayoutParams();
  lp.topMargin=top?host.dp(12):0;webButton.setLayoutParams(lp);
  webOnTop=top;
 }
 /** Exactly one filled button per state: the next step. */
 private void restyle(TextView v,boolean primary){
  host.style(v,primary?host.ACC:host.SOFT,0);
  v.setTextColor(primary?host.ON_ACC:host.ACC);
 }

 private boolean writesPending(){
  if(host.mini.awaitingAck&&settingWrite(host.mini.inFlight))return true;
  for(byte[] command:host.mini.commands)if(settingWrite(command))return true;
  return false;
 }
 private static boolean settingWrite(byte[] packet){
  if(packet==null||packet[0]!=0x66)return false;
  int op=packet[2]&255;
  return op>=1&&op<=4||op==8;
 }
 void confirmSave(){
  if(!saving||writesPending()||savedParts!=7||!haveStatus||
      !submittedName.equals(savedName)||submittedEnabled!=savedEnabled)return;
  saving=editing=false;
  applying=true;password.setText("");showPassword.setChecked(false);applying=false;
  setManual(false);
  notice(submittedEnabled?"Налаштування збережено на лампі. Хід підключення показано вгорі.":"Налаштування збережено. Wi-Fi лампи вимкнено.");
  buttons();
 }

 private void clearStatus(){
  haveStatus=false;savedParts=0;lastGeneration=-1;
  webUrl=actualIp="";wifiState=-1;failure=step=0;joinSince=0;
 }
 private boolean request(int op,int a,int b){
  return host.mini.wifiCommands(new byte[][]{WifiSettings.packet(op,a,b)});
 }
 private boolean send(byte[][] packets){
  if(editorGeneration!=host.mini.connectionGeneration){notice("Підключення змінилося. Відкрийте Wi-Fi знову; ці дані не надіслано іншій лампі.");return false;}
  if(host.mini==null||!host.mini.wifiCommands(packets)){
   notice("Bluetooth зайнятий. Повторіть після завершення передачі.");
   return false;
  }
  return true;
 }
 private void beginScan(){
  if(scanning()||saving)return;
  if(lastGeneration>=0){startScan();return;}
  if(send(new byte[][]{WifiSettings.packet(0,0,0)})){
   scanWhenReady=true;scanDeadline=SystemClock.uptimeMillis()+6000;
   notice("Отримуємо стан Wi-Fi лампи…");buttons();
  }
 }
 void startScan(){
  scanWhenReady=false;
  if(!send(new byte[][]{WifiSettings.packet(5,0,0)})){buttons();return;}
  scanRequested=true;scanBaseline=lastGeneration;sawScanning=false;
  scanDeadline=SystemClock.uptimeMillis()+26000;
  notice(networks.isEmpty()?"Лампа шукає мережі 2,4 ГГц…":"Оновлюємо список. Нижче залишено попередні результати.");
  buttons();
 }
 private void resetResults(){
  resultCount=0;networks.clear();list.removeAllViews();Arrays.fill(parts,0);Arrays.fill(listed,false);
  if(listTitle!=null)listTitle.setVisibility(View.VISIBLE);
 }
 private void scanFailed(String text){
  scanWhenReady=scanRequested=resultsLoading=false;
  resultCount=0;notice(text);buttons();
 }
 private void readNextNetworkPart(){
  for(int i=0;i<resultCount;i++)
   for(int part=0;part<PARTS;part++)if((parts[i]&(1<<part))==0){request(6,i,part);return;}
 }

 // A phone remote retry and a first-time laptop setup have different next
 // steps. A successful join must not skip the laptop URL or the hall guide.
 private enum Destination { SETTINGS, PROJECTOR, REMOTE }
 private Destination destination=Destination.SETTINGS;
 void showForArena(){show(Destination.REMOTE);}
 void showForProjector(){show(Destination.PROJECTOR);}
 void show(){show(Destination.SETTINGS);}
 private boolean canContinue(){
  if(destination==Destination.SETTINGS)return true;
  LampNetwork lan=host.mini.lampNetwork;
  return ArenaOperatorLan.privateAddress(actualIp) && lan.fresh(SystemClock.elapsedRealtime())
      && actualIp.equals(lan.address);
 }
 private void show(Destination origin){
  if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}
  close();
  destination=origin;
  editorGeneration=host.mini.connectionGeneration;
  clearStatus();savedName="";lastStatusAt=0;
  editing=scanRequested=saving=scanWhenReady=sawScanning=resultsLoading=manualOpen=autoScanned=false;
  LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));content=box;webOnTop=true;
  // Status card: what the lamp is doing now and what to do next.
  LinearLayout networkCard=host.card();networkCard.setBackground(host.shape(UiPalette.ROW,22,0));
  LinearLayout headRow=host.row();headRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
  android.widget.FrameLayout badgeBox=new android.widget.FrameLayout(host);badge=badgeBox;
  badgeBox.setBackground(host.shape(UiPalette.TRACK,28,0));
  glyph=new WifiArt.Glyph(host,host.MUTED);
  badgeBox.addView(glyph,new android.widget.FrameLayout.LayoutParams(host.dp(30),host.dp(30),android.view.Gravity.CENTER));
  headRow.addView(badgeBox,new LinearLayout.LayoutParams(host.dp(56),host.dp(56)));
  LinearLayout headCopy=host.col();
  stateTag=host.text("МЕРЕЖА ЛАМПИ",11,host.MUTED);host.bold(stateTag);stateTag.setLetterSpacing(.08f);
  stateTag.setPadding(host.dp(10),host.dp(3),host.dp(10),host.dp(3));stateTag.setBackground(host.shape(host.SOFT,20,0));
  headCopy.addView(stateTag,new LinearLayout.LayoutParams(-2,-2));host.gap(headCopy,6);
  status=host.text("Отримуємо стан лампи…",18,host.INK);host.bold(status);headCopy.addView(status);
  detail=host.text("",14,host.MUTED);headCopy.addView(detail);detail.setVisibility(View.GONE);
  LinearLayout.LayoutParams hc=new LinearLayout.LayoutParams(0,-2,1);hc.leftMargin=host.dp(14);headRow.addView(headCopy,hc);
  networkCard.addView(headRow);
  box.addView(networkCard);
  feedback=host.text("",13,host.INK);feedback.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
  feedback.setPadding(host.dp(14),host.dp(10),host.dp(14),host.dp(10));feedback.setBackground(host.shape(host.SOFT,18,0));
  LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(-1,-2);fp.topMargin=host.dp(10);
  box.addView(feedback,fp);feedback.setVisibility(View.GONE);
  actions=host.col();box.addView(actions);
  retryButton=host.button("Повторити підключення",host.ACC,host.ON_ACC,v->changeSavedConnection(true));
  actions.addView(retryButton);retryButton.setVisibility(View.GONE);
  newPasswordButton=host.button("Ввести пароль ще раз",host.SOFT,host.ACC,v->askPassword(savedName));
  actions.addView(newPasswordButton);newPasswordButton.setVisibility(View.GONE);
  host.gap(box,12);
  // Next step once the lamp is on the network: open the computer console and the hall screen.
  webButton=host.button("Доступ комп’ютера",host.SOFT,host.ACC,v->{
   if(v!=webButton||dialog==null||!dialog.isShowing()||!host.foreground||!host.ownsSession())return;
   buttons();
   if(!v.isEnabled())return;
   close();
   if(origin==Destination.REMOTE)host.remote.show();else host.arenaScreen.show();
  });
  box.addView(webButton);
  host.gap(box,12);
  // Networks: a titled list with a small refresh pill; before the first scan, one clear call to action.
  findButton=host.button("Знайти мережі",host.ACC,host.ON_ACC,v->beginScan());box.addView(findButton);
  networksHead=host.row();networksHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
  listTitle=host.text("МЕРЕЖІ ПОРУЧ",12,host.MUTED);host.bold(listTitle);listTitle.setLetterSpacing(.08f);listTitle.setPadding(host.dp(4),0,0,0);
  networksHead.addView(listTitle,new LinearLayout.LayoutParams(0,-2,1));
  scanButton=host.button("Оновити",host.SOFT,host.ACC,v->beginScan());
  ((TextView)scanButton).setTextSize(13);((TextView)scanButton).setSingleLine(true);scanButton.setMinimumWidth(host.dp(104));((TextView)scanButton).setMinWidth(host.dp(104));scanButton.setMinimumHeight(host.dp(40));((TextView)scanButton).setMinHeight(host.dp(40));scanButton.setPadding(host.dp(16),host.dp(6),host.dp(16),host.dp(6));
  networksHead.addView(scanButton,new LinearLayout.LayoutParams(-2,-2));
  LinearLayout.LayoutParams nh=new LinearLayout.LayoutParams(-1,-2);nh.topMargin=host.dp(14);nh.bottomMargin=host.dp(10);
  box.addView(networksHead,nh);networksHead.setVisibility(View.GONE);
  list=host.col();box.addView(list);resetResults();
  // Hidden network / manual entry.
  manual=host.col();
  selectedLabel=host.text("",15,host.INK);manual.addView(selectedLabel);
  ssidLabel=host.text("Назва мережі (SSID)",13,host.MUTED);manual.addView(ssidLabel);
  ssid=new EditText(host);ssid.setSingleLine(true);ssid.setTextColor(host.INK);
  ssid.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);manual.addView(ssid);
  passwordLabel=host.text("Пароль мережі",13,host.MUTED);manual.addView(passwordLabel);
  password=new EditText(host);password.setSingleLine(true);password.setTextColor(host.INK);
  password.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  if(android.os.Build.VERSION.SDK_INT>=26)password.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
  manual.addView(password);
  showPassword=new CheckBox(host);showPassword.setText("Показати пароль");manual.addView(showPassword);
  changePassword=host.textAction("Змінити збережений пароль",v->{
   changingPassword=true;passwordVisibility();password.requestFocus();scrollToSelection();
  });
  manual.addView(changePassword);
  showPassword.setOnCheckedChangeListener((b,show)->{
   password.setTransformationMethod(show?android.text.method.HideReturnsTransformationMethod.getInstance():
       android.text.method.PasswordTransformationMethod.getInstance());
   password.setSelection(password.getText().length());
  });
  openNetwork=new CheckBox(host);openNetwork.setText("Мережа без пароля");manual.addView(openNetwork);
  openNetwork.setOnCheckedChangeListener((b,checked)->{
   if(checked){password.setText("");showPassword.setChecked(false);}
   passwordVisibility();buttons();
  });
  enabled=new Switch(host);enabled.setText("Підключатися до роутера");enabled.setTextColor(host.INK);
  enabled.setOnCheckedChangeListener((b,checked)->{if(!applying)editing=true;});manual.addView(enabled);
  saveButton=host.button("Зберегти та підключити",host.ACC,host.ON_ACC,v->saveNetwork());
  manual.addView(saveButton);
  android.text.TextWatcher watcher=new android.text.TextWatcher(){
   public void beforeTextChanged(CharSequence s,int start,int count,int after){}
   public void onTextChanged(CharSequence s,int start,int before,int count){if(!applying)editing=true;}
   public void afterTextChanged(android.text.Editable edit){}
  };
  ssid.addTextChangedListener(watcher);password.addTextChangedListener(watcher);
  host.gap(box,8);
  manualButton=host.textAction("Прихована мережа — ввести вручну",v->editNetwork("",true,true));
  box.addView(manualButton);box.addView(manual);setManual(false);
  host.gap(box,12);
  LinearLayout footer=host.row();footer.setGravity(android.view.Gravity.CENTER);
  disableButton=host.textAction("Вимкнути Wi-Fi",v->changeSavedConnection(false));
  footer.addView(disableButton,new LinearLayout.LayoutParams(0,-2,1));disableButton.setVisibility(View.GONE);
  forgetButton=host.textAction("Забути мережу",v->forgetNetwork());((TextView)forgetButton).setTextColor(UiPalette.DANGER);
  footer.addView(forgetButton,new LinearLayout.LayoutParams(0,-2,1));forgetButton.setVisibility(View.GONE);
  box.addView(footer);
  scroll=new ProductScrollView(host);scroll.addView(box);
  dialog=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Wi-Fi лампи").setView(scroll)
      .setPositiveButton("Закрити",null).create();
  dialog.setOnDismissListener(d->{if(dialog==d){dialog=null;cleanup();}});
  dialog.show();
  foregrounded();buttons();
 }

 private void changeSavedConnection(boolean connect){
  if(savedName.isEmpty()||scanning()||saving)return;
  if(send(new byte[][]{WifiSettings.packet(8,connect?1:0,0)}))
   beginSave(savedName,connect,connect?"Підключаємося до «"+savedName+"» зі збереженим паролем…":"Вимикаємо Wi-Fi лампи…");
 }
 private void passwordVisibility(){
  boolean reuse=reuseSelected&&!changingPassword;
  int visible=openNetwork.isChecked()||reuse?View.GONE:View.VISIBLE;
  password.setVisibility(visible);passwordLabel.setVisibility(visible);showPassword.setVisibility(visible);
  changePassword.setVisibility(reuse?View.VISIBLE:View.GONE);
 }
 /** A network chosen in the list. Hidden networks use the inline form. */
 void chooseNetwork(Network n){
  if(saving||scanning())return;
  if(n.name.equals(savedName)&&savedNetwork()){
   if(wifiState==3){notice("Лампа вже підключена до «"+n.name+"».");return;}
   // The lamp keeps the confirmed password: reconnect without asking for it again,
   // Older firmware may specifically request password entry. Negotiation
   // failures on newer firmware can also be retried with the saved settings.
   if(failure!=LEGACY_AUTH_FAILURE&&canReuse(n.name)){
    applying=true;ssid.setText(n.name);applying=false;
    changeSavedConnection(true);return;
   }
  }
  if(!n.secured){
   applying=true;ssid.setText(n.name);password.setText("");openNetwork.setChecked(true);enabled.setChecked(true);applying=false;
   editing=true;saveNetwork();return;
  }
  askPassword(n.name);
 }
 /** Separate password window for a secured network. */
 void askPassword(String name){
  if(saving||name.isEmpty())return;
  applying=true;ssid.setText(name);password.setText("");openNetwork.setChecked(false);enabled.setChecked(true);applying=false;
  reuseSelected=false;changingPassword=true;editing=true;
  if(passwordDialog!=null)passwordDialog.dismiss();
  LinearLayout box=host.col();box.setPadding(host.dp(20),host.dp(8),host.dp(20),host.dp(4));
  box.addView(host.text("Пароль Wi-Fi для «"+name+"»",15,host.INK));
  dialogPassword=new EditText(host);dialogPassword.setSingleLine(true);dialogPassword.setTextColor(host.INK);
  dialogPassword.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
  if(android.os.Build.VERSION.SDK_INT>=26)dialogPassword.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
  box.addView(dialogPassword);
  CheckBox reveal=new CheckBox(host);reveal.setText("Показати пароль");box.addView(reveal);
  reveal.setOnCheckedChangeListener((b,show)->{
   dialogPassword.setTransformationMethod(show?android.text.method.HideReturnsTransformationMethod.getInstance():
       android.text.method.PasswordTransformationMethod.getInstance());
   dialogPassword.setSelection(dialogPassword.getText().length());
  });
  passwordError=host.text("",13,UiPalette.DANGER);passwordError.setVisibility(View.GONE);box.addView(passwordError);
  box.addView(host.text("Пароль зберігається лише на лампі. Лампа працює з мережами 2,4 ГГц.",12,host.MUTED));
  final AlertDialog d=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Підключення до мережі").setView(box)
      .setNegativeButton("Скасувати",null).setPositiveButton("Підключити",null).create();
  passwordDialog=d;
  d.setOnShowListener(x->d.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener(v->submitPassword(d)));
  d.setOnDismissListener(x->{if(passwordDialog==d){passwordDialog=null;dialogPassword=null;}});
  d.show();
  dialogPassword.requestFocus();
 }
 void submitPassword(AlertDialog d){
  if(dialogPassword==null)return;
  String pass=dialogPassword.getText().toString();
  String problem=pass.isEmpty()?"Введіть пароль мережі.":pass.length()<8?"Пароль Wi-Fi має містити щонайменше 8 символів.":
      pass.length()>64?"Пароль задовгий (максимум 64 символи).":"";
  if(problem.isEmpty()){
   try{WifiSettings.save(ssid.getText().toString(),pass,true);}catch(IllegalArgumentException e){problem=e.getMessage();}
  }
  if(!problem.isEmpty()){showPasswordError(problem);return;}
  applying=true;password.setText(pass);applying=false;
  if(!saveNetwork()){
   applying=true;password.setText("");applying=false;
   showPasswordError(feedback.getText().toString());
   return;
  }
  dialogPassword.setText("");
  if(passwordDialog==d){passwordDialog=null;dialogPassword=null;}
  d.dismiss();
 }
 private void showPasswordError(String problem){
  host.put(passwordError,problem);passwordError.setVisibility(View.VISIBLE);
 }
 private void editNetwork(String name,boolean secured,boolean manualInput){
  if(saving)return;
  reuseSelected=secured&&!manualInput&&canReuse(name);
  changingPassword=false;
  ssid.setText(name);password.setText("");showPassword.setChecked(false);openNetwork.setChecked(!secured);
  enabled.setChecked(true);editing=true;
  selectedLabel.setText(manualInput?"Прихована мережа":name);
  ssid.setVisibility(manualInput?View.VISIBLE:View.GONE);
  ssidLabel.setVisibility(manualInput?View.VISIBLE:View.GONE);
  openNetwork.setVisibility(manualInput?View.VISIBLE:View.GONE);
  passwordVisibility();setManual(true);
  notice(reuseSelected?"Використаємо пароль, збережений на лампі.":"");
  buttons();
  ProductDialog.resize(dialog,true);
  scrollToSelection();
 }
 private void scrollToSelection(){
  ProductScrollView current=scroll;
  if(current!=null)current.post(()->{if(current==scroll&&manualOpen)current.smoothScrollTo(0,manual.getTop());});
 }
 private boolean canReuse(String name){
  return haveStatus&&savedParts==7&&name.equals(savedName)&&!name.isEmpty()&&
      FirmwareVersion.build(host.mini.firmwareVersion)>=2160015;
 }
 private boolean saveNetwork(){
  if(saving||scanning()){
   notice("Дочекайтеся завершення поточної дії та повторіть.");
   return false;
  }
  String name=ssid.getText().toString(), pass=password.getText().toString();
  boolean reusePassword=canReuse(name)&&pass.isEmpty()&&!openNetwork.isChecked()&&!changingPassword;
  if(name.isEmpty()){notice("Введіть назву мережі.");return false;}
  if(!reusePassword&&pass.isEmpty()&&!openNetwork.isChecked()){
   notice("Введіть пароль. Для відкритої мережі позначте «Мережа без пароля».");return false;
  }
  try{
   byte[][] packets=reusePassword?new byte[][]{WifiSettings.packet(8,enabled.isChecked()?1:0,0)}:
       WifiSettings.save(name,pass,enabled.isChecked());
   if(!send(packets))return false;
   beginSave(name,enabled.isChecked(),"Зберігаємо налаштування на лампі…");
   return true;
  }catch(IllegalArgumentException e){notice(e.getMessage());return false;}
 }
 private void beginSave(String name,boolean on,String message){
  editing=saving=true;submittedName=name;submittedEnabled=on;savedParts=0;haveStatus=false;failure=0;
  joinSince=0;
  saveDeadline=SystemClock.uptimeMillis()+45000;notice(message);buttons();
 }
 private void forgetNetwork(){
  confirmation=new ProductDialog.Builder(host,R.style.ProductDialog)
      .setMessage("Видалити збережену мережу з лампи? Гра та Bluetooth залишаться доступними.")
      .setNegativeButton("Скасувати",null).setPositiveButton("Забути",(d,w)->{
       if(send(new byte[][]{WifiSettings.packet(4,0,0)})){
        ssid.setText("");password.setText("");enabled.setChecked(false);
        beginSave("",false,"Видаляємо збережену мережу…");
       }
      }).show();
 }
 void setManual(boolean open){
  manualOpen=open;manual.setVisibility(open?View.VISIBLE:View.GONE);
  manualButton.setText(open?"Ввести іншу мережу вручну":"Прихована мережа — ввести вручну");
 }

 void receive(byte[] packet){
  if(dialog==null||editorGeneration!=host.mini.connectionGeneration||!WifiSettings.response(packet))return;
  int kind=packet[2]&255;
  if(kind==0)receiveStatus(packet);
  else if(kind==1)receiveNetwork(packet);
  else if(kind==2)receiveSaved(packet);
 }
 private void receiveStatus(byte[] p){
  int state=p[3]&255;
  if(state>5||p[14]!=(byte)0xa7)return;
  String ip=(p[6]&255)+"."+(p[7]&255)+"."+(p[8]&255)+"."+(p[9]&255);
  boolean online=(state==3||state==5)&&!"0.0.0.0".equals(ip);
  actualIp=online?ip:"";
  wifiState=state;rssi=online?(p[10]&255)-128:0;
  failure=(p[18]&15);step=(p[18]>>4)&3;
  if(!joining())joinSince=0;
  else if(joinSince==0)joinSince=SystemClock.elapsedRealtime();
  webUrl=online&&p[15]==1?"http://"+ip+"/arena/public":"";
  haveStatus=true;lastStatusAt=SystemClock.uptimeMillis();savedEnabled=p[4]!=0;
  if(!editing){applying=true;enabled.setChecked(savedEnabled);applying=false;}
  updateStatus();confirmSave();buttons();
  int gen=p[12]&255,count=p[11]&255;
  lastGeneration=gen;
  if(scanWhenReady){if(host.foreground)startScan();return;}
  if(!scanRequested){
   // Not connected to a router: show the networks right away.
   if(!autoScanned&&!saving&&host.foreground&&(state==0||state==1||state==4)){autoScanned=true;startScan();}
   return;
  }
  if(state==5){sawScanning=true;return;}
  if(gen==scanBaseline&&!sawScanning)return;
  int error=p[13]&255;
  if(error==3||error==4){
   scanFailed(error==4?"Пошук перервано під час гри. Повторіть між питаннями.":"Лампа не завершила пошук. Повторіть або введіть назву мережі вручну.");
   return;
  }
  scanRequested=false;
  if(count==0){resetResults();notice("Лампа не знайшла мереж 2,4 ГГц. Перевірте роутер або введіть назву вручну.");buttons();return;}
  if(count>LIMIT){scanFailed("Отримано некоректний список мереж. Повторіть пошук.");return;}
  resetResults();resultCount=count;resultsLoading=true;scanDeadline=SystemClock.uptimeMillis()+22000;
  notice("Отримуємо список мереж…");
  buttons();
 }
 private void receiveNetwork(byte[] p){
  int i=p[3]&255,part=p[4]&255,len=p[5]&255;
  if(!resultsLoading||i>=resultCount||i>=LIMIT||part>=PARTS||len==0||len>32||listed[i])return;
  int off=part*11;
  if(off<len)System.arraycopy(p,8,names[i],off,Math.min(11,len-off));
  parts[i]|=1<<part;
  int needed=(1<<((len+10)/11))-1;
  if((parts[i]&needed)!=needed)return;
  parts[i]=7;
  listed[i]=true;
  String name=new String(names[i],0,len,StandardCharsets.UTF_8);
  addNetwork(new Network(name,p[7]!=0,(p[6]&255)-128));
  if(resultsLoading){
   for(int j=0;j<resultCount;j++)if(!listed[j])return;
   resultsLoading=false;notice(networks.isEmpty()?"":"Виберіть мережу.");buttons();
  }
 }
 /** Keep the strongest entry per name and redraw the list strongest first. */
 private void addNetwork(Network n){
  for(int i=0;i<networks.size();i++)if(networks.get(i).name.equals(n.name)){
   if(networks.get(i).rssi>=n.rssi)return;
   networks.remove(i);break;
  }
  networks.add(n);
  java.util.Collections.sort(networks,(a,b)->b.rssi-a.rssi);
  renderNetworks();
 }
 private void renderNetworks(){
  if(list==null)return;
  list.removeAllViews();
  for(final Network n:networks){
   final boolean current=n.name.equals(savedName)&&savedNetwork();
   final boolean live=current&&wifiState==3;
   int level=WifiArt.Bars.level(n.rssi);
   String note=(n.secured?"Захищена":"Відкрита")+(current?(live?" · підключено":" · збережена"):"");
   LinearLayout row=host.row();
   row.setGravity(android.view.Gravity.CENTER_VERTICAL);
   row.setMinimumHeight(host.dp(64));
   row.setPadding(host.dp(16),host.dp(10),host.dp(16),host.dp(10));
   row.setPadding(host.dp(16),host.dp(10),host.dp(16),host.dp(10));
   LinearLayout copy=host.col();
   TextView title=host.text(n.name,16,host.INK);host.bold(title);title.setSingleLine(true);title.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(title);
   LinearLayout sub=host.row();sub.setGravity(android.view.Gravity.CENTER_VERTICAL);
   if(n.secured){LinearLayout.LayoutParams lk=new LinearLayout.LayoutParams(host.dp(10),host.dp(12));lk.rightMargin=host.dp(6);sub.addView(new WifiArt.Lock(host,live?UiPalette.SUCCESS:host.MUTED),lk);}
   sub.addView(host.text(note,13,live?UiPalette.SUCCESS:host.MUTED));
   LinearLayout.LayoutParams sl=new LinearLayout.LayoutParams(-2,-2);sl.topMargin=host.dp(2);copy.addView(sub,sl);
   row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
   LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(host.dp(24),host.dp(18));bp.leftMargin=host.dp(12);
   row.addView(new WifiArt.Bars(host,level,level>=3||live?(live?UiPalette.SUCCESS:host.ACC):host.MUTED,UiPalette.LINE),bp);
   row.setContentDescription(n.name+". "+note+". Сигнал "+level+" з 4");
   row.setClickable(true);row.setFocusable(true);
   row.setOnClickListener(v->chooseNetwork(n));
   Motion.press(row);
   row.setEnabled(!saving&&!scanning()&&host.mini.connected());
   list.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
  host.uiWidgets.segments(list,UiPalette.ROW);
  for(int i=0;i<networks.size();i++)
   if(networks.get(i).name.equals(savedName)&&savedNetwork()&&wifiState==3)
    list.getChildAt(i).setBackground(host.uiWidgets.segment(UiPalette.SUCCESS_SOFT,i,networks.size()));
  buttons();
 }
 static String bars(int dbm){return dbm>=-55?"▂▄▆█":dbm>=-67?"▂▄▆ ":dbm>=-78?"▂▄  ":"▂   ";}
 private void receiveSaved(byte[] p){
  int part=p[3]&255,len=p[4]&255;
  if(part>=PARTS||len>32)return;
  int off=part*14;
  if(off<len)System.arraycopy(p,5,saved,off,Math.min(14,len-off));
  savedParts|=1<<part;
  if(savedParts!=7)return;
  savedName=new String(saved,0,len,StandardCharsets.UTF_8);
  confirmSave();
  if(!editing){applying=true;ssid.setText(savedName);applying=false;}
  updateStatus();renderNetworks();buttons();
 }
 private boolean reportsWifiProgress(){return FirmwareVersion.build(host.mini.firmwareVersion)>=WIFI_PROGRESS_RELEASE;}
 private boolean joining(){return wifiState==2&&(step!=0||!reportsWifiProgress());}
 private boolean slowJoin(){return joining()&&joinSince!=0&&SystemClock.elapsedRealtime()-joinSince>=SLOW_JOIN_MS;}
 private boolean authFailure(){return failure==LEGACY_AUTH_FAILURE||failure==AUTH_NEGOTIATION_FAILURE;}
 /** Status card text: state, network, address, current step or the reason of the last failure. */
 void updateStatus(){
  if(wifiState<0||status==null)return;
  String net=savedName.isEmpty()?"":"«"+savedName+"»";
  switch(wifiState){
   case 0:
    if(savedName.isEmpty()||!savedEnabled)headline("Лампа не підключена до Wi-Fi",
        savedName.isEmpty()?"Виберіть мережу нижче — тоді запрацюють пульт на комп’ютері й екран залу. Лампа бачить лише мережі 2,4 ГГц.":"Збережена мережа "+net+" вимкнена.");
    else headline("Wi-Fi вимкнено або не налаштовано","");
    break;
   case 3:
    headline(net.isEmpty()?"Лампа в мережі":savedName,
        (actualIp.isEmpty()?"":actualIp+(rssi!=0?" · сигнал "+WifiArt.Bars.level(rssi)+" з 4":"")+"\n")+"Пульт на комп’ютері й екран залу працюють через цю мережу.");
    break;
   case 5:headline("Пошук мереж 2,4 ГГц…",net.isEmpty()?"":"Збережена мережа: "+net);break;
   case 2:{
    String router=net.isEmpty()?"роутера":net;
    if(!joining()){
     headline("Очікуємо початку підключення до "+router+"…","Лампа почне підключення, щойно завершиться поточна дія.");
    }else if(slowJoin()){
     String hint=step==2?"Лампа ще отримує IP-адресу. Перевірте DHCP на роутері.":
         step==1?"Лампа ще з’єднується з роутером. Перевірте сигнал і мережу 2,4 ГГц.":"Перевірте, чи роутер доступний.";
     headline("Підключення до "+router+" затягнулося",hint+" Можна повторити підключення.");
    }else{
     String where=step==2?"Роутер прийняв лампу, отримуємо IP-адресу…":step==1?"Лампа з’єднується з роутером…":"";
     headline("Підключення до "+router+"…",where);
    }
    break;
   }
   default:{
    String why=authFailure()?"Перевірте пароль і параметри захисту мережі. Можна повторити підключення або ввести пароль ще раз.":
        failure==2?"Мережу "+(net.isEmpty()?"":net+" ")+"не знайдено. Перевірте, чи роутер увімкнений і працює на 2,4 ГГц.":
        failure==3?"Роутер не видав лампі IP-адресу. Перевірте DHCP на роутері.":
        failure==4?"Сигнал роутера пропав. Лампа сама підключиться знову, щойно мережа повернеться.":
        wifiState==1?"Лампа сама підключиться знову, щойно мережа повернеться.":
        "Перевірте роутер і пароль. Можна повторити підключення.";
    headline(wifiState==1?"Зв’язок із роутером втрачено":
        authFailure()?"Не вдалося пройти автентифікацію Wi-Fi":"Немає підключення до "+(net.isEmpty()?"роутера":net),why);
   }
  }
  renderStatusMarks();
  if(stateTag!=null){
   boolean on=wifiState==3,bad=wifiState==4||wifiState==1,busy=wifiState==2||wifiState==5;
   host.put(stateTag,on?"ПІДКЛЮЧЕНО":busy?"ПІДКЛЮЧАЄМО…":bad?"НЕМАЄ З’ЄДНАННЯ":"НЕ ПІДКЛЮЧЕНО");
   int tone=on?UiPalette.SUCCESS:bad?UiPalette.DANGER:busy?host.ACC:host.MUTED;
   int soft=on?UiPalette.SUCCESS_SOFT:bad?UiPalette.DANGER_SOFT:host.SOFT;
   stateTag.setTextColor(tone);stateTag.setBackground(host.shape(soft,20,0));
   if(glyph!=null)glyph.tint(tone);
   if(badge!=null)badge.setBackground(host.shape(soft,28,0));
  }
 }
 private int renderedState=-2;
 private void renderStatusMarks(){if(renderedState!=wifiState){renderedState=wifiState;renderNetworks();}}
 void networkChanged(){
  if(dialog==null||host.mini==null)return;
  LampNetwork actual=host.mini.lampNetwork;
  if(editorGeneration!=host.mini.connectionGeneration){buttons();return;}
  if(!actualIp.isEmpty()&&actual.known&&!actualIp.equals(actual.address)){
   // The public URL flag can be off even while a laptop uses the lamp.
   // A metadata-only DHCP change or loss must retire its old address too.
   webUrl="";actualIp=actual.address;wifiState=actualIp.isEmpty()?1:3;lastStatusAt=0;
   updateStatus();
  }
  buttons();
 }
 void commandRejected(int op,int reason){
  if(dialog==null)return;
  if(scanning())scanFailed(op==5?"Лампа зараз не може почати пошук. Завершіть поточне питання або оновлення й повторіть.":"Не вдалося отримати список мереж. Повторіть пошук.");
  else if(saving){
   saving=false;lastStatusAt=0;joinSince=0;
   notice(reason==2?"Лампа не зберегла налаштування. Повторіть збереження.":"Лампа відхилила зміну під час питання. Завершіть питання й повторіть.");
   buttons();
  }
 }
 void transportStatus(String message){
  if(dialog==null)return;
  if(!host.mini.linkEstablished()&&!host.mini.connected()){
   clearStatus();
   if(scanning())scanFailed("Bluetooth втрачено. Після підключення повторіть пошук.");
   if(saving){saving=false;notice("Bluetooth втрачено до підтвердження. Перевірте стан після підключення.");}
   buttons();
  }else if(saving&&message!=null&&message.contains("Лампа не прийняла зміну")){
   commandRejected(3,0);
  }
 }
 private void cleanup(){
  backgrounded();
  if(confirmation!=null){confirmation.dismiss();confirmation=null;}
  if(passwordDialog!=null){AlertDialog d=passwordDialog;passwordDialog=null;d.dismiss();}
  if(dialogPassword!=null){dialogPassword.setText("");dialogPassword=null;}
  if(password!=null)password.setText("");
 }
 void close(){
  AlertDialog current=dialog;dialog=null;
  if(current!=null)current.dismiss();
  cleanup();
 }
}
