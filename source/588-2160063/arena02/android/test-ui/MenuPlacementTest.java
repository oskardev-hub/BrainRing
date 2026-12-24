package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import static org.junit.Assert.*;
import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.app.AlertDialog;import android.view.*;import android.widget.*;import android.graphics.*;import android.os.Looper;
@RunWith(RobolectricTestRunner.class) @Config(sdk={23,32,35},qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.LEGACY) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class MenuPlacementTest {
 ActivityController<MainActivity> c;MainActivity a;
 @Before public void start(){c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());a=c.get();}
 @After public void stop(){a.mini.ready=false;c.pause().stop().destroy();}
 @Test public void windowHasFinalPositionBeforeAttach(){
  AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setTitle("Menu").setMessage("Test").setPositiveButton("OK",null).create();
  WindowManager.LayoutParams before=new WindowManager.LayoutParams();before.copyFrom(d.getWindow().getAttributes());
  assertEquals(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL,before.gravity);assertEquals(a.dp(336),before.width);assertEquals(a.dp(12),before.y);
  d.show();Shadows.shadowOf(Looper.getMainLooper()).idle();WindowManager.LayoutParams after=d.getWindow().getAttributes();assertEquals(before.gravity,after.gravity);assertEquals(before.width,after.width);assertEquals(before.y,after.y);assertEquals(before.windowAnimations,after.windowAnimations);d.dismiss();
 }
 @Test public void validatorsKeepPreparedWindowAndDoNotSlideContent(){
  EditText input=new EditText(a);input.setText("draft");AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setView(input).setPositiveButton("Save",null).create();
  ProductDialog.onShow(d,shown->d.getButton(-1).setOnClickListener(v->input.setError("invalid")));d.show();Shadows.shadowOf(Looper.getMainLooper()).idle();
  assertEquals(0,d.getWindow().getDecorView().getTranslationY(),.001f);assertEquals(0,d.getWindow().getDecorView().getTranslationX(),.001f);d.getButton(-1).performClick();assertTrue(d.isShowing());assertNotNull(input.getError());d.dismiss();
 }
 @Test public void lampEditorRetainsNeutralAction(){a.controllerLampMode=true;new EffectEditor(a,true).show();AlertDialog d=org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();assertNotNull(d.getButton(-3));assertEquals(View.VISIBLE,d.getButton(-3).getVisibility());assertEquals("До гри",d.getButton(-3).getText().toString());d.dismiss();}
 @Test public void openingAnEditorDoesNotRequestKeyboardAutomatically(){AlertDialog d=new ProductDialog.Builder(a,R.style.ProductDialog).setView(new EditText(a)).create();assertEquals(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN,d.getWindow().getAttributes().softInputMode&WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE);d.show();d.dismiss();}
 @Test public void pageAppearsWithoutPositionalTranslation(){a.goPage(1);assertEquals(0,a.body.getTranslationX(),.001f);assertEquals(0,a.body.getTranslationY(),.001f);a.mini.ready=true;a.mini.physicalConnected=true;a.goPage(2);assertEquals(0,a.body.getTranslationX(),.001f);assertFalse(a.ruleInputs[0].hasFocus());}
 @Test public void quietScanMarkerNeverSchedulesAnimation(){
  ExpressiveProgress marker=new ExpressiveProgress(a,"Search");a.body.addView(marker,new LinearLayout.LayoutParams(200,20));marker.busy(true);marker.measure(View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(20,View.MeasureSpec.EXACTLY));marker.layout(0,0,200,20);
  Bitmap first=Bitmap.createBitmap(200,20,Bitmap.Config.ARGB_8888);marker.draw(new Canvas(first));assertFalse(marker.scheduled);assertFalse(marker.animateNow());Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));Bitmap second=Bitmap.createBitmap(200,20,Bitmap.Config.ARGB_8888);marker.draw(new Canvas(second));assertTrue(first.sameAs(second));marker.busy(false);assertEquals(View.GONE,marker.getVisibility());first.recycle();second.recycle();
 }
}
