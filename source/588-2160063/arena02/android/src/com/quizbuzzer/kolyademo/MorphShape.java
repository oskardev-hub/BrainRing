package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Expressive container: the corners move toward the pressed shape while a finger or key is down.
 * Radii larger than half of the height are drawn as a full pill. */
final class MorphShape extends Drawable {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final RectF box = new RectF();
  private final float[] rest, down, now = new float[8];
  private final int fill, pressedFill, border, focus;
  private final float stroke;
  private final PressMotion press = new PressMotion(this);
  private boolean focused, enabled = true;
  private int alpha = 255;

  /** Corner order: top left, top right, bottom right, bottom left. */
  MorphShape(int fill, int pressedFill, float[] rest, float pressed, int border, int focus, float stroke) {
    this.fill = fill; this.pressedFill = pressedFill; this.border = border; this.focus = focus; this.stroke = stroke;
    this.rest = rest; down = new float[]{pressed, pressed, pressed, pressed};
  }

  static float[] all(float r) { return new float[]{r, r, r, r}; }

  int color() { return fill; }

  /** Radius of a corner that fits these bounds, at the current moment of the press. */
  float corner(int index) {
    Rect b = getBounds();
    float most = Math.min(b.width(), b.height()) / 2f;
    float from = Math.min(rest[index], most), to = Math.min(down[index], most);
    return from + (to - from) * press.value();
  }

  @Override public void draw(Canvas c) {
    boolean ring = focused && focus != 0;
    float line = ring ? stroke * 2 : border != 0 ? stroke : 0;
    box.set(getBounds());
    box.inset(line / 2, line / 2);
    boolean same = true;
    for (int i = 0; i < 4; i++) {
      float r = Math.max(0, corner(i) - line / 2);
      now[i * 2] = now[i * 2 + 1] = r;
      if (r != now[0]) same = false;
    }
    if (!same) { path.rewind(); path.addRoundRect(box, now, Path.Direction.CW); }
    int color = Motion.blend(fill, pressedFill, press.value());
    if (Color.alpha(color) != 0) {
      paint.setStyle(Paint.Style.FILL);
      paint(c, color, same);
    }
    if (line > 0) {
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(line);
      paint(c, ring ? focus : border, same);
    }
  }

  private void paint(Canvas c, int color, boolean same) {
    paint.setColor(color);
    if (alpha != 255) paint.setAlpha(Color.alpha(color) * alpha / 255);
    if (same) c.drawRoundRect(box, now[0], now[0], paint);
    else c.drawPath(path, paint);
  }

  @Override public boolean isStateful() { return true; }
  @Override protected boolean onStateChange(int[] state) {
    enabled = PressMotion.has(state, android.R.attr.state_enabled);
    boolean f = enabled && PressMotion.has(state, android.R.attr.state_focused);
    boolean changed = f != focused;
    focused = f;
    changed |= press.set(enabled && PressMotion.has(state, android.R.attr.state_pressed));
    if (changed) invalidateSelf();
    return changed;
  }
  @Override public void jumpToCurrentState() { press.jump(); }
  @Override public void getOutline(Outline outline) {
    outline.setRoundRect(getBounds(), corner(0));
  }
  @Override public void setAlpha(int a) { if (alpha != a) { alpha = a; invalidateSelf(); } }
  @Override public int getAlpha() { return alpha; }
  @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
