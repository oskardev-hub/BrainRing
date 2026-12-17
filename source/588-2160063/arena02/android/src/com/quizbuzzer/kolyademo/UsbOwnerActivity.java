package com.quizbuzzer.kolyademo;

import android.app.*;
import android.content.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.WindowManager;
import android.webkit.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.*;
import org.json.JSONObject;

/** Local, packaged UI. The only native operations are probe, reveal and rotate. */
public final class UsbOwnerActivity extends Activity {
  private UsbManager usb;
  private WebView page;
  private final ExecutorService io=Executors.newSingleThreadExecutor();
  private volatile UsbDevice selected;
  private volatile int epoch;
  private boolean awaitingGrant;
  private String grant;
  private final BroadcastReceiver events=new BroadcastReceiver(){
    public void onReceive(Context c,Intent i){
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

  @Override protected void onCreate(Bundle state){
    super.onCreate(state);
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    usb=(UsbManager)getSystemService(USB_SERVICE);
    grant=getPackageName()+".OWNER_USB";
    IntentFilter filter=new IntentFilter(grant);
    filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);
    if(Build.VERSION.SDK_INT>=33) registerReceiver(events,filter,Context.RECEIVER_NOT_EXPORTED);
    else registerReceiver(events,filter);
    page=new WebView(this);
    page.getSettings().setJavaScriptEnabled(true);
    page.getSettings().setAllowFileAccess(false);
    page.getSettings().setAllowContentAccess(false);
    page.getSettings().setBlockNetworkLoads(true);
    page.setWebViewClient(new WebViewClient(){
      @Override public boolean shouldOverrideUrlLoading(WebView v,String url){return true;}
      @Override public boolean shouldOverrideUrlLoading(WebView v,WebResourceRequest r){return true;}
    });
    page.addJavascriptInterface(new Object(){
      @JavascriptInterface public void send(String cmd){
        if(cmd==null || !cmd.matches("BR-OWNER[?]|BR-PIN[?]|BR-PIN [1-9][0-9]{5}|BR-REBOOT"))return;
        runOnUiThread(()->{if(page!=null)execute(cmd,false);});
      }
    },"OwnerUSB");
    setContentView(page);
    page.loadUrl("file:///android_asset/owner.html");
  }
  @Override protected void onNewIntent(Intent i){
    super.onNewIntent(i);setIntent(i);epoch++;awaitingGrant=false;selected=null;page.reload();
  }
  @Override protected void onPause(){
    if(page!=null)page.evaluateJavascript("window.conceal && conceal()",null);
    super.onPause();
  }
  @Override protected void onDestroy(){
    epoch++;unregisterReceiver(events);io.shutdownNow();
    page.removeJavascriptInterface("OwnerUSB");page.destroy();page=null;super.onDestroy();
  }
  private void display(String result){
    if(page!=null)page.evaluateJavascript("window.usbReply && usbReply("+JSONObject.quote(result)+")",null);
  }
  private void execute(String cmd,boolean grantReply){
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
      runOnUiThread(()->{if(epoch==generation)display(result);});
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
      usb.requestPermission(d,PendingIntent.getBroadcast(this,0,new Intent(grant).setPackage(getPackageName()),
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
