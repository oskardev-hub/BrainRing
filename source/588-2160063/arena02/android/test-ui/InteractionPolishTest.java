package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.widget.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class InteractionPolishTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 void layout(){View root=(View)a.root.getParent();root.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));root.layout(0,0,360,800);root.getViewTreeObserver().dispatchOnPreDraw();}
 @Test public void navigatingRetainsTheActivityContentWindow(){View window=(View)a.root.getParent(),root=a.root;a.goPage(1);assertSame(window,a.root.getParent());assertSame(root,a.root);a.goPage(2);assertSame(window,a.root.getParent());}
 @Test public void eachSettingsTabRestoresItsOwnPositionBeforePaint(){a.localMode=true;a.page=2;a.settingsSection=0;a.build();layout();a.mainScroll.scrollTo(0,170);a.settingsSection=1;a.build();layout();assertEquals(0,a.mainScroll.getScrollY());a.mainScroll.scrollTo(0,85);a.settingsSection=0;a.build();layout();assertEquals(170,a.mainScroll.getScrollY());a.settingsSection=1;a.build();layout();assertEquals(85,a.mainScroll.getScrollY());}
 @Test public void openingRulesCannotCreateAnUnrelatedBrightnessChange(){a.localMode=true;a.game.brightness=38;a.page=2;a.build();assertFalse(a.draftDirty());assertEquals(View.GONE,a.rulesSave.getVisibility());a.goPage(1);assertNull(org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog());}
 @Test public void busyConnectionCannotRestartOrEnterRehearsal(){a.mini.scanning=true;a.build();assertNull(ActivitySmokeTest.findText(a.root,"Підключення триває…"));assertNotNull(a.connectionProgress);assertNull(ActivitySmokeTest.findText(a.root,"Спробувати без лампи"));assertNotNull(ActivitySmokeTest.findText(a.root,"Скасувати пошук"));}
 @Test public void guidanceIsOptionalAndExpandsOnDemand(){TextView help=ActivitySmokeTest.findText(a.root,"Як підключити лампу");assertNotNull(help);assertNull(ActivitySmokeTest.findText(a.root,"Оберіть лампу"));help.performClick();assertNotNull(ActivitySmokeTest.findText(a.root,"Оберіть лампу"));help.performClick();assertNull(ActivitySmokeTest.findText(a.root,"Оберіть лампу"));}
}
