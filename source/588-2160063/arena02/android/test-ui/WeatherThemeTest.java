package com.quizbuzzer.kolyademo;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import org.junit.*;import static org.junit.Assert.*;import org.junit.runner.RunWith;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import java.nio.file.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WeatherThemeTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void setup(){WeatherState.monthOverride=6;c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();}
 @After public void close(){WeatherState.monthOverride=0;c.pause().stop().destroy();}
 @Test public void safeAreasOnlyInsetContent(){
  FrameLayout chrome=(FrameLayout)a.root.getParent();
  WindowInsets insets=new WindowInsets.Builder().setInsets(WindowInsets.Type.statusBars(),Insets.of(0,35,0,0)).setInsets(WindowInsets.Type.navigationBars(),Insets.of(0,0,0,24)).build();
  chrome.dispatchApplyWindowInsets(insets);
  FrameLayout.LayoutParams root=(FrameLayout.LayoutParams)a.root.getLayoutParams();
  assertEquals(0,root.topMargin);assertEquals(0,root.bottomMargin);assertEquals(0,chrome.getPaddingTop());assertEquals(0,chrome.getPaddingBottom());
  chrome.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));chrome.layout(0,0,360,800);
  assertEquals(35+a.dp(12),a.body.getPaddingTop());View dock=a.root.getChildAt(a.root.getChildCount()-1);assertEquals(800-24-a.dp(8),dock.getBottom());assertTrue(a.body.getPaddingBottom()>=800-dock.getTop());
  FrameLayout.LayoutParams bg=(FrameLayout.LayoutParams)a.weather.backdrop.getLayoutParams();assertEquals(0,bg.topMargin);assertEquals(0,bg.bottomMargin);
 }
 @Test public void existingSurfacesChangeWithoutRebuild(){
  GradientDrawable d=a.shape(UiPalette.SURFACE,20,UiPalette.LINE);
  GradientDrawable team=a.shape(0xff008cff,12,0);
  int old=d.getColors()[0];LinearLayout root=a.root;
  a.weatherTheme.update(0xff4a6572,0xff243c4f);assertNotEquals(old,d.getColors()[0]);assertEquals(0xff008cff,team.getColor().getDefaultColor());assertSame(root,a.root);
 }
 @Test public void adaptiveAccentAndSemanticColors(){
  TextView label=a.text("Action",15,UiPalette.ACC);TextView action=a.button("Primary",UiPalette.ACC,UiPalette.ON_ACC,null);
  ProductIcon icon=new ProductIcon(a,9,UiPalette.ACC);int old=label.getCurrentTextColor();
  a.weatherTheme.update(0xff1a2642,0xff142237,0xff6bc9e6,.2f);
  assertNotEquals(old,label.getCurrentTextColor());assertEquals(a.weatherTheme.accent,label.getCurrentTextColor());
  assertEquals(UiPalette.ON_ACC,action.getCurrentTextColor());assertEquals(UiPalette.DANGER,a.weatherTheme.ink(UiPalette.DANGER));assertNull(icon.getBackground());
  GradientDrawable surface=a.shape(UiPalette.SURFACE,22,UiPalette.LINE);assertEquals(3,surface.getColors().length);assertNotEquals(surface.getColors()[0],surface.getColors()[2]);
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
  a.page=0;a.build();a.sceneFocus.refresh();assertEquals(0,a.sceneFocus.radii.getOrDefault(a.weather.backdrop,0f),0);assertEquals(0,a.sceneFocus.shadeLevel,0);
  a.page=2;a.build();assertEquals(0,a.sceneFocus.radii.getOrDefault(a.weather.backdrop,0f),0);assertEquals(SceneFocus.PAGE_SHADE,a.sceneFocus.shadeLevel,0);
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
 @Test public void fullHeightScrollKeepsWeatherTransparentAndControlsReachable()throws Exception{
  for(int month:new int[]{6,12}){
   WeatherState.monthOverride=month;a.page=2;a.settingsSection=1;a.build();
   View decor=a.getWindow().getDecorView();
   decor.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));decor.layout(0,0,360,800);
   EdgeFadeScrollView scroll=(EdgeFadeScrollView)a.mainScroll;
   assertFalse(scroll.isVerticalFadingEdgeEnabled());assertEquals(0,scroll.getSolidColor());
   PanelChrome chrome=(PanelChrome)a.root.getParent();
   assertSame(a.weather.backdrop,chrome.getChildAt(0));assertSame(a.root,chrome.getChildAt(1));
   assertSame(a.navigationBackground,a.root.getChildAt(a.root.getChildCount()-1).getBackground());
   View dock=a.root.getChildAt(a.root.getChildCount()-1);assertTrue(a.body.getPaddingTop()>=a.dp(12));assertTrue(a.body.getPaddingBottom()>=a.root.getHeight()-dock.getTop());
   int range=scroll.getChildAt(0).getHeight()-scroll.getHeight();assertTrue(range>0);
   Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888),weather=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);
   a.weather.backdrop.running(false);a.weather.backdrop.draw(new Canvas(weather));
   // At the outer edge no interactive surface is present, including at both viewport boundaries.
   int top=a.root.getTop()+scroll.getTop(),bottom=a.root.getTop()+scroll.getBottom();
   for(int y:new int[]{0,top,top+1,bottom-1,799}){
    assertTrue(y>=0&&y<800);
    for(int position:new int[]{0,range/2,range}){
     scroll.scrollTo(0,position);chrome.draw(new Canvas(b));assertEquals("month="+month+" y="+y,weather.getPixel(0,y),b.getPixel(0,y));
    }
   }
   b.recycle();weather.recycle();
  }
 }
 @Test public void modalDoesNotDoubleBlurWeather(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  a.page=2;a.build();
  android.app.AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Dialog").setMessage("Content").show();
  org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(SceneFocus.MODAL_BLUR,a.sceneFocus.radii.getOrDefault(a.weather.backdrop,0f),0);
  assertEquals(SceneFocus.MODAL_BLUR,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
  assertEquals(0,a.sceneFocus.radii.getOrDefault((View)a.root.getParent(),0f),0);
  d.dismiss();org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  assertEquals(0,a.sceneFocus.radii.getOrDefault(a.weather.backdrop,0f),0);
  assertEquals(0,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
 }
 @Test public void pausedWeatherKeepsInterpolatedState(){
  WeatherBackdrop b=a.weather.backdrop;
  b.setWeather(new WeatherState(WeatherState.RAIN,true,false,.8f,10,15,270,.9f));
  b.step(.033f);float previous=b.day;
  b.running(false);b.layout(0,0,360,800);Bitmap img=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);
  b.draw(new Canvas(img));img.recycle();assertEquals(previous,b.day,0);
 }
 @Test public void everyNormalPageIsSharpAndOnlyWeatherIsShaded(){
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0);
  for(int page:new int[]{0,1,2,3,0}){
   a.page=page;a.build();a.sceneFocus.refresh();
   assertEquals(0,a.sceneFocus.radii.getOrDefault(a.weather.backdrop,0f),0);
   assertEquals(0,a.sceneFocus.radii.getOrDefault(a.root,0f),0);
   assertEquals(page==0?0:SceneFocus.PAGE_SHADE,a.sceneFocus.shadeLevel,0);
   assertSame(a.sceneFocus.shade,a.weather.backdrop.getForeground());
   assertEquals(page==0?0:41,a.sceneFocus.shade.getAlpha(),1);
   assertFalse(a.mainScroll.isVerticalFadingEdgeEnabled());assertTrue(a.root.getParent() instanceof PanelChrome);
  }
 }
 void shot(String name,int kind,boolean day,int page,boolean busy)throws Exception{
  a.localMode=page==1;a.mini.scanning=busy;a.page=page;a.build();WeatherBackdrop bg=a.weather.backdrop;
  View v=a.getWindow().getDecorView();v.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));v.layout(0,0,360,800);
  bg.setWeather(new WeatherState(kind,day,true,.7f,22,35,270,.8f));for(int i=0;i<220;i++)bg.step(.033f);
  Bitmap b=Bitmap.createBitmap(360,800,Bitmap.Config.ARGB_8888);v.draw(new Canvas(b));java.nio.file.Path out=java.nio.file.Path.of(System.getProperty("preview.dir"));Files.createDirectories(out);try(java.io.OutputStream f=Files.newOutputStream(out.resolve(name+".png"))){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,f));}b.recycle();
  if(busy){assertNull(ActivitySmokeTest.findText(a.root,"Підключення триває…"));assertNotNull(ActivitySmokeTest.findText(a.root,"Скасувати підключення"));}
 }
 @Test public void gallery()throws Exception{shot("connecting-rain",2,false,0,true);shot("connecting-day",0,true,0,false);shot("connecting-snow",3,false,0,true);shot("teams-snow",3,false,1,false);shot("settings-day",1,true,2,false);}
}
