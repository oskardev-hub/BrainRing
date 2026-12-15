package com.quizbuzzer.kolyademo;
import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.PathInterpolator;

/** Moving selection with a soft travelling highlight, without capturing its own view. */
final class NavCapsuleDrawable extends Drawable implements View.OnAttachStateChangeListener {
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 final RectF b=new RectF(),edge=new RectF(),pill=new RectF();
 final Matrix shift=new Matrix();
 LinearGradient baseShader,pillShader;
 int[] baseColors,pillColors;
 final Rect cachedBounds=new Rect();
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
  b.set(getBounds());p.setShader(null);p.setStyle(Paint.Style.FILL);
  StageTheme theme=StageTheme.of(target.getContext());
  float pad=5*density,slot=(b.width()-pad*2)/slots;
  boolean geometry=!cachedBounds.equals(getBounds());
  if(theme!=null){
   int[] bc=theme.gradient(UiPalette.SURFACE,true),pc=theme.gradient(UiPalette.SOFT,true);
   if(baseShader==null||geometry||!java.util.Arrays.equals(bc,baseColors)){
    baseColors=bc;baseShader=new LinearGradient(b.left,b.top,b.right,b.bottom,bc,null,Shader.TileMode.CLAMP);
   }
   if(pillShader==null||geometry||!java.util.Arrays.equals(pc,pillColors)){
    pillColors=pc;pillShader=new LinearGradient(b.left+pad,b.top+pad,b.left+pad+slot,b.bottom-pad,pc,null,Shader.TileMode.CLAMP);
   }
   cachedBounds.set(getBounds());
  }
  p.setColor(theme!=null?0xffffffff:0xff1d231f);if(theme!=null)p.setShader(baseShader);
  c.drawRoundRect(b,30*density,30*density,p);p.setShader(null);
  p.setColor(0x25ffffff);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(density);edge.set(b);edge.inset(density/2,density/2);c.drawRoundRect(edge,30*density,30*density,p);
  p.setStyle(Paint.Style.FILL);pill.set(b.left+pad+position*slot,b.top+pad,b.left+pad+(position+1)*slot,b.bottom-pad);
  p.setColor(theme!=null?0xffffffff:0xff354136);if(theme!=null){shift.setTranslate(position*slot,0);pillShader.setLocalMatrix(shift);p.setShader(pillShader);}
  c.drawRoundRect(pill,radius,radius,p);p.setShader(null);
 }
 public void setAlpha(int a){p.setAlpha(a);}public void setColorFilter(ColorFilter f){p.setColorFilter(f);}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
