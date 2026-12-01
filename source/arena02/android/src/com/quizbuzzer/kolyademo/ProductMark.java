package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.view.View;

public final class ProductMark extends View {

  private final Paint p = new Paint(3);

  public ProductMark(Context c) {
    super(c);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  }

  protected void onDraw(Canvas c) {
    float d = getResources().getDisplayMetrics().density, cx = getWidth() / 2f, cy = getHeight() / 2f;
    int saved=c.save();
    float fit=Math.min(getWidth(),getHeight())/(72f*d);
    c.scale(fit,fit,cx,cy);
    p.setStyle(Paint.Style.STROKE);
    p.setStrokeWidth(1.5f * d);
    p.setColor(UiPalette.LINE);
    c.drawCircle(cx, cy, 29 * d, p);
    c.drawCircle(cx, cy, 36 * d, p);
    p.setStyle(Paint.Style.FILL);
    int[] colors = { UiPalette.ACC, 0xff8b7eae, 0xff73668f, 0xffa99acb };
    for (int i = 0; i < 4; i++) {
      double a = Math.toRadians(45 + i * 90);
      float x = cx + (float) Math.cos(a) * 19 * d, y = cy + (float) Math.sin(a) * 19 * d;
      p.setColor(colors[i]);
      c.drawCircle(x, y, 7 * d, p);
    }
    p.setColor(UiPalette.ACC);
    c.drawCircle(cx, cy, 3 * d, p);
    c.restoreToCount(saved);
  }
}
