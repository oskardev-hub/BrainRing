package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Scoreboard uniforms. The lane colour follows the actual roster even after edits. */
final class ArenaPanel extends GradientDrawable {
 private final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
 private final Path clip=new Path();
 private final int hue;
 private final boolean tile,active;
 private final float radius,unit;
 ArenaPanel(MainActivity a,int accent,int corners,boolean tile,boolean active) {
  hue=accent; this.tile=tile; this.active=active;
  radius=a.dp(tile?16:corners);unit=a.getResources().getDisplayMetrics().density;
  setCornerRadius(radius);
  setColor(tile?a.blend(hue,UiPalette.SURFACE,active?.76f:.965f):UiPalette.SURFACE);
  if(active)setStroke(a.dp(2),hue);
 }
 @Override protected void onBoundsChange(Rect b) {
  super.onBoundsChange(b);
  if(clip==null)return;
  clip.reset();
  clip.addRoundRect(b.left,b.top,b.right,b.bottom,radius,radius,Path.Direction.CW);
 }
 @Override public void draw(Canvas c){
  super.draw(c);
  Rect b=getBounds();
  int save=c.save();
  c.clipPath(clip);
  if(tile) {
   pen.setColor(hue);
   c.drawRect(b.left,b.top,b.left+5*unit,b.bottom,pen);
   c.translate(b.right,b.bottom);
   c.skew(-.42f,0);
   for(int n=0;n<4;n++){
    pen.setColor(StageTheme.alpha(hue,(active?116:68)-n*16));
    float x=(-21-11*n)*unit;
    c.drawRect(x,-(44-7*n)*unit,x+7*unit,0,pen);
   }
  } else {
   pen.setColor(StageTheme.alpha(hue,36));
   for(int i=0;i<4;i++)
    for(int j=i;j<7;j++)c.drawCircle(b.right-(14+j*8)*unit,b.top+(14+i*8)*unit,1.15f*unit,pen);
  }
  c.restoreToCount(save);
 }
 static void score(MainActivity a,View v,int rgb,boolean active){
  long key=((long)rgb<<1)|(active?1:0);
  if(v.getTag() instanceof Long && ((Long)v.getTag()).longValue()==key)return;
  v.setTag(key);
  v.setBackground(new android.graphics.drawable.RippleDrawable(
    android.content.res.ColorStateList.valueOf(0x22ffffff),new ArenaPanel(a,rgb,16,true,active),null));
 }
}
