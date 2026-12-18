package com.quizbuzzer.kolyademo;

/** Release identity shared by UI and transport diagnostics. */
public final class BuildInfo {
  public static final String VERSION = "0.7.11 (611)";
  static final int BUNDLE_BUILD = 21514;
  /**
   * Screenshot-tour builds only (CI flips this to true in a throwaway build):
   * lets the emulator tour render lamp-connected screens without hardware.
   * Release builds keep it false, so no intent can change app behaviour.
   */
  static final boolean TOUR = false;
  private BuildInfo() {}
}
