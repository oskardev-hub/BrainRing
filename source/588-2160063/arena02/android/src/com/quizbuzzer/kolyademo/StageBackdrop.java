package com.quizbuzzer.kolyademo;
import android.content.Context;
import android.view.View;
/** Opaque base plane. Keep the modal focus contract without any frame callbacks. */
final class StageBackdrop extends View {
 boolean obscured;
 StageBackdrop(Context c){
  super(c);
  setBackgroundColor(UiPalette.BG);
  setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
  FrameRatePolicy.decorative(this);
 }
 void obscured(boolean value){obscured=value;}
}
