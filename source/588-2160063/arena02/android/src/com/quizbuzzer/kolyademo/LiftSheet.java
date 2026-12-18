package com.quizbuzzer.kolyademo;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.view.animation.*;
import android.widget.*;

/** One window, one focus tree and one progress value. Only the handle captures drags. */
final class LiftSheet extends AlertDialog {
 final MainActivity h;
 final FrameLayout root, mask;
 final LinearLayout panel, body, bar;
 final ScrollView scroll;
 final TextView grip;
 final Button back;
 Button allow,deny;
 View reveal;
 interface Morph {void move(float p);}
 Morph morph;
 private final GradientDrawable surface;
 private float p,travel,down,origin;
 private boolean full,drag;
 private VelocityTracker speed;
 private ValueAnimator animator;
 private int pointer=-1;
 private final int slop;
 private final String name;
 private static Typeface titleFace;
 LiftSheet(MainActivity host,String title,ScrollView content,LinearLayout column){
  super(host,android.R.style.Theme_Material_Dialog_NoActionBar);
  h=host;name=title;scroll=content;body=column;
  slop=ViewConfiguration.get(h).getScaledTouchSlop();
  root=new FrameLayout(h);root.setBackgroundColor(0xa5000000);
  panel=h.col();surface=new GradientDrawable();surface.setColor(0xff141518);
  panel.setBackground(surface);panel.setClipToOutline(true);
  root.addView(panel,new FrameLayout.LayoutParams(-1,-1));
  bar=h.row();bar.setGravity(Gravity.CENTER_VERTICAL);
  panel.addView(bar,new LinearLayout.LayoutParams(-1,h.dp(54)));
  back=key("×","Закрити");back.setOnClickListener(v->cancel());
  bar.addView(back,new LinearLayout.LayoutParams(h.dp(52),-1));
  grip=h.text("▬",22,h.MUTED);grip.setGravity(Gravity.CENTER);grip.setTextScaleX(2.2f);
  grip.setContentDescription("Розгорнути "+name);grip.setFocusable(true);grip.setOnClickListener(v->settle(!full));
  grip.setOnTouchListener((v,e)->touch(e));
  bar.addView(grip,new LinearLayout.LayoutParams(0,-1,1));
  Button expand=key("↕","Змінити розмір");expand.setOnClickListener(v->settle(!full));
  bar.addView(expand,new LinearLayout.LayoutParams(h.dp(52),-1));
  mask=new FrameLayout(h);panel.addView(mask,new LinearLayout.LayoutParams(-1,0,1));
  mask.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
  body.setPadding(h.dp(20),0,h.dp(20),h.dp(20));
  body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->measureTravel());
  mask.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->measureTravel());
  setCanceledOnTouchOutside(false);
 }
 Button key(String text,String label){
  Button b=new Button(h, null,android.R.attr.borderlessButtonStyle);
  b.setText(text);b.setTextSize(23);b.setTextColor(h.INK);b.setPadding(0,0,0,0);
  b.setContentDescription(label);return b;
 }
 TextView heading(String text,int size){
  TextView v=h.text(text,size,h.INK);
  if(titleFace==null)titleFace=Typeface.createFromAsset(h.getAssets(),"fonts/Unbounded-SemiBold.ttf");
  v.setTypeface(titleFace);if(Build.VERSION.SDK_INT>=28)v.setAccessibilityHeading(true);return v;
 }
 ImageView art(String asset){
  ImageView v=new ImageView(h);
  try(java.io.InputStream in=h.getAssets().open(asset)){v.setImageBitmap(BitmapFactory.decodeStream(in));}
  catch(java.io.IOException ignored){v.setVisibility(View.GONE);}
  v.setScaleType(ImageView.ScaleType.FIT_CENTER);
  GradientDrawable glow=new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x40ffae35,0x00ffae35});
  glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);glow.setGradientRadius(h.dp(117));v.setBackground(glow);
  v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);return v;
 }
 @Override protected void onCreate(Bundle b){
  super.onCreate(b);Window w=getWindow();w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
  w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
  w.setGravity(Gravity.CENTER);w.setWindowAnimations(0);
  w.setLayout(-1,h.getResources().getDisplayMetrics().heightPixels);w.setContentView(root);
  if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(false);
  FrameRatePolicy.window(w);
  root.setOnApplyWindowInsetsListener(Build.VERSION.SDK_INT>=30?insets():null);
  apply(p);
 }
 private View.OnApplyWindowInsetsListener insets(){
  return (v,in)->{
   if(Build.VERSION.SDK_INT>=30){
    Insets s=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
    v.setPadding(s.left,s.top,s.right,s.bottom);
   }return in;
  };
 }
 @Override public Button getButton(int which){
  return which==BUTTON_POSITIVE?allow:which==BUTTON_NEGATIVE?(deny==null?back:deny):null;
 }
 private int hidden(){return reveal==null||reveal.getVisibility()==View.GONE?0:reveal.getHeight();}
 private void measureTravel(){
  travel=Math.max(0,mask.getHeight()-body.getHeight()+hidden());
  if(travel<1&&body.getHeight()>mask.getHeight()&&mask.getHeight()>0&&!drag&&animator==null){full=true;p=1;}
  apply(p);
 }
 private void apply(float value){
  p=Math.max(0,Math.min(1,value));
  panel.setTranslationY(travel*(1-p));surface.setCornerRadius(h.dp(27)*(1-p));
  scroll.setTranslationY(-hidden()*(1-p));
  if(reveal!=null)reveal.setAlpha(p);
  if(morph!=null)morph.move(p);
  if(root.getBackground()!=null)root.getBackground().setAlpha((int)(165+90*p));
 }
 void settle(boolean open){
  if(animator!=null){animator.cancel();animator=null;}
  full=open;grip.setContentDescription((open?"Згорнути ":"Розгорнути ")+name);
  if(!open)scroll.scrollTo(0,0);
  float end=open?1:0;
  if(p==end||Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled()){apply(end);return;}
  animator=ValueAnimator.ofFloat(p,end);animator.setDuration(150+(int)(Math.abs(p-end)*155));
  animator.setInterpolator(new PathInterpolator(.18f,.78f,.18f,1f));
  animator.addUpdateListener(a->apply((Float)a.getAnimatedValue()));animator.start();
 }
 private void release(){if(speed!=null)speed.recycle();speed=null;pointer=-1;drag=false;}
 private boolean touch(MotionEvent e){
  int act=e.getActionMasked();
  if(act==MotionEvent.ACTION_DOWN){
   if(animator!=null){animator.cancel();animator=null;}
   release();speed=VelocityTracker.obtain();pointer=e.getPointerId(0);
   down=e.getRawY();origin=p;scroll.scrollTo(0,0);
  }
  if(speed==null)return true;
  MotionEvent raw=MotionEvent.obtain(e);raw.offsetLocation(0,e.getRawY()-e.getY());speed.addMovement(raw);raw.recycle();
  if(act==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=1||e.getPointerId(0)!=pointer){
   release();settle(full);return true;
  }
  float dy=down-e.getRawY();
  if(Math.abs(dy)>slop)drag=true;
  if(act==MotionEvent.ACTION_MOVE&&drag)apply(origin+dy/Math.max(h.dp(84),travel));
  if(act==MotionEvent.ACTION_UP){
   speed.computeCurrentVelocity(1000);float vy=speed.getYVelocity(pointer);
   boolean tap=!drag;release();
   if(tap)grip.performClick();else settle(Math.abs(vy)>h.dp(680)?vy<0:p>=.5f);
  }
  return true;
 }
 @Override public void onBackPressed(){if(full&&travel>0)settle(false);else cancel();}
 @Override protected void onStop(){if(animator!=null)animator.cancel();release();super.onStop();}
}
