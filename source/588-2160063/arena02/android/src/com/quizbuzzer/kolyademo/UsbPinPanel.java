package com.quizbuzzer.kolyademo;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;


final class UsbPinPanel {
  private UsbManager usb;

  private final ExecutorService io=Executors.newSingleThreadExecutor();
  private volatile UsbDevice selected;
  private volatile int epoch;
  private boolean awaitingGrant;
  private String grant;
  private final BroadcastReceiver events=new BroadcastReceiver(){
    public void onReceive(Context c,Intent i){
      if(closed)return;
      UsbDevice d=i.getParcelableExtra(UsbManager.EXTRA_DEVICE);
      if(grant.equals(i.getAction()) && d==null)d=selected;
      if(d==null || !d.equals(selected)) return;
      if(UsbManager.ACTION_USB_DEVICE_DETACHED.equals(i.getAction())){
        epoch++; awaitingGrant=false; selected=null; display("DETACHED");
      } else if(grant.equals(i.getAction())&&awaitingGrant){
        // Check the device originally selected, never enumerate or prompt again on a callback.
        execute("BR-OWNER?",true);
      }
    }
  };

  final MainActivity host;
  final LinearLayout panel,buttons;
  final TextView status,code;
  final View anchor;
  private EditText first,second;
  private boolean busy,closed,reveal,secureBefore;


  static void toggle(MainActivity h,View row){
    boolean collapse=h.pinPanel!=null&&h.pinPanel.anchor==row;
    h.closePin();
    if(!collapse && row.getParent() instanceof LinearLayout)h.pinPanel=new UsbPinPanel(h,row);
  }
  private UsbPinPanel(MainActivity h,View row){
    host=h;anchor=row;
    usb=(UsbManager)h.getSystemService(Context.USB_SERVICE);
    grant=h.getPackageName()+".OWNER_USB."+java.util.UUID.randomUUID();
    IntentFilter f=new IntentFilter(grant);f.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
    if(Build.VERSION.SDK_INT>=33)h.registerReceiver(events,f,Context.RECEIVER_NOT_EXPORTED);
    else h.registerReceiver(events,f);
    secureBefore=(h.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0;
    h.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    panel=h.col();panel.setPadding(0,h.dp(6),0,h.dp(12));
    status=h.text("",14,h.MUTED);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    panel.addView(status);code=h.text("",24,h.ACC);code.setGravity(Gravity.CENTER);
    code.setSaveEnabled(false);code.setLetterSpacing(.14f);panel.addView(code);
    buttons=h.col();panel.addView(buttons);
    LinearLayout parent=(LinearLayout)row.getParent();parent.addView(panel,parent.indexOfChild(row)+1);
    arrow(90f);
    if(Build.VERSION.SDK_INT>=30)row.setStateDescription("Розгорнуто");
    start("Підключіть одну лампу кабелем для передавання даних. Bluetooth не потрібен.");
  }
  private void arrow(float angle){
    if(anchor instanceof LinearLayout){
      LinearLayout row=(LinearLayout)anchor;
      View arrow=row.getChildAt(row.getChildCount()-1);
      if(arrow instanceof ProductIcon)arrow.setRotation(angle);
    }
  }
  void close(){
    if(closed)return;
    closed=true;epoch++;selected=null;hideSecrets();
    host.unregisterReceiver(events);io.shutdownNow();
    dismissKeyboard();
    if(panel.getParent() instanceof ViewGroup)((ViewGroup)panel.getParent()).removeView(panel);
    if(!secureBefore)host.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    arrow(0f);
    if(Build.VERSION.SDK_INT>=30)anchor.setStateDescription("Згорнуто");
    host.pinPanel=null;
  }
  void conceal(){reveal=false;code.removeCallbacks(hideCode);code.setText("");code.setVisibility(View.GONE);}
  void onFocusLost(){if(code.getVisibility()==View.VISIBLE)controls("Лампу підключено через USB.");else conceal();}
  void hideSecrets(){
    conceal();
    if(first!=null)first.setText("");
    if(second!=null)second.setText("");
  }
  private void dismissKeyboard(){
    android.view.inputmethod.InputMethodManager im=(android.view.inputmethod.InputMethodManager)host.getSystemService(Context.INPUT_METHOD_SERVICE);
    if(im!=null && panel.getWindowToken()!=null)im.hideSoftInputFromWindow(panel.getWindowToken(),0);
  }
  private void page(String message){
    if(first!=null)dismissKeyboard();
    hideSecrets();first=second=null;
    status.setText(message);buttons.removeAllViews();buttons.setVisibility(View.VISIBLE);
    panel.post(()->{if(!closed)panel.requestRectangleOnScreen(new android.graphics.Rect(0,0,panel.getWidth(),panel.getHeight()),false);});
  }
  private void action(String text,boolean primary,Runnable run){
    host.gap(buttons,8);
    buttons.addView(host.button(text,primary?host.ACC:host.SOFT,primary?host.ON_ACC:host.INK,
      v->{if(!closed&&!busy&&v.isShown())run.run();}));
  }
  private void start(String message){
    page(message);action("Підключити через USB",true,()->execute("BR-OWNER?",false));
  }
  private void controls(String message){
    page(message);
    action("Показати PIN",false,()->execute("BR-PIN?",false));
    action("Змінити PIN",false,this::edit);
  }
  private EditText input(String label){
    EditText v=new EditText(host);v.setHint(label);v.setTextColor(host.INK);v.setHintTextColor(host.MUTED);
    v.setSaveEnabled(false);v.setSingleLine(true);v.setMinHeight(host.dp(50));
    v.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    if(Build.VERSION.SDK_INT>=26)v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
    v.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(6)});
    v.setBackground(host.shape(UiPalette.BG,14,UiPalette.LINE));
    v.setPadding(host.dp(14),host.dp(10),host.dp(14),host.dp(10));
    v.setTypeface(UiType.medium());v.setTextSize(16);
    v.setImeOptions(android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING|
      (first==null?android.view.inputmethod.EditorInfo.IME_ACTION_NEXT:android.view.inputmethod.EditorInfo.IME_ACTION_DONE));
    host.gap(buttons,8);buttons.addView(v);return v;
  }
  private void edit(){
    page("Введіть 6 цифр. Новий PIN почне діяти після перезапуску. Телефони й пульти потрібно буде підключити знову.");
    first=input("Новий PIN");second=input("Повторіть PIN");
    action("Зберегти PIN",true,()->{
      String pin=first.getText().toString();
      if(!pin.matches("[1-9][0-9]{5}")||pin.equals("123456")||Integer.parseInt(pin)%111111==0){
        status.setText("Потрібно 6 цифр без нуля на початку. Не використовуйте однакові цифри або 123456.");return;
      }
      if(!pin.contentEquals(second.getText())){status.setText("Коди не збігаються.");return;}
      dismissKeyboard();hideSecrets();execute("BR-PIN "+pin,false);
    });
    action("Скасувати",false,()->controls("PIN не змінено."));
  }
  private void restart(String message){
    page(message);action("Перезапустити лампу",true,()->execute("BR-REBOOT",false));
  }
  void display(String reply){
    if(closed)return;
    busy=false;
    if(reply.matches("BR-PIN [0-9]{6}")){
      boolean visible=reveal&&host.foreground&&host.hasWindowFocus();
      controls("Лампу підключено через USB.");
      if(visible){
        code.setText(reply.substring(7));code.setVisibility(View.VISIBLE);
        buttons.removeAllViews();action("Приховати PIN",false,()->controls("Лампу підключено через USB."));
        code.removeCallbacks(hideCode);code.postDelayed(hideCode,15000);
      }
      return;
    }
    switch(reply){
      case "READY":controls("Лампу підключено через USB.");break;
      case "MANY":start("Залиште підключеною лише одну лампу.");break;
      case "DENIED":start("Немає дозволу Android на доступ до USB.");break;
      case "DETACHED":start("Лампу не знайдено. Перевірте кабель і підключення.");break;
      case "BR-PIN ERROR":controls("Не вдалося записати PIN. Перевірте, чи новий PIN відрізняється від поточного.");break;
      case "BR-PIN REBOOT":restart("PIN очікує перезапуску. Завершіть питання перед перезапуском.");break;
      case "BR-REBOOT BUSY":restart("Триває питання. Завершіть його й повторіть.");break;
      case "BR-REBOOT NONE":controls("Немає змін для застосування.");break;
      case "BR-REBOOT OK":start("Дочекайтеся перезапуску. Забудьте лампу в Bluetooth і підключіться з новим PIN.");break;
      default:start("Лампа не підтвердила дію. Перевірте USB і підключіться ще раз.");
    }
  }
  private final Runnable hideCode=()->{if(!closed)controls("Лампу підключено через USB.");};
  private void execute(String cmd,boolean grantReply){
    if(closed || (busy && !grantReply)) return;
    busy=true;conceal();reveal=cmd.equals("BR-PIN?");
    status.setText("Очікуємо відповідь лампи…");
    buttons.setVisibility(View.GONE);
    final int generation=++epoch;
    awaitingGrant=false;
    try{
      if(!canUseUsb(!grantReply&&cmd.equals("BR-OWNER?")))return;
    }catch(SecurityException denied){
      awaitingGrant=false;selected=null;display("DENIED");return;
    }catch(IllegalArgumentException detached){
      // Unplugged between enumeration and the system permission request.
      awaitingGrant=false;selected=null;display("DETACHED");return;
    }
    final UsbDevice d=selected;
    io.execute(()->{
      String answer;
      try{answer=exchange(d,cmd,generation);}catch(Exception e){answer="ERROR";}
      final String result=answer;
      host.runOnUiThread(()->{if(epoch==generation)display(result);});
    });
  }
  private boolean canUseUsb(boolean probe){
    if(probe){
      selected=null;
      if(usb!=null)for(UsbDevice d:usb.getDeviceList().values()){
        if(d.getVendorId()!=0x303a || d.getProductId()!=0x1001) continue;
        if(selected!=null){selected=null;display("MANY");return false;}
        selected=d;
      }
    }
    final UsbDevice d=selected;
    if(d==null){display("DETACHED");return false;}
    if(!usb.hasPermission(d)){
      if(!probe){selected=null;display("DENIED");return false;}
      awaitingGrant=true;
      usb.requestPermission(d,PendingIntent.getBroadcast(host,0,new Intent(grant).setPackage(host.getPackageName()),
          PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE));
      return false;
    }
    return true;
  }
  private String exchange(UsbDevice d,String cmd,int generation)throws IOException{
    UsbInterface data=null,control=null;
    UsbEndpoint in=null,out=null;
    for(int i=0;i<d.getInterfaceCount();i++){
      UsbInterface f=d.getInterface(i);
      if(f.getInterfaceClass()==UsbConstants.USB_CLASS_COMM)control=f;
      if(f.getInterfaceClass()==UsbConstants.USB_CLASS_CDC_DATA)data=f;
    }
    if(data==null||control==null)return "ERROR";
    for(int j=0;j<data.getEndpointCount();j++){
      UsbEndpoint e=data.getEndpoint(j);
      if(e.getType()!=UsbConstants.USB_ENDPOINT_XFER_BULK)continue;
      if(e.getDirection()==UsbConstants.USB_DIR_IN)in=e;else out=e;
    }
    if(in==null||out==null)return "ERROR";
    UsbDeviceConnection c=usb.openDevice(d);
    if(c==null)return "ERROR";
    try{
      if(!c.claimInterface(control,true)||!c.claimInterface(data,true))return "ERROR";
      c.controlTransfer(0x21,0x22,1,control.getId(),null,0,500);
      byte[] buf=new byte[512];
      for(int n=0;n<12 && c.bulkTransfer(in,buf,buf.length,30)>0;n++){}
      if(!ask(c,in,out,"BR-OWNER?",generation).equals("BR-OWNER LAMP-1"))return "ERROR";
      return cmd.equals("BR-OWNER?")?"READY":ask(c,in,out,cmd,generation);
    }finally{c.close();}
  }
  private String ask(UsbDeviceConnection c,UsbEndpoint in,UsbEndpoint out,String cmd,int generation)throws IOException{
    byte[] bytes=("\n"+cmd+"\n").getBytes(StandardCharsets.US_ASCII);
    if(epoch!=generation||c.bulkTransfer(out,bytes,bytes.length,900)!=bytes.length)throw new IOException();
    byte[] buf=new byte[512];
    StringBuilder row=new StringBuilder();
    long until=SystemClock.elapsedRealtime()+4500;
    while(epoch==generation && SystemClock.elapsedRealtime()<until){
      int n=c.bulkTransfer(in,buf,buf.length,250);
      for(int j=0;j<n;j++){
        if(buf[j]==10){
          String s=row.toString();row.setLength(0);
          if(cmd.equals("BR-OWNER?")?s.equals("BR-OWNER LAMP-1"):
             cmd.equals("BR-REBOOT")?s.matches("BR-REBOOT (OK|BUSY|NONE)"):s.matches("BR-PIN ([0-9]{6}|ERROR|REBOOT)"))return s;
        }else if(buf[j]!=13 && row.length()<90)row.append((char)buf[j]);
      }
    }
    throw new IOException();
  }
}
