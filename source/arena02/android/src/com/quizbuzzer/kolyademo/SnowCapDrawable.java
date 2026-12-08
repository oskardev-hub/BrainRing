package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
/** Winter (Dec-Feb): frozen glass. Each panel gets its own, but stable, picture: the seed comes
 * from the panel's position in the view tree and its size, never from a random generator, so a
 * rebuilt screen draws exactly the same thing (no flicker). Common to all: a thin icy edge and
 * a top highlight. Individual: which corner is frosted and how deeply, an optional second
 * frosted corner, 0-2 small six-arm crystals, grain only where the frost lies, and where the
 * highlight is centred. */
final class SnowCapDrawable extends Drawable {
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final float d,radius;private final int seed;
 private Path outline,ring1,ring2;private Shader topLight;
 private final RectF tmp=new RectF();
 private float[] grain;private float[][] fogs;private float[][] stars;private int cw=-1,ch=-1;
 SnowCapDrawable(android.content.Context c,float r,int seed){d=c.getResources().getDisplayMetrics().density;radius=r;this.seed=seed;}
 static float hash(int x,int y){int h=x*374761393+y*668265263;h=(h^(h>>>13))*1274126177;return ((h^(h>>>16))&0xffff)/65535f;}
 private float rnd(int k){return hash(seed,k*97+13);}
 private void build(int w,int h){
  cw=w;ch=h;outline=new Path();outline.addRoundRect(new RectF(0,0,w,h),radius,radius,Path.Direction.CW);
  float i1=.7f*d,i2=2.3f*d;ring1=new Path();ring1.addRoundRect(new RectF(i1,i1,w-i1,h-i1),Math.max(1,radius-i1),Math.max(1,radius-i1),Path.Direction.CW);
  ring2=new Path();ring2.addRoundRect(new RectF(i2,i2,w-i2,h-i2),Math.max(1,radius-i2),Math.max(1,radius-i2),Path.Direction.CW);
  float c0=.2f+.6f*rnd(1);topLight=new LinearGradient(0,0,w,0,new int[]{0x00ffffff,0xaaf2f9ff,0x00ffffff},new float[]{Math.max(0,c0-.28f),c0,Math.min(1,c0+.28f)},Shader.TileMode.CLAMP);
  // one main frosted corner (always) and sometimes a smaller opposite one
  int corner=(int)(rnd(2)*4)%4;float small=Math.min(w,h);
  float depth=Math.min(small*.9f,(30+rnd(3)*46)*d);
  boolean two=rnd(4)>.5f;
  fogs=new float[two?2:1][];
  fogs[0]=new float[]{(corner&1)==0?0:w,(corner&2)==0?0:h,depth,.55f+.35f*rnd(5)};
  if(two)fogs[1]=new float[]{(corner&1)==0?w:0,(corner&2)==0?h:0,depth*(.35f+.25f*rnd(6)),.4f+.3f*rnd(7)};
  // grain only where the frost lies
  float cell=4.5f*d;int nx=(int)(w/cell),ny=(int)(h/cell);float[] t=new float[nx*ny*3];int n=0;
  for(int j=0;j<ny;j++)for(int i=0;i<nx;i++){
   float x=(i+.5f)*cell,y=(j+.5f)*cell;float k=0;
   for(float[] f:fogs){float dx=x-f[0],dy=y-f[1];float q=1-(float)Math.sqrt(dx*dx+dy*dy)/f[2];if(q>k)k=q*f[3];}
   if(k>0&&hash(seed+i*7+3,j*13+5)<.55f*k*k){t[n++]=x+(hash(i,j*3)-.5f)*cell;t[n++]=y+(hash(j,i*5)-.5f)*cell;t[n++]=(.3f+.5f*hash(i+9,j+4))*d;}
  }
  grain=java.util.Arrays.copyOf(t,n);
  // 0-2 small six-arm crystals sitting inside the main frosted corner
  int sc=(int)(rnd(8)*3);stars=new float[sc][];
  for(int k=0;k<sc;k++){float[] f=fogs[0];float fx=f[0]==0?1:-1,fy=f[1]==0?1:-1;
   float off=(10+rnd(9+k)*(depth*.55f/d))*d;float off2=(8+rnd(12+k)*(depth*.4f/d))*d;
   stars[k]=new float[]{f[0]+fx*off,f[1]+fy*off2,(3.2f+rnd(15+k)*3.6f)*d,rnd(18+k)*60};}
 }
 private void crystal(Canvas c,float x,float y,float r,float rot){
  p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(.8f*d);p.setColor(0xffeaf6ff);p.setAlpha(120);
  c.save();c.translate(x,y);c.rotate(rot);
  for(int a=0;a<6;a++){c.drawLine(0,0,0,-r,p);c.drawLine(0,-r*.6f,r*.26f,-r*.82f,p);c.drawLine(0,-r*.6f,-r*.26f,-r*.82f,p);c.rotate(60);}
  c.restore();
 }
 @Override public void draw(Canvas c){
  if(!WeatherState.winter())return;android.graphics.Rect b=getBounds();int w=b.width(),h=b.height();if(w<100*d||h<34*d)return;
  if(w!=cw||h!=ch)build(w,h);
  int save=c.save();c.translate(b.left,b.top);c.clipPath(outline);
  p.setStyle(Paint.Style.FILL);
  for(float[] f:fogs){p.setShader(new RadialGradient(f[0],f[1],f[2],new int[]{(int)(46*f[3])<<24|0xdff0ff,(int)(18*f[3])<<24|0xdff0ff,0x00dff0ff},new float[]{0,.55f,1},Shader.TileMode.CLAMP));c.drawRect(0,0,w,h,p);}
  p.setShader(null);p.setColor(0xffeaf5ff);for(int i=0;i<grain.length;i+=3){p.setAlpha(95);c.drawCircle(grain[i],grain[i+1],grain[i+2],p);}
  for(float[] s:stars)crystal(c,s[0],s[1],s[2],s[3]);
  p.setStyle(Paint.Style.STROKE);p.setColor(0xffd8ecfb);p.setStrokeWidth(1.2f*d);p.setAlpha(70);c.drawPath(ring1,p);p.setStrokeWidth(1.6f*d);p.setAlpha(26);c.drawPath(ring2,p);
  p.setAlpha(255);p.setStrokeWidth(1.1f*d);p.setShader(topLight);c.drawLine(radius*.6f,1.1f*d,w-radius*.6f,1.1f*d,p);p.setShader(null);
  c.restoreToCount(save);
 }
 @Override public void setAlpha(int a){}
 @Override public void setColorFilter(ColorFilter f){p.setColorFilter(f);}
 @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
/** Puts frost on the outer panels of the main screens (rounded backgrounds of view groups). */
final class Winter {
 static void decorate(View v){decorate(v,17);}
 private static void decorate(View v,int path){
  if(!(v instanceof android.view.ViewGroup))return;android.view.ViewGroup g=(android.view.ViewGroup)v;
  if(g.getForeground() instanceof SnowCapDrawable||g.getBackground() instanceof NavCapsuleDrawable)return;
  Drawable bg=g.getBackground();float d=g.getResources().getDisplayMetrics().density;
  if(bg instanceof android.graphics.drawable.LayerDrawable&&((android.graphics.drawable.LayerDrawable)bg).getNumberOfLayers()>0)bg=((android.graphics.drawable.LayerDrawable)bg).getDrawable(0);
  if(bg instanceof android.graphics.drawable.GradientDrawable&&!(g instanceof android.widget.ScrollView)){
   float r=Build.VERSION.SDK_INT>=24?((android.graphics.drawable.GradientDrawable)bg).getCornerRadius():16*d;
   if(r>=10*d){g.setForeground(new SnowCapDrawable(g.getContext(),r,path));return;}
  }
  for(int i=0;i<g.getChildCount();i++)decorate(g.getChildAt(i),path*31+i+1);
 }
}
