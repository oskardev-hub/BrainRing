package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * Joins the lamp's own Wi‑Fi network for this app only (Android 10+), so the
 * phone keeps its mobile internet and other apps are not affected. Android asks
 * the user once to confirm the network; after that it reconnects silently.
 *
 * {@link LanRoute} binds sockets to 192.168.4.1 to the joined network.
 */
final class LampWifiJoin {
  interface Result { void done(boolean joined, String problem); }

  private static Network network;
  private static String joinedSsid = "";
  private static ConnectivityManager.NetworkCallback callback;

  static boolean supported() { return Build.VERSION.SDK_INT >= 29; }

  static boolean joined(String ssid) { return network != null && joinedSsid.equals(ssid); }

  /** The joined lamp network, or null. */
  static Network network() { return network; }

  /** Requests the lamp network; the result arrives on the main thread exactly once. */
  static void join(Context context, String ssid, String password, Result result) {
    Handler main = new Handler(Looper.getMainLooper());
    if (!supported()) { main.post(() -> result.done(false, "old_android")); return; }
    if (joined(ssid)) { main.post(() -> result.done(true, "")); return; }
    final ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    if (cm == null) { main.post(() -> result.done(false, "no_wifi")); return; }
    leave(context);
    final boolean[] answered = {false};
    android.net.wifi.WifiNetworkSpecifier spec = new android.net.wifi.WifiNetworkSpecifier.Builder()
        .setSsid(ssid).setWpa2Passphrase(password).build();
    NetworkRequest request = new NetworkRequest.Builder()
        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        .setNetworkSpecifier(spec).build();
    ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
      @Override public void onAvailable(Network n) {
        main.post(() -> {
          if (callback != this) return;
          network = n; joinedSsid = ssid;
          if (!answered[0]) { answered[0] = true; result.done(true, ""); }
        });
      }
      @Override public void onUnavailable() {
        main.post(() -> {
          if (callback == this) callback = null;
          if (!answered[0]) { answered[0] = true; result.done(false, "unavailable"); }
        });
      }
      @Override public void onLost(Network n) {
        main.post(() -> { if (callback == this && n.equals(network)) { network = null; joinedSsid = ""; } });
      }
    };
    callback = cb;
    try {
      cm.requestNetwork(request, cb, 30000);
    } catch (RuntimeException e) {
      callback = null;
      main.post(() -> result.done(false, "refused"));
    }
  }

  /** The person gave up waiting: drop the pending request (and a network that arrived meanwhile). */
  static void cancel(Context context) { leave(context); }

  static void leave(Context context) {
    ConnectivityManager.NetworkCallback cb = callback;
    callback = null; network = null; joinedSsid = "";
    if (cb == null) return;
    ConnectivityManager cm = (ConnectivityManager) context.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
    try { if (cm != null) cm.unregisterNetworkCallback(cb); } catch (RuntimeException ignored) {}
  }

  private LampWifiJoin() {}
}
