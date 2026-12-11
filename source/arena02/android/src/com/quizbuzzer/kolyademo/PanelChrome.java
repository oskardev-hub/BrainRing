package com.quizbuzzer.kolyademo;

import android.widget.FrameLayout;

/** Full-window host: one static stage plane behind transparent content and controls.
 * No panel-colour strips or post-draw overlays belong here. */
final class PanelChrome extends FrameLayout {
 static final int EDGE_DP=20;
 PanelChrome(MainActivity host){super(host);}
}
