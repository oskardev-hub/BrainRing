package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import android.app.AlertDialog;import java.io.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class DesignPreviewTest {
 void capture(View view,String name,int width,int height)throws Exception{view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);view.getViewTreeObserver().dispatchOnPreDraw();Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));File folder=new File(System.getProperty("preview.dir","/workspace/android-previews"),view.getResources().getConfiguration().screenWidthDp==320?"narrow":"standard");folder.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(folder,name+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();}
 void shotDialog(MainActivity a,Runnable open,String name,int width,int height)throws Exception{
  try{open.run();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();android.app.Dialog d=org.robolectric.shadows.ShadowDialog.getLatestDialog();
   if(d!=null&&d.isShowing()){capture(d.getWindow().getDecorView(),name,width-24,Math.min(height-60,700));d.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}}
  catch(RuntimeException e){System.out.println("preview "+name+" failed: "+e);}
 }
 @Test public void actualNativeAndroidScreens()throws Exception{
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();int width=a.getResources().getConfiguration().screenWidthDp;int height=width==320?640:800;if(width==320){android.content.res.Configuration config=new android.content.res.Configuration(a.getResources().getConfiguration());config.fontScale=1.8f;a.getResources().updateConfiguration(config,a.getResources().getDisplayMetrics());a.onConfigurationChanged(config);}capture((View)a.root.getParent(),"01-connect",width,height);
  a.mini.scanning=true;a.mini.status("Пошук лампи…");a.build();capture((View)a.root.getParent(),"01b-connecting-wave",width,height);a.mini.scanning=false;
  a.localMode=true;a.game.externalControl=false;a.game.sound=false;a.game.newGame();a.build();capture((View)a.root.getParent(),"02-game",width,height);
  a.game.open(a.now());a.tap(0);a.build();capture((View)a.root.getParent(),"02b-answer",width,height);
  a.localMode=false;a.remoteMode=true;a.mini.ready=true;a.game.externalControl=true;a.build();capture((View)a.root.getParent(),"02c-connected",width,height);a.mini.ready=false;a.localMode=true;
  a.game.newGame();a.game.externalControl=false;a.page=2;a.settingsSection=0;a.build();capture((View)a.root.getParent(),"03b-rules",width,height);a.localMode=false;a.page=1;a.build();capture((View)a.root.getParent(),"03-teams",width,height);a.page=2;a.settingsSection=1;a.build();capture((View)a.root.getParent(),"04-device",width,height);
  shotDialog(a,()->HelpScreen.show(a),"04b-help",width,height);
  a.page=3;a.build();capture((View)a.root.getParent(),"04c-journal",width,height);a.page=2;a.settingsSection=1;a.build();
  shotDialog(a,()->a.wifiScreen.show(),"07-wifi",width,height);
  shotDialog(a,()->a.arenaScreen.show(),"08-arena",width,height);
  shotDialog(a,()->a.soundUi.show(),"09-sound",width,height);
  shotDialog(a,()->SoftwareUpdateScreen.show(a),"10-updates",width,height);
  shotDialog(a,()->a.artNetScreen.show(),"12-artnet",width,height);
  a.page=0;a.localMode=true;a.build();if(a.gameActions!=null)shotDialog(a,()->a.gameActions.performClick(),"11-game-actions",width,height);a.localMode=false;a.page=2;a.build();a.mini.ready=true;a.wirelessScreen.show();byte[] p=new byte[20];p[0]=0x6b;p[1]=4;p[6]=0;p[7]=1;p[14]=(byte)(4020&255);p[15]=(byte)(4020>>8);p[18]=(byte)136;MiniPacket.checksum(p);a.wirelessScreen.receive(p);capture(a.wirelessScreen.dialog.getWindow().getDecorView(),"05-buttons",width-24,Math.min(height-60,650));
  p=new byte[20];p[0]=0x6d;p[1]=4;int[] vals={1,0,2,4,35,50,10,1,10,10,255,0,0};for(int i=0;i<13;i++)p[i+3]=(byte)vals[i];MiniPacket.checksum(p);a.wirelessScreen.openOptions(0);a.wirelessScreen.receive(p);capture(a.wirelessScreen.optionsDialog.getWindow().getDecorView(),"06-button-options",width-24,Math.min(height-60,650));
  a.mini.ready=false;c.pause().stop().destroy();
 }
 @Test public void connectedDialogs()throws Exception{
  ActivityController<MainActivity> c=Robolectric.buildActivity(MainActivity.class).setup();MainActivity a=c.get();
  int width=a.getResources().getConfiguration().screenWidthDp;int height=width==320?640:800;
  a.mini.ready=true;a.mini.physicalConnected=true;a.mini.audioAvailable=true;a.page=2;a.settingsSection=1;a.build();
  shotDialog(a,()->{a.wifiScreen.show();a.wifiScreen.receive(WifiScreenTest.status(3));},"s-wifi",width,height);
  shotDialog(a,()->{a.wifiScreen.show();a.wifiScreen.receive(WifiScreenTest.status(0));
    String[] n={"Home_5G","Kitchen","Guest"};int[] r={-48,-63,-80};boolean[] sec={true,true,false};
    for(int i=0;i<3;i++){byte[]p=new byte[20];byte[]nm=n[i].getBytes();p[0]=0x67;p[1]=4;p[2]=1;p[3]=(byte)i;p[4]=0;p[5]=(byte)nm.length;p[6]=(byte)(r[i]+128);p[7]=(byte)(sec[i]?1:0);System.arraycopy(nm,0,p,8,Math.min(11,nm.length));MiniPacket.checksum(p);a.wifiScreen.resultsLoading=true;a.wifiScreen.resultCount=3;a.wifiScreen.receive(p);}},"s-wifi-list",width,height);
  shotDialog(a,()->{a.wifiScreen.show();a.wifiScreen.receive(WifiScreenTest.status(0));a.wifiScreen.askPassword("Home_5G");},"s-wifi-password",width,height);
  shotDialog(a,()->{a.wifiScreen.show();a.wifiScreen.receive(WifiScreenTest.status(4));a.wifiScreen.chooseNetwork(new WifiScreen.Network("Kitchen",true,-60));a.wifiScreen.passwordDialog.dismiss();},"s-wifi-failed",width,height);
  a.mini.lampNetwork.known=true;a.mini.lampNetwork.configured=false;a.page=2;a.settingsSection=1;a.build();capture((View)a.root.getParent(),"s-devices-wifi",width,height);
  shotDialog(a,()->{a.soundUi.show();a.soundUi.settings(SoundUi532Test.status(true,60));},"s-sound",width,height);
  shotDialog(a,()->{a.artNetScreen.show();a.artNetScreen.receive(ArtNetScreenTest.global());a.artNetScreen.receive(ArtNetScreenTest.rgb());},"s-artnet",width,height);
  shotDialog(a,()->new EffectEditor(a,false).show(),"s-game-light",width,height);
  shotDialog(a,()->new EffectEditor(a,true).show(),"s-lamp-light",width,height);
  c.pause().stop().destroy();
 }
}
