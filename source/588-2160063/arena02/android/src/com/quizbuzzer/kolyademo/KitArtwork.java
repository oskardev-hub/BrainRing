package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Density-independent engraved buzzer, drawn once when the entry page is laid out. */
final class KitArtwork extends View {
 private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path path=new Path();
 private final RectF bounds=new RectF();
 private final Shader shell=new LinearGradient(70,0,290,0,
     new int[]{0xff191722,0xff393646,0xff191725,0xff0e0d14,0xff292632},
     new float[]{0,.21f,.42f,.81f,1},Shader.TileMode.CLAMP);
 private final Shader plate=new LinearGradient(128,63,202,179,0xff535063,0xff201e2d,Shader.TileMode.CLAMP);
 private final Shader cap=new RadialGradient(160,59,96,0xfff8ffc7,0xffc8fa36,Shader.TileMode.CLAMP);
 private final Shader lip=new LinearGradient(107,91,255,91,
     new int[]{0xffafdd1e,0xffe1fa6b,0xff8db51a,0xff728d13},null,Shader.TileMode.CLAMP);
 KitArtwork(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
 private void ink(int color){p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);}
 private void wire(Canvas c,int color,float width,float dy) {
  path.reset();path.moveTo(238,110+dy);path.cubicTo(327,90+dy,260,43+dy,334,36+dy);
  path.cubicTo(375,32+dy,360,60+dy,390,57+dy);
  ink(color);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(width);c.drawPath(path,p);
 }
 private void spark(Canvas c,float x,float y,float size,int color){
  c.save();c.translate(x,y);c.scale(size,size);
  path.reset();path.moveTo(0,-1);path.quadTo(.09f,-.09f,1,0);path.quadTo(.09f,.09f,0,1);
  path.quadTo(-.09f,.09f,-1,0);path.quadTo(-.09f,-.09f,0,-1);path.close();
  ink(color);c.drawPath(path,p);c.restore();
 }
 /**
  * The picture never changes, but it takes some seven hundred shapes under a rounded clip. Drawing
  * them again in every frame of a page change is slow, so they are painted once per size.
  */
 private Bitmap picture;
 @Override protected void onDraw(Canvas c){
  int w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
  if(picture==null||picture.getWidth()!=w||picture.getHeight()!=h){
   picture=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
   picture.setDensity(Bitmap.DENSITY_NONE); // Pixel for pixel, whatever display size is chosen in Android.
   paint(new Canvas(picture),w,h);
  }
  c.drawBitmap(picture,0,0,null);
 }
 @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();picture=null;}
 private void paint(Canvas c,float w,float h){
  c.save();
  path.reset();bounds.set(0,0,w,h);
  float corner=Math.min(28*getResources().getDisplayMetrics().density,Math.min(w,h)*.25f); // as the panels
  path.addRoundRect(bounds,corner,corner,Path.Direction.CW);c.clipPath(path);
  c.drawColor(UiPalette.IRIS);
  float s=Math.min(w/360f,h/256f);
  c.translate(w*.5f-180*s,h*.5f-128*s);c.scale(s,s);
  ink(0x42665bb3);
  float dx=w/(2*s),dy=h/(2*s);
  for(float y=128-dy+8;y<128+dy;y+=12)
   for(float x=180-dx+8;x<180+dx;x+=12)c.drawCircle(x,y,.9f,p);
  ink(0x526957b6);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(.9f);
  for(int i=0;i<4;i++)c.drawOval(40-i*23,78-i*10,320+i*23,226+i*10,p);
  c.save();c.rotate(-8,180,128);
  ink(0x387060c1);c.drawOval(74,102,304,218,p);
  wire(c,0x44675faf,10,6);wire(c,0xff191824,9,0);wire(c,0xff444053,2,-2);
  ink(0xff0f0d1c);c.drawRoundRect(72,117,288,154,8,8,p);c.drawOval(72,104,288,206,p);
  p.setShader(shell);c.drawRect(72,115,288,152,p);c.drawOval(72,98,288,202,p);
  ink(0xff101018);c.drawOval(72,64,288,176,p);
  p.setShader(plate);c.drawOval(72,60,288,172,p);
  ink(0xff86819b);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);
  c.drawArc(73,61,287,171,113,109,false,p);
  ink(0xff141320);c.drawOval(88,69,272,162,p);
  ink(0xff09090e);c.drawOval(94,68,266,156,p);
  ink(0xff444237);c.drawOval(99,70,261,151,p);
  ink(0xffa3cd27);p.setShader(lip);c.drawRect(102,87,258,111,p);c.drawOval(102,70,258,149,p);
  p.setShader(cap);c.drawOval(102,45,258,129,p);
  ink(0xfff6ffcd);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(2.2f);
  c.drawArc(104,47,256,128,146,130,false,p);
  c.save();c.translate(180,88);c.scale(1,.56f);
  ink(0xff1a1c12);p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeWidth(7);
  c.drawArc(-32,-32,32,32,-16,302,false,p);p.setStyle(Paint.Style.FILL);c.drawCircle(0,0,17,p);
  c.restore();
  ink(UiPalette.ACC);c.drawRoundRect(161,182,199,187,2.5f,2.5f,p);
  ink(0xff090911);p.setStrokeWidth(2.5f);for(int i=0;i<7;i++)c.drawLine(211+6*i,181-i*1.5f,211+6*i,190-i*1.5f,p);
  c.restore();
  spark(c,44,84,15,UiPalette.ON_IRIS);spark(c,65,58,7,0xffffffff);
  spark(c,312,163,18,0xfffbfaff);spark(c,330,139,7,UiPalette.ON_IRIS);
  ink(UiPalette.ON_IRIS);p.setStrokeWidth(4);p.setStrokeCap(Paint.Cap.ROUND);
  c.drawLine(90,52,74,39,p);c.drawLine(108,40,101,22,p);c.drawLine(131,32,133,16,p);
  c.restore();
 }
}
