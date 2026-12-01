package com.quizbuzzer.kolyademo;

/**
 * GPIO10 preview covers all twelve main pixels; GPIO12 markers are independent.
 */
public final class LedLayout {

  public static int team(int pixel) {
    return -1;
  }

  public static int pixel(int scene, int effect, int color, int speed, int brightness, int count, int index, long elapsed, int urgency, int[] colors) {
    return LedEngine.pixel(scene, effect, color, speed, brightness, count, index, elapsed, urgency);
  }

  private LedLayout() {
  }
}
