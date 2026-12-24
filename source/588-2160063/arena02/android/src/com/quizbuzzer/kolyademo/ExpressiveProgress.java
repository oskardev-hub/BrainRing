package com.quizbuzzer.kolyademo;
import android.content.Context;import android.graphics.*;import android.view.View;
import android.animation.ValueAnimator;
/** Visible-only progress motion; static marker when reduced motion is enabled. */
final class ExpressiveProgress extends View {
 final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);boolean scheduled=false,active=false;float phase=0;ValueAnimator animator;
 ExpressiveProgress(Context c,String label){super(c);setContentDescription(label);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);}
 void busy(boolean value){active=value;int visibility=value?VISIBLE:GONE;if(getVisibility()!=visibility)setVisibility(visibility);sync();}
 boolean animateNow(){return active&&isAttachedToWindow()&&getWindowVisibility()==VISIBLE&&isShown()&&Motion.enabled(getContext());}
 void sync(){if(!animateNow()){stop();invalidate();return;}if(animator!=null)return;animator=ValueAnimator.ofFloat(0,1);animator.setDuration(1050);animator.setRepeatCount(ValueAnimator.INFINITE);animator.setInterpolator(new android.view.animation.LinearInterpolator());animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){phase=(Float)a.getAnimatedValue();invalidate();}});scheduled=true;animator.start();}
 void stop(){if(animator!=null){animator.cancel();animator=null;}scheduled=false;phase=0;}
 @Override protected void onDraw(Canvas c){
  super.onDraw(c);
  float d=getResources().getDisplayMetrics().density,w=Math.min(getWidth(),128*d);
  float start=(getWidth()-w)/2f,y=getHeight()/2f;
  for(int i=0;i<16;i++){
    float x=start+i*w/16;
    float clock=scheduled?phase:.5f;
    float distance=Math.abs(clock-(i+.5f)/16f);
    float delta=Math.min(distance,1-distance);
    paint.setColor(delta<.16f?UiPalette.IRIS:UiPalette.LINE);
    c.drawRoundRect(x,y-2*d,x+w/20,y+2*d,d,d,paint);
  }
 }
 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();sync();}
 @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);sync();}
 @Override protected void onVisibilityChanged(View changed,int v){super.onVisibilityChanged(changed,v);sync();}
 @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
}
