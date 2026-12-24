package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;

/** Soft Material "cookie" outline: a circle whose radius waves around it. */
final class Scallop extends Drawable {
  private static final int STEPS = 120;
  private static final float[] SIN = new float[STEPS], COS = new float[STEPS];
  static {
    for (int i = 0; i < STEPS; i++) {
      double a = Math.PI * 2 * i / STEPS;
      SIN[i] = (float) Math.sin(a); COS[i] = (float) Math.cos(a);
    }
  }
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final int lobes;
  private final float depth;

  Scallop(int color, int lobes, float depth) {
    paint.setColor(color); this.lobes = lobes; this.depth = depth;
  }

  /** Mixes two outlines; the outer radius stays inside r, so nothing is clipped while it changes. */
  static void trace(Path out, float cx, float cy, float r, int lobesA, float depthA, int lobesB, float depthB, float mix) {
    trace(out, cx, cy, r, lobesA, depthA * (1 - mix), lobesB, depthB * mix, 1, 0);
  }

  /** Sum of up to three outlines with their own depths. */
  static void trace(Path out, float cx, float cy, float r, int lobesA, float a, int lobesB, float b, int lobesC, float e) {
    out.rewind();
    float top = 1 + a + b + e;
    for (int i = 0; i < STEPS; i++) {
      float wave = 1 + a * COS[i * lobesA % STEPS] + b * COS[i * lobesB % STEPS] + e * COS[i * lobesC % STEPS];
      float radius = r * wave / top, x = cx + radius * SIN[i], y = cy - radius * COS[i];
      if (i == 0) out.moveTo(x, y); else out.lineTo(x, y);
    }
    out.close();
  }

  @Override protected void onBoundsChange(Rect b) {
    trace(path, b.exactCenterX(), b.exactCenterY(), Math.min(b.width(), b.height()) / 2f, lobes, depth, 1, 0, 0);
  }
  @Override public void draw(Canvas c) { c.drawPath(path, paint); }
  @Override public void setAlpha(int a) { paint.setAlpha(a); invalidateSelf(); }
  @Override public void setColorFilter(ColorFilter f) { paint.setColorFilter(f); invalidateSelf(); }
  @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
