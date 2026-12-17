package com.quizbuzzer.kolyademo;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.TextView;
/**
 * Fixed stage theme. Replaces the former weather/season recolouring: the app no longer asks for
 * location, fetches weather or animates particles behind the controls. Surfaces are flat and quiet;
 * legacy hard-coded panel colours are normalised to the palette so every screen matches.
 */
final class StageTheme {
 final int line=UiPalette.LINE, accent=UiPalette.ACC, muted=UiPalette.MUTED, surface=UiPalette.SURFACE, soft=UiPalette.SOFT;
 /** Kept for callers that registered recolourable text; colours are static now. */
 final java.util.WeakHashMap<TextView,Integer> text=new java.util.WeakHashMap<>();
 static boolean secondary(int c){return c==UiPalette.SOFT||c==0xff354136||c==0xff394338||c==0xff343b32;}
 static boolean panel(int c){return c==UiPalette.SURFACE||c==0xff1c211e||c==0xff252b26||c==0xff1d231f||c==0xff262d28||c==0xff202622;}
 int ink(int c){return c;}
 void track(TextView v,int c){}
 void track(View v){}
 static int alpha(int c,int a){return (c&0xffffff)|(a<<24);}
 int map(int c){if(secondary(c))return UiPalette.SOFT;if(panel(c))return UiPalette.SURFACE;if(c==0xff0f1211)return UiPalette.DARK;return c;}
 int[] gradient(int fill,boolean opaque){
  if(fill==UiPalette.ACC)return new int[]{0xffffda94,UiPalette.ACC,0xffedb75b};
  int base=map(fill);return new int[]{base,base,base};
 }
 GradientDrawable shape(int fill,float radius,int border,int stroke){
  GradientDrawable d=new GradientDrawable();d.setCornerRadius(radius);
  if(fill==UiPalette.ACC){d.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);d.setColors(gradient(fill,true));}
  else d.setColor(map(fill));
  if(border!=0)d.setStroke(stroke,map(border));
  return d;
 }
 GradientDrawable dialog(float radius,int stroke){
  GradientDrawable d=new GradientDrawable();d.setCornerRadius(radius);d.setColor(UiPalette.SURFACE);d.setStroke(stroke,UiPalette.LINE);return d;
 }
 static StageTheme of(android.content.Context c){
  while(c instanceof android.content.ContextWrapper&&!(c instanceof MainActivity))c=((android.content.ContextWrapper)c).getBaseContext();
  return c instanceof MainActivity?((MainActivity)c).theme:null;
 }
}
