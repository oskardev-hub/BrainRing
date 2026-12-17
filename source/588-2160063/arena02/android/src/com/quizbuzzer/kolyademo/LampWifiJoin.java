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
 * App-only Wi-Fi request held by an open lamp console (Android 10+).
 * Android controls consent; it does not change the route for other apps.
 * One console owns the route at a time. Only LanRoute reads the route off-main.
 */
final class LampWifiJoin extends ConnectivityManager.NetworkCallback {
  interface Result { void done(boolean joined, String problem); }

  private static LampWifiJoin active;
  private static volatile Network network;
  private final Handler main = new Handler(Looper.getMainLooper());
  private final ConnectivityManager manager;
  private Result completion;
  private boolean registered;

  static boolean supported() { return Build.VERSION.SDK_INT >= 29; }
  static Network network() { return network; }

  private LampWifiJoin(Context context, Result result) {
    manager = (ConnectivityManager) context.getApplicationContext()
        .getSystemService(Context.CONNECTIVITY_SERVICE);
    completion = result;
  }

  /** Called on the main thread. The result is asynchronous unless cancelled. */
  static LampWifiJoin join(Context context, String ssid, String password, Result result) {
    if (active != null) active.release();
    LampWifiJoin request = new LampWifiJoin(context, result);
    active = request;
    request.start(ssid, password);
    return request;
  }

  private void start(String ssid, String password) {
    if (!supported() || manager == null) {
      main.post(() -> failed(!supported() ? "old_android" : "no_wifi"));
      return;
    }
    try {
      android.net.wifi.WifiNetworkSpecifier spec = new android.net.wifi.WifiNetworkSpecifier.Builder()
          .setSsid(ssid).setWpa2Passphrase(password).build();
      NetworkRequest request = new NetworkRequest.Builder()
          .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
          .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
          .setNetworkSpecifier(spec).build();
      manager.requestNetwork(request, this, 30000);
      registered = true;
    } catch (RuntimeException denied) {
      // Bad configuration, revocation, or no more available system requests:
      // show the existing manual path without retaining the rejected request.
      main.post(() -> failed("refused"));
    }
  }

  @Override public void onAvailable(Network connected) {
    main.post(() -> {
      if (active != this) return;
      network = connected;
      Result notify = completion;
      completion = null; // Do not keep a waiting dialog or its Activity alive.
      if (notify != null) notify.done(true, "");
    });
  }

  @Override public void onLost(Network lost) {
    main.post(() -> {
      if (active == this && lost.equals(network)) network = null;
    });
  }

  @Override public void onUnavailable() {
    main.post(() -> failed("unavailable"));
  }

  private void failed(String reason) {
    if (active != this) return;
    Result notify = completion;
    release();
    if (notify != null) notify.done(false, reason);
  }

  /** Closing a previous screen must never tear down its successor's network. */
  void release() {
    if (active != this) return;
    active = null;
    network = null;
    completion = null;
    if (!registered) return;
    registered = false;
    try {
      manager.unregisterNetworkCallback(this);
    } catch (IllegalArgumentException | SecurityException alreadyReleased) {
      // The platform can release the request before sending onUnavailable.
    }
  }
}
