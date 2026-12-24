package com.quizbuzzer.kolyademo;

import android.animation.*;
import android.graphics.*;
import android.view.View;
import android.view.ViewGroup;

/**
 * Hands one built page over to the next. The leaving page is only a recorded picture, so no
 * retired view stays in the tree to be tapped, focused or read aloud. The arriving page is
 * live from the first frame: only its drawing is faded, never its alpha or position, which
 * belong to the screens themselves.
 */
final class PageTransition {
 static final int MS=220;
 /** The leaving page is gone before the arriving one shows, so two texts never overlap. */
 private static final float SWAP=.32f;
 private final ViewGroup owner;
 private Picture leaving;
 private float leavingAlpha,leavingX,direction,progress=1;
 private ValueAnimator animator;
 PageTransition(ViewGroup owner){this.owner=owner;}

 boolean running(){return animator!=null;}
 float enterAlpha(){return progress<=SWAP?0:(progress-SWAP)/(1-SWAP);}
 float enterX(){return progress>=1?0:direction*(1-Motion.EASE.getInterpolation(progress))*20*density();}
 private float density(){return owner.getResources().getDisplayMetrics().density;}

 /** Call before the old page is removed; the dock stays in place and is never recorded. */
 void capture(View dock){
  float alpha=running()?enterAlpha():1,x=running()?enterX():0;
  finish();
  if(!Motion.enabled(owner.getContext())||!owner.isAttachedToWindow()||!owner.isShown()||owner.getWidth()==0||owner.getHeight()==0)return;
  Picture page=new Picture();
  Canvas c=page.beginRecording(owner.getWidth(),owner.getHeight());
  try{
   for(int i=0;i<owner.getChildCount();i++){
    View child=owner.getChildAt(i);
    if(child==dock||child.getVisibility()!=View.VISIBLE)continue;
    int save=c.save();
    c.translate(child.getLeft()-child.getScrollX(),child.getTop()-child.getScrollY());
    c.clipRect(child.getScrollX(),child.getScrollY(),child.getScrollX()+child.getWidth(),child.getScrollY()+child.getHeight());
    if(child.getAlpha()<1)c.saveLayerAlpha(child.getScrollX(),child.getScrollY(),child.getScrollX()+child.getWidth(),
        child.getScrollY()+child.getHeight(),Math.round(255*child.getAlpha()));
    child.draw(c);
    c.restoreToCount(save);
   }
  }finally{page.endRecording();}
  leaving=page;leavingAlpha=alpha;leavingX=x;
 }

 /** @param direction -1 or 1 for a neighbouring tab, 0 for a change of state on the same tab. */
 void play(float direction){
  if(leaving==null)return;
  // A page may rebuild itself while it is being built: the last call owns the animation.
  ValueAnimator old=animator;animator=null;if(old!=null)old.cancel();
  this.direction=direction;progress=0;
  animator=ValueAnimator.ofFloat(0,1);animator.setDuration(MS);
  animator.setInterpolator(new android.view.animation.LinearInterpolator());
  animator.addUpdateListener(a->{if(a!=animator)return;progress=(Float)a.getAnimatedValue();owner.invalidate();});
  animator.addListener(new AnimatorListenerAdapter(){@Override public void onAnimationEnd(Animator a){if(a==animator)finish();}});
  animator.start();owner.invalidate();
 }
 void finish(){
  ValueAnimator old=animator;animator=null;if(old!=null)old.cancel();
  if(leaving==null&&progress==1)return;
  leaving=null;progress=1;owner.invalidate();
 }
 void drawLeaving(Canvas c){
  if(animator==null||leaving==null||progress>=SWAP)return;
  // A picture holding hardware bitmaps cannot be replayed into a software screenshot.
  if(!c.isHardwareAccelerated()&&android.os.Build.VERSION.SDK_INT>=28&&leaving.requiresHardwareAcceleration())return;
  float t=progress/SWAP;
  int save=c.saveLayerAlpha(0,0,owner.getWidth(),owner.getHeight(),Math.round(255*leavingAlpha*(1-t)));
  c.translate(leavingX-direction*t*8*density(),0);
  c.drawPicture(leaving);
  c.restoreToCount(save);
 }
 /** Returns the canvas state to restore, or -1 when the child is drawn as usual. */
 int enter(Canvas c){
  if(animator==null)return -1;
  int save=c.saveLayerAlpha(0,0,owner.getWidth(),owner.getHeight(),Math.round(255*enterAlpha()));
  c.translate(enterX(),0);
  return save;
 }
}
