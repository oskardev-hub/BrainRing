package com.quizbuzzer.kolyademo;

import android.graphics.Rect;
import android.os.Build;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** A small numeric form with the explicit actions outside the scroll area.
 * The platform's stacked AlertDialog button bar can deliberately expose only
 * a peek of its second button under the keyboard. Reserve the full action row
 * here and let the explanatory text and validation message scroll instead. */
final class TimerCorrectionEditor {
  final LinearLayout view;
  final EditText input;
  final TextView cancel, save;
  private final TextView error;

  TimerCorrectionEditor(MainActivity host, RemoteTimerCorrection.Lane lane, String max) {
    view=host.col();
    if (Build.VERSION.SDK_INT>=28) view.setAccessibilityPaneTitle(lane.title);
    ScrollView scroll=new ScrollView(host);
    scroll.setFocusable(false);
    scroll.setClipToPadding(false);
    LinearLayout form=host.col();
    TextView title=host.text(lane.title,22,host.INK);
    title.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
    if (Build.VERSION.SDK_INT>=28) title.setAccessibilityHeading(true);
    title.setPadding(0,0,0,host.dp(8));view.addView(title);
    form.addView(host.text("На паузі: "+RemoteTimerCorrection.seconds(lane.leftMs)+" с",16,host.INK));
    form.addView(host.text("Введіть від 0 до "+max+" с. Гра залишиться на паузі.",14,host.MUTED));

    input=new EditText(host);
    input.setId(View.generateViewId());
    input.setSingleLine(true);
    // Preserve pasted values exactly; an input filter could turn -1 into 1.
    input.setRawInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
    input.setImeOptions(EditorInfo.IME_ACTION_DONE);
    input.setTextColor(host.INK);input.setHintTextColor(host.MUTED);
    input.setHint("Секунди");input.setContentDescription("Залишок у секундах · "+lane.title);
    input.setMinHeight(host.dp(52));
    form.addView(input,new LinearLayout.LayoutParams(-1,-2));
    error=host.text("",14,UiPalette.DANGER);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    error.setVisibility(View.GONE);form.addView(error);
    error.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->showError());
    scroll.addView(form);
    view.addView(scroll,new LinearLayout.LayoutParams(-1,-2,1));

    cancel=host.button("Скасувати",host.SOFT,host.INK,null);
    save=host.button("Зберегти",host.ACC,host.ON_ACC,null);
    for (TextView action:new TextView[]{cancel,save}) {
      action.setId(View.generateViewId());
      action.setMinHeight(host.dp(52));
      action.setPadding(host.dp(6),host.dp(10),host.dp(6),host.dp(10));
    }
    input.setNextFocusForwardId(cancel.getId());
    input.setNextFocusDownId(cancel.getId());
    cancel.setNextFocusForwardId(save.getId());
    view.addView(new Actions(host,cancel,save),new LinearLayout.LayoutParams(-1,-2));
  }

  private static final class Actions extends LinearLayout {
    private final TextView cancel,save;
    private final int gap;
    private boolean measured, stacked;

    Actions(MainActivity host,TextView cancel,TextView save) {
      super(host);this.cancel=cancel;this.save=save;gap=host.dp(8);
      setBaselineAligned(false);setGravity(Gravity.CENTER_VERTICAL);
      setPadding(0,gap,0,0);
      addView(cancel);addView(save);
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec) {
      // Keep each translated word legible at its selected system font size.
      // Widest label drives two equal touch targets; reflow when width shrinks.
      int available=MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight()-gap;
      boolean stack=MeasureSpec.getMode(widthSpec)!=MeasureSpec.UNSPECIFIED &&
          available<2*Math.max(need(cancel),need(save));
      if (!measured || stacked!=stack) {
        measured=true;stacked=stack;setOrientation(stack?VERTICAL:HORIZONTAL);
        cancel.setLayoutParams(new LayoutParams(stack?-1:0,-2,stack?0:1));
        LayoutParams right=new LayoutParams(stack?-1:0,-2,stack?0:1);
        if (stack) right.topMargin=gap;else right.setMarginStart(gap);
        save.setLayoutParams(right);
        cancel.setNextFocusRightId(stack?View.NO_ID:save.getId());
        save.setNextFocusLeftId(stack?View.NO_ID:cancel.getId());
        cancel.setNextFocusDownId(stack?save.getId():View.NO_ID);
        save.setNextFocusUpId(stack?cancel.getId():View.NO_ID);
      }
      super.onMeasure(widthSpec,heightSpec);
    }

    private static int need(TextView item) {
      return (int)Math.ceil(item.getPaint().measureText(item.getText().toString()))
          +item.getPaddingLeft()+item.getPaddingRight();
    }
  }

  void invalid(String message) {
    error.setText(message);
    error.setVisibility(View.VISIBLE);
    input.requestFocus();
    error.post(this::showError);
  }

  private void showError() {
    if (error.isShown() && error.getHeight()>0)
      error.requestRectangleOnScreen(new Rect(0,0,error.getWidth(),error.getHeight()),true);
  }
}
