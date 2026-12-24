package com.quizbuzzer.kolyademo;

import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityManager;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/** One transient message per activity. Put it before the fixed controls so
 * that a notification can never move the action under a finger. */
final class ActionFeedback {
  private final MainActivity host;
  private LinearLayout banner;
  private Toast fallback;
  private final Runnable expiry=this::clear;
  ActionFeedback(MainActivity host){this.host=host;}

  void clear(){
    host.handler.removeCallbacks(expiry);
    if(banner!=null&&banner.getParent() instanceof ViewGroup)
      ((ViewGroup)banner.getParent()).removeView(banner);
    banner=null;
    if(fallback!=null){fallback.cancel();fallback=null;}
  }
  void system(String value){
    clear();
    if(host.destroyed||value==null||value.isEmpty())return;
    fallback=Toast.makeText(host,value,Toast.LENGTH_SHORT);
    fallback.show();
  }
  void done(String text){show(text,4,UiPalette.SUCCESS,UiPalette.SUCCESS_SOFT);}
  void info(String text){show(text,15,UiPalette.IRIS,UiPalette.VIOLET);}
  void warning(String text){show(text,18,UiPalette.DANGER,UiPalette.DANGER_SOFT);}
  void waiting(String text){show(text,14,UiPalette.IRIS,UiPalette.VIOLET);}
  private void show(String text,int symbol,int accent,int fill){
    clear();
    if(host.destroyed||!host.foreground)return;
    if(host.root==null||host.mainScroll==null||host.mainScroll.getParent()!=host.root||
        host.remote.visible()||ProductDialog.hasOpen(host)){
      system(text);return;
    }
    LinearLayout line=host.row();
    line.setGravity(Gravity.CENTER_VERTICAL);
    line.setPadding(host.dp(14),host.dp(10),host.dp(14),host.dp(10));
    line.setMinimumHeight(host.dp(48));
    line.setBackground(host.shape(fill,16,0));
    line.addView(new ProductIcon(host,symbol,accent),new LinearLayout.LayoutParams(host.dp(22),host.dp(22)));
    TextView label=host.text(text,14,host.INK);
    label.setPadding(host.dp(10),0,0,0);
    label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    line.addView(label,new LinearLayout.LayoutParams(0,-2,1));
    int width=host.mainScroll.getWidth();
    if(width>0){
      line.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
      int available=host.mainScroll.getHeight()-host.body.getPaddingBottom()-host.body.getPaddingTop();
      if(line.getMeasuredHeight()+host.dp(132)>available){system(text);return;}
    }
    // A press on the notice never reaches an action scrolled behind it.
    line.setClickable(true);
    line.setOnClickListener(v->clear());
    line.setContentDescription(text+". Торкніться, щоб закрити");
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.bottomMargin=host.dp(8);
    banner=line;
    host.root.addView(line,host.root.indexOfChild(host.mainScroll)+1,lp);
    Motion.appear(line);
    int duration=symbol==18?3800:2400;
    if(Build.VERSION.SDK_INT>=29){
      AccessibilityManager manager=host.getSystemService(AccessibilityManager.class);
      if(manager!=null)duration=manager.getRecommendedTimeoutMillis(duration,
          AccessibilityManager.FLAG_CONTENT_TEXT|AccessibilityManager.FLAG_CONTENT_CONTROLS);
    }
    host.handler.postDelayed(expiry,duration);
  }
}
