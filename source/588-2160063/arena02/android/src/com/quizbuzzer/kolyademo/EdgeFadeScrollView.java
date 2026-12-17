package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.widget.ScrollView;
/** Transparent scrolling viewport with clean clipping and no edge fades. */
final class EdgeFadeScrollView extends ScrollView {
 private long lastScroll=-1000;
 private int hiddenTop, hiddenBottom;

 /** The parent keeps a full-height scroll plane for edge-to-edge layout.
  * Never paint or activate a team through the gaps between dock buttons. */
 void visibleArea(int top, int bottom) {
  hiddenTop = top;
  hiddenBottom = bottom;
 }

 @Override protected void dispatchDraw(Canvas canvas) {
  int save = canvas.save();
  int y = getScrollY();
  canvas.clipRect(0, y + hiddenTop, getWidth(), y + getHeight() - hiddenBottom);
  super.dispatchDraw(canvas);
  canvas.restoreToCount(save);
 }

 @Override public boolean dispatchTouchEvent(MotionEvent event) {
  if (event.getActionMasked() == MotionEvent.ACTION_DOWN &&
      (event.getY() < hiddenTop || event.getY() >= getHeight() - hiddenBottom)) return false;
  return super.dispatchTouchEvent(event);
 }

 @Override protected int computeScrollDeltaToGetChildRectOnScreen(Rect rect) {
  // D-pad, keyboard and screen-reader focus must clear the bottom controls too.
  Rect request = new Rect(rect);
  request.top -= hiddenTop;
  request.bottom += hiddenBottom;
  return super.computeScrollDeltaToGetChildRectOnScreen(request);
 }

 EdgeFadeScrollView(Context context){super(context);setVerticalFadingEdgeEnabled(false);setFadingEdgeLength(0);FrameRatePolicy.view(this);}
 @Override public int getSolidColor(){return 0;}
 @Override protected void onScrollChanged(int x,int y,int oldX,int oldY){
  super.onScrollChanged(x,y,oldX,oldY);if(y!=oldY||x!=oldX)lastScroll=SystemClock.uptimeMillis();
 }
 boolean isScrolling(long now){return now-lastScroll<180;}
}
