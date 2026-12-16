package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;
import android.view.*;import android.graphics.*;import java.io.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class LayoutWifiPreview395Test extends DesignPreviewTest {
 @Test public void wifiNativeDialog()throws Exception{org.robolectric.android.controller.ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();a.mini.ready=true;a.wifiScreen.show();a.wifiScreen.setManual(true);View v=a.wifiScreen.dialog.getWindow().getDecorView();capture(v,"07-wifi395",344,740);assertTrue(a.wifiScreen.ssid.getWidth()>200);assertTrue(a.wifiScreen.enabled instanceof android.widget.Switch);a.wifiScreen.close();a.mini.ready=false;c.pause().stop().destroy();}
}
