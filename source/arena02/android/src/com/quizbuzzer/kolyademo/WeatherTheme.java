package com.quizbuzzer.kolyademo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.TextView;
import android.view.View;
import java.util.WeakHashMap;
/** Shared light rig: weather hue + slow moving highlights on every surface. */
final class WeatherTheme {
 SeasonPalette calendar = SeasonPalette.current();
 int top=calendar.top,bottom=calendar.bottom,surface=calendar.surface,soft=calendar.raised;
 int line=alpha(calendar.line,102),accent=calendar.accent,muted=mix(calendar.accent,0xffb8c4cb,.65f),highlight=calendar.raised;
 void calendar(SeasonPalette next){calendar=next;}
 final WeakHashMap<GradientDrawable,int[]> shapes=new WeakHashMap<>();
 final WeakHashMap<TextView,Integer> text=new WeakHashMap<>();
 final WeakHashMap<View,Boolean> artwork=new WeakHashMap<>();
 static boolean neutral(int c){return c==UiPalette.BG||c==UiPalette.SURFACE||c==UiPalette.SOFT||c==UiPalette.LINE||c==0xff252b26||c==0xff1d231f||c==0xff354136||c==0xff394338||c==0xff262d28||c==0xff202622;}
 static boolean secondary(int c){return c==UiPalette.SOFT||c==0xff354136||c==0xff394338;}
 int ink(int c){return c==UiPalette.ACC?accent:c==UiPalette.MUTED?muted:c;}
 void track(TextView v,int c){if(c==UiPalette.ACC||c==UiPalette.MUTED){text.put(v,c);v.setTextColor(ink(c));}}
 void track(View v){artwork.put(v,true);}
 int map(int c){if(c==UiPalette.BG)return bottom;if(secondary(c))return soft;if(c==UiPalette.LINE)return line;if(neutral(c))return glass();return c;}
 static int alpha(int c,int a){return (c&0xffffff)|(a<<24);}
 int glass(){return alpha(surface,224);}
 int mix(int a,int b,float k){return WeatherBackdrop.color(a,b,k);}
 int[] gradient(int fill,boolean opaque){
  if(fill==UiPalette.ACC)return new int[]{mix(accent,0xffffffff,.15f),accent,mix(accent,0xff82949a,.20f)};
  int base=secondary(fill)?soft:surface, a=opaque?255:secondary(fill)?244:224;
  return new int[]{alpha(mix(base,highlight,.16f),a),alpha(base,a),alpha(mix(base,0xff101e30,.13f),a)};
 }
 void apply(GradientDrawable d,int[] a){
  int fill=a[0],border=a[1];boolean opaque=a.length>3&&a[3]==1;
  if(fill==UiPalette.ACC||secondary(fill)||neutral(fill)&&fill!=UiPalette.BG&&fill!=UiPalette.LINE){d.setOrientation(GradientDrawable.Orientation.TL_BR);d.setColors(gradient(fill,opaque));}
  else d.setColor(map(fill));
  if(border!=0)d.setStroke(a[2],map(border));else if(fill==UiPalette.ACC||secondary(fill))d.setStroke(a[2],alpha(highlight,140));
 }
 GradientDrawable shape(int fill,float radius,int border,int stroke){GradientDrawable d=new GradientDrawable();d.setCornerRadius(radius);int[] a={fill,border,stroke};apply(d,a);if(neutral(fill)||neutral(border)||fill==UiPalette.ACC)shapes.put(d,a);return d;}
 GradientDrawable dialog(float radius,int stroke){GradientDrawable d=new GradientDrawable();d.setCornerRadius(radius);int[] a={UiPalette.SURFACE,UiPalette.LINE,stroke,1};apply(d,a);shapes.put(d,a);return d;}
 void update(int t,int b){update(t,b,0xffb5d6ff,.5f);}
 boolean update(int t,int b,int hue,float shine){
  int nextAccent=mix(calendar.accent,hue,.12f);
  int nextHighlight=mix(calendar.raised,hue,.10f);
  int nextSurface=mix(calendar.surface,t,.16f);
  int nextLine=alpha(calendar.line,102);
  if(top==t&&bottom==b&&accent==nextAccent&&highlight==nextHighlight&&surface==nextSurface&&line==nextLine)return false;
  top=t;bottom=b;accent=nextAccent;highlight=nextHighlight;
  surface=nextSurface;
  soft=calendar.raised;line=nextLine;
  muted=mix(calendar.accent,0xffb8c4cb,.65f);
  for(java.util.Map.Entry<GradientDrawable,int[]> e:shapes.entrySet()){GradientDrawable d=e.getKey();if(d!=null)apply(d,e.getValue());}
  for(java.util.Map.Entry<TextView,Integer> e:text.entrySet()){TextView v=e.getKey();if(v!=null&&v.getCurrentTextColor()!=ink(e.getValue()))v.setTextColor(ink(e.getValue()));}
  for(View v:artwork.keySet())if(v!=null)v.invalidate();
  return true;
 }
 static WeatherTheme of(android.content.Context c){while(c instanceof android.content.ContextWrapper&&!(c instanceof MainActivity))c=((android.content.ContextWrapper)c).getBaseContext();return c instanceof MainActivity?((MainActivity)c).weatherTheme:null;}
}
