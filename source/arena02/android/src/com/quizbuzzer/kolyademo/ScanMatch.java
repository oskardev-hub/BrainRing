package com.quizbuzzer.kolyademo;

import java.util.Locale;

public final class ScanMatch {

  public static boolean accepts(String name, boolean service) {
    if (service)
      return true;
    if (name == null)
      return false;
    String n = name.toLowerCase(Locale.ROOT);
    return n.startsWith("quizmini-s3") || n.startsWith("quizgpio10-s3");
  }

  private ScanMatch() {
  }
}
