package com.quizbuzzer.kolyademo;
import android.graphics.*;import android.graphics.drawable.Drawable;
final class AmbientBackground extends Drawable {
 private final Paint paint=new Paint();
 public void draw(Canvas c){paint.setColor(UiPalette.BG);c.drawRect(getBounds(),paint);}
 public void setAlpha(int a){}public void setColorFilter(ColorFilter f){}public int getOpacity(){return PixelFormat.OPAQUE;}
}
