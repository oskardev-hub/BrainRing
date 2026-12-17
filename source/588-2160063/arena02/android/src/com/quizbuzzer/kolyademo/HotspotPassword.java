package com.quizbuzzer.kolyademo;

import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** The projector guide and manual Wi-Fi join share the same short-lived reveal.
 * Never populate a hidden TextView or transfer an old lamp's password to a new one. */
final class HotspotPassword extends LinearLayout {
  private final MainActivity host;
  private final TextView value, toggle;
  private final String expectedSsid;
  private final Runnable timeout = this::hide;
  private int generation = -1;
  private long observedAt;

  HotspotPassword(MainActivity host, String expectedSsid) {
    super(host);
    this.host = host;
    this.expectedSsid = expectedSsid;
    setOrientation(VERTICAL);
    value = host.text("", 16, host.INK);
    value.setSaveEnabled(false);
    value.setVisibility(GONE);
    addView(value);
    toggle = host.textAction("Показати пароль", v -> toggle());
    addView(toggle);
    refresh();
  }

  private boolean available() {
    if (host.mini == null || !host.mini.connected()) return false;
    LampHotspot spot = host.mini.hotspot;
    return spot.joinable() && (expectedSsid == null || expectedSsid.equals(spot.ssid));
  }

  void refresh() {
    boolean available = available();
    if (!available || !host.foreground || generation != host.mini.connectionGeneration ||
        observedAt != host.mini.hotspot.observedAt) hide();
    setVisibility(available ? VISIBLE : GONE);
  }

  private void toggle() {
    if (value.getVisibility() == VISIBLE || !isShown() || host.destroyed ||
        !host.foreground || !host.ownsSession() || !available()) {
      hide();
      return;
    }
    generation = host.mini.connectionGeneration;
    observedAt = host.mini.hotspot.observedAt;
    host.put(value, "Пароль: " + host.mini.hotspot.password);
    value.setVisibility(VISIBLE);
    host.put(toggle, "Сховати пароль");
    host.handler.postDelayed(timeout, 30_000);
  }

  void hide() {
    if (generation < 0) return;
    host.handler.removeCallbacks(timeout);
    generation = -1;
    observedAt = 0;
    host.put(value, "");
    value.setVisibility(GONE);
    host.put(toggle, "Показати пароль");
  }

  @Override protected void onDetachedFromWindow() {
    hide();
    super.onDetachedFromWindow();
  }
}
