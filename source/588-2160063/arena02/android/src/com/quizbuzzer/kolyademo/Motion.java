package com.quizbuzzer.kolyademo;
import android.animation.*;import android.content.Context;import android.provider.Settings;import android.view.*;import android.view.animation.PathInterpolator;
import android.widget.TextView;
import java.util.WeakHashMap;

final class Motion {
 static final PathInterpolator EASE=new PathInterpolator(.2f,0f,0f,1f);
 static final int NAV_MS=360;
 static int blend(int a,int b,float f){
  if(f<=0)return a;if(f>=1)return b;
  int aa=a>>>24,ba=b>>>24;
  return (Math.round(aa+(ba-aa)*f)<<24)|(Math.round((a>>16&255)+((b>>16&255)-(a>>16&255))*f)<<16)
   |(Math.round((a>>8&255)+((b>>8&255)-(a>>8&255))*f)<<8)|Math.round((a&255)+((b&255)-(a&255))*f);
 }
 private static final WeakHashMap<View,Entrance> entrances=new WeakHashMap<>();
 private static final WeakHashMap<TextView,ColorFlash> colors=new WeakHashMap<>();
 static boolean enabled(Context c){try{if(Settings.Global.getFloat(c.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f)==0)return false;}catch(RuntimeException ignored){}return android.os.Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled();}
 // MorphShape changes the drawn corners and the ripple marks the finger; the hit target keeps its size.
 static void press(View v){v.setStateListAnimator(null);}
 static void stop(View v){
  Entrance e=entrances.get(v);if(e!=null)e.finish();
  if(v instanceof TextView){ColorFlash c=colors.get((TextView)v);if(c!=null)c.finish();}
  v.animate().cancel();v.animate().setStartDelay(0);v.clearAnimation();v.setScaleX(1);v.setScaleY(1);v.setTranslationX(0);v.setTranslationY(0);
 }
 static void stopTree(View v){stop(v);if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=0;i<g.getChildCount();i++)stopTree(g.getChildAt(i));}}
 static void pulse(View v){
  if(!(v instanceof TextView)||!enabled(v.getContext())||!v.isAttachedToWindow())return;
  TextView text=(TextView)v;ColorFlash old=colors.get(text);if(old!=null)old.finish();
  ColorFlash flash=new ColorFlash(text);colors.put(text,flash);flash.start();
 }
 static void appear(View v){if(enabled(v.getContext())&&v.isAttachedToWindow())reveal(v);}
 static void changeLayout(ViewGroup parent){if(parent==null||!enabled(parent.getContext()))return;android.transition.TransitionManager.endTransitions(parent);android.transition.Fade t=new android.transition.Fade(android.transition.Fade.IN|android.transition.Fade.OUT);t.setDuration(140);t.setInterpolator(EASE);android.transition.TransitionManager.beginDelayedTransition(parent,t);}
 /** A section opens or closes: neighbours slide to their new place instead of jumping there. */
 static void reshape(ViewGroup parent){
  if(parent==null||!parent.isLaidOut()||!enabled(parent.getContext()))return;
  android.transition.TransitionManager.endTransitions(parent);
  android.transition.TransitionSet t=new android.transition.TransitionSet();
  t.addTransition(new android.transition.Fade(android.transition.Fade.OUT).setDuration(90));
  t.addTransition(new android.transition.ChangeBounds().setDuration(220));
  t.addTransition(new android.transition.Fade(android.transition.Fade.IN).setStartDelay(150).setDuration(120));
  t.setInterpolator(EASE);android.transition.TransitionManager.beginDelayedTransition(parent,t);
 }
 private static void reveal(View v){
  Entrance old=entrances.get(v);if(old!=null)old.finish();
  Entrance e=new Entrance(v);entrances.put(v,e);e.start();
 }
 private static final class Entrance implements View.OnAttachStateChangeListener{
  final View v;final float alpha;boolean done;
  Entrance(View v){this.v=v;alpha=v.getAlpha();}
  void start(){v.addOnAttachStateChangeListener(this);v.setAlpha(alpha*.94f);v.animate().alpha(alpha).setStartDelay(0).setDuration(130).setInterpolator(EASE).withEndAction(new Runnable(){public void run(){finish();}}).start();}
  void finish(){if(done)return;done=true;v.animate().cancel();v.animate().setStartDelay(0);v.setAlpha(alpha);v.setTranslationX(0);v.setTranslationY(0);v.removeOnAttachStateChangeListener(this);if(entrances.get(v)==this)entrances.remove(v);}
  public void onViewAttachedToWindow(View view){}
  public void onViewDetachedFromWindow(View view){finish();}
 }
 private static final class ColorFlash implements View.OnAttachStateChangeListener{
  final TextView text;final android.content.res.ColorStateList original;final int end;ValueAnimator anim;boolean done;
  ColorFlash(TextView v){text=v;original=v.getTextColors();end=v.getCurrentTextColor();}
  void start(){text.addOnAttachStateChangeListener(this);anim=ValueAnimator.ofObject(new ArgbEvaluator(),UiPalette.ACC,end);anim.setDuration(260);anim.setInterpolator(EASE);anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator a){text.setTextColor((Integer)a.getAnimatedValue());}});anim.addListener(new AnimatorListenerAdapter(){public void onAnimationEnd(Animator a){finish();}});anim.start();}
  void finish(){if(done)return;done=true;if(anim!=null)anim.cancel();text.setTextColor(original);text.removeOnAttachStateChangeListener(this);if(colors.get(text)==this)colors.remove(text);}
  public void onViewAttachedToWindow(View v){}
  public void onViewDetachedFromWindow(View v){finish();}
 }
}
