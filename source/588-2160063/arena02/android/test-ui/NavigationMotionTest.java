package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;import android.provider.Settings;import android.animation.ValueAnimator;import android.widget.TextView;import android.view.View;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35}) @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class NavigationMotionTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start()throws Exception{Settings.Global.putFloat(org.robolectric.RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);java.lang.reflect.Method scale=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);scale.setAccessible(true);scale.invoke(null,1f);c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void dockSelectionFollowsNavigationWithoutBackdropCapture(){a.goPage(2);assertEquals(2,a.navigationBackground.selected);a.goPage(0);assertEquals(0,a.navigationBackground.selected);assertFalse(GlassDrawable.class.isInstance(a.navigationBackground));}
 @Test public void reducedMotionKeepsContentStill(){Settings.Global.putFloat(a.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,0);a.goPage(2);assertEquals(2,a.navigationBackground.selected);assertEquals(0,a.body.getTranslationX(),.001f);Settings.Global.putFloat(a.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);}
 @Test public void beforeStartDoesNotRequireManualConnectionSequence(){assertNull(ActivitySmokeTest.findText(a.root,"Перед початком"));assertNull(ActivitySmokeTest.findText(a.root,"Увімкніть лампу"));a.goPage(2);assertEquals(2,a.page);assertNotNull(ActivitySmokeTest.findText(a.root,"Правила гри"));}
 @Test public void selectionMovesAndReversesFromItsVisiblePosition(){
  a.goPage(2);NavCapsuleDrawable first=a.navigationBackground;assertEquals(0,first.position,.001f);assertNotNull(first.animator);first.animator.setCurrentPlayTime(130);float visible=first.position;assertTrue(visible>0&&visible<2);
  a.goPage(0);assertEquals(visible,a.navigationBackground.from,.001f);a.navigationBackground.animator.end();assertEquals(0,a.navigationBackground.position,.001f);
 }
 @Test public void headerScrollsWithTransparentFullHeightContent(){
  TextView title=ActivitySmokeTest.findText(a.root,"Підключіть лампу");assertNotNull(title);View ancestor=title;boolean inScroll=false;while(ancestor.getParent() instanceof View){ancestor=(View)ancestor.getParent();if(ancestor==a.mainScroll)inScroll=true;}assertTrue(inScroll);assertFalse(a.mainScroll.isVerticalFadingEdgeEnabled());assertTrue(a.root.getParent() instanceof PanelChrome);assertEquals(0,a.mainScroll.getVerticalFadingEdgeLength());assertEquals(0,a.mainScroll.getSolidColor());assertSame(a.navigationBackground,a.root.getChildAt(a.root.getChildCount()-1).getBackground());
 }
 @Test public void leavingScreenStopsSelectionAndRestoresReadableContent(){a.goPage(2);NavCapsuleDrawable nav=a.navigationBackground;c.pause();assertEquals(2,nav.position,.001f);assertNull(nav.animator);assertEquals(1,a.body.getAlpha(),.001f);}
}
