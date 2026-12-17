package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.SystemClock;
import android.view.View;
import android.widget.*;
import java.util.Locale;

/** Native button manager. Radio roles and the existing 20-byte protocol stay unchanged. */
final class WirelessScreen {
  final MainActivity host;
  final byte[][] rows=new byte[128][], options=new byte[128][];
  final long[] rowAt=new long[128];
  final byte[][] versions=new byte[128][];
  final long[] versionAt=new long[128];
  final TextView[] labels=new TextView[128];
  AlertDialog dialog, optionsDialog, stageDialog;
  private AlertDialog wiredPullDialog;
  private TextView wiredPullStatus;
  private Spinner wiredPullChoice;
  private int wiredPullConfirmed=-1,wiredPullPending=-1;
  private Runnable wiredPullTimeout;
  private int wiredPullToken=0,wiredPullRetries=0;
  private int wiredPullGeneration;
  static final int WIRED_PULL_RELEASE=2160041;

  private int stageSlot=-1, stageIndex=-1;
  private Runnable stageTimeout;
  private byte[] pendingStyle;
  private int optionFailureRevision,styleFailureRevision;
  private int pendingOptionSlot = -1;
  private byte[] pendingOptions;
  private Selection pendingOptionSelection;
  private Runnable optionTimeout;
  private static final String[] GAME_STAGES={
    "Читання питання","Питання відкрите","У черзі","Ваша команда відповідає",
    "Відповідає інша команда","Кнопку заблоковано","Між питаннями","Кінець гри",
    "Поза грою","Зв’язок втрачено","Натискання прийнято","Фальстарт",
    "Правильна відповідь","Неправильна відповідь","Час вичерпано","Блокування за фальстарт"
  };
  TextView pairing, empty, countLabel, cancelPair;
  ExpressiveProgress readProgress;
  TextView addButton,refreshButton,inputsButton;
  boolean listed=false;
  int state=0,slot=255,role=255,awaiting=-1;
  private int readGeneration=0;
  private Runnable refresh,readTimeout;
  private long rosterUntil,nextListRequest;
  private boolean rosterRequested,rosterResponse;

  // Slot numbers are reused. Invalidate old editors even if the same MAC
  // leaves a slot and later comes back during one Bluetooth session.
  private final int[] bindingRevision = new int[128];

  private static boolean sameMac(byte[] a,int left,byte[] b,int right) {
    if (a==null || b==null || left+6>a.length || right+6>b.length) return false;
    for (int i=0;i<6;i++) if(a[left+i]!=b[right+i])return false;
    return true;
  }

  final class Selection {
    final int generation=host.mini.connectionGeneration,index,count=host.game.teamCount;
    final byte[] mac;
    final int revision;
    Selection(int index) {
      this.index=index;
      boolean scoped=index>=0&&index<rows.length;
      revision=scoped?bindingRevision[index]:0;
      mac=scoped&&rows[index]!=null?java.util.Arrays.copyOfRange(rows[index],8,14):null;
    }
    boolean current(){
      boolean same=generation==host.mini.connectionGeneration&&host.mini.connected();
      if(index>=0&&index<rows.length)same&=revision==bindingRevision[index]&&rows[index]!=null
          &&(rows[index][6]&255)!=255&&sameMac(mac,0,rows[index],8);
      if(!same)host.toast("Кнопка або підключення змінилися. Відкрийте її налаштування знову");
      return same;
    }
  }
  private Selection stageSelection;
  private Selection awaitingSelection;
  private boolean optionReadbackConfirmed,styleReadbackConfirmed;

  WirelessScreen(MainActivity host){this.host=host;}
  void reset(){closeWiredPull();cancelStageRead();pendingStyle=null;if(stageDialog!=null)stageDialog.dismiss();java.util.Arrays.fill(rows,null);java.util.Arrays.fill(options,null);java.util.Arrays.fill(rowAt,0);java.util.Arrays.fill(versions,null);java.util.Arrays.fill(versionAt,0);listed=false;rosterRequested=rosterResponse=false;rosterUntil=nextListRequest=0;state=0;slot=role=255;cancelRead();for(int i=0;i<labels.length;i++)updateLabel(i);updateEmpty();}
  static boolean response(byte[] p){return WirelessProtocol.response(p);}
  static byte[] packet(int kind,int slot,int role){return WirelessProtocol.packet(kind,slot,role);}
  boolean send(int kind,int slot,int role){
    boolean ok=host.mini.wirelessCommand(packet(kind,slot,role));
    if(!ok)host.toast("Підключіть лампу або дочекайтесь завершення передачі");
    return ok;
  }
  private boolean parked(int role){return role>=host.game.teamCount&&role<Game.MAX_TEAMS;}
  String roleName(int r){
    if(parked(r))return "Команда №"+(r+1)+" · у резерві";
    return r>=0&&r<host.game.teamCount?host.game.names[r]:r==Game.MAX_TEAMS?"Ведучий":"Не прив’язана";
  }
  String description(int index){
    byte[] p=rows[index];if(p==null)return (index+1)+" · Очікування даних";
    int r=p[6]&255;if(r==255)return (index+1)+" · Вільне місце";
    int mv=(p[14]&255)|((p[15]&255)<<8),percent=BatteryLevel.percent(mv);
    long quiet=Math.max(0,SystemClock.elapsedRealtime()-rowAt[index]);
    // A full 128-button rotation takes 12.8 s before BLE scheduling delays.
    boolean fresh=quiet<18000&&host.mini.connected();
    boolean meta=(p[18]&128)!=0, extended=(p[18]&0x90)==0x90;
    long age=(meta?(p[17]&255)*(extended?4L:1L):0)+quiet/1000;
    if(age>=900){mv=0;percent=-1;}
    int ttl=new int[]{20,40,130,260}[(p[16]&255)>>6];
    boolean sleep=meta&&(p[18]&1)!=0&&(extended||age<=ttl);
    boolean linked = p[7] != 0;
    String connection = !fresh ? "Статус не оновлено"
        : linked ? "На зв’язку"
        : sleep ? "Сон" : "Не на зв’язку";
    String battery=percent>=0?String.format(Locale.ROOT,"≈%d%% · %d,%d В",percent,mv/1000,(mv%1000)/100):"заряд невідомий";
    String result=(index+1)+" · "+roleName(r)+"\n"+connection+" · "+battery;
    if(parked(r))result+="\nДодайте команду №"+(r+1)+" до гри. Прив’язувати кнопку знову не потрібно.";
    if(meta&&percent>=0&&age>=2)result+="\nОстаннє вимірювання: "+(!extended&&age>=255?"≥":"")+age+" с тому";
    if(meta&&percent>=0&&(p[18]&2)!=0)result+=" · Еко";
    if(meta&&(p[18]&8)==0)result+="\nПараметри очікують пробудження кнопки";
    return result+"\nПЗ: "+versionText(index);
  }
  String versionText(int i){
    byte[] p=versions[i],row=rows[i];
    if(p==null||row==null||!host.mini.connected())return "Версія невідома";
    for(int j=0;j<6;j++)if(p[3+j]!=row[8+j])return "Версія невідома";
    int rel=SignedFirmwareFile.word(p,9);
    if(rel<=0)return "Версія невідома";
    long age=((p[17]&255)|((p[18]&255)<<8))+Math.max(0,SystemClock.elapsedRealtime()-versionAt[i])/1000;
    return SoftwareUpdateScreen.catalogVersion(rel)+(age>=30?" · останні дані":"");
  }
  String versionsSummary(){
    if(!host.mini.connected())return "Лампу не підключено";
    int known=0,total=0;
    for(int i=0;i<128;i++)if(rows[i]!=null&&(rows[i][6]&255)!=255){total++;if(!versionText(i).equals("Версія невідома"))known++;}
    return total==0?"Переглянути версії": "Відомі версії: "+known+" із "+total;
  }
  private void storeRow(int i, byte[] row) {
    boolean empty=(row[6]&255)==255;
    boolean wasBound=rows[i]!=null&&(rows[i][6]&255)!=255;
    if (wasBound && (empty || !sameMac(rows[i],8,row,8))) {
      bindingRevision[i]++;
      options[i]=null;
      if(awaiting==i)cancelRead();
      if(pendingOptionSlot==i)clearOptionSave();
      if(stageSlot==i) {
        cancelStageRead();
        pendingStyle=null;
        styleReadbackConfirmed=false;
        if(stageDialog!=null)stageDialog.dismiss();
      }
    }
    // The firmware coalesces versions and roster independently. A matching
    // version may have arrived *before* the replacement's first roster row.
    if (empty || !sameMac(versions[i],3,row,8)) {
      versions[i]=null;
      versionAt[i]=0;
    }
    rows[i]=row.clone();rowAt[i]=SystemClock.elapsedRealtime();
  }

  void receive(byte[] p){
    if(host.destroyed||!response(p))return;
    if((p[0]&255)==0x6b&&(p[2]&255)==255&&(p[14]&255)==0xa7){receiveWiredPull(p);return;}
    if((p[0]&255)==0x6e){
      receiveStyle(p);
      return;
    }
    if((p[0]&255)==0x72){
      int i=p[2]&255;
      if(i<128){versions[i]=p.clone();versionAt[i]=SystemClock.elapsedRealtime();updateLabel(i);}
      return;
    }
    if((p[0]&255)==0x6d){
      int i=p[2]&255;
      if(i<128){
        // 0x6d carries only a slot number, never a MAC. Do not cache stale unsolicited data.
        boolean reading=awaiting==i&&awaitingSelection!=null&&awaitingSelection.current();
        boolean saving=pendingOptionSlot==i&&pendingOptionSelection!=null&&pendingOptionSelection.current();
        if(awaiting==i)cancelRead();
        if(!reading&&!saving)return;
        options[i]=java.util.Arrays.copyOfRange(p,3,16);
        if(saving&&java.util.Arrays.equals(pendingOptions,options[i])){optionReadbackConfirmed=true;confirmWrites();}
        if(reading&&dialog!=null&&dialog.isShowing())editOptions(i);
      }
      return;
    }
    int index=p[2]&255;state=p[3]&255;slot=p[4]&255;role=p[5]&255;
    if(index<128){rosterResponse=true;if((p[6]&255)!=255)listed=true;}
    if(rosterRequested&&rosterResponse&&SystemClock.elapsedRealtime()>=rosterUntil)listed=true;
    if(index<128)storeRow(index,p);
    if(dialog!=null&&dialog.isShowing()){
      if(index<128)updateLabel(index);
      int bound=updateEmpty();
      String text=state==1?"Натисніть фізичну кнопку → "+roleName(role)+". Очікування до 30 секунд.":state==2?"Кнопку прив’язано. Роль збережено на лампі.":state==3?"Час прив’язки минув. Спробуйте ще раз.":state==4?"Помилка збереження. Прив’язку не підтверджено.":state==5?"Прив’язку скасовано.":state==6?"Кнопку відв’язано.":
          !listed?"Отримуємо список…":bound>0?"Натисніть кнопку у списку, щоб змінити її роль або налаштування.":"Додайте кнопку та виберіть її роль.";
      host.put(pairing,text+"\nВходи: "+new String[]{"Безпроводові","Проводові","Безпроводові","Проводові й безпроводові"}[((p[16]&255)>>4)&3]);
      cancelPair.setVisibility(state==1?View.VISIBLE:View.GONE);
      if(readProgress!=null)readProgress.busy(awaiting>=0||state==1);
    }
  }
  private void clearWiredPullTimeout(){if(wiredPullTimeout!=null)host.handler.removeCallbacks(wiredPullTimeout);wiredPullTimeout=null;}
  private void closeWiredPull(){clearWiredPullTimeout();wiredPullPending=-1;wiredPullConfirmed=-1;AlertDialog d=wiredPullDialog;wiredPullDialog=null;if(d!=null)d.dismiss();}
  private void receiveWiredPull(byte[] p){
    int mode=p[15]&255,result=p[3]&255,token=(p[4]&255)|((p[5]&255)<<8);
    if(mode>1||token!=wiredPullToken||wiredPullDialog==null||!wiredPullDialog.isShowing()||wiredPullGeneration!=host.mini.connectionGeneration||!host.mini.connected())return;
    boolean mismatch=wiredPullPending>=0&&mode!=wiredPullPending;clearWiredPullTimeout();wiredPullPending=-1;wiredPullConfirmed=mode;
    wiredPullChoice.setSelection(mode);wiredPullChoice.setEnabled(true);wiredPullDialog.getButton(-1).setEnabled(true);wiredPullDialog.getButton(-3).setEnabled(true);
    String state=mode==1?"увімкнено":"вимкнено";
    host.put(wiredPullStatus,result==2?"Завершіть поточне питання. Стан: "+state:result==3?"Помилка запису на лампі. Стан: "+state:result!=1||mismatch?"Зміну не підтверджено. Стан: "+state:"Підтверджено лампою: "+state);
  }
  private void requestWiredPull(final int mode){wiredPullPending=mode;wiredPullRetries=0;sendWiredPull(mode);}
  private void sendWiredPull(final int mode){
    if(wiredPullGeneration!=host.mini.connectionGeneration){closeWiredPull();host.toast("Підключення змінилося. Відкрийте входи знову");return;}
    if(wiredPullDialog==null)return;clearWiredPullTimeout();wiredPullChoice.setEnabled(false);wiredPullDialog.getButton(-1).setEnabled(false);wiredPullDialog.getButton(-3).setEnabled(false);
    host.put(wiredPullStatus,mode<0?"Читаємо стан лампи…":"Зберігаємо…");
    wiredPullToken=(wiredPullToken+1)&65535;byte[] p=packet(mode<0?14:13,Math.max(0,mode),0);p[4]=(byte)wiredPullToken;p[5]=(byte)(wiredPullToken>>8);MiniPacket.checksum(p);
    boolean sent=host.mini.wirelessCommand(p);
    wiredPullTimeout=()->{if(wiredPullDialog==null)return;if(wiredPullRetries++<2&&host.mini.connected()){sendWiredPull(-1);return;}wiredPullPending=-1;wiredPullConfirmed=-1;wiredPullDialog.getButton(-3).setEnabled(true);host.put(wiredPullStatus,"Лампа не відповіла · перевірте зв’язок");};host.handler.postDelayed(wiredPullTimeout,sent?4500:1200);
  }
  void showWiredPull(){
    if(!host.requireEsp())return;
    if(FirmwareVersion.build(host.mini.firmwareVersion)<WIRED_PULL_RELEASE){host.toast("Потрібне ПЗ світильника 2160041 або новіше");return;}
    closeWiredPull();LinearLayout box=host.col();box.setPadding(host.dp(16),host.dp(12),host.dp(16),host.dp(12));
    wiredPullGeneration=host.mini.connectionGeneration;
    wiredPullStatus=host.text("Читаємо стан лампи…",14,host.MUTED);box.addView(wiredPullStatus);host.gap(box,8);
    wiredPullChoice=new Spinner(host);wiredPullChoice.setAdapter(host.choices(new String[]{"Вимкнено","До плюса (3,3 В)"}));box.addView(wiredPullChoice);host.gap(box,8);
    box.addView(host.text("GPIO 8, 9, 6, 7 і 2. Натискання — LOW. Без підтяжки потрібен стабільний зовнішній рівень. Змінюйте між питаннями.",12,host.MUTED));
    final AlertDialog shown=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Підтяжка входів світильника").setView(box).setNegativeButton("Закрити",null).setNeutralButton("Оновити",null).setPositiveButton("Зберегти",null).create();wiredPullDialog=shown;
    shown.setOnDismissListener(d->{if(wiredPullDialog==shown){wiredPullDialog=null;clearWiredPullTimeout();wiredPullPending=wiredPullConfirmed=-1;}});
    ProductDialog.onShow(shown,d->{shown.getButton(-1).setOnClickListener(v->{if(wiredPullConfirmed>=0)requestWiredPull(wiredPullChoice.getSelectedItemPosition());});shown.getButton(-3).setOnClickListener(v->requestWiredPull(-1));requestWiredPull(-1);});shown.show();
  }
  /** Name first and large, link/battery state coloured, technical details small and quiet. */
  CharSequence styled(String d){
    String[] lines=d.split("\n");
    android.text.SpannableStringBuilder out=new android.text.SpannableStringBuilder();
    for(int k=0;k<lines.length;k++){
      int start=out.length();out.append(lines[k]);int end=out.length();
      if(k==0){out.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),start,end,0);out.setSpan(new android.text.style.RelativeSizeSpan(1.18f),start,end,0);}
      else if(k==1){boolean ok=lines[k].startsWith("На зв’язку");out.setSpan(new android.text.style.ForegroundColorSpan(ok?UiPalette.SUCCESS:host.MUTED),start,end,0);}
      else{out.setSpan(new android.text.style.ForegroundColorSpan(host.MUTED),start,end,0);out.setSpan(new android.text.style.RelativeSizeSpan(.86f),start,end,0);}
      if(k+1<lines.length){out.append('\n');}
    }
    return out;
  }
  void updateLabel(int i){
    TextView label=labels[i];if(label==null)return;
    boolean bound=rows[i]!=null&&(rows[i][6]&255)!=255;
    label.setVisibility(bound?View.VISIBLE:View.GONE);
    if(bound){
      String plain=description(i);
      if(!plain.contentEquals(label.getText())){
        label.setText(styled(plain));
        label.setContentDescription(plain+", налаштування");
      }
      int role=rows[i][6]&255;
      int color=role<host.game.teamCount?host.game.colors[role]:host.ACC;
      if(!Integer.valueOf(color).equals(label.getTag())){
        android.graphics.drawable.GradientDrawable marker=host.shape(color,10,0);marker.setBounds(0,0,host.dp(12),host.dp(40));
        label.setCompoundDrawables(marker,null,null,null);label.setCompoundDrawablePadding(host.dp(12));label.setTag(Integer.valueOf(color));
      }
    }
  }
  int updateEmpty(){
    int count=0,reserve=0;
    for(byte[] row:rows)if(row!=null&&(row[6]&255)!=255){count++;if(parked(row[6]&255))reserve++;}
    if(empty!=null){empty.setVisibility(count==0 && (listed || !host.mini.connected())?View.VISIBLE:View.GONE);host.put(empty,!host.mini.connected()?"Підключіть лампу на головному екрані.":!listed?"Завантажуємо список…":"Виберіть «Додати кнопку», призначте роль і натисніть фізичну кнопку.");}
    if(addButton!=null){addButton.setEnabled(host.mini.connected());addButton.setAlpha(host.mini.connected()?1:.45f);}
    for(TextView control:new TextView[]{refreshButton,inputsButton})if(control!=null){control.setEnabled(host.mini.connected());control.setAlpha(host.mini.connected()?1:.45f);}
    if(dialog!=null&&dialog.isShowing()&&dialog.getButton(AlertDialog.BUTTON_NEUTRAL)!=null)dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setEnabled(host.mini.connected());
    if(countLabel!=null){host.put(countLabel,listed||count>0?"Ваші кнопки · "+count+(reserve>0?"  ·  У резерві: "+reserve:""):"Список кнопок");countLabel.setVisibility(count>0?View.VISIBLE:View.GONE);}
    return count;
  }
  void chooseRole(final int target){
    final Selection selected=new Selection(target);
    final String[] names=java.util.Arrays.copyOf(host.game.names,host.game.teamCount+1);names[host.game.teamCount]="Ведучий";
    new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Роль кнопки").setItems(names,new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){if(!selected.current())return;if(selected.count!=host.game.teamCount){host.toast("Склад команд змінився. Оберіть роль знову");return;}send(1,target,which==selected.count?Game.MAX_TEAMS:which);}}).setNegativeButton("Скасувати",null).show();
  }
  void clearOptionSave() {
    if (optionTimeout != null) host.handler.removeCallbacks(optionTimeout);
    optionTimeout = null;
    pendingOptions = null;
    pendingOptionSlot = -1;
    pendingOptionSelection = null;
    optionReadbackConfirmed=false;
    if (optionsDialog != null && optionsDialog.getButton(AlertDialog.BUTTON_POSITIVE) != null)
      optionsDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
  }
  void cancelRead(){awaiting=-1;awaitingSelection=null;if(readProgress!=null)readProgress.busy(state==1);readGeneration++;if(readTimeout!=null)host.handler.removeCallbacks(readTimeout);readTimeout=null;}
  void openOptions(final int i){
    if(i<0||i>=128||dialog==null||!dialog.isShowing())return;
    if(awaiting>=0){host.toast("Читання вже триває. Зачекайте кілька секунд");return;}
    Selection selected=new Selection(i);if(!selected.current())return;
    if(!send(6,i,0))return;
    awaiting=i;awaitingSelection=selected;if(readProgress!=null)readProgress.busy(true);final int generation=++readGeneration;
    host.toast("Читання налаштувань кнопки…");
    readTimeout=new Runnable(){public void run(){if(awaiting==i&&readGeneration==generation){cancelRead();host.toast("Немає відповіді. Розбудіть кнопку та спробуйте ще раз");}}};
    host.handler.postDelayed(readTimeout,8000);
  }
  void addAction(LinearLayout box,View v){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=host.dp(12);box.addView(v,lp);}
  LinearLayout section(LinearLayout box,String title,String note){
    LinearLayout card=host.card();card.setBackground(host.shape(0xff262d28,18,host.LINE));host.heading(card,title,note);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=host.dp(10);box.addView(card,lp);return card;
  }
  Spinner choice(LinearLayout box,String title,String[] values,int initial){
    box.addView(host.text(title,14,host.INK));host.gap(box,6);Spinner v=new Spinner(host);v.setMinimumHeight(host.dp(48));v.setAdapter(host.choices(values));v.setSelection(Math.max(0,Math.min(initial,values.length-1)));box.addView(v,new LinearLayout.LayoutParams(-1,-2));host.gap(box,6);return v;
  }
  SeekBar number(LinearLayout box,final String title,int initial,int max){
    final TextView label=host.text(title+": "+initial,14,host.INK);box.addView(label);SeekBar bar=new SeekBar(host);bar.setMax(max);bar.setProgress(initial);
    bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar b,int n,boolean user){label.setText(title+": "+n);}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
    box.addView(bar,new LinearLayout.LayoutParams(-1,host.dp(48)));host.gap(box,8);return bar;
  }
  static String[] effectNames(boolean spatial){
    String[] base={"Вимкнено","Постійний","Згасання","Дихання","Часте блимання","Блимання","Веселка","Спалах"};
    if(!spatial)return base;
    String[] all=java.util.Arrays.copyOf(base,13);
    String[] added={"Веселка (бігуча)","Колір команди (сканер)","Комета","Рухома веселка","Заповнення і спорожнення"};
    System.arraycopy(added,0,all,8,5);return all;
  }
  static boolean spatialSupported(int controller,byte[] row,byte[] version){
    if(controller<2160028||row==null||version==null||row.length!=20||version.length!=20||(row[6]&255)==255)return false;
    for(int j=0;j<6;j++)if(row[8+j]!=version[3+j])return false;
    return SignedFirmwareFile.word(version,9)>=2160028;
  }
  private void cancelStageRead(){
    stageSlot=stageIndex=-1;
    if(stageTimeout!=null)host.handler.removeCallbacks(stageTimeout);
    stageTimeout=null;
  }
  private boolean requestStyle(int index,int stage,byte[] style){
    Selection selected=new Selection(index);if(!selected.current())return false;
    cancelStageRead();
    byte[] request=packet(style==null?12:11,index,stage);
    if(style!=null)System.arraycopy(style,0,request,5,style.length);
    MiniPacket.checksum(request);
    if(!host.mini.wirelessCommand(request)){
      host.toast("Підключіть лампу і спробуйте ще раз");
      return false;
    }
    styleFailureRevision=host.mini.commandFailureRevision;
    stageSlot=index;stageIndex=stage;pendingStyle=style;stageSelection=selected;styleReadbackConfirmed=false;
    stageTimeout=new Runnable(){public void run(){
      cancelStageRead();pendingStyle=null;
      if(stageDialog!=null)stageDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
      host.toast("Лампа не підтвердила зміни. Спробуйте між питаннями");
    }};
    host.handler.postDelayed(stageTimeout,8000);
    return true;
  }
  private void receiveStyle(byte[] packet){
    if(stageSlot!=(packet[2]&255)||stageIndex!=(packet[3]&255))return;
    if(stageSelection==null||!stageSelection.current()){cancelStageRead();pendingStyle=null;return;}
    int index=stageSlot,stage=stageIndex;
    byte[] style=java.util.Arrays.copyOfRange(packet,4,12),saved=pendingStyle;
    if(saved!=null&&!java.util.Arrays.equals(saved,style))return;
    if(saved!=null){
      styleReadbackConfirmed=true;confirmWrites();
    }else {cancelStageRead();pendingStyle=null;if(optionsDialog!=null&&optionsDialog.isShowing())editStyle(index,stage,style);}
  }
  private void chooseStage(int index){
    final Selection selected=new Selection(index);
    new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Індикація за етапами гри")
      .setItems(GAME_STAGES,new DialogInterface.OnClickListener(){public void onClick(DialogInterface dialog,int stage){if(selected.current())requestStyle(index,stage,null);}})
      .setNegativeButton("Назад",null).show();
  }
  private void editStyle(int index,int stage,byte[] style){
    final Selection selected=stageSelection;
    boolean custom=style[0]!=0;
    LinearLayout content=host.col();
    content.setPadding(host.dp(8),host.dp(8),host.dp(8),host.dp(8));
    Switch override=new Switch(host);
    override.setText("Власний ефект для цього етапу");override.setChecked(custom);
    content.addView(override);host.gap(content,12);
    LinearLayout fields=host.col();content.addView(fields);
    Spinner effect=choice(fields,"Ефект",effectNames(true),custom?style[1]&255:1);
    SeekBar brightness=number(fields,"Яскравість, % від ліміту кнопки",custom?style[2]&255:100,100);
    SeekBar speed=number(fields,"Швидкість",custom?style[3]&255:50,100);
    SeekBar duration=number(fields,stage>=10&&stage<=14?"Тривалість ×100 мс":"Час згасання ×100 мс",custom?style[4]&255:10,100);
    fields.addView(host.text("Колір HEX, наприклад 0088FF",14,host.INK));
    EditText color=new EditText(host);color.setSingleLine();color.setSelectAllOnFocus(true);
    color.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});
    color.setText(custom?String.format(Locale.ROOT,"%02X%02X%02X",style[5]&255,style[6]&255,style[7]&255):"0088FF");
    fields.addView(color);
    int initialColor=custom?(style[5]&255)<<16|(style[6]&255)<<8|style[7]&255:0x0088ff;
    final LinearLayout preview=host.row();
    final View[] pixels=new View[4];
    for(int j=0;j<4;j++){View pixel=new View(host);pixels[j]=pixel;pixel.setBackground(host.shape(0xff000000|initialColor,8,host.LINE));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(26),1);if(j>0)lp.leftMargin=host.dp(8);preview.addView(pixel,lp);}
    fields.addView(preview);host.gap(fields,4);fields.addView(host.text("Зразок кольору · 4 світлодіоди",12,host.MUTED));
    color.addTextChangedListener(new android.text.TextWatcher(){
      public void beforeTextChanged(CharSequence text,int start,int count,int after){}
      public void onTextChanged(CharSequence text,int start,int before,int count){String hex=text.toString().trim();if(!hex.matches("#?[0-9a-fA-F]{6}"))return;int rgb=0xff000000|Integer.parseInt(hex.replace("#",""),16);for(View pixel:pixels)pixel.setBackground(host.shape(rgb,8,host.LINE));}
      public void afterTextChanged(android.text.Editable text){}
    });
    ColorWheel wheel=new ColorWheel(host,0xff000000|initialColor,new ColorWheel.Listener(){
      public void changed(int rgb){color.setText(String.format(Locale.ROOT,"%06X",rgb&0xffffff));}
    });
    fields.addView(wheel,new LinearLayout.LayoutParams(-1,host.dp(180)));
    fields.setVisibility(custom?View.VISIBLE:View.GONE);
    override.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){public void onCheckedChanged(CompoundButton view,boolean checked){fields.setVisibility(checked?View.VISIBLE:View.GONE);}});
    ProductScrollView scroll=new ProductScrollView(host);scroll.addView(content);
    AlertDialog editor=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(GAME_STAGES[stage])
      .setView(scroll).setNegativeButton("Назад",null).setPositiveButton("Зберегти",null).create();
    stageDialog=editor;
    ProductDialog.onShow(editor,new DialogInterface.OnShowListener(){public void onShow(DialogInterface dialog){editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){public void onClick(View view){
      if(selected==null||!selected.current())return;
      byte[] next=new byte[8];
      if(override.isChecked()){
        String hex=color.getText().toString().trim();
        if(!hex.matches("#?[0-9a-fA-F]{6}")){color.setError("Введіть 6 символів HEX");return;}
        int rgb=Integer.parseInt(hex.replace("#",""),16);
        next=new byte[]{1,(byte)effect.getSelectedItemPosition(),(byte)brightness.getProgress(),
          (byte)Math.max(1,speed.getProgress()),(byte)Math.max(1,duration.getProgress()),
          (byte)(rgb>>16),(byte)(rgb>>8),(byte)rgb};
      }
      if(requestStyle(index,stage,next))view.setEnabled(false);
    }});}});
    editor.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface dialog){if(stageDialog==editor){stageDialog=null;cancelStageRead();pendingStyle=null;}}});
    editor.show();
  }
  static final int PULL_RELEASE=2160035;
  static int pullSelection(int mode){return mode==2?1:mode==3?2:0;}
  static boolean pullSupported(int controller,byte[] row,byte[] version){
    if(controller<PULL_RELEASE||row==null||version==null||row.length!=20||version.length!=20||(row[6]&255)==255)return false;
    for(int j=0;j<6;j++)if(row[8+j]!=version[3+j])return false;
    return SignedFirmwareFile.word(version,9)>=PULL_RELEASE;
  }
  void editOptions(final int index){
    final Selection target=new Selection(index);
    final byte[] b=options[index];if(b==null||b.length!=13)return;
    if(optionsDialog!=null)optionsDialog.dismiss();
    LinearLayout content=host.col();content.setPadding(host.dp(8),host.dp(8),host.dp(8),host.dp(8));
    byte[] selected=rows[index];
    LinearLayout input=section(content,"Фізична кнопка","");
    final Spinner pull=choice(input,"Підтяжка входу",new String[]{"До плюса (3,3 В)","До мінуса (GND)","Вимкнено"},pullSelection(b[7]&255));
    final boolean pullAvailable=pullSupported(FirmwareVersion.build(host.mini.firmwareVersion),selected,versions[index]);
    pull.setEnabled(pullAvailable);
    input.addView(host.text(pullAvailable?"Без підтяжки потрібен стабільний зовнішній рівень.":"Потрібне ПЗ 0.2.16 (35) на лампі й кнопці.",12,host.MUTED));
    if(selected!=null&&(selected[6]&255)<=Game.MAX_TEAMS){
      LinearLayout stages=section(content,"Індикація за етапами гри","");
      if(!spatialSupported(FirmwareVersion.build(host.mini.firmwareVersion),selected,versions[index])
          ||FirmwareVersion.build(host.mini.firmwareVersion)<2160030
          ||SignedFirmwareFile.word(versions[index],9)<2160030){
        stages.addView(host.text("Потрібне ПЗ 0.2.16 (30) на лампі й кнопці.",14,host.MUTED));
      }else{
        TextView open=host.button("Вибрати етап гри",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View view){if(target.current())chooseStage(index);}});addAction(stages,open);
      }
    }
    LinearLayout effects=section(content,"Світлові ефекти","");
    final Switch enabled=new Switch(host);enabled.setText("Увімкнути ефекти");enabled.setChecked(b[0]!=0);effects.addView(enabled);host.gap(effects,12);
    boolean spatial=spatialSupported(FirmwareVersion.build(host.mini.firmwareVersion),rows[index],versions[index]);
    String[] fx=effectNames(spatial);
    if(!spatial&&((b[1]&255)>7||(b[2]&255)>7||(b[3]&255)>7)){host.toast("Розбудіть кнопку, щоб підтвердити версію ПЗ");return;}
    if(!spatial)effects.addView(host.text("Розширені ефекти: ПЗ 0.2.16 (28) або новіше.",12,host.MUTED));
    final Spinner idle=choice(effects,"Очікування",fx,b[1]&255),press=choice(effects,"Натискання",fx,b[2]&255),blocked=choice(effects,"Блокування",fx,b[3]&255);
    LinearLayout light=section(content,"Яскравість і рух","");
    byte[] row=rows[index];
    boolean fixedBrightness=row!=null&&(row[18]&0xb0)==0xb0;
    if(fixedBrightness)light.addView(host.text("Ігрові ефекти: 20% · Еко: 0%. Індикація заряджання працює окремо.",14,host.INK));
    final SeekBar brightness=fixedBrightness?null:number(light,"Яскравість, %",b[4]&255,100);
    final SeekBar speed=number(light,"Швидкість",b[5]&255,100),duration=number(light,"Тривалість ×100 мс",b[6]&255,100);
    LinearLayout sleep=section(content,"Сон і зберігання","Під час гри кнопки не засинають. Без лампи поруч засинають через вибраний час; будить натискання.");
    sleep.addView(host.text("Розбудіть кнопки перед грою. Захисний сон: до 3,00 В; вихід від 3,10 В.",14,host.INK));host.gap(sleep,12);
    final Spinner timeout=choice(sleep,"Простій перед сном",new String[]{"10 секунд · рекомендовано","5 секунд"},(b[9]&255)<=5?1:0);
    LinearLayout colorCard=section(content,"Колір блокування","Шість символів HEX, наприклад FF405C.");
    final EditText color=new EditText(host);color.setSingleLine();color.setSelectAllOnFocus(true);color.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);color.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(7)});color.setText(String.format(Locale.ROOT,"%02X%02X%02X",b[10]&255,b[11]&255,b[12]&255));colorCard.addView(color,new LinearLayout.LayoutParams(-1,-2));
    ProductScrollView scroll=new ProductScrollView(host);scroll.addView(content);
    final AlertDialog editor=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Кнопка "+(index+1)+" · налаштування").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
    optionsDialog=editor;
    ProductDialog.onShow(editor,new DialogInterface.OnShowListener(){public void onShow(DialogInterface ignored){editor.getButton(-1).setOnClickListener(new View.OnClickListener(){public void onClick(View v){
      byte[] current=rows[index];
      if(!target.current())return;
      if(pullAvailable&&!pullSupported(FirmwareVersion.build(host.mini.firmwareVersion),current,versions[index])){host.toast("Версія кнопки не підтверджена");return;}
      String hex=color.getText().toString().trim();if(!hex.matches("#?[0-9a-fA-F]{6}")){color.setError("Введіть 6 символів HEX");color.requestFocus();return;}
      int rgb=Integer.parseInt(hex.replace("#",""),16);byte[] p=packet(4,index,0);
      int[] values={enabled.isChecked()?1:0,idle.getSelectedItemPosition(),press.getSelectedItemPosition(),blocked.getSelectedItemPosition(),brightness==null?(b[4]&255):brightness.getProgress(),Math.max(1,speed.getProgress()),Math.max(1,duration.getProgress()),pullAvailable?pull.getSelectedItemPosition()+1:(b[7]&255),b[8]&255,timeout.getSelectedItemPosition()==1?5:10,rgb>>16&255,rgb>>8&255,rgb&255};
      for(int j=0;j<13;j++)p[j+4]=(byte)values[j];MiniPacket.checksum(p);
      if(!host.mini.wirelessCommand(p)){host.toast("Підключення втрачено або передача зайнята. Зміни залишилися у вікні");return;}
      optionFailureRevision=host.mini.commandFailureRevision;
      pendingOptionSlot = index;
      pendingOptionSelection = new Selection(index);
      optionReadbackConfirmed=false;
      pendingOptions = java.util.Arrays.copyOfRange(p, 4, 17);
      editor.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
      optionTimeout = new Runnable() { public void run() {
        clearOptionSave();
        host.toast("Підтвердження не отримано. Перевірте зв’язок і повторіть");
      }};
      host.handler.postDelayed(optionTimeout, 12000);
    }});}});
    editor.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface ignored){if(optionsDialog==editor){clearOptionSave();optionsDialog=null;}}});editor.show();
  }
  void buttonMenu(final int i){
    if(rows[i]==null)return;
    final Selection selected=new Selection(i);
    new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Кнопка "+(i+1)+" · "+roleName(rows[i][6]&255)).setItems(new String[]{"Налаштування кнопки","Змінити роль / замінити","Діагностика кнопки","Відв’язати"},new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){
      if(!selected.current())return;
      if(which==0)openOptions(i);else if(which==1)chooseRole(i);else if(which==2){if(host.mini.collectButtonDiagnostic(i))host.showDiagnostics();else host.toast("Потрібна активна кнопка та нове ПЗ лампи");}else new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Відв’язати кнопку?").setMessage("Кнопку можна буде додати знову.").setNegativeButton("Скасувати",null).setPositiveButton("Відв’язати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){if(selected.current())send(3,i,0);}}).show();
    }}).show();
  }
  void requestRoster(){
    long now=SystemClock.elapsedRealtime();
    if(!host.mini.connected()||now<nextListRequest)return;
    nextListRequest=now+1500;
    if(host.mini.wirelessCommand(packet(0,0,0))){rosterRequested=true;rosterResponse=false;rosterUntil=now+15000;listed=false;updateEmpty();}
  }
  void show(){
    if(!host.mini.connected()){host.toast("Підключіть лампу, щоб відкрити цей розділ");return;}
    close();listed=false;rosterRequested=rosterResponse=false;rosterUntil=nextListRequest=0;
    LinearLayout content=host.col();content.setPadding(host.dp(8),host.dp(8),host.dp(8),host.dp(12));
    LinearLayout status=host.col();content.addView(status);
    pairing=host.text("Отримуємо список…",14,host.MUTED);status.addView(pairing);
    readProgress=new ExpressiveProgress(host,"Читання налаштувань кнопки");status.addView(readProgress,new LinearLayout.LayoutParams(-1,host.dp(28)));readProgress.busy(false);
    refreshButton=host.button("Оновити список",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){nextListRequest=0;requestRoster();}});
    inputsButton=host.button("Тип кнопок",host.SOFT,host.ACC,new View.OnClickListener(){public void onClick(View v){final Selection selected=new Selection(-1);new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Входи лампи").setItems(new String[]{"Тільки проводові","Тільки безпроводові","Проводові й безпроводові разом"},new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){if(selected.current())send(7,which+1,0);}}).show();}});
    cancelPair=host.textAction("Скасувати прив’язку",new View.OnClickListener(){public void onClick(View v){send(2,0,0);}});addAction(status,cancelPair);cancelPair.setVisibility(View.GONE);
    addButton=host.button("Додати кнопку",host.ACC,host.ON_ACC,v->chooseRole(255));addAction(content,addButton);
    host.gap(content,8);countLabel=host.text("Ваші кнопки",17,host.INK);host.bold(countLabel);content.addView(countLabel);host.gap(content,6);
    empty=host.text("Ще немає кнопок. Натисніть «Додати кнопку», оберіть роль і натисніть фізичну кнопку. Кнопку від іншої лампи: утримуйте 5 секунд до трьох білих спалахів, відпустіть і натисніть ще раз.",14,host.MUTED);empty.setPadding(host.dp(16),host.dp(16),host.dp(16),host.dp(16));empty.setBackground(host.shape(0xff262d28,16,host.LINE));content.addView(empty);
    for(int j=0;j<128;j++){
      final int i=j;TextView label=labels[i]=host.text("",14,host.INK);label.setPadding(host.dp(12),host.dp(12),host.dp(12),host.dp(12));label.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x1880e3c4),host.shape(0xff262d28,16,host.LINE),null));label.setFocusable(true);label.setMinimumHeight(host.dp(64));label.setOnClickListener(new View.OnClickListener(){public void onClick(View v){buttonMenu(i);}});
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=host.dp(12);content.addView(label,lp);updateLabel(i);
    }
    host.gap(content,8);for(TextView ghost:new TextView[]{refreshButton,inputsButton}){host.style(ghost,android.graphics.Color.TRANSPARENT,host.LINE);ghost.setTextSize(14);}host.pair(content,refreshButton,inputsButton,44);

    updateEmpty();final ProductScrollView scroll=new ProductScrollView(host);scroll.addView(content);
    final AlertDialog shown=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Кнопки команд і ведучого").setView(scroll).setPositiveButton("Готово",null).create();dialog=shown;
    shown.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){if(dialog==shown){cancelRead();if(refresh!=null)host.handler.removeCallbacks(refresh);refresh=null;dialog=null;}}});shown.show();updateEmpty();if(host.mini.connected())requestRoster();else pairing.setText("Лампу не підключено");
    refresh=new Runnable(){public void run(){if(dialog!=shown||!shown.isShowing()||host.destroyed)return;if(host.foreground&&host.mini.connected()){
      if(!rosterRequested)requestRoster();
      else if(!listed&&SystemClock.elapsedRealtime()>=rosterUntil){
        if(rosterResponse){listed=true;updateEmpty();}
        else {rosterRequested=false;host.put(pairing,"Немає відповіді · повторюємо читання списку");}
      }
    }
    for(int i=0;i<128;i++)if(labels[i]!=null&&labels[i].getVisibility()==View.VISIBLE)updateLabel(i);updateEmpty();host.handler.postDelayed(this,1000);}};
    host.handler.postDelayed(refresh,1000);
  }
  void transportStatus(String value){
    if(wiredPullDialog!=null&&!host.mini.linkEstablished())closeWiredPull();
    if (pendingOptionSlot >= 0 && (!host.mini.linkEstablished() || optionFailureRevision!=host.mini.commandFailureRevision)) {
      clearOptionSave();
      host.toast("Збереження не підтверджено. Введені параметри залишено");
    }
    if(!host.mini.linkEstablished()||styleFailureRevision!=host.mini.commandFailureRevision){cancelStageRead();pendingStyle=null;styleReadbackConfirmed=false;if(stageDialog!=null)stageDialog.getButton(-1).setEnabled(true);}
    else confirmWrites();
    if(dialog!=null&&dialog.isShowing()){updateEmpty();if(!host.mini.connected()){rosterRequested=rosterResponse=false;nextListRequest=0;cancelRead();cancelStageRead();pendingStyle=null;if(stageDialog!=null)stageDialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);if(readProgress!=null)readProgress.busy(false);host.put(pairing,"Лампу не підключено");}}}
  void close(){closeWiredPull();clearOptionSave();cancelRead();cancelStageRead();if(stageDialog!=null)stageDialog.dismiss();if(refresh!=null)host.handler.removeCallbacks(refresh);refresh=null;if(optionsDialog!=null)optionsDialog.dismiss();optionsDialog=null;if(dialog!=null)dialog.dismiss();dialog=null;}
  private boolean writePending(int op,int index){
    if(host.mini.awaitingAck&&matchesWrite(host.mini.inFlight,op,index))return true;
    for(byte[] command:host.mini.commands)if(matchesWrite(command,op,index))return true;
    return false;
  }
  private static boolean matchesWrite(byte[] p,int op,int index){return p!=null&&p.length==20&&(p[0]&255)==0x6a&&(p[2]&255)==op&&(p[3]&255)==index;}
  private void confirmWrites(){
    if(optionReadbackConfirmed&&pendingOptionSlot>=0&&!writePending(4,pendingOptionSlot)&&pendingOptionSelection!=null&&pendingOptionSelection.current()){
      AlertDialog saved=optionsDialog;clearOptionSave();if(saved!=null&&saved.isShowing())saved.dismiss();host.toast("Збережено на лампі · кнопка застосує параметри після зв’язку");
    }
    if(styleReadbackConfirmed&&pendingStyle!=null&&!writePending(11,stageSlot)&&stageSelection!=null&&stageSelection.current()){
      cancelStageRead();pendingStyle=null;styleReadbackConfirmed=false;if(stageDialog!=null)stageDialog.dismiss();host.toast("Збережено на лампі. Кнопка отримає ефект, коли буде на зв’язку");
    }
  }
}
