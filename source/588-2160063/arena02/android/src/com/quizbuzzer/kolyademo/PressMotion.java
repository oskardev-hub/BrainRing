package com.quizbuzzer.kolyademo;

import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;

/** One 0..1 value that follows a pressed, selected or checked state. Drawing only: the touch target
 * never moves, and a repeated or cancelled touch continues from the visible position. */
final class PressMotion {
  static final int IN_MS = 110, OUT_MS = 300;
  private final Runnable redraw;
  private ValueAnimator animator;
  private float value;
  private boolean on, seen;

  PressMotion(Drawable owner) { this(owner::invalidateSelf); }
  PressMotion(Runnable redraw) { this.redraw = redraw; }

  /** Asked for by drawing: from then on a change is a movement, before that it is the initial look. */
  float value() { seen = true; return value; }
  boolean target() { return on; }
  boolean running() { return animator != null; }

  boolean set(boolean next) {
    if (on == next) return false;
    on = next;
    stop();
    float end = on ? 1 : 0;
    if (!seen || android.os.Build.VERSION.SDK_INT >= 26 && !ValueAnimator.areAnimatorsEnabled()) {
      value = end; redraw.run(); return true;
    }
    ValueAnimator next1 = ValueAnimator.ofFloat(value, end);
    next1.setDuration(on ? IN_MS : OUT_MS);
    next1.setInterpolator(Motion.EASE);
    next1.addUpdateListener(a -> {
      if (animator != a) return;
      value = (Float) a.getAnimatedValue();
      if (a.getAnimatedFraction() >= 1f) animator = null;
      redraw.run();
    });
    animator = next1;
    next1.start();
    return true;
  }

  /** Attached, detached or restored: show the state itself, not the way to it. */
  void jump() {
    stop();
    float end = on ? 1 : 0;
    if (value != end) { value = end; redraw.run(); }
  }

  private void stop() {
    ValueAnimator old = animator;
    animator = null;
    if (old != null) old.cancel();
  }

  static boolean has(int[] state, int wanted) {
    for (int s : state) if (s == wanted) return true;
    return false;
  }
}
