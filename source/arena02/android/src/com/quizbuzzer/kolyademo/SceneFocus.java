package com.quizbuzzer.kolyademo;
import android.animation.*;
import android.view.View;
import android.app.AlertDialog;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;
/** Page background and modal layers have independent focus. No screenshot copies or touch interception. */
final class SceneFocus {
 final MainActivity host;
 static final int DURATION=320;
 static final float MODAL_BLUR=0f,NESTED_BLUR=0f;
 static final float PAGE_SHADE=.16f;
 final android.graphics.drawable.ColorDrawable shade=new android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK);
 ValueAnimator shadeAnimation;
 float shadeLevel=0,shadeTarget=0;
 static final android.view.animation.Interpolator SMOOTH=new android.view.animation.PathInterpolator(.42f,0,.58f,1);
 final ArrayList<WeakReference<View>> dialogs=new ArrayList<>();
 final WeakHashMap<View,Float> radii=new WeakHashMap<>();
 SceneFocus(MainActivity h){host=h;shade.setAlpha(0);}
 void register(final AlertDialog dialog){
  final View decor=dialog.getWindow().getDecorView();
  decor.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
   public void onViewAttachedToWindow(View v){for(WeakReference<View> ref:dialogs)if(ref.get()==v)return;dialogs.add(new WeakReference<View>(v));refresh();}
   public void onViewDetachedFromWindow(View v){for(int i=dialogs.size()-1;i>=0;i--)if(dialogs.get(i).get()==null||dialogs.get(i).get()==v)dialogs.remove(i);radii.remove(v);if(!host.destroyed){host.handler.removeCallbacks(reconcile);host.handler.post(reconcile);}}
  });
 }
 final Runnable reconcile=new Runnable(){public void run(){refresh();}};
 int modalCount(){int count=0;for(WeakReference<View> ref:dialogs)if(ref.get()!=null)count++;return count;}
 void refresh(){
  if(host.destroyed||host.root==null||host.weather.backdrop==null)return;
  host.handler.removeCallbacks(reconcile);
  View backdrop=host.weather.backdrop;
  View top=null;for(int i=dialogs.size()-1;i>=0;i--){View v=dialogs.get(i).get();if(v==null)dialogs.remove(i);else if(top==null)top=v;}
  // Ordinary pages keep the weather sharp. The shade affects only the weather plane.
  shade(backdrop,host.page==0?0:PAGE_SHADE);
  host.weather.backdrop.obscured(top!=null);
 }
 void shade(View backdrop,float target){
  if(backdrop.getForeground()!=shade)backdrop.setForeground(shade);
  if(shadeAnimation!=null&&shadeTarget==target&&Motion.enabled(host))return;
  if(shadeAnimation!=null){ValueAnimator old=shadeAnimation;shadeAnimation=null;old.cancel();}
  shadeTarget=target;
  if(Math.abs(shadeLevel-target)<.001f||!Motion.enabled(host)||!backdrop.isAttachedToWindow()){applyShade(target);return;}
  final ValueAnimator a=ValueAnimator.ofFloat(shadeLevel,target);shadeAnimation=a;
  a.setDuration(DURATION);a.setInterpolator(SMOOTH);
  a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(ValueAnimator v){applyShade((Float)v.getAnimatedValue());}});
  a.addListener(new AnimatorListenerAdapter(){public void onAnimationEnd(Animator v){if(shadeAnimation==a){shadeAnimation=null;applyShade(target);}}});
  a.start();
 }
 void applyShade(float value){shadeLevel=value;shade.setAlpha(Math.round(value*255));}
 void destroy(){host.handler.removeCallbacks(reconcile);if(shadeAnimation!=null){ValueAnimator old=shadeAnimation;shadeAnimation=null;old.cancel();}radii.clear();dialogs.clear();}
}
