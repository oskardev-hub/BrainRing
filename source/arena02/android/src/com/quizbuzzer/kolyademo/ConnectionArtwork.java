package com.quizbuzzer.kolyademo;
import android.content.Context;import android.graphics.*;import android.view.View;
/** Bluetooth emblem used by the connection sheet. */
final class ConnectionArtwork extends View {
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 ConnectionArtwork(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);WeatherTheme t=WeatherTheme.of(c);if(t!=null)t.track(this);}
 protected void onDraw(Canvas c){
  float w=getWidth(),h=getHeight(),size=Math.min(w,h);c.save();c.translate((w-size)/2,(h-size)/2);c.scale(size/72,size/72);
  WeatherTheme theme=WeatherTheme.of(getContext());
  paint.setStyle(Paint.Style.FILL);paint.setShader(new RadialGradient(36,36,36,new int[]{WeatherTheme.alpha(theme==null?0xff5c9dff:theme.accent,110),0},null,Shader.TileMode.CLAMP));c.drawCircle(36,36,36,paint);paint.setShader(null);
  paint.setColor(theme==null?0xff34486b:theme.soft);c.drawCircle(36,36,28,paint);
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(1);paint.setColor(WeatherTheme.alpha(theme==null?0xff9abaff:theme.accent,150));c.drawCircle(36,36,32,paint);
  paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(2.8f);paint.setStrokeCap(Paint.Cap.ROUND);paint.setStrokeJoin(Paint.Join.ROUND);paint.setColor(theme==null?0xffdbeaff:theme.accent);
  Path p=new Path();p.moveTo(27,24);p.lineTo(46,45);p.lineTo(36,54);p.lineTo(36,18);p.lineTo(46,27);p.lineTo(27,48);c.drawPath(p,paint);c.restore();
 }
}
