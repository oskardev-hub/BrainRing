package com.quizbuzzer.kolyademo;

import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCharacteristic;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowBluetoothGatt;

/**
 * A submitted read remains pending until the test delivers the remote reply.
 * Robolectric's readIncomingCharacteristic helper is not a readCharacteristic
 * implementation; the unbound Android binder otherwise rejects every read.
 */
@Implements(BluetoothGatt.class)
public class ReadableGattShadow extends ShadowBluetoothGatt {
  @Implementation
  protected boolean readCharacteristic(BluetoothGattCharacteristic characteristic) {
    return characteristic != null && characteristic.getService() != null
        && (characteristic.getProperties() & BluetoothGattCharacteristic.PROPERTY_READ) != 0;
  }
}
