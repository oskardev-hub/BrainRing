package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.*;

/** Frosted backdrop from the content behind the capsule. No blur is applied to its controls. */
class GlassDrawable extends Drawable implements View.OnAttachStateChangeListener, ViewTreeObserver.OnScrollChangedListener, ViewTreeObserver.OnPreDrawListener {
  final View source,target;final float radius;
  final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
  final Path clip=new Path();
  Bitmap sample;boolean dirty=true;long captured=-1000;
  GlassDrawable(View source,View target,float radius){this.source=source;this.target=target;this.radius=radius;target.addOnAttachStateChangeListener(this);if(target.isAttachedToWindow())onViewAttachedToWindow(target);}
  public void onViewAttachedToWindow(View v){target.getViewTreeObserver().addOnScrollChangedListener(this);target.getViewTreeObserver().addOnPreDrawListener(this);dirty=true;target.invalidate();}
  public void onViewDetachedFromWindow(View v){ViewTreeObserver tree=target.getViewTreeObserver();if(tree.isAlive()){tree.removeOnScrollChangedListener(this);tree.removeOnPreDrawListener(this);}if(sample!=null){sample.recycle();sample=null;}}
  public void onScrollChanged(){dirty=true;target.invalidate();}
  public boolean onPreDraw(){if(source.isDirty()&&SystemClock.uptimeMillis()-captured>=66){dirty=true;target.invalidate();}return true;}
  private void capture(){
    int w=Math.max(1,(getBounds().width()+7)/8),h=Math.max(1,(getBounds().height()+7)/8);
    if(sample==null||sample.getWidth()!=w||sample.getHeight()!=h){if(sample!=null)sample.recycle();sample=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);}
    Canvas canvas=new Canvas(sample);canvas.drawColor(UiPalette.BG);canvas.save();canvas.scale(w/(float)getBounds().width(),h/(float)getBounds().height());
    int[] a=new int[2],b=new int[2];source.getLocationInWindow(a);target.getLocationInWindow(b);canvas.translate(a[0]-b[0],a[1]-b[1]);source.draw(canvas);canvas.restore();
    int[] pixels=new int[w*h],temp=new int[w*h];sample.getPixels(pixels,0,w,0,0,w,h);
    // Two tiny separable box passes approximate a soft 16px backdrop blur.
    for(int pass=0;pass<2;pass++){
      for(int y=0;y<h;y++)for(int x=0;x<w;x++){int r=0,g=0,blue=0;for(int k=-2;k<=2;k++){int c=pixels[y*w+Math.max(0,Math.min(w-1,x+k))];r+=(c>>16)&255;g+=(c>>8)&255;blue+=c&255;}temp[y*w+x]=0xff000000|(r/5<<16)|(g/5<<8)|blue/5;}
      for(int y=0;y<h;y++)for(int x=0;x<w;x++){int r=0,g=0,blue=0;for(int k=-2;k<=2;k++){int c=temp[Math.max(0,Math.min(h-1,y+k))*w+x];r+=(c>>16)&255;g+=(c>>8)&255;blue+=c&255;}pixels[y*w+x]=0xff000000|(r/5<<16)|(g/5<<8)|blue/5;}
    }
    sample.setPixels(pixels,0,w,0,0,w,h);dirty=false;captured=SystemClock.uptimeMillis();
  }
  @Override public void draw(Canvas canvas){
    Rect bounds=getBounds();if(bounds.width()<=0||bounds.height()<=0)return;
    long age=SystemClock.uptimeMillis()-captured;
    if(sample==null||dirty&&age>=66)capture();else if(dirty)target.postInvalidateDelayed(Math.max(1,66-age));
    RectF rect=new RectF(bounds);clip.reset();clip.addRoundRect(rect,radius,radius,Path.Direction.CW);int save=canvas.save();canvas.clipPath(clip);
    paint.setShader(null);paint.setStyle(Paint.Style.FILL);paint.setAlpha(255);canvas.drawBitmap(sample,null,rect,paint);
    paint.setShader(new LinearGradient(0,0,0,bounds.height(),new int[]{0xb01b2430,0xd011161e},null,Shader.TileMode.CLAMP));canvas.drawRect(rect,paint);paint.setShader(null);
    canvas.restoreToCount(save);paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(target.getResources().getDisplayMetrics().density);paint.setColor(0x60ffffff);canvas.drawRoundRect(rect,radius,radius,paint);paint.setStyle(Paint.Style.FILL);
  }
  @Override public void setAlpha(int alpha){}@Override public void setColorFilter(ColorFilter filter){}@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}
