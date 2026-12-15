package android.os; public class SystemClock {public static long time=100000;public static long elapsedRealtime(){return time;}public static long elapsedRealtimeNanos(){return time*1000000L;}}
