package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.widget.SeekBar;

/** Expressive slider: a thick track that opens a gap around an upright handle. */
final class SliderLook {
  private SliderLook() {}

  static void apply(SeekBar bar) {
    if (bar.getProgressDrawable() instanceof Track) return;
    float d = bar.getResources().getDisplayMetrics().density;
    int level = bar.getProgressDrawable() == null ? 0 : bar.getProgressDrawable().getLevel();
    Track track = new Track(d);
    track.setLevel(level);
    bar.setProgressTintList(null);
    bar.setThumbTintList(null);
    bar.setProgressDrawable(track);
    Handle handle = new Handle(d);
    bar.setThumb(handle);
    bar.setThumbOffset(handle.getIntrinsicWidth() / 2);
    bar.setSplitTrack(false);
    bar.setBackground(null);
    int side = Math.round(10 * d);
    bar.setPadding(side, bar.getPaddingTop(), side, bar.getPaddingBottom());
    // The framework places the fill only when the value changes; repeat the current one.
    int value = bar.getProgress();
    if (bar.getMax() > 0) track.setLevel(Math.round(10000f * value / bar.getMax()));
  }

  static final class Track extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF box = new RectF();
    private final float d;
    private final float[] corners = new float[8];
    private int alpha = 255;
    Track(float d) { this.d = d; }
    @Override public int getIntrinsicHeight() { return Math.round(16 * d); }
    @Override public void draw(Canvas c) {
      Rect b = getBounds();
      float half = Math.min(8 * d, b.height() / 2f), y = b.exactCenterY(), gap = 8 * d;
      float x = b.left + b.width() * getLevel() / 10000f;
      part(c, b.left, x - gap, y, half, true, UiPalette.ACC);
      part(c, x + gap, b.right, y, half, false, UiPalette.TRACK);
      if (x + gap < b.right - half - 3 * d) {
        color(UiPalette.ACC);
        c.drawCircle(b.right - half, y, 2 * d, paint);
      }
    }
    private void part(Canvas c, float from, float to, float y, float half, boolean start, int color) {
      if (to - from < 1) return;
      float outer = Math.min(half, (to - from) / 2), inner = Math.min(2 * d, outer);
      float left = start ? outer : inner, right = start ? inner : outer;
      corners[0] = corners[1] = corners[6] = corners[7] = left;
      corners[2] = corners[3] = corners[4] = corners[5] = right;
      box.set(from, y - half, to, y + half);
      path.rewind(); path.addRoundRect(box, corners, Path.Direction.CW);
      color(color);
      c.drawPath(path, paint);
    }
    private void color(int value) { paint.setColor(value); paint.setAlpha(alpha); }
    @Override protected boolean onLevelChange(int level) { invalidateSelf(); return true; }
    @Override public void setAlpha(int a) { if (a != alpha) { alpha = a; invalidateSelf(); } }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }

  static final class Handle extends Drawable {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private final PressMotion press = new PressMotion(this);
    private boolean focused;
    Handle(float d) { this.d = d; paint.setColor(UiPalette.ACC); }
    @Override public int getIntrinsicWidth() { return Math.round(20 * d); }
    @Override public int getIntrinsicHeight() { return Math.round(40 * d); }
    @Override public void draw(Canvas c) {
      Rect b = getBounds();
      float half = (2 - press.value() * .75f + (focused ? 1 : 0)) * d;
      c.drawRoundRect(b.exactCenterX() - half, b.top + 2 * d, b.exactCenterX() + half, b.bottom - 2 * d, half, half, paint);
    }
    @Override public boolean isStateful() { return true; }
    @Override protected boolean onStateChange(int[] state) {
      boolean f = PressMotion.has(state, android.R.attr.state_focused), changed = f != focused;
      focused = f;
      changed |= press.set(PressMotion.has(state, android.R.attr.state_pressed));
      if (changed) invalidateSelf();
      return changed;
    }
    @Override public void jumpToCurrentState() { press.jump(); }
    @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
  }
}
