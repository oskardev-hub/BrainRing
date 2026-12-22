package com.quizbuzzer.kolyademo;

import android.bluetooth.*;
import android.content.Context;
import java.util.List;
import org.json.JSONArray;

/** Restart cause reported by the lamp: parsing, words for the host, one-time notice. */
public final class LampBootTest {
  static final class Phone extends Context implements MiniBle.Listener {
    final BluetoothManager manager = new BluetoothManager();
    final MiniBle ble = new MiniBle(this, this);
    public Object getSystemService(String name) { return manager; }
    public void status(String text) {}
    public void snapshot(int[] board) {}
    public void settings(byte[] frame) {}
    public void devices(List<BluetoothDevice> found) {}
    public void hardware(int team, boolean down, int token, int action) {}
  }
  static void check(boolean ok, String why) { if (!ok) throw new AssertionError(why); }
  static LampBoot read(String json) throws Exception { return LampBoot.read(new JSONArray(json)); }
  public static void main(String[] args) throws Exception {
    check(LampBoot.read(null) == null && read("[]") == null && read("[9,1]") == null && read("[9,-1,0]") == null, "older or damaged report");
    check(read("[1,0,0]").advice() == null && read("[3,50,0]").advice() == null, "planned restart needs no words");
    LampBoot power = read("[9,16,2]");
    check(power.brownout() && power.advice().contains("живлення"), "power advice");
    check(power.trace().equals("LAMP BOOT reset=BROWNOUT(9) previousUptime=16s unplanned=2"), power.trace());
    for (int reason : new int[]{4, 5, 6, 7}) check(read("[" + reason + ",3,1]").crash(), "crash " + reason);

    MiniBle ble = new Phone().ble;
    ble.observeLampBoot(100, power);
    check(ble.connectedText().equals("Лампу підключено"), "first meeting is not a restart");
    ble.observeLampBoot(100, power);
    check(ble.connectedText().equals("Лампу підключено"), "same boot");
    ble.observeLampBoot(101, power);
    check(ble.connectedText().contains("живлення"), "restart explained");
    check(ble.connectedText().equals("Лампу підключено"), "explained once");
    ble.observeLampBoot(-1, null);
    ble.observeLampBoot(102, null);
    check(ble.connectedText().equals("Лампу підключено"), "older lamp without a report");
    check(ble.diagnostics().contains("restarted, previous id=100"), "history keeps the restart");
    System.out.println("PASS lamp restart cause");
  }
}
