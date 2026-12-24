package com.quizbuzzer.kolyademo;
import org.junit.*;import org.junit.runner.RunWith;import org.robolectric.*;import org.robolectric.annotation.*;import org.robolectric.android.controller.ActivityController;
import android.view.*;import android.graphics.*;import android.widget.*;import java.io.*;
import static org.junit.Assert.*;
/** The offline help on a real MainActivity: entry points, pages, search; writes previews. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class HelpPreviewTest {
 void capture(View view,String name,int width,int height)throws Exception{view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));view.layout(0,0,width,height);view.getViewTreeObserver().dispatchOnPreDraw();Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);view.draw(new Canvas(bitmap));File folder=new File(System.getProperty("preview.dir","build/previews"),"help");folder.mkdirs();try(FileOutputStream out=new FileOutputStream(new File(folder,name+".png"))){bitmap.compress(Bitmap.CompressFormat.PNG,100,out);}bitmap.recycle();}
 static boolean shows(View v,String text){
  if(v instanceof TextView&&((TextView)v).getText().toString().contains(text)&&v.isShown())return true;
  if(v instanceof ViewGroup)for(int i=0;i<((ViewGroup)v).getChildCount();i++)if(shows(((ViewGroup)v).getChildAt(i),text))return true;
  return false;
 }
 static View byDescription(View view,String text) {
  if (text.contentEquals(view.getContentDescription()==null?"":view.getContentDescription())) return view;
  if (view instanceof ViewGroup) for(int i=0;i<((ViewGroup)view).getChildCount();i++) {
   View match=byDescription(((ViewGroup)view).getChildAt(i),text);
   if(match!=null)return match;
  }
  return null;
 }
 @Test public void helpOpensSearchesAndNavigates()throws Exception{
  ActivityController<MainActivity> c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup());MainActivity a=c.get();
  android.provider.Settings.Global.putFloat(a.getContentResolver(),android.provider.Settings.Global.ANIMATOR_DURATION_SCALE,0f);
  a.page=2;a.settingsSection=1;a.build();shadowIdle();
  capture((View)a.root.getParent(),"00-settings-how-to-play",360,800);
  View entry=byDescription(a.root,"Довідка");
  assertNotNull("settings offers the full help",entry);
  assertTrue(entry.performClick());shadowIdle();
  android.app.Dialog help=org.robolectric.shadows.ShadowDialog.getLatestDialog();
  assertTrue(help.isShowing());
  assertTrue(shows(help.getWindow().getDecorView(),"Чим допомогти?"));
  help.dismiss();
  HelpScreen s=HelpScreen.show(a);shadowIdle();assertNotNull(s);
  View w=s.dialog.getWindow().getDecorView();
  assertTrue(shows(w,"Чим допомогти?"));assertTrue(shows(w,"Безпека та догляд"));
  assertTrue(shows(w,"Класична гра: швидкий старт"));
  assertFalse(shows(w,"Тренування без лампи"));
  assertTrue(s.kb.search("тренування").isEmpty());
  assertTrue(shows(w,"Гра на ноутбуці"));
  capture(w,"01-home",360,800);
  final KnowledgeBase.Category cat=s.kb.categories.get(2);s.go(()->s.category(cat));shadowIdle();
  assertTrue(shows(w,cat.articles.get(0).title));capture(w,"02-category",360,800);
  final KnowledgeBase.Article safety=s.kb.find("Безпека акумуляторів");s.go(()->s.article(safety));shadowIdle();
  assertTrue(shows(w,"Обережно"));capture(w,"03-article-warning",360,800);
  final KnowledgeBase.Article steps=s.kb.find("Гра на ноутбуці");s.go(()->s.article(steps));shadowIdle();assertTrue(shows(w,"Розширити"));capture(w,"04-article-steps",360,800);
  s.search.setText("заряд");shadowIdle();
  assertTrue(shows(w,"Заряд кнопки"));capture(w,"05-search",360,800);
  s.go(()->s.article(s.kb.find("Заряд кнопки")));shadowIdle();
  assertEquals("",s.search.getText().toString());s.up();shadowIdle();
  assertEquals("заряд",s.search.getText().toString());assertTrue(shows(w,"Заряд кнопки"));
  assertTrue(s.clear.performClick());shadowIdle();assertTrue(shows(w,"Розширити"));
  s.search.setText("щщщщщ");shadowIdle();assertTrue(shows(w,"Нічого не знайдено"));capture(w,"06-search-empty",360,800);
  s.up();shadowIdle();assertEquals("",s.search.getText().toString());
  s.up();s.up();s.up();shadowIdle();assertTrue("back returns home",shows(w,"Чим допомогти?"));
  s.up();shadowIdle();assertFalse("back from home closes",s.dialog.isShowing());
  c.pause().stop().destroy();
 }
 static void shadowIdle(){org.robolectric.shadows.ShadowLooper.idleMainLooper();}
}
