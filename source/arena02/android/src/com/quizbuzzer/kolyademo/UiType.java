package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.graphics.Typeface;
/** Brand display face (Unbounded, OFL, assets/fonts) for titles, scores and timers; system sans for body copy. */
final class UiType {
 private static Typeface display, heavy;
 static Typeface display(Context c){
  if(display==null)display=load(c,"fonts/Unbounded-SemiBold.ttf",Typeface.create("sans-serif-medium",Typeface.NORMAL));
  return display;
 }
 static Typeface heavy(Context c){
  if(heavy==null)heavy=load(c,"fonts/Unbounded-ExtraBold.ttf",Typeface.create("sans-serif-condensed",Typeface.BOLD));
  return heavy;
 }
 static Typeface medium(){return Typeface.create("sans-serif-medium",Typeface.NORMAL);}
 private static Typeface load(Context c,String path,Typeface fallback){
  try{return Typeface.createFromAsset(c.getApplicationContext().getAssets(),path);}catch(RuntimeException e){return fallback;}
 }
 private UiType(){}
}
