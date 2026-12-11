package com.quizbuzzer.kolyademo;
/**
 * BrainRing "Stage" palette: a dark, quiet stage where only the signal light is warm.
 * One fixed identity shared with the lamp web console and the hall screen (web/shared tokens).
 */
final class UiPalette {
 /** Window and page background. */
 static final int BG=0xff0c0d10;
 /** Cards and grouped panels. */
 static final int SURFACE=0xff16181d;
 /** Wells: inputs, track backgrounds. */
 static final int DARK=0xff101216;
 /** Raised secondary controls, chips, selected tabs. */
 static final int SOFT=0xff22252c;
 static final int LINE=0xff2a2e36;
 static final int INK=0xfff4f1ea, MUTED=0xff9ba0ab, FAINT=0xff666b76;
 /** The signal colour of the ring lamp: primary actions and live state only. */
 static final int ACC=0xffffb224, ON_ACC=0xff1a1103, ACC_SOFT=0x29ffb224;
 static final int SUCCESS=0xff3ddc97, DANGER=0xffff6b6b, INFO=0xff7cb8ff;
 static final int SUCCESS_SOFT=0xff10291f, DANGER_SOFT=0xff2e1517;
 private UiPalette(){}
}
