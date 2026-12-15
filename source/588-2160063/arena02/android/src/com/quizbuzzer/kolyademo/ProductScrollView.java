package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.widget.ScrollView;

/**
 * Dialog content leaves room for title, actions and the keyboard.
 */
public final class ProductScrollView extends ScrollView {

  public ProductScrollView(Context context) {
    super(context);
    setVerticalScrollBarEnabled(true);setScrollbarFadingEnabled(true);
    setClipToPadding(false);FrameRatePolicy.view(this);
  }

  @Override
  protected void onMeasure(int width, int height) {
    android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
    int reserve=(int)(144*metrics.density+64*metrics.scaledDensity);
    int limit=Math.max((int)(96*metrics.density),Math.min((int)(metrics.heightPixels*.73f),metrics.heightPixels-reserve));
    int mode = MeasureSpec.getMode(height), size = MeasureSpec.getSize(height);
    if (mode == MeasureSpec.EXACTLY) {
      super.onMeasure(width, height);
      return;
    }
    int available = mode == MeasureSpec.UNSPECIFIED ? limit : Math.min(size, limit);
    super.onMeasure(width, MeasureSpec.makeMeasureSpec(available, MeasureSpec.AT_MOST));
  }
}
