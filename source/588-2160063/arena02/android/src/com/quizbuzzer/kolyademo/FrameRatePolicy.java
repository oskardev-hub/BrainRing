package com.quizbuzzer.kolyademo;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
/** Let Android adapt to the display, with high-rate votes for interactive UI only. */
final class FrameRatePolicy {
 static void window(Window w){
  if(w==null)return;
  WindowManager.LayoutParams p=w.getAttributes();
  if(p.preferredRefreshRate!=0||p.preferredDisplayModeId!=0){
   p.preferredRefreshRate=0;p.preferredDisplayModeId=0;w.setAttributes(p);
  }
  view(w.getDecorView());
 }
 static void view(View v){
  if(Build.VERSION.SDK_INT>=35&&v!=null)v.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_HIGH);
 }
 static void decorative(View v){
  if(Build.VERSION.SDK_INT>=35&&v!=null)v.setRequestedFrameRate(View.REQUESTED_FRAME_RATE_CATEGORY_NO_PREFERENCE);
 }
}
