package com.quizbuzzer.kolyademo;
import org.json.JSONObject;
import java.util.Calendar;
final class WeatherState {
 static final int CLEAR=0,CLOUD=1,RAIN=2,SNOW=3,HAIL=4,FOG=5,STORM=6;
 final int kind;final boolean day,autumn,known;final float wetGround,rainbow;final float amount,wind,gust,direction,cloud;
 WeatherState(int k,boolean d,boolean a,float p,float w,float g,float dir,float c){
  this(k,d,a,p,w,g,dir,c,true,0,0);
 }
 WeatherState(int k,boolean d,boolean a,float p,float w,float g,float dir,float c,boolean known,float wet,float bow){
  this.known=known;wetGround=clamp(wet,0,1);rainbow=d?clamp(bow,0,1):0;
  kind=k;day=d;autumn=a;amount=clamp(p,0,1);wind=clamp(w,0,100);gust=clamp(g,wind,140);direction=((dir%360)+360)%360;cloud=clamp(c,0,1);
 }
 static float clamp(float x,float lo,float hi){return Float.isNaN(x)||Float.isInfinite(x)?lo:Math.max(lo,Math.min(hi,x));}
 static boolean autumn(double lat,int month){return lat>=0?month>=9&&month<=11:month>=3&&month<=5;}
 /** Dec-Feb: calm snow all the time, whatever the real weather is. Outside winter the live weather applies again. */
 static boolean winter(int month){return month==12||month<=2;}
 static int monthOverride=0; // tests only
 static int month(){return monthOverride>0?monthOverride:Calendar.getInstance().get(Calendar.MONTH)+1;}
 static boolean winter(){return winter(month());}
 static WeatherState seasonal(WeatherState s,int month){
  if(!winter(month))return s;
  return new WeatherState(SNOW,s.day,false,.6f,Math.min(s.wind,6),Math.min(s.gust,10),s.direction,Math.max(s.cloud,.35f),true,0,0);
 }
 static WeatherState seasonal(WeatherState s){return seasonal(s,month());}
 static WeatherState fallback(){int h=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);return new WeatherState(CLEAR,h>=7&&h<19,false,0,0,0,0,0,false,0,0);}
 static WeatherState parse(String json,double lat)throws Exception{
  JSONObject root=new JSONObject(json),c=root.getJSONObject("current");int code=c.getInt("weather_code"),day=c.getInt("is_day");
  if(day!=0&&day!=1)throw new IllegalArgumentException("day");
  int kind=code==0?CLEAR:code>=1&&code<=3?CLOUD:code==45||code==48?FOG:code==71||code==73||code==75||code==77||code==85||code==86?SNOW:code==96||code==99?HAIL:code==95?STORM:code>=51&&code<=67||code>=80&&code<=82?RAIN:CLOUD;
  float rain=clamp((float)c.optDouble("rain",0),0,30)+clamp((float)c.optDouble("showers",0),0,30),snow=clamp((float)c.optDouble("snowfall",0),0,30);
  float p=kind==SNOW?snow:Math.max(rain,(float)c.optDouble("precipitation",0));
  float intensity=(kind==RAIN||kind==SNOW||kind==HAIL||kind==STORM)?clamp(.14f+(float)Math.sqrt(Math.max(0,p))*0.46f,.14f,1):0;
  int month=Calendar.getInstance().get(Calendar.MONTH)+1;
  String time=c.optString("time","");if(time.length()>=7)try{month=Integer.parseInt(time.substring(5,7));}catch(NumberFormatException ignored){}
  float recent=0;
  org.json.JSONObject hourly=root.optJSONObject("hourly");
  if(hourly!=null&&time.length()>=16){
   java.text.SimpleDateFormat fmt=new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm",java.util.Locale.US);fmt.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));fmt.setLenient(false);
   org.json.JSONArray times=hourly.optJSONArray("time"),rs=hourly.optJSONArray("rain"),ss=hourly.optJSONArray("showers");
   if(times!=null&&rs!=null&&ss!=null)try{
    long now=fmt.parse(time.substring(0,16)).getTime();
    for(int i=0;i<times.length();i++){long age=now-fmt.parse(times.getString(i)).getTime();if(age>=0&&age<=3*3600000L){
      float r=(float)(rs.optDouble(i,0)+ss.optDouble(i,0));if(r>.08f)recent=Math.max(recent,(float)Math.exp(-age/5400000.0)*clamp(.45f+r,0,1));
    }}
   }catch(Exception ignored){}
  }
  boolean raining=kind==RAIN||kind==STORM||kind==HAIL;
  float wet=Math.max(recent,raining?Math.max(.5f,intensity):0);
  float sun=clamp((float)c.optDouble("direct_normal_irradiance",0)/350,0,1);
  float bow=day==1&&!raining&&(kind==CLEAR||kind==CLOUD)&&recent>.35f&&sun>.25f?recent*sun:0;
  return new WeatherState(kind,day==1,autumn(lat,month),intensity,(float)c.getDouble("wind_speed_10m"),(float)c.getDouble("wind_gusts_10m"),(float)c.getDouble("wind_direction_10m"),(float)c.getDouble("cloud_cover")/100,true,wet,bow);
 }
 static double rounded(double x){return Math.round(x*10.0)/10.0;}
 static float vx(float direction,float speed){return -(float)Math.sin(Math.toRadians(direction))*speed;}
 static float vy(float direction,float speed){return (float)Math.cos(Math.toRadians(direction))*speed;}
}
