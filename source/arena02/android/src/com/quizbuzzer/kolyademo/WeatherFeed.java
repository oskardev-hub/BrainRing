package com.quizbuzzer.kolyademo;
import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.*;
import android.os.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.*;
import javax.net.ssl.HttpsURLConnection;
/** Optional coarse location, foreground only. No location persistence or server-side account. */
final class WeatherFeed {
 static final int PERMISSION=97;
 static final long REFRESH=15*60*1000L, RETRY=5*60*1000L, MAX_FIX_AGE=60*60*1000L;
 final MainActivity host;final ExecutorService executor=Executors.newSingleThreadExecutor();
 WeatherBackdrop backdrop;LocationManager manager;LocationListener listener;Future<?> task;volatile HttpsURLConnection connection;
 volatile boolean active;boolean askedThisSession;volatile int generation;long nextFetch,lastSuccess;
 final Runnable refresh=new Runnable(){public void run(){refresh();}};
 final Runnable timeout=new Runnable(){public void run(){removeLocation();schedule(RETRY);}};
 WeatherFeed(MainActivity h){host=h;}
 boolean permitted(){return host.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED||host.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
 boolean ask(){if(!host.foreground||host.destroyed||permitted()||askedThisSession||host.getSharedPreferences("weather",0).getBoolean("asked",false))return false;
  askedThisSession=true;host.getSharedPreferences("weather",0).edit().putBoolean("asked",true).apply();
  try{host.requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION},PERMISSION);return true;}catch(RuntimeException ignored){return false;}
 }
 void permissionResult(){if(permitted()){nextFetch=0;if(active)refresh();}}
 void resume(){active=true;if(backdrop!=null)backdrop.running(true);if(permitted())schedule(Math.max(0,nextFetch-SystemClock.elapsedRealtime()));else if(backdrop!=null)backdrop.setWeather(WeatherState.fallback());}
 void pause(){active=false;generation++;host.handler.removeCallbacks(refresh);removeLocation();if(task!=null){task.cancel(true);task=null;}HttpsURLConnection c=connection;if(c!=null)c.disconnect();if(backdrop!=null)backdrop.running(false);}
 void destroy(){pause();executor.shutdownNow();}
 void schedule(long ms){host.handler.removeCallbacks(refresh);if(active&&permitted())host.handler.postDelayed(refresh,ms);}
 void removeLocation(){host.handler.removeCallbacks(timeout);if(manager!=null&&listener!=null)try{manager.removeUpdates(listener);}catch(RuntimeException ignored){}listener=null;}
 boolean fresh(Location l){return l!=null&&System.currentTimeMillis()-l.getTime()>=-60000&&System.currentTimeMillis()-l.getTime()<=MAX_FIX_AGE;}
 void refresh(){if(!active||!permitted()||host.destroyed)return;if(task!=null&&!task.isDone())return;removeLocation();
  try{
   manager=(LocationManager)host.getSystemService(Context.LOCATION_SERVICE);if(manager==null){schedule(RETRY);return;}
   Location best=null;for(String provider:new String[]{LocationManager.NETWORK_PROVIDER,LocationManager.PASSIVE_PROVIDER,LocationManager.GPS_PROVIDER})try{Location l=manager.getLastKnownLocation(provider);if(fresh(l)&&(best==null||l.getTime()>best.getTime()))best=l;}catch(RuntimeException ignored){}
   if(best!=null){fetch(best);return;}
   String provider=manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)?LocationManager.NETWORK_PROVIDER:host.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED&&manager.isProviderEnabled(LocationManager.GPS_PROVIDER)?LocationManager.GPS_PROVIDER:null;if(provider==null){schedule(RETRY);return;}
   listener=new LocationListener(){public void onLocationChanged(Location l){removeLocation();if(active&&permitted()&&l!=null)fetch(l);}
    public void onProviderEnabled(String p){}public void onProviderDisabled(String p){removeLocation();schedule(RETRY);}public void onStatusChanged(String p,int s,Bundle b){}};
   manager.requestSingleUpdate(provider,listener,Looper.getMainLooper());host.handler.postDelayed(timeout,10000);
  }catch(RuntimeException e){removeLocation();schedule(RETRY);}
 }
 static String url(double latitude,double longitude){return String.format(Locale.US,"https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f&current=is_day,weather_code,precipitation,rain,showers,snowfall,cloud_cover,wind_speed_10m,wind_direction_10m,wind_gusts_10m,direct_normal_irradiance&hourly=rain,showers&past_days=1&timezone=auto&forecast_days=1",WeatherState.rounded(latitude),WeatherState.rounded(longitude));}
 void fetch(Location l){if(!active||!permitted())return;final double lat=WeatherState.rounded(l.getLatitude()),lon=WeatherState.rounded(l.getLongitude());final int id=++generation;
  task=executor.submit(new Runnable(){public void run(){WeatherState result=null;HttpsURLConnection c=null;
   try{if(Thread.currentThread().isInterrupted()||!active||id!=generation)return;c=(HttpsURLConnection)new URL(url(lat,lon)).openConnection();connection=c;if(!active||id!=generation)return;c.setInstanceFollowRedirects(false);c.setConnectTimeout(8000);c.setReadTimeout(8000);c.setRequestProperty("Accept","application/json");
    if(c.getResponseCode()!=200)throw new IOException("weather");try(InputStream in=c.getInputStream();ByteArrayOutputStream out=new ByteArrayOutputStream()){byte[] b=new byte[4096];int n;while((n=in.read(b))!=-1){if(out.size()+n>65536)throw new IOException("weather size");out.write(b,0,n);}result=WeatherState.parse(new String(out.toByteArray(),StandardCharsets.UTF_8),lat);}
   }catch(Exception ignored){}finally{if(c!=null)c.disconnect();if(connection==c)connection=null;}
   final WeatherState state=result;host.handler.post(new Runnable(){public void run(){if(id!=generation||!active||!permitted()||host.destroyed)return;task=null;nextFetch=SystemClock.elapsedRealtime()+(state==null?RETRY:REFRESH);if(state!=null){lastSuccess=SystemClock.elapsedRealtime();if(backdrop!=null)backdrop.setWeather(state);}else if(backdrop!=null&&(lastSuccess==0||SystemClock.elapsedRealtime()-lastSuccess>3600000L))backdrop.setWeather(WeatherState.fallback());schedule(state==null?RETRY:REFRESH);}});
  }});
 }
}
