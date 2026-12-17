package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/** The two team buzzers flanking the existing animated ring lamp. This layer
 * is static, decorative and never represents battery or connection state. */
final class KitArtwork extends View {
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final Path cable = new Path();
  private final Shader base = gradient(47,83,0xff47494f,0xff171a21);
  private final Shader blue = gradient(33,57,0xff94deff,0xff2182ed);
  private final Shader pink = gradient(33,57,0xffffa6da,0xffed3180);

  KitArtwork(Context context) {
    super(context);
    setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    cable.moveTo(57,65);
    cable.cubicTo(78,65,82,82,113,77);
    cable.cubicTo(130,74,134,83,153,82);
  }
  private static Shader gradient(int top,int bottom,int from,int to) {
    return new LinearGradient(0,top,0,bottom,from,to,Shader.TileMode.CLAMP);
  }
  @Override protected void onDraw(Canvas c) {
    float scale = Math.min(getWidth()/328f,getHeight()/108f);
    c.save();
    c.translate((getWidth()-328*scale)/2f,(getHeight()-108*scale)/2f);
    c.scale(scale,scale);
    button(c,blue,0xff1b58ac,0xff69c2ff);
    c.translate(328,0);
    c.scale(-1,1);
    button(c,pink,0xff9b205c,0xffff6fa4);
    c.restore();
  }
  private void button(Canvas c, Shader cap, int side, int rim) {
    paint.setStyle(Paint.Style.STROKE);
    paint.setColor(0xff46434a);
    paint.setStrokeWidth(2);
    c.drawPath(cable,paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(0x63000000);
    c.drawOval(12,69,86,88,paint);
    paint.setColor(0xff101217);
    c.drawRoundRect(16,57,82,81,10,10,paint);
    paint.setShader(base);
    c.drawRoundRect(16,50,82,77,10,10,paint);
    paint.setShader(null);
    paint.setColor(0xff45474e);
    c.drawOval(16,44,82,68,paint);
    paint.setColor(0xff090a0d);
    c.drawOval(22,45,76,65,paint);
    paint.setColor(side);
    c.drawRoundRect(26,42,72,59,6,6,paint);
    c.drawOval(26,47,72,62,paint);
    paint.setShader(cap);
    c.drawOval(26,33,72,53,paint);
    paint.setShader(null);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeCap(Paint.Cap.ROUND);
    paint.setStrokeWidth(1.5f);
    paint.setColor(0x99ffffff);
    c.drawArc(29,35,69,50,203,63,false,paint);
    paint.setColor(rim);
    paint.setStrokeWidth(2.2f);
    c.drawLine(40,72,58,72,paint);
  }
}
