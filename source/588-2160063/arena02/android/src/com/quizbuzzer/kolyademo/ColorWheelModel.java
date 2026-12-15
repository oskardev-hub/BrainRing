package com.quizbuzzer.kolyademo;

/**
 * Wheel orientation: red at top, hue increases clockwise.
 */
public final class ColorWheelModel {

  public static float hue(float x, float y) {
    return (float) ((Math.toDegrees(Math.atan2(y, x)) + 450) % 360);
  }

  public static float saturation(float x, float y, float radius) {
    return radius <= 0 ? 0 : Math.min(1, (float) Math.hypot(x, y) / radius);
  }

  public static float handleX(float hue, float saturation, float radius) {
    return (float) Math.sin(Math.toRadians(hue)) * saturation * radius;
  }

  public static float handleY(float hue, float saturation, float radius) {
    return -(float) Math.cos(Math.toRadians(hue)) * saturation * radius;
  }

  public static int rgb(float hue, float saturation, float value) {
    float h = ((hue % 360) + 360) % 360 / 60f, s = Math.max(0, Math.min(1, saturation)), v = Math.max(0, Math.min(1, value));
    int sector = (int) Math.floor(h);
    float f = h - sector, p = v * (1 - s), q = v * (1 - s * f), t = v * (1 - s * (1 - f)), r = 0, g = 0, b = 0;
    switch(sector) {
      case 0:
        r = v;
        g = t;
        b = p;
        break;
      case 1:
        r = q;
        g = v;
        b = p;
        break;
      case 2:
        r = p;
        g = v;
        b = t;
        break;
      case 3:
        r = p;
        g = q;
        b = v;
        break;
      case 4:
        r = t;
        g = p;
        b = v;
        break;
      default:
        r = v;
        g = p;
        b = q;
    }
    return 0xff000000 | (Math.round(r * 255) << 16) | (Math.round(g * 255) << 8) | Math.round(b * 255);
  }

  private ColorWheelModel() {
  }
}
