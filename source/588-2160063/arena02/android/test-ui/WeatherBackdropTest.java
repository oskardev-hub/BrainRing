package com.quizbuzzer.kolyademo;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;
import org.junit.Test;
import static org.junit.Assert.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.*;

/** Retain the old test entry point. The maintained app uses a static stage, not a weather feed. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35, qualifiers="w360dp-h800dp-mdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@ConscryptMode(ConscryptMode.Mode.OFF)
@SQLiteMode(SQLiteMode.Mode.LEGACY)
public class WeatherBackdropTest {
  private static Bitmap draw(StageBackdrop plane, int w, int h) {
    plane.layout(0, 0, w, h);
    Bitmap image=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
    plane.draw(new Canvas(image));
    return image;
  }

  @Test public void stageIsNotAnInvisibleControl() {
    StageBackdrop plane=new StageBackdrop(RuntimeEnvironment.getApplication());
    assertFalse(plane.isClickable());
    assertFalse(plane.isFocusable());
    assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO,plane.getImportantForAccessibility());
  }

  @Test public void stageHasNoTransparentEdgesAndReflowsWhenRotated() {
    StageBackdrop plane=new StageBackdrop(RuntimeEnvironment.getApplication());
    for (int[] size : new int[][]{{320,640},{800,360},{412,915}}) {
      int w=size[0], h=size[1];
      Bitmap image=draw(plane,w,h);
      try {
        for (int x : new int[]{0,w/2,w-1})
          for (int y : new int[]{0,h/2,h-1})
            assertEquals("missing background at "+x+","+y,255,Color.alpha(image.getPixel(x,y)));
        assertNotEquals(image.getPixel(w/2,0),image.getPixel(w/2,h-1));
      } finally { image.recycle(); }
    }
  }

  @Test public void noParticleOrWeatherAnimationWhenCoveredOrUncovered() {
    StageBackdrop plane=new StageBackdrop(RuntimeEnvironment.getApplication());
    Bitmap first=draw(plane,360,800);
    try {
      for (boolean covered : new boolean[]{true,false}) {
        plane.obscured(covered);
        assertEquals(covered,plane.obscured);
        Bitmap next=draw(plane,360,800);
        try { assertTrue(first.sameAs(next)); } finally { next.recycle(); }
      }
    } finally { first.recycle(); }
  }
}
