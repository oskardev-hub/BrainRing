package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Switch track: an outlined tonal pill that fills with the brand colour together with the thumb. */
final class SwitchTrack extends Drawable {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float d;
  private final PressMotion check = new PressMotion(this);
  private boolean enabled = true, focused;
  private int alpha = 255;
  SwitchTrack(float d) { this.d = d; }
  @Override public int getIntrinsicWidth() { return Math.round(52 * d); }
  @Override public int getIntrinsicHeight() { return Math.round(32 * d); }
  @Override public void draw(Canvas c) {
    Rect b = getBounds();
    float on = check.value(), line = 2 * d, r = b.height() / 2f;
    int visible = enabled ? alpha : alpha / 2;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Motion.blend(UiPalette.ROW, UiPalette.ACC, on)); paint.setAlpha(visible);
    c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, paint);
    if (on < 1 || focused) {
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(line);
      paint.setColor(focused ? UiPalette.IRIS : Motion.blend(0xff7e7e90, UiPalette.ACC, on)); paint.setAlpha(visible);
      float in = line / 2;
      c.drawRoundRect(b.left + in, b.top + in, b.right - in, b.bottom - in, r - in, r - in, paint);
    }
  }
  @Override public boolean isStateful() { return true; }
  @Override protected boolean onStateChange(int[] state) {
    boolean e = PressMotion.has(state, android.R.attr.state_enabled), f = PressMotion.has(state, android.R.attr.state_focused);
    boolean changed = e != enabled || f != focused;
    enabled = e; focused = f;
    changed |= check.set(PressMotion.has(state, android.R.attr.state_checked));
    if (changed) invalidateSelf();
    return changed;
  }
  @Override public void jumpToCurrentState() { check.jump(); }
  @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
