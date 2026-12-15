package com.quizbuzzer.kolyademo;
import android.view.*;
import android.widget.*;
import android.graphics.Color;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
@LooperMode(LooperMode.Mode.PAUSED)
public class FloatingPage521Test {
 @Test public void fullViewportAndDockGeometry(){
  android.content.Context c=RuntimeEnvironment.getApplication();
  FloatingPageLayout root=new FloatingPageLayout(c);root.configure(16,12,8);root.insets(0,40,0,24);
  ScrollView scroll=new EdgeFadeScrollView(c);scroll.setFillViewport(true);
  LinearLayout body=new LinearLayout(c);body.setOrientation(LinearLayout.VERTICAL);
  View first=new View(c),last=new View(c);body.addView(first,new LinearLayout.LayoutParams(-1,800));body.addView(last,new LinearLayout.LayoutParams(-1,100));
  scroll.addView(body);root.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
  View dock=new View(c);dock.setClickable(true);root.addView(dock,new LinearLayout.LayoutParams(-1,64));
  root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));root.layout(0,0,360,800);
  assertEquals(0,scroll.getTop());assertEquals(800,scroll.getBottom());assertEquals(704,dock.getTop());assertEquals(768,dock.getBottom());assertEquals(52,body.getPaddingTop());assertEquals(108,body.getPaddingBottom());
  assertFalse(scroll.isVerticalFadingEdgeEnabled());assertTrue(scroll.getBottom()>dock.getBottom());
  scroll.scrollTo(0,9999);assertTrue(last.getBottom()-scroll.getScrollY()<=dock.getTop());
  final int[] touches={0};dock.setOnTouchListener((v,e)->{touches[0]++;return true;});
  root.dispatchTouchEvent(MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,180,730,0));
  root.dispatchTouchEvent(MotionEvent.obtain(0,10,MotionEvent.ACTION_UP,180,730,0));
  assertEquals(2,touches[0]);
  dock.setVisibility(View.GONE);root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));root.layout(0,0,360,800);
  assertEquals(800,scroll.getHeight());assertEquals(44,body.getPaddingBottom());
 }
}
