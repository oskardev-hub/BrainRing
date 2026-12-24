package com.quizbuzzer.kolyademo;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/** A sliding underline remains above the active tab. */
final class NavCapsuleDrawable extends Drawable implements View.OnAttachStateChangeListener {
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 final RectF b=new RectF();
 final float radius,density,from;
 final int selected,slots;
 final View target;
 float position;
 ValueAnimator animator;
 NavCapsuleDrawable(View source,View target,float radius,float from,int to){this(source,target,radius,from,to,3);}
 NavCapsuleDrawable(View source,View target,float radius,float from,int to,int slots){
  this.target=target;this.radius=radius;this.slots=Math.max(1,slots);density=target.getResources().getDisplayMetrics().density;
  selected=Math.max(0,Math.min(this.slots-1,to));this.from=Math.max(0,Math.min(this.slots-1,from));position=this.from;
  if(!Motion.enabled(target.getContext()))position=selected;
  target.addOnAttachStateChangeListener(this);
  if(target.isAttachedToWindow())onViewAttachedToWindow(target);
 }
 public void onViewAttachedToWindow(View view){
  if(position==selected||!Motion.enabled(target.getContext())){finish();return;}
  animator=ValueAnimator.ofFloat(position,selected);animator.setDuration(Motion.NAV_MS);
  animator.setInterpolator(Motion.EASE);
  animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator value){
   position=(Float)value.getAnimatedValue();invalidateSelf();
  }});animator.start();
 }
 void finish(){if(animator!=null){animator.cancel();animator=null;}position=selected;invalidateSelf();}
 public void onViewDetachedFromWindow(View view){finish();target.removeOnAttachStateChangeListener(this);}
 public void draw(Canvas c){
  b.set(getBounds());
  p.setColor(UiPalette.BG);
  c.drawRect(b,p);
  float pad=5*density,slot=(b.width()-2*pad)/slots;
  float x=b.left+pad+slot*(position+.5f);
  p.setColor(UiPalette.LINE);
  c.drawRect(b.left,b.top,b.right,b.top+density,p);
  p.setColor(UiPalette.ACC);
  float half=Math.min(slot*.35f,27*density);
  c.drawRoundRect(x-half,b.top,x+half,b.top+3*density,2*density,2*density,p);
 }
 public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
