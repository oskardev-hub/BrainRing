package com.quizbuzzer.kolyademo;

/**
 * Integer effect renderer shared conceptually with ESP; packed 24-bit RGB output.
 */
public final class LedEngine {

  private static int ease(int x) {
    return x * x * (765 - 2 * x) / 65025;
  }

  private static int pulse(long t, long period) {
    long phase = t % period;
    return ease((int) ((phase < period / 2 ? phase : period - phase) * 510 / period));
  }

  private static int rgb(int r, int g, int b) {
    return r << 16 | g << 8 | b;
  }

  private static int blend(int a, int b, int amount) {
    return rgb((((a >> 16) & 255) * (255 - amount) + ((b >> 16) & 255) * amount) / 255, (((a >> 8) & 255) * (255 - amount) + ((b >> 8) & 255) * amount) / 255, ((a & 255) * (255 - amount) + (b & 255) * amount) / 255);
  }

  private static int wheel(int hue) {
    hue &= 255;
    if (hue < 85)
      return rgb(255 - hue * 3, hue * 3, 0);
    if (hue < 170) {
      hue -= 85;
      return rgb(0, 255 - hue * 3, hue * 3);
    }
    hue -= 170;
    return rgb(hue * 3, 0, 255 - hue * 3);
  }

  private static int lavaBlob(long position, long center, long width) {
    long distance = Math.abs(position - center);
    return distance >= width ? 0 : ease((int) ((width - distance) * 255 / width));
  }

  public static int lavaLevel(int count, int pixel, long elapsed) {
    if (count <= 1)
      return 170 + pulse(elapsed, 6200) * 55 / 255 + pulse(elapsed + 900, 9700) * 30 / 255;
    long position = (long) pixel * 4095 / (count - 1);
    long c1 = (long) pulse(elapsed + 1400, 10500) * 4095 / 255;
    long c2 = (long) (255 - pulse(elapsed + 2900, 13700)) * 4095 / 255;
    long c3 = (long) pulse(elapsed + 5700, 17300) * 4095 / 255;
    long w1 = 650 + (long) pulse(elapsed, 8300) * 500 / 255;
    long w2 = 500 + (long) pulse(elapsed + 1700, 11900) * 650 / 255;
    long w3 = 400 + (long) pulse(elapsed + 3600, 9700) * 300 / 255;
    int field = lavaBlob(position, c1, w1) + lavaBlob(position, c2, w2) + lavaBlob(position, c3, w3);
    return 132 + Math.min(255, field) * 123 / 255;
  }

  public static int pixel(int scene, int effect, int color, int speed, int brightness, int count, int i, long elapsed, int urgency) {
    int signalLevel = 255;
    int source = color & 0xffffff;
    if (scene == 7) return source;
    if (scene == 8)
      return elapsed < 720 ? (elapsed % 240 < 120 ? 0xff0000 : 0) : source;
    if (scene == 2) {
      int level = lavaLevel(count, i, elapsed);
      return rgb(((source >> 16) & 255) * level / 255, ((source >> 8) & 255) * level / 255, (source & 255) * level / 255);
    }
    if (scene == 3 || scene == 4) {
      boolean on = scene == 3 ? elapsed >= 80 && elapsed < 700 : elapsed >= 80 && elapsed < 220 || elapsed >= 380 && elapsed < 520;
      if (!on)
        return 0;
      int signal = scene == 3 ? 0x00ff3e : 0xff1218;
      return rgb(((signal >> 16) & 255) * signalLevel / 255, ((signal >> 8) & 255) * signalLevel / 255, (signal & 255) * signalLevel / 255);
    }
    int c = color & 0xffffff;
    switch(scene) {
      case 0:
        c = rgb(130, 115, 255);
        break;
      case 1:
        c = rgb(70, 220, 180);
        break;
      case 3:
        c = rgb(0, 255, 62);
        break;
      case 4:
      case 8:
        c = rgb(255, 38, 58);
        break;
      case 9:
        c = rgb(255, 163, 66);
        break;
      case 5:
      case 6:
        c = rgb(255, 186, 45);
        break;
      default:
        break;
    }
    int level = 255, period = 3000 - speed * 25;
    count = Math.max(1, count);
    switch(effect) {
      case 1:
        level = level * (45 + pulse(elapsed, period * 2) * 210 / 255) / 255;
        break;
      case 2:
        if (elapsed % period >= period / 2)
          level = 0;
        break;
      case 3:
        long travel = period * 2;
        if (count == 1)
          level = level * (50 + pulse(elapsed, travel) * 205 / 255) / 255;
        else {
          long head = (long) (count - 1) * 256 * pulse(elapsed, travel) / 255, pos = i * 256L, distance = Math.abs(head - pos), width = Math.min(8, count < 12 ? 2 : count / 6) * 256L;
          int glow = distance < width ? ease((int) ((width - distance) * 255 / width)) : 0;
          level = level * (10 + glow * 245 / 255) / 255;
        }
        break;
      case 4:
        long cycle = period * 3L * (256 - urgency / 2) / 256;
        int hue = (int) ((elapsed % cycle) * 256 / cycle + i * 192 / count);
        c = blend(wheel(hue), 0xffffff, 22);
        level = level * (180 + pulse(elapsed, cycle) * 75 / 255) / 255;
        break;
      case 5:
        long e = Math.min(elapsed, 900);
        if (e < 180) {
          c = blend(c, 0xffffff, 110);
          level = (int) (level * (100 + e * 155 / 180) / 255);
        } else
          level = (int) (level * (64 + (900 - e) * 191 / 720) / 255);
        break;
      case 6:
        long doubleTime = Math.min(elapsed, 900);
        level = doubleTime >= 900 ? level / 4 : doubleTime < 120 || doubleTime >= 240 && doubleTime < 360 ? level : 0;
        break;
      case 7:
        level = elapsed < 900 ? (int) (level * (900 - elapsed) / 900) : 0;
        break;
      case 8:
        long answerCycle = period * 2L * (256 - urgency / 3) / 256;
        int wave = pulse(elapsed + i * 180 / count, answerCycle);
        level = level * (190 + wave * 65 / 255) / 255;
        break;
      case 9:
        long win = Math.min(elapsed, 900);
        int distance = Math.abs(i * 2 - (count - 1));
        long arrival = distance * 280L / count, local = Math.max(0, win - arrival);
        int flash = win >= arrival && local < 230 ? (int) (210 * (230 - local) / 230) : 0;
        c = blend(c, 0xffffff, flash);
        level = level * (55 + ease((int) ((900 - win) * 255 / 900)) * 200 / 255) / 255;
        level = level * (110 + flash * 145 / 210) / 255;
        break;
      case 10:
        int beat = 0;
        if (elapsed < 220)
          beat = pulse(elapsed, 220);
        else if (elapsed >= 320 && elapsed < 580)
          beat = pulse(elapsed - 320, 260);
        int space = 220 + i * 35 / count;
        level = level * (8 + beat * space / 255) / 255;
        break;
      case 11:
        long fadeTime = Math.min(elapsed, 900);
        int fade = ease((int) ((900 - fadeTime) * 255 / 900));
        c = blend(c, rgb(255, 92, 28), (int) (fadeTime * 140 / 900));
        level = level * fade / 255;
        break;
      case 12:
        int gleam = pulse(elapsed + i * 1200 / count, period * 3);
        c = blend(c, rgb(255, 222, 130), gleam * 70 / 255);
        level = level * (120 + gleam * 135 / 255) / 255;
        break;
      default:
        break;
    }
    if (scene == 3)
      c = rgb(0, 255, 62);
    else if (scene == 4 || scene == 8)
      c = rgb(255, 18, 24);
    return rgb(((c >> 16) & 255) * level / 255, ((c >> 8) & 255) * level / 255, (c & 255) * level / 255);
  }

  private LedEngine() {
  }
}
