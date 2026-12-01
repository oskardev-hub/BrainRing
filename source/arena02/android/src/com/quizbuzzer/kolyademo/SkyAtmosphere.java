package com.quizbuzzer.kolyademo;
import android.graphics.*;
import java.util.Random;
/** A quiet landscape seen through a window, with separate sky, cloud, distant land and wet-light planes. */
final class SkyAtmosphere {
 final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
 final Matrix matrix=new Matrix();
 final RectF cloudRect=new RectF();
 LinearGradient horizon;int horizonHeight=-1,horizonMid,horizonLow;
 final android.util.LruCache<Integer,PorterDuffColorFilter> filters=new android.util.LruCache<>(24);
 static final int[] RAINBOW={0xffd98575,0xffdcb17c,0xffe2dca2,0xffa8c9a1,0xff8db5d0,0xffa6a1c5};
 final RadialGradient light=new RadialGradient(0,0,1,new int[]{0xffffffff,0x99ffffff,0x20ffffff,0},new float[]{0,.30f,.76f,1},Shader.TileMode.CLAMP);
 final Path farHill=new Path(),nearHill=new Path();
 private static final class CloudCache{static final Bitmap TEXTURE=clouds();}
 final Bitmap cloudTexture=CloudCache.TEXTURE;
 final float[] bx=new float[36],by=new float[36],br=new float[36];
 float time,windX,windY,offset;
 int lastW,lastH;
 SkyAtmosphere(){Random r=new Random(7812);for(int i=0;i<bx.length;i++){bx[i]=r.nextFloat();by[i]=.60f+r.nextFloat()*.35f;br[i]=.8f+r.nextFloat()*4;}}
 static float hash(int x,int y,int seed){int h=x*374761393+y*668265263+seed*1274126177;h=(h^(h>>>13))*1274126177;return ((h^(h>>>16))&65535)/65535f;}
 static float n(float x,float y,int seed){int i=(int)Math.floor(x),j=(int)Math.floor(y);float u=x-i,v=y-j;u=u*u*(3-2*u);v=v*v*(3-2*v);return WeatherBackdrop.mix(WeatherBackdrop.mix(hash(i,j,seed),hash(i+1,j,seed),u),WeatherBackdrop.mix(hash(i,j+1,seed),hash(i+1,j+1,seed),u),v);}
 static Bitmap clouds(){int w=384,h=160;int[] a=new int[w*h];float[] f=new float[w*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++){float u=x/(float)w,v=y/(float)h;float z=.55f*n(u*5,v*3,8)+.25f*n(u*12,v*7,19)+.13f*n(u*26,v*15,23)+.07f*n(u*50,v*31,32);float e=(float)Math.sin(Math.PI*u)*(float)Math.sin(Math.PI*v);f[y*w+x]=WeatherState.clamp((z-.29f)*2.9f,0,1)*(float)Math.pow(e,.4);}
  for(int y=0;y<h;y++)for(int x=0;x<w;x++){int i=y*w+x;float z=f[i];float slope=f[Math.max(0,y-2)*w+x]-f[Math.min(h-1,y+2)*w+x];int c=WeatherBackdrop.color(0xff536779,0xffc9d3db,WeatherState.clamp(.36f+slope*3,0,1));a[i]=(c&0xffffff)|(Math.round(z*z*230)<<24);}return Bitmap.createBitmap(a,w,h,Bitmap.Config.ARGB_8888);}
 void advance(float dt,float x,float y){time+=dt;windX=x;windY=y;offset+=dt*x*.12f;}
 void glow(Canvas c,float x,float y,float rx,float ry,int color,float alpha){
  if(alpha<=0)return;matrix.reset();matrix.setScale(rx,ry);matrix.postTranslate(x,y);light.setLocalMatrix(matrix);
  p.setShader(light);PorterDuffColorFilter filter=filters.get(color);if(filter==null){filter=new PorterDuffColorFilter(color,PorterDuff.Mode.SRC_IN);filters.put(color,filter);}p.setColorFilter(filter);p.setAlpha((int)WeatherState.clamp(alpha,0,255));c.drawRect(x-rx,y-ry,x+rx,y+ry,p);p.setShader(null);p.setColorFilter(null);
 }
 void hills(int w,int h){if(w==lastW&&h==lastH)return;lastW=w;lastH=h;farHill.reset();nearHill.reset();for(int j=0;j<2;j++){Path path=j==0?farHill:nearHill;float base=j==0?.76f:.85f;path.moveTo(0,h);path.lineTo(0,h*base);for(int i=0;i<=64;i++){float x=i/64f;float y=base+(float)(.035*Math.sin(x*10+j)+.026*Math.sin(x*21+2*j)+.009*Math.sin(x*45+j));path.lineTo(x*w,y*h);}path.lineTo(w,h);path.close();}}
 void draw(Canvas c,int w,int h,float day,float cloud,float rain,float snow,float fog,float clear,float autumn,float density,float wet,float bow,float known){
  float dim=WeatherState.clamp(cloud*.72f+rain*.4f,0,1),sun=day*(1-dim),night=1-day;
  // No aurora or unrelated colored patches; one diffuse source of light.
  glow(c,w*.76f,h*.14f,w*.78f,h*.34f,WeatherBackdrop.color(0xffa0b4c5,0xfff9e3bd,day),36+sun*115+night*18*(1-dim));
  if(known>0&&cloud>0){for(int i=0;i<3;i++){float ww=w*(1.50f+i*.42f),hh=h*(.20f+i*.06f);float drift=(float)Math.sin(time*.026+i*2.3)*w*.12f+(float)Math.sin(offset*.0008f)*w*.08f;float x=-ww*.33f+drift+(i%2)*w*.32f;float y=h*(.035f+i*.14f);p.setAlpha((int)(known*dim*(95+day*65-i*10)));cloudRect.set(x,y,x+ww,y+hh);c.drawBitmap(cloudTexture,null,cloudRect,p);}}
  // Soft natural rainbow, an artistic indication of possible conditions, not a forecast of an observed rainbow.
  if(bow>0){c.save();float r=w*.87f,cx=w*.76f,cy=h*.52f;int[] colors=RAINBOW;p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w*.013f);for(int i=0;i<colors.length;i++){float rr=r-i*w*.011f;p.setColor(colors[i]);p.setAlpha((int)(bow*104));c.drawArc(cx-rr,cy-rr,cx+rr,cy+rr,195,140,false,p);}p.setStyle(Paint.Style.FILL);c.restore();}
  // The horizon is an atmospheric depth plane, not a drawn mountain landscape.
  float groundY=h*.81f;
  int mid=WeatherBackdrop.color(0xff15232b,0xff536c62,day),low=WeatherBackdrop.color(0xff09161d,0xff263e38,day);
  if(horizon==null||horizonHeight!=h||horizonMid!=mid||horizonLow!=low){horizon=new LinearGradient(0,groundY-h*.13f,0,h,new int[]{0,mid,low},new float[]{0,.58f,1},Shader.TileMode.CLAMP);horizonHeight=h;horizonMid=mid;horizonLow=low;}p.setShader(horizon);
  p.setAlpha(160);c.drawRect(0,groundY-h*.13f,w,h,p);p.setShader(null);
  if(wet>0||rain>0){float damp=Math.max(wet,rain*.8f);for(int i=0;i<bx.length;i++){float x=bx[i]*w,y=h*(.80f+.075f*(by[i]-.60f));float radius=br[i]*density;float a=damp*(.20f+night*.80f);
   glow(c,x,y,radius*2.8f,radius*2.1f,0xffe7c18f,a*65);
   glow(c,x,y+radius*3,radius*1.3f,radius*7.8f,0xffd4b390,a*35);
  }
   glow(c,w*.57f,h*.91f,w*.68f,h*.13f,WeatherBackdrop.color(0xffc0a489,0xffb4cbd0,day),damp*32);
  }
  if(fog>0){glow(c,w*.3f,h*.52f,w*1.4f,h*.19f,0xffc3cfd3,fog*110);glow(c,w*.75f,h*.75f,w*1.5f,h*.17f,0xffc3cfd3,fog*95);}
 }
}
