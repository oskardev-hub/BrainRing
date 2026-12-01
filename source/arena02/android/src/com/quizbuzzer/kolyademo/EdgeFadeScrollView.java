package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.os.SystemClock;
import android.widget.ScrollView;
/** Scrolling uses the normal Android frame scheduler. Fixed panel veils are
 * drawn by PanelChrome, not by a scroll-dependent alpha mask. */
final class EdgeFadeScrollView extends ScrollView {
 private long lastScroll=-1000;
 EdgeFadeScrollView(Context context){super(context);setVerticalFadingEdgeEnabled(false);FrameRatePolicy.view(this);}
 @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
  super.onScrollChanged(x,y,oldX,oldY);if(y!=oldY||x!=oldX)lastScroll=SystemClock.uptimeMillis();
 }
 boolean isScrolling(long now){return now-lastScroll<180;}
}
