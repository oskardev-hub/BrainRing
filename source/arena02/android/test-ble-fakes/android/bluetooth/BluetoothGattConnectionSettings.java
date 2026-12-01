package android.bluetooth;
public class BluetoothGattConnectionSettings {
 public boolean auto,mtu,opportunistic;public int transport;
 public static class Builder {BluetoothGattConnectionSettings s=new BluetoothGattConnectionSettings();public Builder setAutoConnectEnabled(boolean v){s.auto=v;return this;}public Builder setAutomaticMtuEnabled(boolean v){s.mtu=v;return this;}public Builder setOpportunisticEnabled(boolean v){s.opportunistic=v;return this;}public Builder setTransport(int v){s.transport=v;return this;}public BluetoothGattConnectionSettings build(){return s;}}
}
