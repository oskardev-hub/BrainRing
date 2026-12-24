package com.quizbuzzer.kolyademo;

import android.animation.ValueAnimator;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Shared by the lamp and Wi-Fi remotes. Change identity on the first frame,
 * then ease only the outline. Never move a target or fade the name or clock. */
final class ResponderCue extends GradientDrawable {
  private final Drawable idle;
  private final int team, color, radius;
  private ValueAnimator motion;

  private ResponderCue(Drawable idle, int team, int color, int radius) {
    this.idle = idle;
    this.team = team;
    this.color = color;
    this.radius = radius;
    setCornerRadius(radius);
  }

  /** A negative team restores the panel's own background, not a new theme. */
  static void bind(MainActivity host, View panel, int radiusDp, int team, int color) {
    Drawable background = panel.getBackground();
    ResponderCue old = background instanceof ResponderCue ? (ResponderCue) background : null;
    if (old == null && team < 0) return;
    int radius = host.dp(radiusDp);
    if (old != null) {
      if (old.team == team && old.color == color && old.radius == radius) return;
      if (old.motion != null) old.motion.cancel();
      background = old.idle;
      if (team < 0) {
        panel.setBackground(background);
        return;
      }
    }
    ResponderCue cue = new ResponderCue(background, team, color, radius);
    int width = host.dp(1);
    int line = host.blend(color, UiPalette.LINE, .60f);
    if(panel==host.hero){
      cue.setColor(host.blend(color,0xfff4f1ff,.76f));
      line=host.blend(color,UiPalette.IRIS,.24f);

    }else{
      cue.setOrientation(Orientation.TOP_BOTTOM);
      cue.setColors(new int[]{host.blend(color,UiPalette.SURFACE,.82f),UiPalette.DARK});
    }
    cue.setStroke(width, line);
    panel.setBackground(cue);
    if (!panel.isAttachedToWindow() || !panel.isShown() || !Motion.enabled(host)) return;
    cue.motion = ValueAnimator.ofArgb(host.blend(color, UiPalette.LINE, .10f), line);
    cue.motion.setDuration(180);
    cue.motion.setInterpolator(Motion.EASE);
    cue.motion.addUpdateListener(a -> cue.setStroke(width, (int) a.getAnimatedValue()));
    cue.motion.start();
  }
}
