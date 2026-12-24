package com.quizbuzzer.kolyademo;

import android.graphics.*;
import android.os.Looper;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Page changes are handed over, not cut, and a missing lamp leaves no dead controls. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,qualifiers="w412dp-h915dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class PageFlow627Test {
  private static final String KIT="AA:BB:CC:DD:EE:FA";
  private ActivityController<MainActivity> c;
  private MainActivity a;
  private final DesignPreviewTest camera=new DesignPreviewTest();

  @Before public void open() throws Exception {
    c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());
    a=c.get();a.otaNotice.stop();
    motion(1);
    a.getSharedPreferences("demo",0).edit().putString("controllerAddress",KIT).putBoolean("rememberController",true).commit();
    a.build();settle();
  }
  @After public void close(){
    a.mini.scanning=false;a.mini.ready=a.mini.physicalConnected=false;
    c.pause().stop().destroy();
  }
  private void motion(float scale) throws Exception {
    Settings.Global.putFloat(a.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,scale);
    java.lang.reflect.Method m=android.animation.ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);
    m.setAccessible(true);m.invoke(null,scale);
  }
  /** By default Robolectric runs a whole animation in one idle; step it like a 60 Hz display. */
  private void realFrames(){
    org.robolectric.shadows.ShadowChoreographer.setFrameDelay(java.time.Duration.ofMillis(16));
    org.robolectric.shadows.ShadowChoreographer.setPaused(true);
  }
  private void idle(int ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(ms,TimeUnit.MILLISECONDS);}
  private void settle(){idle(600);layout();}
  private View screen(){return (View)a.root.getParent();}
  private int width=412,height=915;
  private void layout(){
    View s=screen();
    s.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
    s.layout(0,0,width,height);s.getViewTreeObserver().dispatchOnPreDraw();
  }
  private PageTransition transition(){return ((FloatingPageLayout)a.root).transition;}
  private TextView find(String label){return ActivitySmokeTest.findText(a.root,label);}
  private int top(View v){int[] xy=new int[2];v.getLocationOnScreen(xy);return xy[1];}
  private void shot(String name) throws Exception {camera.capture(screen(),"flow-"+name,412,915);}
  private void disabled(View v){
    if(v.getVisibility()!=View.VISIBLE)return;
    if(v.hasOnClickListeners())assertTrue(v+" "+v.getContentDescription(),v.isEnabled());
    if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)disabled(((ViewGroup)v).getChildAt(i));
  }

  @Test public void tabChangeFadesTheOldPageOutThenTheNewOneIn() throws Exception {
    View old=a.mainScroll;
    realFrames();
    a.selectTab(1);layout();
    assertTrue(transition().running());
    assertNull("The leaving page is only a picture",old.getParent());
    assertEquals(0,transition().enterAlpha(),.001f);
    shot("tab-0");
    float shown=0;int steps=0;
    for(int frame=1;frame<40&&transition().running();frame++){
      idle(16);float now=transition().enterAlpha();
      assertTrue("Fade only moves forward",now>=shown);
      if(now>0&&now<1){steps++;if(steps==1||steps==5)shot("tab-"+(steps==1?1:2));}
      shown=now;
    }
    assertTrue("Several intermediate frames, not one cut: "+steps,steps>=4);
    idle(300);assertFalse(transition().running());assertEquals(0,transition().enterX(),.001f);
    shot("tab-3");
  }
  @Test public void routineRedrawNeverBlinks(){
    a.build();assertFalse(transition().running());
    a.selectTab(3);settle();a.build();assertFalse(transition().running());
  }
  @Test public void quickTabTapsEndOnTheLastPage(){
    a.selectTab(1);layout();idle(100);a.selectTab(2);layout();idle(30);a.selectTab(3);layout();
    settle();assertFalse(transition().running());assertEquals(3,a.navIndex());assertNotNull(find("Пристрої"));
  }
  @Test public void nestedRebuildLeavesOneAnimation(){
    realFrames();
    a.selectTab(1);transition().play(0);
    for(int frame=0;frame<20;frame++)idle(16);
    assertFalse(transition().running());assertEquals(1,transition().enterAlpha(),.001f);
  }
  @Test public void reducedMotionSwitchesAtOnce() throws Exception {
    motion(0);a.selectTab(1);assertFalse(transition().running());assertEquals(1,transition().enterAlpha(),.001f);
  }
  @Test public void leavingTheAppFinishesTheTransition(){
    a.selectTab(1);assertTrue(transition().running());c.pause();assertFalse(transition().running());c.resume();
  }
  @Test public void searchReplacesTheButtonInPlace() throws Exception {
    shot("connect");
    int button=top(find("Відновити зв’язок")),change=top(find("Змінити лампу")),help=top(find("Як підключити лампу"));
    a.mini.scanning=true;
    a.mini.retryDevice=android.bluetooth.BluetoothAdapter.getDefaultAdapter().getRemoteDevice(KIT);
    a.build();settle();shot("search");
    assertEquals(button,top(find("Скасувати пошук")));
    assertEquals(change,top(find("Змінити лампу")));
    assertEquals(help,top(find("Як підключити лампу")));
    a.mini.status("Захист Bluetooth · пошук через 8 с");settle();
    assertEquals("A status line has its own place",button,top(find("Скасувати пошук")));
    assertNotNull(HelpPreviewTest.byDescription(a.root,"Оновлення"));
    a.mini.retryDevice=null;a.build();settle();
    assertNull(find("Змінити лампу"));assertEquals(help,top(find("Як підключити лампу")));
  }
  @Test public void secondHalfOfADoubleTapDoesNotCancelTheSearch(){
    a.mini.scanning=true;a.build();layout();
    View cancel=find("Скасувати пошук");
    boolean[] pressed={false};cancel.setOnTouchListener((v,e)->{pressed[0]=true;return true;});
    touch(cancel);assertFalse(pressed[0]);
    settle();touch(cancel);assertTrue(pressed[0]);
  }
  private void touch(View v){
    int[] xy=new int[2];v.getLocationInWindow(xy);long t=android.os.SystemClock.uptimeMillis();
    for(int action:new int[]{MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP}){
      MotionEvent e=MotionEvent.obtain(t,t,action,xy[0]+20,xy[1]+20,0);
      a.root.dispatchTouchEvent(e);e.recycle();
    }
  }
  @Test public void helpOpensSmoothlyAndCloses() throws Exception {
    realFrames();
    find("Як підключити лампу").performClick();layout();
    TextView connect=find("Відновити зв’язок");int from=top(connect),moved=0,last=from;
    for(int frame=1;frame<=24;frame++){
      idle(16);int y=top(connect);if(y!=last)moved++;last=y;
      if(frame%4==0)shot("help-"+frame/4);
    }
    assertTrue("The button slides, it does not jump: "+moved,moved>=4);
    settle();shot("help");
    assertNotNull(find("Оберіть лампу"));
    find("Згорнути підказки").performClick();layout();
    for(int frame=0;frame<30;frame++)idle(16);
    layout();
    assertNull(find("Оберіть лампу"));assertTrue(find("Лампу збережено").isShown());
    assertEquals(1,find("Лампу збережено").getAlpha(),.001f);
  }
  @Test public void pagesWithoutALampOfferOnlyWorkingActions() throws Exception {
    for(int tab=1;tab<4;tab++){
      a.selectTab(tab);settle();shot("offline-"+tab);disabled(a.body);
      assertNotNull(find("Підключити лампу"));
    }
    assertNull(find("Скинути лампу"));assertNull(find("Швидкий доступ"));
    assertNull(find("Гра на ноутбуці").hasOnClickListeners()?find("Гра на ноутбуці"):null);
    find("Технічні налаштування").performClick();settle();shot("offline-technical");
    assertNotNull(find("Діагностика"));assertNull(find("Індикатори команд"));
  }
  @Test @Config(qualifiers="w412dp-h700dp-mdpi") public void openedTechnicalRowsAreScrolledIntoView() throws Exception {
    height=700;a.selectTab(3);settle();realFrames();assertEquals(0,a.mainScroll.getScrollY());
    find("Технічні налаштування").performClick();
    for(int frame=0;frame<40;frame++){idle(16);a.mainScroll.computeScroll();}
    android.graphics.Rect seen=new android.graphics.Rect();View row=find("Діагностика");
    assertTrue(row.getGlobalVisibleRect(seen));assertEquals("The whole row is on screen",row.getHeight(),seen.height());
    int end=a.body.getHeight()-a.mainScroll.getHeight()+a.mainScroll.getPaddingTop()+a.mainScroll.getPaddingBottom();
    assertTrue(end>0);assertEquals("Scrolled to the very end",end,a.mainScroll.getScrollY());
  }
  @Test public void pagesWithALampKeepEveryTool() throws Exception {
    a.mini.ready=a.mini.physicalConnected=true;a.remoteMode=a.game.externalControl=true;
    for(int tab=1;tab<4;tab++){a.selectTab(tab);settle();shot("linked-"+tab);}
    for(String label:new String[]{"Гра на ноутбуці","Кнопки команд і ведучого","Світло гри","Звуки","Скинути лампу"})assertNotNull(label,find(label));
    a.localMode=true;a.game.externalControl=false;a.selectTab(2);settle();a.mainScroll.scrollTo(0,480);shot("switch");
  }
  @Test public void historyReturnsToTheTabItWasOpenedFrom(){
    a.selectTab(3);settle();a.selectPage(3);settle();
    assertEquals(3,a.navIndex());
    find("До пристроїв").performClick();settle();
    assertEquals(2,a.page);assertEquals(1,a.settingsSection);
  }
}
