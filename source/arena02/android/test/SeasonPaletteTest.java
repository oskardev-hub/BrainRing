package com.quizbuzzer.kolyademo;

import java.util.Calendar;
import java.util.TimeZone;

public final class SeasonPaletteTest {
  private static Calendar local(TimeZone zone, int year, int month, int date, int hour, int minute) {
    Calendar c = Calendar.getInstance(zone);
    c.clear();
    c.set(year, month - 1, date, hour, minute);
    return c;
  }

  private static void check(boolean passed, String message) {
    if (!passed) throw new AssertionError(message);
  }

  public static void main(String[] args) {
    TimeZone kyiv = TimeZone.getTimeZone("Europe/Kyiv");
    int[] months = {3, 6, 9, 12};
    for (int month : months) {
      Calendar date = local(kyiv, 2028, month, 1, 0, 0);
      int middle = SeasonPalette.at(date).bottom;
      date.add(Calendar.DATE, -14);
      int start = SeasonPalette.at(date).bottom;
      int previous = start, changes = 0;
      for (int i = 0; i < 672; i++) {
        date.add(Calendar.HOUR_OF_DAY, 1);
        int color = SeasonPalette.at(date).bottom;
        if (color != previous) changes++;
        for (int shift : new int[]{0,8,16}) {
          int step = Math.abs(((previous >> shift) & 255) - ((color >> shift) & 255));
          check(step <= 1, "palette has a discontinuity going into month " + month);
        }
        previous = color;
      }
      check(changes > 5 && middle != start && middle != previous, "transition sampled at month " + month);
    }
    check(SeasonPalette.at(local(kyiv,2027,12,31,23,59)).bottom
        == SeasonPalette.at(local(kyiv,2028,1,1,0,0)).bottom, "year rollover keeps the winter palette");
    check(SeasonPalette.at(local(kyiv,2028,4,1,10,8)).accent
        == SeasonPalette.at(local(TimeZone.getTimeZone("Pacific/Chatham"),2028,4,1,10,8)).accent,
        "same local civil date has the same palette independently of time zone");
    System.out.println("PASS four season boundaries, leap day, year rollover and client local time");
  }
}
