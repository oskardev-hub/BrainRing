package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import java.util.Random;
/** Decorative canvas behind the entire root; never intercepts input or lays out the UI. */
final class WeatherBackdrop extends View {
 static final int MAX=190, LEAF=7, WIND=8, STAR=9;
 static final class Particle {float x,y,z,angle,phase,alpha,dx,dy;int kind=-1;}
 final Particle[] pool=new Particle[MAX];final Random random=new Random();final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 final SkyAtmosphere sky=new SkyAtmosphere();final Path leaf=new Path();WeatherState state=WeatherState.fallback(); SeasonPalette calendar;boolean active,obscured;long last;long lastPalette=-1000,lastMotionCheck=-1000;boolean motionAllowed=true;float time,day,cloud,wx,wy,precip;float atmosphere,season,wetGround,bow,known;final float[] tone=new float[7];
 final int[] seen=new int[10],targets=new int[10];final RadialGradient mist=new RadialGradient(0,0,1,new int[]{0x1ca6c0cd,0x00a6c0cd},null,Shader.TileMode.CLAMP);float density;int width,height;int topColor,bottomColor;LinearGradient gradient;
 WeatherBackdrop(Context c){super(c);density=getResources().getDisplayMetrics().density;for(int i=0;i<MAX;i++)pool[i]=new Particle();day=state.day?1:0;known=state.known?1:0;tone[state.kind]=1;season=state.autumn?1:0;setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);setClickable(false);setFocusable(false);FrameRatePolicy.decorative(this);
  refreshSeason();
  leaf.moveTo(-5,0);leaf.cubicTo(-3,-4,3,-4,5,0);leaf.cubicTo(3,4,-3,3,-5,0);leaf.close();
 }
 void setWeather(WeatherState s){state=s;invalidate();}
 void refreshSeason(){
  calendar=SeasonPalette.current();
  WeatherTheme theme=WeatherTheme.of(getContext());
  if(theme!=null)theme.calendar(calendar);
 }
 void obscured(boolean value){if(obscured==value)return;obscured=value;last=0;invalidate();}
 private final Runnable seasonTick=new Runnable(){
  @Override public void run(){if(active){refreshSeason();invalidate();postDelayed(this,60*60*1000L);}}
 };
 void running(boolean on){
  active=on;last=0;lastMotionCheck=-1000;removeCallbacks(seasonTick);
  if(on){refreshSeason();postDelayed(seasonTick,60*60*1000L);}
  invalidate();
 }
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){width=w;height=h;gradient=null;for(Particle p:pool){p.kind=-1;p.alpha=0;}}
 float rnd(float a,float b){return a+random.nextFloat()*(b-a);}
 static float mix(float a,float b,float t){return a+(b-a)*t;}
 static int color(int a,int b,float k){k=WeatherState.clamp(k,0,1);return Color.rgb(Math.round(mix(Color.red(a),Color.red(b),k)),Math.round(mix(Color.green(a),Color.green(b),k)),Math.round(mix(Color.blue(a),Color.blue(b),k)));}
 int want(int k){switch(k){case WeatherState.RAIN:case WeatherState.STORM:return 20+Math.round(130*state.amount);case WeatherState.SNOW:return 16+Math.round(95*state.amount);case WeatherState.HAIL:return 8+Math.round(70*state.amount);case LEAF:return state.autumn&&state.wind>=9&&state.kind!=WeatherState.HAIL&&state.kind!=WeatherState.STORM&&state.amount<.35f?Math.min(13,2+(int)(state.wind/5)):0;case WIND:return state.wind>=10&&state.amount<.35f?Math.min(14,3+(int)(state.wind/5)):0;case STAR:return !state.day&&state.kind==WeatherState.CLEAR?34:0;default:return 0;}}
 int desired(int k){
  int weather=state.known&&(k==state.kind&&k>=WeatherState.RAIN&&k!=WeatherState.FOG||k>=LEAF)?want(k):0;
  if(k==WeatherState.SNOW)return Math.max(weather,Math.round(16*calendar.winter));
  if(k==LEAF)return Math.max(weather,Math.round(5*calendar.autumn));
  return weather;
 }
 void spawn(Particle p,int k,boolean initial){p.kind=k;p.z=rnd(.35f,1.45f);p.x=rnd(0,width);p.y=initial||k==STAR?rnd(0,height):-rnd(0,60*density);p.angle=rnd(0,360);p.phase=rnd(0,6.283f);p.dx=p.dy=0;p.alpha=0;}
 void step(float dt){
  time+=dt;float fade=1-(float)Math.exp(-dt*.75);day=mix(day,state.day?1:0,fade);cloud=mix(cloud,state.cloud,fade);precip=mix(precip,state.amount,fade);wetGround=mix(wetGround,state.wetGround,fade);bow=mix(bow,state.rainbow,fade);known=mix(known,state.known?1:0,fade);season=mix(season,state.autumn&&state.amount<.2f?1:0,fade);for(int k=0;k<tone.length;k++)tone[k]=mix(tone[k],k==state.kind?1:0,fade);
  float g=(state.gust-state.wind)*(.5f+.3f*(float)Math.sin(time*.47)+.2f*(float)Math.sin(time*1.09));
  float speed=state.wind+g,dir=state.direction+8*(float)Math.sin(time*.34)+4*(float)Math.sin(time*.91);
  wx=mix(wx,WeatherState.vx(dir,speed)*2.5f,fade);wy=mix(wy,WeatherState.vy(dir,speed)*.5f,fade);sky.advance(dt,wx,wy);
  java.util.Arrays.fill(seen,0);for(int k=0;k<targets.length;k++)targets[k]=desired(k);for(Particle p:pool)if(p.kind>=0){boolean keep=seen[p.kind]++<targets[p.kind];p.alpha=mix(p.alpha,keep?1:0,fade);if(!keep&&p.alpha<.015f){p.kind=-1;p.alpha=0;}}
  for(int k=2;k<=9;k++){int need=targets[k]-seen[k];if(need<=0)continue;for(Particle p:pool)if(p.kind<0&&need>0){spawn(p,k,time<.15f);need--;}}
  for(Particle p:pool){if(p.kind<0||p.kind==STAR)continue;float swirl=(float)Math.sin(time*(p.kind==WeatherState.SNOW?.8:1.2)+p.phase)*((p.kind==WeatherState.SNOW||p.kind==LEAF)?15:3);
   float base=p.kind==WeatherState.RAIN||p.kind==WeatherState.STORM?235:p.kind==WeatherState.HAIL?210:p.kind==WeatherState.SNOW?37:p.kind==LEAF?22:4;
   float vx=(wx+swirl)*p.z,vy=(Math.max(10,base+state.wind*(p.kind==WeatherState.RAIN||p.kind==WeatherState.STORM?1.8f:.35f)+wy))*p.z;
   p.dx=mix(p.dx,vx,Math.min(1,dt*3));p.dy=mix(p.dy,vy,Math.min(1,dt*3));p.x+=p.dx*dt*density;p.y+=p.dy*dt*density;p.angle+=dt*(p.kind==LEAF?36:5)*p.z;
   float pad=45*density;if(p.x>width+pad)p.x=-pad;if(p.x<-pad)p.x=width+pad;if(p.y>height+pad){p.y=-rnd(5,80)*density;p.x=rnd(0,width);}
  }
 }
 @Override protected void onDraw(Canvas c){super.onDraw(c);if(width<=0||height<=0)return;long now=SystemClock.uptimeMillis();if(now-lastMotionCheck>=1000){motionAllowed=Motion.enabled(getContext());lastMotionCheck=now;}boolean animate=active&&!obscured&&getWindowVisibility()==VISIBLE&&motionAllowed;float dt=last==0?1f/60f:Math.min(.06f,Math.max(0,(now-last)/1000f));last=now;
  if(animate)step(dt);else if(active&&!obscured&&!motionAllowed){day=state.day?1:0;cloud=state.cloud;wetGround=state.wetGround;bow=state.rainbow;known=state.known?1:0;season=state.autumn&&state.amount<.2f?1:0;for(int k=0;k<tone.length;k++)tone[k]=k==state.kind?1:0;
  java.util.Arrays.fill(seen,0);for(Particle p:pool)if(p.kind>=0){if(seen[p.kind]++>=desired(p.kind)){p.kind=-1;p.alpha=0;}else p.alpha=1;}
  for(int k=2;k<=9;k++){int need=desired(k)-seen[k];for(Particle p:pool)if(need>0&&p.kind<0){spawn(p,k,true);p.alpha=1;p.dx=WeatherState.vx(state.direction,state.wind)*2.5f*p.z;p.dy=235*p.z;need--;}}
  }
  int top=color(0xff0d1725,0xff3a6075,day),bottom=color(0xff15232b,0xff536b69,day);
  float wet=tone[WeatherState.RAIN]+tone[WeatherState.STORM]+tone[WeatherState.HAIL];float ice=tone[WeatherState.SNOW];float fog=tone[WeatherState.FOG];
  top=color(top,0xff24333f,Math.min(1,wet*.68f+cloud*.38f));bottom=color(bottom,0xff192e33,wet*.75f);
  top=color(top,0xff526678,ice*.72f);bottom=color(bottom,0xff3a4b55,ice*.72f);
  top=color(top,0xff526166,fog*.85f);bottom=color(bottom,0xff49595a,fog*.8f);
  top=color(top,0xff677a80,wetGround*day*.23f);bottom=color(bottom,0xff304b40,wetGround*day*.30f);
  top=color(calendar.top,top,.16f);
  bottom=color(calendar.bottom,bottom,.12f);
  int hue=color(0xffb5c5d2,0xffd7e4e5,day);hue=color(hue,0xffaac8d3,wet);hue=color(hue,0xffdce9ee,ice);hue=color(hue,0xffc4d2cd,fog);
  hue=color(hue,0xffd8d2b9,wetGround*day*.55f);
  float shine=.5f+.5f*(float)Math.sin(time*.18f);
  MainActivity host=getContext() instanceof MainActivity?(MainActivity)getContext():null;
  boolean scrolling=host!=null&&host.mainScroll instanceof EdgeFadeScrollView&&((EdgeFadeScrollView)host.mainScroll).isScrolling(now);
  // Dynamic surfaces change slowly. Do not restyle every control on every weather frame.
  if(host!=null&&!obscured&&(!animate||(!scrolling&&now-lastPalette>=200))){
   lastPalette=now;
   if(host.weatherTheme.update(top,bottom,hue,shine)){
    if(host.navigationBackground!=null)host.navigationBackground.invalidateSelf();
    if(host.root!=null&&host.root.getParent() instanceof View)((View)host.root.getParent()).invalidate();
   }
  }

  if(gradient==null||topColor!=top||bottomColor!=bottom){topColor=top;bottomColor=bottom;gradient=new LinearGradient(0,0,width*.45f,height,top,bottom,Shader.TileMode.CLAMP);}
  paint.setShader(gradient);paint.setAlpha(255);c.drawRect(0,0,width,height,paint);paint.setShader(null);
  sky.draw(c,width,height,day,cloud,wet,ice,fog,tone[WeatherState.CLEAR],season,density,wetGround,bow,known);
  for(Particle p:pool){if(p.kind<0||p.alpha<.02f)continue;float a=p.alpha*p.z;paint.setStrokeWidth(Math.max(.45f,p.z*.85f)*density);
   switch(p.kind){
    case WeatherState.RAIN:case WeatherState.STORM:paint.setColor(Color.argb((int)Math.min(140,87*a),170,211,238));c.drawLine(p.x,p.y,p.x-p.dx*.075f*density,p.y-p.dy*.075f*density,paint);break;
    case WeatherState.SNOW:{float al=Math.min(1,p.alpha)*(.35f+.5f*Math.min(1,p.z));
     if(p.z>1.18f){float r=(3.2f+(p.z-1.18f)*7f)*density;paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeWidth(.9f*density);paint.setColor(Color.argb((int)(150*al),236,245,255));
      c.save();c.translate(p.x,p.y);c.rotate(p.angle);for(int k=0;k<6;k++){c.drawLine(0,0,0,-r,paint);c.drawLine(0,-r*.55f,r*.28f,-r*.78f,paint);c.drawLine(0,-r*.55f,-r*.28f,-r*.78f,paint);c.rotate(60);}c.restore();}
     else if(p.z>.8f){paint.setColor(Color.argb((int)(150*al),240,247,255));c.drawCircle(p.x,p.y,(1.1f+p.z*.9f)*density,paint);}
     else{paint.setColor(Color.argb((int)(85*al),220,235,250));c.drawCircle(p.x,p.y,(.7f+p.z*.6f)*density,paint);}
     break;}
    case WeatherState.HAIL:paint.setColor(Color.argb((int)Math.min(200,132*a),225,242,255));c.drawCircle(p.x,p.y,1.4f*p.z*density,paint);break;
    case LEAF:c.save();c.translate(p.x,p.y);c.rotate(p.angle);c.scale(p.z*density,p.z*density);paint.setColor(Color.argb((int)Math.min(195,130*a),201,142,65));c.drawPath(leaf,paint);c.restore();break;
    case WIND:paint.setColor(Color.argb((int)Math.min(85,45*a),192,220,223));c.drawLine(p.x,p.y,p.x-p.dx*.24f*density,p.y-p.dy*.24f*density,paint);break;
    case STAR:paint.setColor(Color.argb((int)(p.alpha*(55+35*Math.sin(time*.48+p.phase))),203,222,233));c.drawCircle(p.x,p.y,.9f*p.z*density,paint);break;
   }}
  if(animate)postInvalidateOnAnimation();
 }
}
