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
  super.onDraw(c);float d=getResources().getDisplayMetrics().density,w=Math.min(getWidth(),80*d),x=(getWidth()-w)/2,y=getHeight()/2f,h=3*d;
  WeatherTheme theme=WeatherTheme.of(getContext());paint.setColor(theme==null?UiPalette.LINE:theme.line);c.drawRoundRect(x,y-h/2,x+w,y+h/2,h/2,h/2,paint);
  paint.setColor(theme==null?UiPalette.ACC:theme.accent);float span=w*.33f,offset=scheduled?(w+span)*phase-span:(w-span)/2;
  float left=Math.max(x,x+offset),right=Math.min(x+w,x+offset+span);
  if(right>left)c.drawRoundRect(left,y-h/2,right,y+h/2,h/2,h/2,paint);
 }
 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();sync();}
 @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);sync();}
 @Override protected void onVisibilityChanged(View changed,int v){super.onVisibilityChanged(changed,v);sync();}
 @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
}
