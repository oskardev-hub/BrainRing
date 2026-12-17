package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.*;
import android.view.View;
/**
 * Static stage background: near-black floor with one soft warm halo where the "ring light" hangs.
 * Drawn once per size; no animation, sensors, location or network.
 */
final class StageBackdrop extends View {
 private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
 private Shader halo,floor;
 StageBackdrop(Context c){super(c);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);setClickable(false);setFocusable(false);setWillNotDraw(false);FrameRatePolicy.decorative(this);}
 /** SceneFocus marks the plane as covered by a modal; a static plane needs no further work. */
 boolean obscured;
 void obscured(boolean value){obscured=value;}
 @Override protected void onSizeChanged(int w,int h,int ow,int oh){
  float r=Math.max(w,h)*.75f;
  halo=new RadialGradient(w*.5f,-h*.08f,r,new int[]{StageTheme.alpha(UiPalette.ACC,28),StageTheme.alpha(UiPalette.ACC,10),StageTheme.alpha(UiPalette.ACC,0)},new float[]{0,.45f,1},Shader.TileMode.CLAMP);
  floor=new LinearGradient(0,0,0,h,new int[]{0xff111216,UiPalette.BG,0xff09090c},new float[]{0,.55f,1},Shader.TileMode.CLAMP);
 }
 @Override protected void onDraw(Canvas c){
  if(floor==null)return;
  paint.setShader(floor);c.drawRect(0,0,getWidth(),getHeight(),paint);
  paint.setShader(halo);c.drawRect(0,0,getWidth(),getHeight(),paint);paint.setShader(null);
 }
}
