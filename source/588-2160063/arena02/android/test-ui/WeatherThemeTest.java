package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import java.nio.file.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
// The historical class name is retained for explicit BR_TESTS selections.
public class WeatherThemeTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void setup(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();}
 @After public void close(){c.pause().stop().destroy();}
 @Test public void safeAreasOnlyInsetContent(){
  FrameLayout chrome=(FrameLayout)a.root.getParent();
  WindowInsets insets=new WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(),Insets.of(0,35,0,0)).setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,24)).build();
  chrome.dispatchApplyWindowInsets(insets);
  FrameLayout.LayoutParams root=(FrameLayout.LayoutParams)a.root.getLayoutParams();
  assertEquals(0,root.topMargin);assertEquals(0,root.bottomMargin);assertEquals(0,chrome.getPaddingTop());assertEquals(0,chrome.getPaddingBottom());
  chrome.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));chrome.layout(0,0,360,800);
  assertEquals(35+a.dp(12),a.body.getPaddingTop());View dock=a.root.getChildAt(a.root.getChildCount()-1);assertEquals(800-24-a.dp(8),dock.getBottom());assertTrue(a.body.getPaddingBottom()>=800-dock.getTop());
  FrameLayout.LayoutParams bg=(FrameLayout.LayoutParams)a.backdrop.getLayoutParams();assertEquals(0,bg.topMargin);assertEquals(0,bg.bottomMargin);
 }
 @Test public void legacySurfacesUseStageColorsWithoutChangingTeams(){
  assertEquals(UiPalette.SURFACE,a.shape(0xff1c211e,20,UiPalette.LINE).getColor().getDefaultColor());
  assertEquals(UiPalette.SOFT,a.shape(0xff354136,20,UiPalette.LINE).getColor().getDefaultColor());
  assertEquals(0xff008cff,a.shape(0xff008cff,12,0).getColor().getDefaultColor());
  assertEquals(UiPalette.DANGER,a.theme.ink(UiPalette.DANGER));
 }
 @Test public void actionsRemainLegibleAndNonActionPanelsStayFlat(){
  TextView label=a.text("Action",15,UiPalette.ACC);
  TextView action=a.button("Primary",UiPalette.ACC,UiPalette.ON_ACC,null);
  assertEquals(UiPalette.ACC,label.getCurrentTextColor());
  assertEquals(UiPalette.ON_ACC,action.getCurrentTextColor());
  assertEquals(UiPalette.SURFACE,a.shape(UiPalette.SURFACE,22,UiPalette.LINE).getColor().getDefaultColor());
  int[] stops=a.shape(UiPalette.ACC,22,0).getColors();
  assertEquals(3,stops.length);assertEquals(UiPalette.ACC,stops[1]);assertNotEquals(stops[0],stops[2]);
 }
 @Test public void updateWindowFitsContentAndExpands(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  SoftwareUpdateScreen sw=new SoftwareUpdateScreen(a);sw.open(false);int small=sw.dialog.getWindow().getAttributes().height;
  assertTrue(small>0&&small<650);
  sw.advanced.performClick();int large=sw.dialog.getWindow().getAttributes().height;assertTrue("collapsed="+small+" expanded="+large,large>small);
  sw.advanced.performClick();assertEquals(small,sw.dialog.getWindow().getAttributes().height);
  sw.mode=SoftwareUpdateScreen.ERROR;sw.render();int stable=sw.dialog.getWindow().getAttributes().height;sw.render();assertEquals(stable,sw.dialog.getWindow().getAttributes().height);sw.close();
 }
 @Test public void progressDoesNotReserveASeparateRow(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  SoftwareUpdateScreen sw=new SoftwareUpdateScreen(a);sw.open(false);
  assertSame(sw.primary.getParent(),sw.progress.getParent());assertEquals(View.GONE,sw.controllerActivity.getVisibility());
  int h=sw.dialog.getWindow().getAttributes().height;
  sw.mode=SoftwareUpdateScreen.CHECKING;sw.render();assertEquals(View.VISIBLE,sw.progress.getVisibility());
  assertEquals(h,sw.dialog.getWindow().getAttributes().height);
  sw.mode=SoftwareUpdateScreen.DISCONNECTED;sw.render();assertEquals(View.GONE,sw.progress.getVisibility());
  assertEquals(h,sw.dialog.getWindow().getAttributes().height);sw.close();
 }
 @Test public void focusFollowsPageAndNestedDialogs(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  a.page=0;a.build();a.sceneFocus.refresh();assertEquals(0,a.sceneFocus.radii.getOrDefault(a.backdrop,0f),0);assertEquals(0,a.sceneFocus.shadeLevel,0);
  a.page=2;a.build();assertEquals(0,a.sceneFocus.radii.getOrDefault(a.backdrop,0f),0);assertEquals(SceneFocus.PAGE_SHADE,a.sceneFocus.shadeLevel,0);
  View ancestor=a.headerBadge;while(ancestor.getParent() instanceof View&&ancestor!=a.mainScroll)ancestor=(View)ancestor.getParent();assertSame(a.mainScroll,ancestor);
  a.page=0;a.build();
  android.app.AlertDialog first=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("First").setMessage("Dialog").show();
  android.app.AlertDialog second=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Second").setMessage("Nested").show();
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(2,a.sceneFocus.modalCount());assertEquals(SceneFocus.MODAL_BLUR,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
  assertEquals(SceneFocus.NESTED_BLUR,a.sceneFocus.radii.getOrDefault(first.getWindow().getDecorView(),0f),0);
  assertEquals(0,a.sceneFocus.radii.getOrDefault(second.getWindow().getDecorView(),0f),0);
  second.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(1,a.sceneFocus.modalCount());assertEquals(0,a.sceneFocus.radii.getOrDefault(first.getWindow().getDecorView(),0f),0);
  first.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(0,a.sceneFocus.modalCount());assertEquals(0,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
 }
 @Test public void fullHeightScrollKeepsStageTransparentAndControlsReachable()throws Exception{
  for(int positionPage:new int[]{0,1}){
   a.page=2;a.settingsSection=positionPage;a.build();
   View decor=a.getWindow().getDecorView();
   decor.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));decor.layout(0,0,360,800);
   EdgeFadeScrollView scroll=(EdgeFadeScrollView)a.mainScroll;
   assertFalse(scroll.isVerticalFadingEdgeEnabled());assertEquals(0,scroll.getSolidColor());
   PanelChrome chrome=(PanelChrome)a.root.getParent();
   assertSame(a.backdrop,chrome.getChildAt(0));assertSame(a.root,chrome.getChildAt(1));
   assertSame(a.navigationBackground,a.root.getChildAt(a.root.getChildCount()-1).getBackground());
   View dock=a.root.getChildAt(a.root.getChildCount()-1);assertTrue(a.body.getPaddingTop()>=a.dp(12));assertTrue(a.body.getPaddingBottom()>=a.root.getHeight()-dock.getTop());
   int range=scroll.getChildAt(0).getHeight()-scroll.getHeight();assertTrue(range>0);
   Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888),weather=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);
   a.backdrop.draw(new Canvas(weather));
   // At the outer edge no interactive surface is present, including at both viewport boundaries.
   int top=a.root.getTop()+scroll.getTop(),bottom=a.root.getTop()+scroll.getBottom();
   for(int y:new int[]{0,top,top+1,bottom-1,799}){
    assertTrue(y>=0&&y<800);
    for(int position:new int[]{0,range/2,range}){
     scroll.scrollTo(0,position);chrome.draw(new Canvas(b));assertEquals("page="+positionPage+" y="+y,weather.getPixel(0,y),b.getPixel(0,y));
    }
   }
   b.recycle();weather.recycle();
  }
 }
 @Test public void modalDoesNotDoubleBlurStage(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  a.page=2;a.build();
  android.app.AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Dialog").setMessage("Content").show();
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(SceneFocus.MODAL_BLUR,a.sceneFocus.radii.getOrDefault(a.backdrop,0f),0);
  assertEquals(SceneFocus.MODAL_BLUR,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
  assertEquals(0,a.sceneFocus.radii.getOrDefault((View)a.root.getParent(),0f),0);
  d.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(0,a.sceneFocus.radii.getOrDefault(a.backdrop,0f),0);
  assertEquals(0,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
 }
 @Test public void everyNormalPageIsSharpAndOnlyTheStageIsShaded(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  for(int page:new int[]{0,1,2,3,0}){
   a.page=page;a.build();a.sceneFocus.refresh();
   assertEquals(0,a.sceneFocus.radii.getOrDefault(a.backdrop,0f),0);
   assertEquals(0,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
   assertEquals(page==0?0:SceneFocus.PAGE_SHADE,a.sceneFocus.shadeLevel,0);
   assertSame(a.sceneFocus.shade,a.backdrop.getForeground());
   assertEquals(page==0?0:41,a.sceneFocus.shade.getAlpha(),1);
   assertFalse(a.mainScroll.isVerticalFadingEdgeEnabled());assertTrue(a.root.getParent() instanceof PanelChrome);
  }
 }
 @Test public void kitUsesTheSameMarkOnTheLauncherAndTheEntryPage() throws Exception {
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  a.build();
  assertEquals("BrainRing",a.brandTitle.getText().toString());
  android.text.Spanned title=(android.text.Spanned)a.brandTitle.getText();
  android.text.style.ForegroundColorSpan[] spans=title.getSpans(0,title.length(),android.text.style.ForegroundColorSpan.class);
  assertEquals(1,spans.length);
  assertEquals("Ring",title.toString().substring(title.getSpanStart(spans[0]),title.getSpanEnd(spans[0])));
  assertEquals(UiPalette.ACC,spans[0].getForegroundColor());
  ConnectionArtwork mark=new ConnectionArtwork(a);
  assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO,mark.getImportantForAccessibility());
  mark.scanning(false);
  mark.layout(0,0,100,100);
  Bitmap lamp=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888);
  Bitmap launcher=Bitmap.createBitmap(108,108,Bitmap.Config.ARGB_8888);
  try {
   mark.draw(new Canvas(lamp));
   assertEquals(UiPalette.ACC,lamp.getPixel(16,50));
   assertEquals(UiPalette.ON_ACC,lamp.getPixel(74,26));
   assertTrue(Color.green(lamp.getPixel(50,36))>Color.green(lamp.getPixel(50,63)));
   android.graphics.drawable.AdaptiveIconDrawable icon=(android.graphics.drawable.AdaptiveIconDrawable)a.getDrawable(R.drawable.ic_launcher);
   assertNotNull(icon.getMonochrome());
   android.graphics.drawable.Drawable face=icon.getForeground();
   face.setBounds(0,0,108,108);face.draw(new Canvas(launcher));
   assertEquals(UiPalette.ACC,launcher.getPixel(27,54));
   assertEquals(0,Color.alpha(launcher.getPixel(73,35)));
   assertTrue(Color.green(launcher.getPixel(54,44))>Color.green(launcher.getPixel(54,64)));
  } finally { lamp.recycle();launcher.recycle(); }
 }
}
