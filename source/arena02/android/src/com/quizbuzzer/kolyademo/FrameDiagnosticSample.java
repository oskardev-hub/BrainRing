package com.quizbuzzer.kolyademo;
/** Counts rendered frames, not display refreshes or a claimed FPS guarantee. */
final class FrameDiagnosticSample {
 static final class Report { final int frames,slow,maxMs,elapsedMs,dropped;Report(int f,int s,int m,int e,int d){frames=f;slow=s;maxMs=m;elapsedMs=e;dropped=d;} }
 private long start=-1,max;private int frames,slow,dropped;
 Report record(long now,long ns,int drop){if(start<0)start=now;if(ns>=0){frames++;if(ns>16666667L)slow++;max=Math.max(max,ns);}dropped+=Math.max(0,drop);long elapsed=now-start;if(elapsed<5000)return null;Report r=new Report(frames,slow,(int)Math.min(Integer.MAX_VALUE,(max+999999)/1000000),(int)Math.min(Integer.MAX_VALUE,elapsed),dropped);start=now;max=0;frames=slow=dropped=0;return r;}
}
