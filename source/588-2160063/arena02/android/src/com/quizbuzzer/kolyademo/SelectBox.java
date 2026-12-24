package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Tonal field of a drop-down choice with its arrow. */
final class SelectBox extends Drawable {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path arrow = new Path();
  private final float d;
  private final PressMotion press = new PressMotion(this), flip = new PressMotion(this);
  private boolean focused;
  private int alpha = 255;
  SelectBox(float d) { this.d = d; paint.setStrokeCap(Paint.Cap.ROUND); paint.setStrokeJoin(Paint.Join.ROUND); }
  /** Turns the arrow over while the part below is open. */
  void open(boolean value) { flip.set(value); }
  @Override public void draw(Canvas c) {
    Rect b = getBounds();
    float r = (16 - 6 * press.value()) * d;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(Motion.blend(0xff383846, 0xff464657, press.value())); paint.setAlpha(alpha);
    c.drawRoundRect(b.left, b.top, b.right, b.bottom, r, r, paint);
    paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(2 * d);
    if (focused) {
      paint.setColor(UiPalette.IRIS); paint.setAlpha(alpha);
      c.drawRoundRect(b.left + d, b.top + d, b.right - d, b.bottom - d, r, r, paint);
    }
    float x = b.right - 22 * d, y = b.exactCenterY();
    float turn = (1 - 2 * flip.value()) * 2.5f * d;
    arrow.rewind(); arrow.moveTo(x - 5 * d, y - turn); arrow.lineTo(x, y + turn); arrow.lineTo(x + 5 * d, y - turn);
    paint.setColor(UiPalette.MUTED); paint.setAlpha(alpha);
    c.drawPath(arrow, paint);
  }
  @Override public boolean getPadding(Rect out) { out.set(0, 0, Math.round(40 * d), 0); return true; }
  @Override public boolean isStateful() { return true; }
  @Override protected boolean onStateChange(int[] state) {
    boolean f = PressMotion.has(state, android.R.attr.state_focused), changed = f != focused;
    focused = f;
    changed |= press.set(PressMotion.has(state, android.R.attr.state_pressed));
    if (changed) invalidateSelf();
    return changed;
  }
  @Override public void jumpToCurrentState() { press.jump(); flip.jump(); }
  @Override public void setAlpha(int a) { alpha = a; invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
