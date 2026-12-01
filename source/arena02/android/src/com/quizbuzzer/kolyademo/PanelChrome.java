package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.view.View;
import android.widget.FrameLayout;
/** Stationary, full-width panel surfaces. The edge veil is drawn over only the
 * scrolling viewport; it never dims the controls or depends on scroll position. */
final class PanelChrome extends FrameLayout {
 final MainActivity host;
 final Paint paint=new Paint();
 static final int TOP_DP=40,BOTTOM_DP=40;
 static final float[] STOPS={0,.05f,.24f,.50f,.76f,.95f,1};
 static final int[] OPACITY={255,255,222,125,28,0,0};
 LinearGradient topGradient,bottomGradient;
 int cachedTop=-1,cachedBottom=-1,cachedT=-1,cachedB=-1,cachedTopColor,cachedBottomColor;
 PanelChrome(MainActivity h){super(h);host=h;}
 int topDepth(){return host.dp(host.page==0?20:TOP_DP);}
 int bottomDepth(){return host.dp(BOTTOM_DP);}
 int upperColor(){return WeatherBackdrop.color(host.weatherTheme.top,0xff111b23,.45f);}
 int lowerColor(){return WeatherBackdrop.color(host.weatherTheme.bottom,0xff111b23,.45f);}
 static int[] colors(int rgb,boolean reverse){
  int[] c=new int[OPACITY.length];for(int i=0;i<c.length;i++)c[i]=(rgb&0xffffff)|(OPACITY[reverse?c.length-1-i:i]<<24);return c;
 }
 int viewportTop(){return host.root.getTop()+host.mainScroll.getTop();}
 int viewportBottom(){return host.root.getTop()+host.mainScroll.getBottom();}
 boolean valid(){return host.root!=null&&host.mainScroll!=null&&host.mainScroll.getHeight()>0&&host.root.getParent()==this;}
 @Override protected void dispatchDraw(Canvas c){
  // The weather plane is always the first child. Draw the solid panel regions
  // after weather, then UI, then a fixed gradient across each viewport edge.
  super.dispatchDraw(c);
 }
 @Override protected boolean drawChild(Canvas c,View child,long time){
  if(child!=host.root||!valid())return super.drawChild(c,child,time);
  int top=viewportTop(),bottom=viewportBottom(),half=Math.max(0,(bottom-top)/2);
  int td=Math.min(topDepth(),half),bd=Math.min(bottomDepth(),half);
  int tc=upperColor(),bc=lowerColor();
  paint.setShader(null);paint.setColor(tc);c.drawRect(0,0,getWidth(),top,paint);
  paint.setColor(bc);c.drawRect(0,bottom,getWidth(),getHeight(),paint);
  boolean result=super.drawChild(c,child,time);
  if(td==0||bd==0)return result;
  if(topGradient==null||top!=cachedTop||bottom!=cachedBottom||td!=cachedT||bd!=cachedB||tc!=cachedTopColor||bc!=cachedBottomColor){
   topGradient=new LinearGradient(0,top,0,top+td,colors(tc,false),STOPS,Shader.TileMode.CLAMP);
   bottomGradient=new LinearGradient(0,bottom-bd,0,bottom,colors(bc,true),STOPS,Shader.TileMode.CLAMP);
   cachedTop=top;cachedBottom=bottom;cachedT=td;cachedB=bd;cachedTopColor=tc;cachedBottomColor=bc;
  }
  paint.setColor(Color.WHITE);paint.setShader(topGradient);c.drawRect(0,top,getWidth(),top+td,paint);
  paint.setShader(bottomGradient);c.drawRect(0,bottom-bd,getWidth(),bottom,paint);paint.setShader(null);
  return result;
 }
}
