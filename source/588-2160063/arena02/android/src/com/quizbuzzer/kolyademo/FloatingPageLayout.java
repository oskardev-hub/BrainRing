package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.Canvas;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Full-height scroll plane with independent floating bottom controls. */
final class FloatingPageLayout extends LinearLayout {
 private View topNotice;
 void setTopNotice(View notice){topNotice=notice;requestLayout();}
 final PageTransition transition=new PageTransition(this);
 private View dock;
 private long holdUntil;
 private boolean held;
 /** The tab bar stays put while the page above it changes. */
 void setDock(View value){dock=value;}
 View dock(){return dock;}
 /** The second half of a double tap must not press the button that replaced the first one. */
 void holdContent(int ms){holdUntil=SystemClock.uptimeMillis()+ms;}
 @Override public boolean dispatchTouchEvent(MotionEvent event){
  int action=event.getActionMasked();
  if(action==MotionEvent.ACTION_DOWN)held=SystemClock.uptimeMillis()<holdUntil&&(dock==null||event.getY()<dock.getTop());
  if(!held)return super.dispatchTouchEvent(event);
  if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)held=false;
  return true;
 }
 @Override protected void dispatchDraw(Canvas canvas){transition.drawLeaving(canvas);super.dispatchDraw(canvas);}
 @Override protected boolean drawChild(Canvas canvas,View child,long time){
  int save=child==dock?-1:transition.enter(canvas);
  boolean more=super.drawChild(canvas,child,time);
  if(save!=-1)canvas.restoreToCount(save);
  return more;
 }
 @Override protected void onDetachedFromWindow(){transition.finish();super.onDetachedFromWindow();}
 @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);if(visibility!=VISIBLE)transition.finish();}
 private int safeTop,safeBottom,safeLeft,safeRight,outer,topSpace,bottomSpace;
 FloatingPageLayout(Context c){super(c);setOrientation(VERTICAL);setClipToPadding(false);}
 void configure(int outer,int topSpace,int bottomSpace){
  this.outer=outer;this.topSpace=topSpace;this.bottomSpace=bottomSpace;updateHorizontal();requestLayout();
 }
 void insets(int l,int t,int r,int b){
  if(safeLeft==l&&safeTop==t&&safeRight==r&&safeBottom==b)return;
  safeLeft=l;safeTop=t;safeRight=r;safeBottom=b;updateHorizontal();requestLayout();
 }
 private void updateHorizontal(){setPadding(outer+safeLeft,0,outer+safeRight,0);}
 private ScrollView scroll(){for(int i=0;i<getChildCount();i++)if(getChildAt(i) instanceof ScrollView)return (ScrollView)getChildAt(i);return null;}
 private int occupied(View v){LayoutParams lp=(LayoutParams)v.getLayoutParams();return v.getMeasuredHeight()==0?0:v.getMeasuredHeight()+lp.topMargin+lp.bottomMargin;}
 @Override protected void onMeasure(int wSpec,int hSpec){
  int w=MeasureSpec.getSize(wSpec),h=MeasureSpec.getSize(hSpec);setMeasuredDimension(w,h);
  ScrollView s=scroll();int dock=0,notice=0;
  for(int i=0;i<getChildCount();i++){
   View child=getChildAt(i);if(child==s||child.getVisibility()==GONE)continue;
   measureChildWithMargins(child,wSpec,0,MeasureSpec.makeMeasureSpec(Math.max(0,h-safeBottom-bottomSpace),MeasureSpec.AT_MOST),0);
   if(child==topNotice)notice=occupied(child);else dock+=occupied(child);
  }
  if(s!=null){
   if(s.getChildCount()>0){View body=s.getChildAt(0);int top=safeTop+topSpace+notice,bottom=safeBottom+bottomSpace+dock+topSpace;
    if(body.getPaddingTop()!=top||body.getPaddingBottom()!=bottom)body.setPadding(body.getPaddingLeft(),top,body.getPaddingRight(),bottom);
   }
   s.measure(MeasureSpec.makeMeasureSpec(Math.max(0,w-getPaddingLeft()-getPaddingRight()),MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(h,MeasureSpec.EXACTLY));
   if(s instanceof EdgeFadeScrollView){
    int upperEdge = safeTop + (notice > 0 ? topSpace + notice : 0);
    ((EdgeFadeScrollView)s).visibleArea(upperEdge, safeBottom+bottomSpace+dock+topSpace/2);
   }
  }
 }
 @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
  ScrollView s=scroll();int left=getPaddingLeft(),right=getWidth()-getPaddingRight();
  if(s!=null&&s.getVisibility()!=GONE)s.layout(left,0,right,getHeight());
  if(topNotice!=null&&topNotice.getVisibility()!=GONE){
   LayoutParams lp=(LayoutParams)topNotice.getLayoutParams();
   int x=left+lp.leftMargin,y=safeTop+topSpace+lp.topMargin;
   topNotice.layout(x,y,x+topNotice.getMeasuredWidth(),y+topNotice.getMeasuredHeight());
  }
  int y=getHeight()-safeBottom-bottomSpace;
  for(int i=getChildCount()-1;i>=0;i--){
   View child=getChildAt(i);if(child==s||child==topNotice||child.getVisibility()==GONE)continue;
   LayoutParams lp=(LayoutParams)child.getLayoutParams();int height=child.getMeasuredHeight();
   if(height==0){child.layout(left,y,left,y);continue;}
   y-=lp.bottomMargin;int x=left+lp.leftMargin;
   child.layout(x,y-height,x+child.getMeasuredWidth(),y);y-=height+lp.topMargin;
  }
 }
}
