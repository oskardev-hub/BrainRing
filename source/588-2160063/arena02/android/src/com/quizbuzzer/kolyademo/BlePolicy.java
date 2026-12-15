package com.quizbuzzer.kolyademo;

/**
 * Bounded transport retry; protocol errors are handled separately.
 */
public final class BlePolicy {

  public static boolean retry(int status, int retries) {
    return retries < 2 && (status == 0 || status == 8 || status == 19 || status == 22 || status == 62 || status == 133 || status == 143 || status == 147 || status == 257);
  }

  // Only completed ATT reads. A link failure or a write is never replayed here.
  static boolean retryRead(int status,int field,int prior,boolean linked,boolean refreshing,boolean transferring){
    return status==133 && (field==4||field==5) && prior==0 && linked && !refreshing && !transferring;
  }

  public static int lastRead(boolean names) {
    return names ? 9 : 5;
  }

  public static String failure(boolean connected, int code, String stage) {
    return connected ? "Зв’язок перервано" : "Не вдалося підключитися";
  }
}
