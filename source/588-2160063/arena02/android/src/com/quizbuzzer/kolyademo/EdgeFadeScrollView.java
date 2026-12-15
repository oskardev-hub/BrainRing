package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.os.SystemClock;
import android.widget.ScrollView;
/** Transparent scrolling viewport with clean clipping and no edge fades. */
final class EdgeFadeScrollView extends ScrollView {
 private long lastScroll=-1000;
 EdgeFadeScrollView(Context context){super(context);setVerticalFadingEdgeEnabled(false);setFadingEdgeLength(0);FrameRatePolicy.view(this);}
 @Override public int getSolidColor(){return 0;}
 @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
  super.onScrollChanged(x,y,oldX,oldY);if(y!=oldY||x!=oldX)lastScroll=SystemClock.uptimeMillis();
 }
 boolean isScrolling(long now){return now-lastScroll<180;}
}
