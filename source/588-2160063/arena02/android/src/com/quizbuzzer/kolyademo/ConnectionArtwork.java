package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
/**
 * The BrainRing lamp seen from the front: a ring of light that is alive even at rest.
 * Idle: the ring breathes and a soft wave of light drifts around its segments.
 * Searching: a comet with a fading tail circles the ring, sonar ripples leave the core and the
 * glow pulses. The two looks cross-fade through one morph value, so the ring never snaps.
 * Animations run only when system animations are enabled.
 */
final class ConnectionArtwork extends View {
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private float angle=-90,t,phase;private boolean scanning;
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
  scanning=value;float to=value?1f:0f;
  if(!Motion.enabled(getContext())){t=fromT=toT=to;lastT=t;invalidate();return;}
  if(toT==to&&morphAt>0)return;
  fromT=t;toT=to;morphAt=now();invalidate();
 }
 private boolean live(){return isAttachedToWindow()&&getWindowVisibility()==VISIBLE&&Motion.enabled(getContext());}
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
 protected void onDraw(Canvas c){
  if(Motion.enabled(getContext()))step();
  float w=getWidth(),h=getHeight(),size=Math.min(w,h);c.save();c.translate((w-size)/2,(h-size)/2);c.scale(size/100,size/100);
  float breath=wave(phase*2.4f);
  // glow: breathes at rest, pulses harder while searching
  int glow=Math.min(255,Math.round(0x44+0x1c*breath+0x28*t*wave(phase*4.2f)));
  int edge=0x00ffb224;
  // The paint is shared between frames: its alpha must be reset, or the glow inherits the last
  // (near-zero) alpha of the previous frame's core dot and only lights up once t reaches 0.
  paint.setAlpha(255);
  paint.setShader(new RadialGradient(50,50,50,new int[]{(glow<<24)|0xffb224,((glow*3/4)<<24)|0xffb224,edge},new float[]{0f,.66f,1f},Shader.TileMode.CLAMP));paint.setStyle(Paint.Style.FILL);c.drawCircle(50,50,50,paint);paint.setShader(null);
  // sonar ripples leaving the core while searching
  if(t>0){
   paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1.6f);
   for(int k=0;k<3;k++){
    float p=(phase*.55f+k/3f)%1f;float r=22+p*28;
    paint.setColor(UiPalette.ACC);paint.setAlpha(Math.round(110*t*(1-p)*(1-p)));c.drawCircle(50,50,r,paint);
   }
  }
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
  paint.setStrokeWidth(7);paint.setColor(0xff2a2d35);c.drawCircle(50,50,34,paint);
  // The twelve segments are always there as the lamp's body; only the travelling wave of light
  // fades with the morph. A cross-fade of two full layers made the ring go dim for half a second.
  for(int i=0;i<12;i++){
   float a=i*30-90+6;
   float lit=wave((float)Math.toRadians(i*30)-phase*1.8f);
   int alpha=Math.round(96+159*lit*lit*(1-t));
   paint.setColor(UiPalette.ACC);paint.setAlpha(alpha);paint.setStrokeWidth(7);
   c.drawArc(16,16,84,84,a,18,false,paint);
  }
  // searching look: comet with a fading tail and a bright head
  if(t>0){
   c.save();c.rotate(angle,50,50);
   paint.setShader(new SweepGradient(50,50,new int[]{0x00ffb224,0x00ffb224,UiPalette.ACC,UiPalette.ACC,0x00ffb224},new float[]{0f,.02f,.31f,.312f,.313f}));
   paint.setAlpha(Math.round(255*t));paint.setStrokeWidth(7);c.drawCircle(50,50,34,paint);paint.setShader(null);
   c.restore();
   double ha=Math.toRadians(angle+.3115f*360);float hx=50+34*(float)Math.cos(ha),hy=50+34*(float)Math.sin(ha);
   paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);
   paint.setShader(new RadialGradient(hx,hy,9,new int[]{Color.argb(Math.round(190*t),255,236,190),0x00ffb224},null,Shader.TileMode.CLAMP));c.drawCircle(hx,hy,9,paint);paint.setShader(null);
   paint.setColor(0xffffefc4);paint.setAlpha(Math.round(255*t));c.drawCircle(hx,hy,2.6f,paint);
  }
  // core: a quiet disc; while searching a small heart-beat dot pulses in the middle
  paint.setStyle(Paint.Style.FILL);paint.setColor(0xff1c1f26);paint.setAlpha(255);c.drawCircle(50,50,22,paint);
  if(t>0){float pulse=wave(phase*5f);paint.setColor(UiPalette.ACC);paint.setAlpha(Math.round(255*t*(.35f+.65f*pulse)));c.drawCircle(50,50,3.2f+2.2f*pulse*t,paint);}
  c.restore();
  if(live())postInvalidateOnAnimation();
 }
}
