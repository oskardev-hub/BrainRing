package com.quizbuzzer.kolyademo;

/**
 * Bounded transport retry; protocol errors are handled separately.
 */
public final class BlePolicy {

  public static boolean retry(int status, int retries) {
    return retries < 2 && (status == 0 || status == 8 || status == 19 || status == 22 || status == 62 || status == 133 || status == 143 || status == 147 || status == 257);
  }

  public static int lastRead(boolean names) {
    return names ? 9 : 5;
  }

  public static String failure(boolean connected, int code, String stage) {
    return connected ? "Зв’язок перервано" : "Не вдалося підключитися";
  }
}
