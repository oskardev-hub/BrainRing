package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
/** The product mark sits in a lime cookie. A search closes the open ring, draws in the cap and
 * lets the cookie roll through softer and sharper outlines until the search ends. */
final class ConnectionArtwork extends View {
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private static final float UNIT=34f/13.5f;
 private final Shader disc=new LinearGradient(50,50-7.5f*UNIT,50,50+7.5f*UNIT,
    0xfff2ff9c,0xffb5e73c,Shader.TileMode.CLAMP);
 private final Shader halo=new RadialGradient(50,50,50,
    new int[]{UiPalette.ACC,UiPalette.ACC,UiPalette.ACC&0xffffff},
    new float[]{0f,.66f,1f},Shader.TileMode.CLAMP);
 private final Shader sweep=new SweepGradient(50,50,
    new int[]{UiPalette.ACC&0xffffff,UiPalette.ACC,UiPalette.ACC&0xffffff},
    new float[]{0f,112f/360f,113f/360f});
 private final Shader glint=new RadialGradient(84,50,9,0xfff2ff9c,0x00f2ff9c,Shader.TileMode.CLAMP);
 /** Outlines of the search, in order: lobes and depth. */
 private static final int[] LOBES={12,4,8,5,10,6};
 private static final float[] DEPTH={.045f,.105f,.07f,.095f,.05f,.085f};
 private final Path cookie=new Path();
 private float angle=-90,t,phase;
 // Time-driven model: every frame derives its look from the clock, so there is no animator that
 // can restart, stall or be cancelled by a screen rebuild and make the ring jump.
 static long testNow=-1;
 private static long now(){return testNow>=0?testNow:android.os.SystemClock.uptimeMillis();}
 // The screen is rebuilt on every connection state change, so the ring remembers where the
 // previous instance stopped and continues from there instead of snapping between the two looks.
 private static float lastT,lastAngle=-90,lastPhase;private static long lastAt;
 private long frameAt;private float fromT,toT;private long morphAt;private static final long MORPH_IN=900,MORPH_OUT=1100;
 ConnectionArtwork(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  t=fromT=toT=lastT;angle=lastAngle;phase=lastPhase;frameAt=lastAt>0?Math.min(now(),lastAt):now();morphAt=now();}
 void scanning(boolean value){
  float to=value?1f:0f;
  if(!Motion.enabled(getContext())){t=fromT=toT=to;lastT=t;invalidate();return;}
  if(toT==to&&morphAt>0)return;
  fromT=t;toT=to;morphAt=now();invalidate();
 }
 private static float smooth(float x){x=Math.max(0,Math.min(1,x));return x*x*(3-2*x);}
 /** Advances angle, phase and the morph to the current time. */
 void step(){
  long n=now();float dt=Math.min(64,Math.max(0,n-frameAt))/1000f;frameAt=n;
  float dur=toT>fromT?MORPH_IN:MORPH_OUT;
  t=fromT+(toT-fromT)*smooth((n-morphAt)/dur);
  angle+=dt*(24+(250-24)*t);phase+=dt*(.35f+1.1f*t);
  if(angle>720)angle-=360;if(phase>1000)phase-=1000;
  lastT=t;lastAngle=angle;lastPhase=phase;lastAt=n;
 }
 @Override protected void onAttachedToWindow(){super.onAttachedToWindow();frameAt=now();invalidate();}
 @Override protected void onWindowVisibilityChanged(int v){super.onWindowVisibilityChanged(v);invalidate();}
 private static float wave(float x){return .5f+.5f*(float)Math.sin(x);}
 @Override protected void onDraw(Canvas c) {
  boolean animate=Motion.enabled(getContext());
  if (animate) step();
  else t=toT;
  float size=Math.min(getWidth(),getHeight());
  c.save();
  c.translate((getWidth()-size)/2,(getHeight()-size)/2);
  c.scale(size/100,size/100);

  // Soft light behind the cookie; it only breathes during a search.
  paint.setStyle(Paint.Style.FILL);
  paint.setShader(halo);
  paint.setAlpha(animate ? Math.round(30+t*(26+16*wave(phase*2.4f))) : 34);
  c.drawCircle(50,50,50,paint);
  paint.setShader(null);
  paint.setAlpha(255);
  paint.setColor(UiPalette.ACC);
  float beat=phase*1.15f;int at=(int)beat;float mix=smooth((beat-at)*1.7f-.35f);
  int from=at%LOBES.length,next=(at+1)%LOBES.length;
  Scallop.trace(cookie,50,50,47,LOBES[from],DEPTH[from]*(1-mix)*t,LOBES[next],DEPTH[next]*mix*t,12,.045f*(1-t));
  c.save();
  c.rotate(animate ? angle*.35f : 0,50,50);
  c.drawPath(cookie,paint);
  c.restore();
  paint.setColor(UiPalette.ON_ACC);
  c.drawCircle(50,50,37,paint);
  c.scale(.84f,.84f,50,50);

  // The kit, launcher and web use the same 32-unit button symbol.
  paint.setStyle(Paint.Style.STROKE);
  paint.setStrokeCap(Paint.Cap.ROUND);
  paint.setStrokeWidth(2.55f*UNIT);
  paint.setColor(UiPalette.ACC);
  paint.setAlpha(Math.round(255-156*t));
  c.drawArc(16,16,84,84,-16-29*t,302+58*t,false,paint);

  if (t>0) {
   // Keep the sweep and glint in local coordinates so no shaders are allocated per frame.
   c.save();
   c.rotate(animate ? angle : -112,50,50);
   paint.setShader(sweep);
   paint.setAlpha(Math.round(255*t));
   c.drawCircle(50,50,34,paint);
   c.rotate(112,50,50);
   paint.setStyle(Paint.Style.FILL);
   paint.setShader(glint);
   c.drawCircle(84,50,9,paint);
   paint.setShader(null);
   paint.setColor(0xffefffff);
   paint.setAlpha(Math.round(255*t));
   c.drawCircle(84,50,2.6f,paint);
   c.restore();
  }

  float scale=1-t*(animate ? .57f+.09f*wave(phase*5f) : .6f);
  c.scale(scale,scale,50,50);
  paint.setStyle(Paint.Style.FILL);
  paint.setAlpha(255);
  paint.setColor(0xff0b776f);
  c.drawCircle(50,52,7.5f*UNIT,paint);
  paint.setShader(disc);
  c.drawCircle(50,50,7.5f*UNIT,paint);
  paint.setShader(null);
  c.restore();
  if(animate && (toT>0||t>0) && isAttachedToWindow() && isShown() && getWindowVisibility()==VISIBLE)
   postInvalidateOnAnimation();
 }
}
