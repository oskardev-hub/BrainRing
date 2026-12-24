package com.quizbuzzer.kolyademo;

import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared by the classic and Wi-Fi consoles. Keep the player next to the
 * verdicts even when the host has scrolled to the scores or a long question. */
final class VerdictBar extends LinearLayout {
  final TextView yes, no;
  private final MainActivity host;
  private final View marker;
  private final TextView player, remaining,waitingNote;

  VerdictBar(MainActivity host, Scope scope, Runnable correct, Runnable wrong) {
    super(host);
    this.host = host;
    setOrientation(VERTICAL);
    setBackground(host.shape(host.BG, 0, 0));
    LinearLayout context = host.row();
    context.setPadding(host.dp(6),host.dp(9),host.dp(6),host.dp(9));
    marker = new View(host);
    marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    context.addView(marker, new LayoutParams(host.dp(10),host.dp(10)));
    player = host.text("", 15, host.INK);
    host.bold(player);
    player.setMaxLines(2);
    player.setEllipsize(TextUtils.TruncateAt.END);
    player.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    LayoutParams name = new LayoutParams(0,-2,1);
    name.leftMargin = name.rightMargin = host.dp(10);
    context.addView(player, name);
    remaining = host.text("", 16, host.ACC);
    remaining.setTypeface(UiType.display(host));
    remaining.setGravity(Gravity.END);
    context.addView(remaining, new LayoutParams(-2,-2));
    addView(context, new LayoutParams(-1,-2));
    waitingNote=host.text("Очікуємо відповіді лампи…",13,UiPalette.IRIS);
    waitingNote.setPadding(host.dp(6),0,host.dp(6),host.dp(6));
    waitingNote.setVisibility(GONE);
    waitingNote.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    addView(waitingNote,new LayoutParams(-1,-2));

    // Same order as on the laptop. Large system fonts get full-width targets.
    boolean stack = host.compact();
    LinearLayout actions = stack ? host.col() : host.row();
    yes = host.button("Правильно", UiPalette.SUCCESS, 0xff04170f, null);
    no = host.button("Неправильно", UiPalette.DANGER, 0xff230606, null);
    yes.setTypeface(Typeface.DEFAULT_BOLD);
    no.setTypeface(Typeface.DEFAULT_BOLD);
    host.style(yes,UiPalette.SUCCESS,0);
    host.style(no,UiPalette.DANGER_SOFT,UiPalette.DANGER);
    no.setTextColor(0xffffa4ae);
    protect(host, yes, scope, correct);
    protect(host, no, scope, wrong);
    for (TextView action : new TextView[]{yes,no}) {
      action.setMinHeight(host.dp(stack ? 52 : 60));
      action.setPadding(host.dp(6),host.dp(10),host.dp(6),host.dp(10));
      action.setTextSize(16);
      LayoutParams lp = stack ? new LayoutParams(-1,-2) : new LayoutParams(0,-2,1);
      if (action == no) {
        if (stack) lp.topMargin = host.dp(8);
        else lp.leftMargin = host.dp(8);
      }
      actions.addView(action, lp);
    }
    addView(actions, new LayoutParams(-1,-2));
  }

  void bind(String name, int color, boolean ready) {
    if (!Integer.valueOf(color).equals(marker.getTag())) {
      marker.setTag(Integer.valueOf(color));
      marker.setBackground(host.shape(color, 5, 0));
    }
    if (!player.getText().toString().equals(name)) {
      host.put(player, name);
      yes.setContentDescription("Правильно · " + name);
      no.setContentDescription("Неправильно · " + name);
    }
    yes.setEnabled(ready);
    no.setEnabled(ready);
    yes.setAlpha(ready ? 1f : .5f);
    no.setAlpha(ready ? 1f : .5f);
  }

  void pending(boolean waiting){
    waitingNote.setVisibility(waiting?VISIBLE:GONE);
    if(android.os.Build.VERSION.SDK_INT>=30){
      CharSequence label=waiting?"Очікуємо відповіді лампи":null;
      if(!android.text.TextUtils.equals(label,yes.getStateDescription())){
        yes.setStateDescription(label);no.setStateDescription(label);
      }
    }
  }

  void clock(String label) {
    if (!label.contentEquals(remaining.getText())) {
      host.put(remaining, label);
      remaining.setContentDescription(label.isEmpty() ? null : "Час на відповідь: " + label);
    }
    remaining.setVisibility(label.isEmpty() ? GONE : VISIBLE);
  }

  interface Scope { String current(); }

  /** Android dispatches the click after touch-up. During that gesture the
   * lamp may assign the next player or question to the same visible button.
   * Keyboard confirm has the same down/up window. Immediate accessibility
   * clicks (without a held key or finger) use the current state. */
  static void protect(MainActivity host, TextView button, Scope scope, Runnable action) {
    final class Guard implements OnTouchListener, OnClickListener, OnKeyListener {
      private String pressed, keyScope;
      private int confirmedKey;
      private long confirmedAt;
      @Override public boolean onKey(View v, int key, KeyEvent e) {
        if (!e.hasNoModifiers() || (key != KeyEvent.KEYCODE_DPAD_CENTER &&
            key != KeyEvent.KEYCODE_ENTER && key != KeyEvent.KEYCODE_NUMPAD_ENTER)) return false;
        if (e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) {
          keyScope=scope.current();confirmedKey=key;confirmedAt=e.getDownTime();
        } else if (e.getAction()==KeyEvent.ACTION_UP) {
          String before=key==confirmedKey && e.getDownTime()==confirmedAt ? keyScope : null;
          keyScope=null;
          // View invokes performClick synchronously on confirm-up when
          // pressed. Intercept only a stale click; retain native activation.
          // Android 6 can click on confirm-up even when it was canceled
          // (e.g., focus or window changes while a hardware key is held).
          if (e.isCanceled()) { v.setPressed(false);return true; }
          if (v.isPressed() && (before==null || before.isEmpty() || !before.equals(scope.current()))) {
            v.setPressed(false);
            if (before!=null && !before.isEmpty())
              host.toast("Стан гри змінився. Перевірте питання та команду.");
            return true;
          }
        }
        return false;
      }
      @Override public boolean onTouch(View v, MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) pressed = scope.current();
        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) pressed = null;
        return false;
      }
      @Override public void onClick(View v) {
        String before = pressed;
        pressed = null;
        if (!v.isEnabled() || !v.isShown() || !host.foreground || host.destroyed || !host.ownsSession()) return;
        String now = scope.current();
        if (now.isEmpty() || before != null && !before.equals(now)) {
          host.toast("Стан гри змінився. Перевірте питання та команду.");
          return;
        }
        UiWidgets.tick(v);
        action.run();
      }
    }
    Guard guard = new Guard();
    button.setOnTouchListener(guard);
    button.setOnKeyListener(guard);
    button.setOnClickListener(guard);
  }
}
