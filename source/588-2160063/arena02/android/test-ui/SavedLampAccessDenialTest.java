package com.quizbuzzer.kolyademo;
import android.bluetooth.*;
import android.content.Context;
import android.os.Looper;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** A previous in-game lamp changes its PIN. A real result is injected at the Android callback boundary. */
@RunWith(RobolectricTestRunner.class) @Config(sdk={35,37},manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY)
@SQLiteMode(SQLiteMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF)
public class SavedLampAccessDenialTest {
  private static final String LAMP="A0:B1:C2:D3:E4:F5";
  private static final UUID ACCESS=UUID.fromString("91510024-19aa-4410-b503-74da6065c010");
  SessionRepository.Lease lease;
  MiniBle transport;
  BluetoothGatt gatt;
  Context context;
  @Before public void readyPreviouslyRememberedLamp(){
    context=RuntimeEnvironment.getApplication();
    Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
        "android.permission.BLUETOOTH_SCAN","android.permission.BLUETOOTH_CONNECT");
    BluetoothAdapter adapter=BluetoothAdapter.getDefaultAdapter();
    Shadows.shadowOf(adapter).setEnabled(true);
    lease=SessionRepository.acquire(context,new MiniBle.Listener(){
      public void status(String text){} public void snapshot(int[] data){} public void settings(byte[] data){}
      public void devices(List<BluetoothDevice> devices){} public void hardware(int team,boolean down,int token,int action){}
    });
    transport=lease.transport;
    BluetoothDevice lamp=adapter.getRemoteDevice(LAMP);
    gatt=lamp.connectGatt(context,false,new BluetoothGattCallback(){});
    assertNotNull(gatt);
    transport.gatt=gatt;transport.retryDevice=lamp;transport.ready=transport.physicalConnected=transport.hadReadySession=true;
    lease.repository.rememberConnected(lease);
    lease.repository.setRecoveryPermitted(lease,true);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
    assertEquals(LAMP,SessionRepository.savedController(context));
  }
  @After public void cleanup(){if(lease!=null)lease.repository.release(lease,false);}
  private void completeAccess(int code,byte[] data){
    transport.ready=false;transport.accessPending=true;transport.readGate.begin(ACCESS);
    BluetoothGattCharacteristic access=new BluetoothGattCharacteristic(ACCESS,
        BluetoothGattCharacteristic.PROPERTY_READ,BluetoothGattCharacteristic.PERMISSION_READ);
    transport.callbacks.onCharacteristicRead(gatt,access,data,code);
    Shadows.shadowOf(Looper.getMainLooper()).idle();
  }
  @Test public void explicitDenialDoesNotRestartPairingWithoutTheHost(){
    completeAccess(5,null); // ATT Insufficient Authentication, on the protected access read.
    assertFalse(transport.active());
    assertTrue(transport.label(),transport.label().contains("PIN"));
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(12,TimeUnit.SECONDS);
    assertFalse("background recovery clock started a saved-lamp search after an explicit access denial: "+transport.label(),transport.active());
    assertEquals(LAMP,SessionRepository.savedController(context));
    assertTrue("host can retry after fixing the PIN",lease.repository.retrySaved(lease,LAMP));
    assertTrue(transport.active());
  }
  @Test public void authorizationRefusalSurvivesActivityReattachment(){
    completeAccess(8,null); // ATT Insufficient Authorization (read callback, not an HCI event).
    lease.repository.release(lease,false);
    lease=SessionRepository.acquire(context,new MiniBle.Listener(){
      public void status(String s){} public void snapshot(int[] n){} public void settings(byte[] n){}
      public void devices(List<BluetoothDevice> d){} public void hardware(int t,boolean down,int token,int action){}
    });
    transport=lease.transport;
    assertFalse("startup is not an explicit retry",lease.repository.reconnectSaved(lease,LAMP));
    lease.repository.setRecoveryPermitted(lease,true);
    Shadows.shadowOf(Looper.getMainLooper()).idleFor(35,TimeUnit.SECONDS);
    assertFalse(transport.active());
    assertTrue(lease.repository.retrySaved(lease,LAMP));
  }
  @Test public void refusalDoesNotBlockAnotherSavedController(){
    completeAccess(5,null);
    String other="A0:B1:C2:D3:E4:F6";
    context.getSharedPreferences("demo",0).edit().putString("controllerAddress",other).commit();
    assertTrue(lease.repository.reconnectSaved(lease,other));
    assertTrue(transport.active());
  }
  @Test public void retryWithRadioOffDoesNotClearTheRefusal(){
    completeAccess(5,null);
    BluetoothAdapter adapter=BluetoothAdapter.getDefaultAdapter();
    Shadows.shadowOf(adapter).setEnabled(false);
    assertFalse(lease.repository.retrySaved(lease,LAMP));
    Shadows.shadowOf(adapter).setEnabled(true);
    assertFalse(lease.repository.reconnectSaved(lease,LAMP));
    assertTrue(lease.repository.connect(lease,adapter.getRemoteDevice(LAMP)));
    assertTrue(transport.active());
  }
  @Test public void lossOfTransportIsNotAnAccessDenial(){
    completeAccess(147,null);
    assertTrue("a native GATT error can still recover",transport.active());
  }
}
