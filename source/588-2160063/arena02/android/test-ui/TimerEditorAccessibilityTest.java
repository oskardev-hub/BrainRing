package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.app.Dialog;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Looper;
import android.os.SystemClock;
import android.view.FocusFinder;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;
import static org.robolectric.util.ReflectionHelpers.*;
import static org.robolectric.util.ReflectionHelpers.ClassParameter.from;

/** Measures and dispatches touch on native Views under an IME-sized viewport.
 * The keyboard window, physical device and TalkBack are not being emulated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w320dp-h640dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class TimerEditorAccessibilityTest {
  private ActivityController<MainActivity> activity;
  private MainActivity app;
  private View console;
  private Configuration original;
  private ArenaOperatorLan.Route route;
  private final AtomicInteger transport=new AtomicInteger();

  @Before public void start() {
    activity=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    app=activity.get();app.otaNotice.stop();
    original=new Configuration(app.getResources().getConfiguration());
    route=ArenaOperatorLan.route;
    ArenaOperatorLan.route=address->{transport.incrementAndGet();throw new java.io.IOException("unexpected test transport");};
    console=StageJourneyTest.console(app);
    setField(getField(app.remote,"lamp"),"token","00000000000000000000000000000000");
  }
  @After public void close() {
    Dialog editor=getField(app.remote,"confirmDialog");
    if(editor!=null)editor.dismiss();
    Dialog d=getField(app.remote,"dialog");
    if(d!=null)d.dismiss();
    app.remote.backgrounded();
    app.getResources().updateConfiguration(original,app.getResources().getDisplayMetrics());
    ArenaOperatorLan.route=route;activity.pause().stop().destroy();
  }
  private static void idle(){Shadows.shadowOf(Looper.getMainLooper()).idle();}
  private static TextView label(View root,String word) {
    if(root.getVisibility()!=View.VISIBLE)return null;
    if(root instanceof TextView&&((TextView)root).getText().toString().equals(word))return (TextView)root;
    if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
      TextView found=label(((ViewGroup)root).getChildAt(i),word);if(found!=null)return found;
    }
    return null;
  }
  private static EditText field(View root) {
    if(root instanceof EditText)return (EditText)root;
    if(root instanceof ViewGroup)for(int i=0;i<((ViewGroup)root).getChildCount();i++){
      EditText found=field(((ViewGroup)root).getChildAt(i));if(found!=null)return found;
    }
    return null;
  }
  private void size(int w,int h,float scale) {
    Configuration q=new Configuration(original);q.screenWidthDp=w;q.screenHeightDp=h;q.fontScale=scale;
    app.getResources().updateConfiguration(q,app.getResources().getDisplayMetrics());
    assertEquals(scale,app.getResources().getConfiguration().fontScale,0f);
  }
  private AlertDialog editor(boolean consult) throws Exception {
    JSONObject state=StageJourneyTest.renderConsole(app,"answer",false,0);
    state.put("persist",new JSONObject().put("ok",true).put("pending",false));
    JSONObject a=state.getJSONObject("arena");
    a.put("view","auto").put("paused",true).put("technical",true).put("timerCorrectionPending",false);
    a.getJSONObject("timer").put("running",false).put("left",7800).put("total",30000);
    if(consult){
      a.put("timerCorrection",new JSONObject().put("consult",5000));
      a.put("consult",new JSONObject().put("team",1).put("running",false).put("left",4200).put("total",5000));
    }else a.put("timerCorrection",new JSONObject().put("main",30000));
    callInstanceMethod(app.remote,"render");
    TextView adjust=label(console,"Скоригувати залишок");assertNotNull(adjust);
    assertTrue(adjust.isEnabled());assertTrue(adjust.performClick());
    AlertDialog d=getField(app.remote,"confirmDialog");
    assertNotNull(d);assertTrue(d.isShowing());idle();
    assertEquals(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE,
        d.getWindow().getAttributes().softInputMode&WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST);
    assertNotNull(label(d.getWindow().getDecorView(),consult?"Консультація":"Час на відповідь"));
    return d;
  }
  private ViewGroup layout(AlertDialog d,int outer,int h) {
    ViewGroup decor=(ViewGroup)d.getWindow().getDecorView();
    int w=Math.min(app.dp(560),app.dp(outer-24));
    decor.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(app.dp(h),View.MeasureSpec.AT_MOST));
    decor.layout(0,0,decor.getMeasuredWidth(),decor.getMeasuredHeight());
    decor.getViewTreeObserver().dispatchOnPreDraw();
    return decor;
  }
  private static Rect rect(ViewGroup root,View view) {
    assertNotNull(view);
    Rect r=new Rect(0,0,view.getWidth(),view.getHeight());
    root.offsetDescendantRectToMyCoords(view,r);return r;
  }
  private static void tap(ViewGroup root,View button) {
    Rect bounds=rect(root,button);
    int x=bounds.centerX(),y=bounds.centerY();
    long at=SystemClock.uptimeMillis();
    MotionEvent down=MotionEvent.obtain(at,at,MotionEvent.ACTION_DOWN,x,y,0);
    MotionEvent up=MotionEvent.obtain(at,at+20,MotionEvent.ACTION_UP,x,y,0);
    try {assertTrue(root.dispatchTouchEvent(down));assertTrue(root.dispatchTouchEvent(up));}
    finally {down.recycle();up.recycle();}
    idle();
  }
  private static void contains(ViewGroup root,Rect r) {
    assertTrue("control clipped in "+root.getWidth()+"×"+root.getHeight()+": "+r,
        r.left>=0&&r.top>=0&&r.right<=root.getWidth()&&r.bottom<=root.getHeight()&&r.width()>=48&&r.height()>=48);
  }
  private static void frame(ViewGroup root,String name) throws Exception {
    String output=System.getProperty("preview.dir");
    if(output==null||output.isEmpty())return;
    File folder=new File(output,"timer-a11y");assertTrue(folder.isDirectory()||folder.mkdirs());
    Bitmap bitmap=Bitmap.createBitmap(root.getWidth(),root.getHeight(),Bitmap.Config.ARGB_8888);
    try(FileOutputStream file=new FileOutputStream(new File(folder,name+".png"))){
      root.draw(new Canvas(bitmap));assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,file));
    }finally{bitmap.recycle();}
  }
  private void actions(ViewGroup root,String title) {
    TextView cancel=label(root,"Скасувати"),save=label(root,"Зберегти");
    Rect c=rect(root,cancel),s=rect(root,save);
    System.out.println("EDITOR "+title+" cancel "+c+" save "+s+" frame "+root.getWidth()+"x"+root.getHeight());
    contains(root,c);contains(root,s);assertFalse(Rect.intersects(c,s));
    assertTrue(save.isEnabled()&&cancel.isEnabled());
    for(TextView action:new TextView[]{cancel,save}){
      AccessibilityNodeInfo node=action.createAccessibilityNodeInfo();
      assertEquals(Button.class.getName(),String.valueOf(node.getClassName()));
      assertTrue(node.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK));
      assertEquals(action.getText().toString(),String.valueOf(node.getText()));
      assertEquals("Do not break an action label at accessibility font sizes",1,action.getLayout().getLineCount());
      assertEquals(0,action.getLayout().getEllipsisCount(0));
    }
  }

  @Test public void actionsAreVisibleBeforeAndAfterValidationAcrossScaledViewports() throws Exception {
    int[][] sizes={{320,580},{320,350},{360,440},{412,400},{640,340}};
    for(float scale:new float[]{1f,1.3f,1.35f,1.8f,2f})for(int[] wh:sizes)for(boolean consult:new boolean[]{false,true}){
      size(wh[0],wh[1],scale);
      AlertDialog d=editor(consult);
      ViewGroup root=layout(d,wh[0],wh[1]);EditText input=field(root);assertNotNull(input);
      String title=(consult?"consult":"answer")+"-"+wh[0]+"x"+wh[1]+"-"+scale;
      if(wh[0]==320&&wh[1]==350&&(scale==1.8f||scale==2f))frame(root,title);
      actions(root,title);assertTrue(input.isFocused());
      input.setText("-1,0001");
      tap(root,label(root,"Зберегти"));
      assertTrue(d.isShowing());assertEquals(0,transport.get());
      root=layout(d,wh[0],wh[1]);actions(root,title+"-error");
      if(wh[0]==320&&wh[1]==350&&(scale==1.8f||scale==2f))frame(root,title+"-error");
      tap(root,label(root,"Скасувати"));
      assertFalse(d.isShowing());assertEquals("invalid entry and cancellation must not send a command",0,transport.get());
    }
  }

  @Test public void validationScrollDoesNotHideActionsEvenAt260Dp() throws Exception {
    size(320,260,2f);
    for(boolean consult:new boolean[]{false,true}) {
      AlertDialog d=editor(consult);
      ViewGroup root=layout(d,320,260);EditText input=field(root);
      TextView cancel=label(root,"Скасувати"),save=label(root,"Зберегти");
      input.setText("99999");tap(root,save);root=layout(d,320,260);
      ViewParent parent=input.getParent();while(parent!=null&&!(parent instanceof ScrollView))parent=parent.getParent();
      assertNotNull(parent);ScrollView scroll=(ScrollView)parent;
      assertTrue("extra validation text needs a real scroll range",scroll.getChildAt(0).getHeight()>scroll.getHeight());
      scroll.scrollTo(0,0);assertTrue(scroll.canScrollVertically(1));
      scroll.fullScroll(View.FOCUS_DOWN);
      Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(350));
      actions(root,(consult?"consult":"answer")+"-260-pixel-ime-model");
      assertTrue(scroll.getScrollY()>0);
      tap(root,cancel);assertFalse(d.isShowing());assertEquals(0,transport.get());
    }
  }

  @Test public void aHarmlessRefreshDoesNotMoveFocusOrEraseTheActiveDraft() throws Exception {
    size(320,350,1.3f);
    AlertDialog d=editor(true);ViewGroup root=layout(d,320,350);EditText input=field(root);
    input.setText("1,25");assertTrue(input.isFocused());
    JSONObject prior=getField(app.remote,"state");
    setField(app.remote,"state",new JSONObject(prior.toString()));
    callInstanceMethod(app.remote,"render");idle();
    assertSame(d,getField(app.remote,"confirmDialog"));
    assertTrue(d.isShowing());assertTrue(input.isFocused());assertEquals("1,25",input.getText().toString());
    tap(root,label(root,"Скасувати"));assertFalse(d.isShowing());assertEquals(0,transport.get());
  }

  @Test public void keyboardMovesFromInputToCancelThenSaveOnTheAttachedForm() throws Exception {
    size(320,350,2f);
    AlertDialog d=editor(false);
    ViewGroup modal=layout(d,320,350);
    EditText input=field(modal);
    TextView cancel=label(modal,"Скасувати"),save=label(modal,"Зберегти");
    ViewGroup content=(ViewGroup)input.getParent();
    while(label(content,"Скасувати")==null||label(content,"Зберегти")==null)content=(ViewGroup)content.getParent();
    // Attach the same custom view to the current Activity to model non-touch
    // keyboard focus: a Robolectric floating Dialog lacks a ViewRootImpl.
    ((ViewGroup)content.getParent()).removeView(content);app.setContentView(content);idle();
    content.measure(View.MeasureSpec.makeMeasureSpec(app.dp(296),View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(app.dp(350),View.MeasureSpec.AT_MOST));
    content.layout(0,0,content.getMeasuredWidth(),content.getMeasuredHeight());
    Object window=callInstanceMethod(content,"getViewRootImpl");
    assertNotNull(window);callInstanceMethod(window,"ensureTouchMode",from(boolean.class,false));
    assertFalse(input.isInTouchMode());assertTrue(input.requestFocus());
    assertSame(cancel,FocusFinder.getInstance().findNextFocus(content,input,View.FOCUS_FORWARD));
    assertTrue(cancel.requestFocus());assertSame(cancel,content.findFocus());
    int towardsSave=rect(content,cancel).bottom<=rect(content,save).top?View.FOCUS_DOWN:View.FOCUS_RIGHT;
    assertSame(save,FocusFinder.getInstance().findNextFocus(content,cancel,towardsSave));
    assertSame(save,FocusFinder.getInstance().findNextFocus(content,cancel,View.FOCUS_FORWARD));
    assertTrue(input.getContentDescription().toString().contains("Залишок у секундах"));
    assertTrue(save.requestFocus());assertSame(save,content.findFocus());input.setText("-5");
    long at=SystemClock.uptimeMillis();
    assertTrue(save.dispatchKeyEvent(new KeyEvent(at,at,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER,0)));
    assertTrue(save.dispatchKeyEvent(new KeyEvent(at,at+20,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER,0)));
    idle();
    assertTrue(d.isShowing());assertEquals(0,transport.get());
    assertTrue("Invalid input must be focused for another attempt",input.isFocused());
    assertTrue(cancel.requestFocus());at=SystemClock.uptimeMillis();
    assertTrue(cancel.dispatchKeyEvent(new KeyEvent(at,at,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_CENTER,0)));
    assertTrue(cancel.dispatchKeyEvent(new KeyEvent(at,at+20,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_CENTER,0)));
    idle();assertFalse(d.isShowing());assertEquals(0,transport.get());
  }
}
