package com.quizbuzzer.kolyademo;
import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;
import android.provider.Settings;
import org.junit.*;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.android.controller.ActivityController;
import java.nio.file.*;
import java.util.*;
@RunWith(RobolectricTestRunner.class) @Config(sdk=35,qualifiers="w360dp-h800dp-mdpi") @LooperMode(LooperMode.Mode.PAUSED) @GraphicsMode(GraphicsMode.Mode.NATIVE) @ConscryptMode(ConscryptMode.Mode.OFF) @SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WeatherBackdropTest{
 ActivityController<MainActivity> c;MainActivity a;WeatherBackdrop bg;
 @After public void resetSeason(){WeatherState.monthOverride=0;}
 @Before public void setup()throws Exception{
  WeatherState.monthOverride=6;
  Settings.Global.putFloat(RuntimeEnvironment.getApplication().getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1);
  java.lang.reflect.Method m=ValueAnimator.class.getDeclaredMethod("setDurationScale",float.class);m.setAccessible(true);m.invoke(null,1f);
  c=StartupUi.await(Robolectric.buildActivity(MainActivity.class).setup()).visible();a=c.get();a.otaNotice.stop();a.localMode=true;a.game.externalControl=false;a.game.newGame();a.build();bg=a.weather.backdrop;layout();
 }
 @After public void close(){c.pause().stop().destroy();}
 void layout(){View v=a.getWindow().getDecorView();v.measure(View.MeasureSpec.makeMeasureSpec(360,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));v.layout(0,0,360,800);v.getViewTreeObserver().dispatchOnPreDraw();}
 static String json(int code,int day,float wind,float gust,int dir){return "{\"current\":{\"time\":\"2026-11-28T15:00\",\"weather_code\":"+code+",\"is_day\":"+day+",\"precipitation\":1.2,\"rain\":0.8,\"showers\":0.4,\"snowfall\":1.2,\"cloud_cover\":85,\"wind_speed_10m\":"+wind+",\"wind_gusts_10m\":"+gust+",\"wind_direction_10m\":"+dir+"}}";}
 @Test public void weatherCodesAndDirection()throws Exception{
  int[] codes={0,1,2,3,45,48,51,56,61,66,71,73,75,77,80,82,85,86,95,96,99};int[] types={0,1,1,1,5,5,2,2,2,2,3,3,3,3,2,2,3,3,6,4,4};
  for(int i=0;i<codes.length;i++){WeatherState s=WeatherState.parse(json(codes[i],1,20,30,270),50);assertEquals(types[i],s.kind);assertTrue(s.day);assertTrue(s.autumn);assertEquals(20,s.wind,0);assertEquals(30,s.gust,0);}
  assertTrue(WeatherState.vx(270,20)>19);assertTrue(WeatherState.vx(90,20)<-19);assertTrue(WeatherState.vy(0,20)>19);assertTrue(WeatherState.vy(180,20)<-19);
  assertFalse(WeatherState.autumn(-30,11));assertTrue(WeatherState.autumn(-30,4));
  assertEquals(50.5,WeatherState.rounded(50.45321),0);assertFalse(WeatherFeed.url(50.45321,30.51234).contains("45321"));assertTrue(WeatherFeed.url(50.45321,30.51234).contains("latitude=50.5&longitude=30.5"));
 }
 @Test public void recentRainAndSunAreRequiredForRainbow()throws Exception{
  String base=json(1,1,10,15,270).replace("\"time\":","\"direct_normal_irradiance\":550,\"time\":");
  String hourly=",\"hourly\":{\"time\":[\"2026-11-28T14:00\",\"2026-11-28T15:00\",\"2026-11-28T16:00\"],\"rain\":[0,1.1,5],\"showers\":[0,0,0]}";
  String wet=base.substring(0,base.length()-1)+hourly+"}";
  WeatherState s=WeatherState.parse(wet,50);
  assertTrue(s.wetGround>.35f);assertTrue(s.rainbow>.35f);
  assertEquals(0,WeatherState.parse(wet.replace("\"is_day\":1","\"is_day\":0"),50).rainbow,0);
  assertEquals(0,WeatherState.parse(wet.replace("\"direct_normal_irradiance\":550","\"direct_normal_irradiance\":0"),50).rainbow,0);
  assertEquals(0,WeatherState.parse(wet.replace("\"weather_code\":1","\"weather_code\":61"),50).rainbow,0);
  assertEquals(0,WeatherState.parse(base,50).rainbow,0);
  assertFalse(WeatherState.fallback().known);
 }
 @Test public void permissionAndLifecycle(){assertFalse(a.weather.permitted());assertTrue(a.weather.active);assertNull(a.weather.task);a.weather.pause();assertFalse(a.weather.active);assertFalse(bg.active);assertNull(a.weather.listener);a.weather.resume();assertTrue(bg.active);assertNull(a.weather.task);assertFalse(bg.isClickable());assertFalse(bg.isFocusable());}
 @Test public void windTransitionsAndLeaves(){bg.setWeather(new WeatherState(WeatherState.RAIN,false,true,.8f,15,15,270,.8f));for(int i=0;i<150;i++)bg.step(.033f);assertTrue(bg.wx>25);float first=bg.wx;bg.setWeather(new WeatherState(WeatherState.RAIN,false,true,.8f,45,45,90,.8f));bg.step(.033f);assertTrue(bg.wx>0&&bg.wx<first);for(int i=0;i<200;i++)bg.step(.033f);assertTrue(bg.wx< -70);bg.setWeather(new WeatherState(WeatherState.CLOUD,true,true,0,25,35,270,.4f));assertTrue(bg.desired(WeatherBackdrop.LEAF)>0);for(int i=0;i<350;i++)bg.step(.033f);int leaves=0;for(WeatherBackdrop.Particle p:bg.pool)if(p.kind==WeatherBackdrop.LEAF)leaves++;assertTrue(leaves>0);assertTrue(leaves<=13);}
 @Test public void winterAddsSnowWithoutReplacingLiveWeather(){
  bg.calendar=SeasonPalette.at(new GregorianCalendar(2026,Calendar.JANUARY,15));bg.setWeather(new WeatherState(WeatherState.CLEAR,true,false,0,0,0,0,0));assertEquals(WeatherState.CLEAR,bg.state.kind);assertEquals(16,bg.desired(WeatherState.SNOW));
  for(int i=0;i<60;i++)bg.step(.033f);int flakes=0;for(WeatherBackdrop.Particle p:bg.pool)if(p.kind==WeatherState.SNOW)flakes++;assertTrue(flakes>=16);
  bg.setWeather(new WeatherState(WeatherState.RAIN,true,false,.5f,5,5,0,.5f));assertEquals(WeatherState.RAIN,bg.state.kind);assertTrue(bg.desired(WeatherState.RAIN)>0);assertEquals(16,bg.desired(WeatherState.SNOW));
  bg.calendar=SeasonPalette.at(new GregorianCalendar(2026,Calendar.JUNE,15));assertEquals(0,bg.desired(WeatherState.SNOW));assertTrue(bg.desired(WeatherState.RAIN)>0);
 }
 @Test public void gallery()throws Exception{
  Path out=Path.of(System.getProperty("preview.dir"));Files.createDirectories(out);
  int[] kinds={0,1,2,3,4,5,6,1};String[] names={"clear-night","cloud-day","rain","snow","hail","fog","storm","autumn"};boolean[] days={false,true,false,false,true,false,false,true};
  View decor=a.getWindow().getDecorView();int before=a.root.getChildCount();for(int i=0;i<kinds.length;i++){
   bg.setWeather(new WeatherState(kinds[i],days[i],i==7,.75f,i==7?34:24,40,270,i==0?0:.85f));if(i==7)bg.setWeather(new WeatherState(1,true,true,0,34,45,270,.4f));
   for(int n=0;n<320;n++)bg.step(.033f);
   layout();Bitmap b=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);decor.draw(new Canvas(b));try(java.io.OutputStream stream=Files.newOutputStream(out.resolve(names[i]+".png"))){assertTrue(b.compress(Bitmap.CompressFormat.PNG,100,stream));}b.recycle();
   assertEquals(before,a.root.getChildCount());assertNotNull(a.primary);assertEquals(View.VISIBLE,a.primary.getVisibility());
  }
  bg.setWeather(new WeatherState(WeatherState.CLEAR,true,false,0,6,10,270,.20f,true,.8f,.85f));
  for(int n=0;n<320;n++)bg.step(.033f);layout();Bitmap after=Bitmap.createBitmap(decor.getWidth(),decor.getHeight(),Bitmap.Config.ARGB_8888);decor.draw(new Canvas(after));try(java.io.OutputStream stream=Files.newOutputStream(out.resolve("after-rain-sun.png"))){assertTrue(after.compress(Bitmap.CompressFormat.PNG,100,stream));}after.recycle();
  a.primary.performClick();assertEquals(Game.OPEN,a.game.phase);
 }
}
