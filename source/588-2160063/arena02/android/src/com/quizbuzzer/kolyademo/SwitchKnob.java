package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Switch thumb: small when off, full with a tick when on, a little larger under the finger. */
final class SwitchKnob extends Drawable {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path tick = new Path();
  private final float d;
  private final PressMotion press = new PressMotion(this), check = new PressMotion(this);
  private int alpha = 255;
  SwitchKnob(float d) { this.d = d; paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND); }
  @Override public int getIntrinsicWidth() { return Math.round(26 * d); }
  @Override public int getIntrinsicHeight() { return Math.round(32 * d); }
  @Override public void draw(Canvas c) {
    Rect b = getBounds();
    float on = check.value(), cx = b.exactCenterX(), cy = b.exactCenterY();
    float radius = (8 + 4 * on + (14 - (8 + 4 * on)) * press.value()) * d;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Motion.blend(UiPalette.MUTED, UiPalette.ON_ACC, on)); paint.setAlpha(alpha);
    c.drawCircle(cx, cy, radius, paint);
    if (on > .3f) {
      tick.rewind();
      tick.moveTo(cx - 4.4f * d, cy + .2f * d); tick.lineTo(cx - 1.3f * d, cy + 3.3f * d); tick.lineTo(cx + 4.6f * d, cy - 3.2f * d);
      paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * d);
      paint.setColor(UiPalette.ACC); paint.setAlpha(Math.round(alpha * (on - .3f) / .7f));
      c.drawPath(tick, paint);
    }
  }
  @Override public boolean isStateful() { return true; }
  @Override protected boolean onStateChange(int[] state) {
    boolean a = check.set(PressMotion.has(state, android.R.attr.state_checked));
    boolean b = press.set(PressMotion.has(state, android.R.attr.state_pressed) && PressMotion.has(state, android.R.attr.state_enabled));
    return a || b;
  }
  @Override public void jumpToCurrentState() { press.jump(); check.jump(); }
  @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
