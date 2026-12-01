package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;

/**
 * Uses the same integer keyframe mathematics as the ESP renderer.
 */
public final class LedPreview extends View {

  private int[] teams = { 0xff008cff, 0xff00e5ff, 0xffff21c9, 0xffffb000 };

  public void setTeams(int[] colors) {
    teams = colors.clone();
    invalidate();
  }

  private final Paint paint = new Paint(3);

  private int scene, effect, color = 0xfff65c64, speed = 55, brightness = 60, count = 12;

  private long started = SystemClock.elapsedRealtime();
  private long motionCheck=-1000;
  private boolean motionAllowed=true;

  public LedPreview(Context c) {
    super(c);
    FrameRatePolicy.decorative(this);
    setContentDescription("Попередній перегляд світлового ефекту");
  }

  public void setCount(int value) {
    count = value == 1 ? 1 : Math.min(24, Math.max(2, value));
    invalidate();
  }

  public void setSpeed(int value) {
    speed = value;
    invalidate();
  }

  public void setScene(int s, int e, int c, int v, int b) {
    scene = s;
    effect = e;
    color = c;
    speed = v;
    brightness = b;
    started = SystemClock.elapsedRealtime();
    invalidate();
  }

  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    long age = SystemClock.elapsedRealtime() - started;
    boolean cue = scene == 3 || scene == 4 || scene == 8 || scene == 9;
    long elapsed = cue ? age % 2300 : age;
    float density = getResources().getDisplayMetrics().density, step = getWidth() / (float) count, r = Math.min(count == 1 ? 15 * density : 7 * density, step * .32f), cy = getHeight() / 2f;
    for (int i = 0; i < count; i++) {
      float x = step * (i + .5f);
      int c = LedLayout.pixel(scene, effect, color, speed, brightness, count, i, elapsed, 0, teams);
      paint.setColor(0xff293650);
      canvas.drawCircle(x, cy, r + 2 * density, paint);
      paint.setColor(0xff000000 | c);
      canvas.drawCircle(x, cy, r, paint);
    }
    long now=SystemClock.uptimeMillis();
    if(now-motionCheck>=1000){motionAllowed=Motion.enabled(getContext());motionCheck=now;}
    if (isShown() && getWindowVisibility()==VISIBLE && motionAllowed)
      postInvalidateOnAnimation();
  }
}
