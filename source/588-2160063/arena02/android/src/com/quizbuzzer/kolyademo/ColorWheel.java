package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.view.*;

/**
 * Pixel-accurate HSV disc with red at the top at full brightness.
 */
public final class ColorWheel extends View {

  public interface Listener {

    void changed(int color);
  }

  private final Listener listener;

  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

  private final float[] hsv = new float[3];

  private final RectF bounds = new RectF();

  private Bitmap disc;

  private float cx, cy, radius;

  private final float density;

  private boolean dragging;

  public ColorWheel(Context context, int color, Listener listener) {
    super(context);
    this.listener = listener;
    density = getResources().getDisplayMetrics().density;
    Color.colorToHSV(color, hsv);
    setFocusable(true);
    setContentDescription("Вибір кольору: червоний угорі, відтінки за годинниковою стрілкою; білий у центрі. Повна яскравість.");
  }

  private void changed() {
    invalidate();
    if (listener != null)
      listener.changed(color());
  }

  public void setColor(int color) {
    Color.colorToHSV(color, hsv);
    hsv[2] = 1f;
    changed();
  }

  void setColorSilently(int color) {
    Color.colorToHSV(color, hsv);
    invalidate();
  }

  public int color() {
    return ColorWheelModel.rgb(hsv[0], hsv[1], hsv[2]);
  }

  @Override
  protected void onSizeChanged(int w, int h, int oldw, int oldh) {
    cx = w / 2f;
    cy = h / 2f;
    radius = Math.max(0, Math.min(w, h) / 2f - 16 * density);
    bounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
    if (disc != null) {
      disc.recycle();
      disc = null;
    }
    if (radius <= 0)
      return;
    int n = Math.min(512, Math.max(64, Math.round(radius * 2))), pixels[] = new int[n * n];
    float r = n / 2f;
    for (int y = 0; y < n; y++) for (int x = 0; x < n; x++) {
      float dx = x + .5f - r, dy = y + .5f - r, s = ColorWheelModel.saturation(dx, dy, r);
      pixels[y * n + x] = Math.hypot(dx, dy) > r ? 0 : ColorWheelModel.rgb(ColorWheelModel.hue(dx, dy), s, 1);
    }
    disc = Bitmap.createBitmap(pixels, n, n, Bitmap.Config.ARGB_8888);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    if (radius <= 0 || disc == null)
      return;
    paint.setStyle(Paint.Style.FILL);
    paint.setShader(null);
    paint.setColor(Color.WHITE);
    canvas.drawBitmap(disc, null, bounds, paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(density);
    paint.setColor(0xffd9e0eb);
    canvas.drawCircle(cx, cy, radius, paint);
    float x = cx + ColorWheelModel.handleX(hsv[0], hsv[1], radius), y = cy + ColorWheelModel.handleY(hsv[0], hsv[1], radius), handle = 9 * density;
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(color());
    canvas.drawCircle(x, y, handle, paint);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(5 * density);
    paint.setColor(0x99101828);
    canvas.drawCircle(x, y, handle, paint);
    paint.setStrokeWidth(2.5f * density);
    paint.setColor(Color.WHITE);
    canvas.drawCircle(x, y, handle, paint);
    paint.setStyle(Paint.Style.FILL);
  }

  private void intercept(boolean block) {
    if (getParent() != null)
      getParent().requestDisallowInterceptTouchEvent(block);
  }

  @Override
  public boolean onTouchEvent(MotionEvent event) {
    if (radius <= 0)
      return false;
    int action = event.getActionMasked();
    float x = event.getX() - cx, y = event.getY() - cy;
    if (action == MotionEvent.ACTION_DOWN) {
      if (Math.hypot(x, y) > radius + 10 * density)
        return false;
      dragging = true;
      intercept(true);
    }
    if (action == MotionEvent.ACTION_CANCEL) {
      dragging = false;
      intercept(false);
      return true;
    }
    if (!dragging)
      return false;
    if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
      if (Math.hypot(x, y) > .01f)
        hsv[0] = ColorWheelModel.hue(x, y);
      hsv[1] = ColorWheelModel.saturation(x, y, radius);
      hsv[2] = 1f;
      changed();
      if (action == MotionEvent.ACTION_UP) {
        dragging = false;
        intercept(false);
        performClick();
      }
      return true;
    }
    return true;
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }
}
