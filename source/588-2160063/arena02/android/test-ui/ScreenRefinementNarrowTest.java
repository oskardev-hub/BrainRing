package com.quizbuzzer.kolyademo;
import org.junit.*;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;
import android.view.*;import android.widget.*;import android.content.res.Configuration;
@Config(sdk=35,qualifiers="w320dp-h640dp-mdpi")
public class ScreenRefinementNarrowTest extends ScreenRefinementTest {
 @Override @Before public void start(){super.start();Configuration q=new Configuration(a.getResources().getConfiguration());q.fontScale=1.8f;a.getResources().updateConfiguration(q,a.getResources().getDisplayMetrics());a.onConfigurationChanged(q);}
 void layout(){a.root.getParent();View parent=(View)a.root.getParent();parent.measure(View.MeasureSpec.makeMeasureSpec(320,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(640,View.MeasureSpec.EXACTLY));parent.layout(0,0,320,640);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();}
 @Test public void bottomConnectionActionRemainsReachableAtLargeFont(){
  a.localMode=false;a.page=0;a.build();layout();TextView entry=ActivitySmokeTest.findText(a.root,"Як підключити контролер");assertNotNull(entry);a.mainScroll.fullScroll(View.FOCUS_DOWN);layout();
  int[] action=new int[2],viewport=new int[2];entry.getLocationOnScreen(action);a.mainScroll.getLocationOnScreen(viewport);
  assertTrue(action[1]>=viewport[1]);assertTrue(action[1]+entry.getHeight()<=viewport[1]+a.mainScroll.getHeight());
 }
 @Test public void lastRuleCanBeScrolledAboveNavigation(){
  a.localMode=true;a.page=2;a.build();layout();TextView last=ActivitySmokeTest.findText(a.root,"Знімати бали за фальстарт");assertNotNull(last);android.graphics.Rect bounds=new android.graphics.Rect();last.getDrawingRect(bounds);
  a.mainScroll.offsetDescendantRectToMyCoords(last,bounds);
  a.mainScroll.scrollTo(0,bounds.top);
  layout();int[] pos=new int[2],viewport=new int[2];last.getLocationOnScreen(pos);a.mainScroll.getLocationOnScreen(viewport);assertTrue(pos[1]>=viewport[1]);assertTrue(pos[1]+last.getHeight()<=viewport[1]+a.mainScroll.getHeight());
 }
}
