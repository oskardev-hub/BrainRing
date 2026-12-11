package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.*;
import android.view.View;

/** Drawn Wi-Fi marks: signal bars, the Wi-Fi glyph and a padlock. No fonts, any density. */
final class WifiArt {
 private WifiArt(){}

 /** Four rising bars; {@code level} (0-4) of them are lit. */
 static final class Bars extends View {
  private final Paint on=new Paint(Paint.ANTI_ALIAS_FLAG),off=new Paint(Paint.ANTI_ALIAS_FLAG);
  private int level;
  Bars(Context c,int level,int lit,int dim){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);on.setColor(lit);off.setColor(dim);this.level=level;}
  void set(int level,int lit){this.level=level;on.setColor(lit);invalidate();}
  /** dBm → 1..4 bars. */
  static int level(int dbm){return dbm>=-55?4:dbm>=-67?3:dbm>=-78?2:1;}
  @Override protected void onDraw(Canvas c){
   float w=getWidth(),h=getHeight(),gap=w*0.10f,bar=(w-gap*3)/4f,r=bar/2f;
   for(int i=0;i<4;i++){
    float top=h*(1f-(i+1)/4f),left=i*(bar+gap);
    c.drawRoundRect(left,top,left+bar,h,r,r,i<level?on:off);
   }
  }
 }

 /** Classic Wi-Fi fan: a dot and three arcs. */
 static final class Glyph extends View {
  private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  private int color;
  Glyph(Context c,int color){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);this.color=color;p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);}
  void tint(int color){this.color=color;invalidate();}
  @Override protected void onDraw(Canvas c){
   float w=getWidth(),h=getHeight(),cx=w/2f,cy=h*0.80f;
   p.setColor(color);p.setStrokeWidth(w*0.085f);
   for(int i=1;i<=3;i++){
    float r=w*0.17f*i+w*0.06f;
    c.drawArc(new RectF(cx-r,cy-r,cx+r,cy+r),225f,90f,false,p);
   }
   p.setStyle(Paint.Style.FILL);c.drawCircle(cx,cy,w*0.07f,p);p.setStyle(Paint.Style.STROKE);
  }
 }

 /** Small padlock for secured networks. */
 static final class Lock extends View {
  private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
  Lock(Context c,int color){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);p.setColor(color);}
  @Override protected void onDraw(Canvas c){
   float w=getWidth(),h=getHeight();
   p.setStyle(Paint.Style.FILL);
   c.drawRoundRect(new RectF(w*0.12f,h*0.46f,w*0.88f,h*0.96f),w*0.14f,w*0.14f,p);
   p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(w*0.14f);
   c.drawArc(new RectF(w*0.26f,h*0.06f,w*0.74f,h*0.82f),180f,180f,false,p);
  }
 }
}
