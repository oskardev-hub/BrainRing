package com.quizbuzzer.kolyademo;

public final class SoundSettings {

  public static final String[] EVENTS = { "Читання питання", "Дозволено відповіді", "Команда 1 (також 5, 9…) — перша", "Команда 2 (також 6, 10…) — перша", "Команда 3 (також 7, 11…) — перша", "Команда 4 (також 8, 12…) — перша", "Правильна відповідь", "Неправильна відповідь", "Час відповіді вийшов", "Фальстарт", "Питання без відповіді", "Гру завершено", "Увімкнено вікторину", "Увімкнено світильник", "Нова гра", "Bluetooth від’єднано" };

  public static final int[] PINS = { 5, 3, 4, 11, 13, 14, 15, 16, 17, 18, 21, 38, 39, 40, 41, 42, 43, 44, 47 };

  public boolean enabled = true, unlocked, network;

  public int pin = 5, volume = 100, fileMask;

  public int[] modes = { 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1, 1 };

  public boolean file(int event) {
    return (fileMask & (1 << event)) != 0;
  }

  public static byte[] packet(int command) {
    byte[] p = new byte[20];
    p[0] = 0x60;
    p[1] = 4;
    p[2] = (byte) command;
    MiniPacket.checksum(p);
    return p;
  }

  public byte[] configure(int event, int mode, boolean on, int gpio, int level) {
    byte[] p = packet(0);
    p[3] = (byte) (on ? 1 : 0);
    p[4] = (byte) gpio;
    p[5] = (byte) level;
    p[6] = (byte) event;
    p[7] = (byte) mode;
    MiniPacket.checksum(p);
    return p;
  }

  public static SoundSettings read(byte[] p) {
    if (p == null || p.length != 20 || p[0] != 0x61 || p[1] != 4)
      return null;
    int c = 0;
    for (byte b : p) c ^= b & 255;
    if (c != 0 || (p[2] & 255) > 1 || (p[4] & 255) > 100)
      return null;
    boolean found = false;
    for (int pin : PINS) if (pin == (p[3] & 255))
      found = true;
    if (!found)
      return null;
    SoundSettings s = new SoundSettings();
    s.enabled = p[2] != 0;
    s.unlocked = p[15] != 0;
    s.network = p[16] != 0;
    s.pin = p[3] & 255;
    s.volume = p[4] & 255;
    s.fileMask = (p[9] & 255) | ((p[10] & 255) << 8);
    for (int i = 0; i < 16; i++) {
      s.modes[i] = ((p[5 + i / 4] & 255) >> (2 * (i % 4))) & 3;
      if (s.modes[i] > 2)
        return null;
    }
    return s;
  }
}
