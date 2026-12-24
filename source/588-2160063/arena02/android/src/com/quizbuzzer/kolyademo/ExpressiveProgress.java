package com.quizbuzzer.kolyademo;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Wavy progress line. Without a value the wave travels along the track; with a value it fills it.
 * Moves only while it can be seen; reduced motion gets a still, straight line. */
final class ExpressiveProgress extends View {
  private static final int LOOP_MS = 1700;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final float d;
  boolean scheduled, active;
  float phase;
  ValueAnimator animator;
  private int percent = -1;
  private float shown;

  ExpressiveProgress(Context c, String label) {
    super(c);
    d = getResources().getDisplayMetrics().density;
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeJoin(Paint.Join.ROUND);
    setContentDescription(label);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
  }

  void busy(boolean value) {
    active = value;
    int visibility = value ? VISIBLE : GONE;
    if (getVisibility() != visibility) setVisibility(visibility);
    sync();
  }

  /** Known part of the work, 0..100. */
  void percent(int value) {
    value = Math.max(0, Math.min(100, value));
    if (percent < 0) shown = value / 100f;
    percent = value;
    if (!active) busy(true); else invalidate();
  }

  boolean animateNow() {
    return active && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown() && Motion.enabled(getContext());
  }

  void sync() {
    if (!animateNow()) { stop(); invalidate(); return; }
    if (animator != null) return;
    animator = ValueAnimator.ofFloat(0, 1);
    animator.setDuration(LOOP_MS);
    animator.setRepeatCount(ValueAnimator.INFINITE);
    animator.setInterpolator(new android.view.animation.LinearInterpolator());
    animator.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
    scheduled = true;
    animator.start();
  }

  void stop() {
    if (animator != null) { animator.cancel(); animator = null; }
    scheduled = false;
    phase = 0;
  }

  @Override protected void onDraw(Canvas c) {
    super.onDraw(c);
    float stroke = 4 * d, cap = stroke / 2, y = getHeight() / 2f;
    float left = cap, right = getWidth() - cap, width = right - left;
    if (width <= 0) return;
    float amp = scheduled ? Math.max(0, Math.min(3 * d, (getHeight() - stroke) / 2f)) : 0;
    paint.setStrokeWidth(stroke);
    float from, to;
    if (percent >= 0) {
      float goal = percent / 100f;
      shown = scheduled ? shown + (goal - shown) * .14f : goal;
      from = left; to = left + width * shown;
      // A finished line is calm.
      amp *= Math.min(1, (1 - shown) * 12) * Math.min(1, shown * 12);
    } else if (scheduled) {
      // The head leaves first and the tail follows it out of the track.
      from = left + width * tail(phase); to = left + width * head(phase);
    } else { from = left + width * .3f; to = left + width * .7f; }
    float space = to - from > d / 2 ? 8 * d : -cap;
    if (space > 0) track(c, left, from - space, y); else to = left - space;
    track(c, to + space, right, y);
    if (percent >= 0 && shown < .97f) {
      paint.setStyle(Paint.Style.FILL); paint.setColor(UiPalette.IRIS);
      c.drawCircle(right, y, cap, paint);
      paint.setStyle(Paint.Style.STROKE);
    }
    if (to - from > d / 2) {
      paint.setColor(UiPalette.IRIS);
      wave(c, path, paint, from, to, y, amp, 28 * d, phase * 3, d);
    }
  }

  private void track(Canvas c, float a, float b, float y) {
    if (b <= a) return;
    paint.setColor(UiPalette.TRACK);
    c.drawLine(a, y, b, y, paint);
  }

  /** The crests travel to the right; a zero height gives a plain line. */
  static void wave(Canvas c, Path path, Paint paint, float from, float to, float y, float amp, float length, float turns, float d) {
    if (amp < .1f) { c.drawLine(from, y, to, y, paint); return; }
    path.rewind();
    float step = 2 * d;
    for (float x = from; ; x += step) {
      if (x > to) x = to;
      float at = y + amp * (float) Math.sin((x / length - turns) * 2 * Math.PI);
      if (x == from) path.moveTo(x, at); else path.lineTo(x, at);
      if (x >= to) break;
    }
    c.drawPath(path, paint);
  }

  private static float ease(float t) { t = Math.max(0, Math.min(1, t)); return t * t * (3 - 2 * t); }
  private static float head(float t) { return ease(t / .72f); }
  private static float tail(float t) { return ease((t - .28f) / .72f); }

  @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); sync(); }
  @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); sync(); }
  @Override protected void onVisibilityChanged(View changed, int v) { super.onVisibilityChanged(changed, v); sync(); }
  @Override protected void onDetachedFromWindow() { stop(); super.onDetachedFromWindow(); }
}
