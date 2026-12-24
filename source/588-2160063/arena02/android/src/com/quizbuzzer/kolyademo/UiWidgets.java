package com.quizbuzzer.kolyademo;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/**
 * Internal UiWidgets module. Session/activity state is owned by MainActivity.
 */
final class UiWidgets {

  private final MainActivity host;

  UiWidgets(MainActivity host) {
    this.host = host;
  }

  /** Insets that reach a full-screen dialog are not necessarily consumed by
   * its Activity. Reapply from the design padding, not from the last inset. */
  static void fullScreenPadding(MainActivity host, View content, int bottomDp) {
    int side = host.dp(16), top = host.dp(10), bottom = host.dp(bottomDp);
    content.setPadding(side, top, side, bottom);
    if (Build.VERSION.SDK_INT >= 30) {
      content.setOnApplyWindowInsetsListener((view, insets) -> {
        Insets safe = insets.getInsets(WindowInsets.Type.systemBars() |
            WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
        view.setPadding(side + safe.left, top + safe.top, side + safe.right, bottom + safe.bottom);
        return insets;
      });
    }
  }

  int dp(float n) {
    return (int) (n * host.getResources().getDisplayMetrics().density + .5f);
  }

  long now() {
    return SystemClock.elapsedRealtime();
  }

  GradientDrawable shape(int fill, int radius, int border) {
    return host.theme.shape(fill,host.dp(radius),border,host.dp(1));
  }

  static void tick(View v){
    // Native touch preferences (including global haptics off) are respected.
    if(v.isInTouchMode() && v.isHapticFeedbackEnabled())
      v.performHapticFeedback(Build.VERSION.SDK_INT>=27?HapticFeedbackConstants.VIRTUAL_KEY_RELEASE:HapticFeedbackConstants.VIRTUAL_KEY);
  }

  static View.OnClickListener activate(View.OnClickListener action){
    if(action==null)return null;
    return v->{
      if(!v.isEnabled()||!v.isShown())return;
      tick(v);
      action.onClick(v);
    };
  }

  static void interactive(View item,View.OnClickListener action){
    item.setFocusable(true);
    item.setAccessibilityDelegate(BUTTON_ROLE);
    item.setOnClickListener(activate(action));
    Motion.press(item);
  }

  void style(View v, int fill, int border) {
    long key = ((long) fill << 32) | (border & 0xffffffffL);
    Object old = v.getTag();
    if (old instanceof Long && ((Long) old).longValue() == key)
      return;
    v.setTag(Long.valueOf(key));
    boolean bright=fill==host.ACC||fill==UiPalette.SUCCESS||fill==UiPalette.IRIS||fill==UiPalette.DANGER;
    int press=bright?0x30000000:0x35c6bcff;
    float[] corners=MorphShape.all(host.dp(28));
    v.setBackground(touchable(fill,border,corners,host.dp(12),bright,press));
  }

  /** A full pill at rest, a rounded square under the finger; one outline for fill, ripple and focus. */
  private Drawable touchable(int fill,int border,float[] corners,float pressed,boolean bright,int ripple){
    int base=host.theme.map(fill);
    int down=Color.alpha(base)<128?base:host.blend(base,bright?Color.BLACK:UiPalette.IRIS,bright?.12f:.10f);
    float line=Math.max(1,host.dp(1));
    return new RippleDrawable(android.content.res.ColorStateList.valueOf(ripple),
        new MorphShape(base,down,corners,pressed,border==0?0:host.theme.map(border),bright?host.INK:UiPalette.IRIS,line),
        new MorphShape(Color.WHITE,Color.WHITE,corners,pressed,0,0,line));
  }

  Drawable surface(int fill,float radiusDp,float pressedDp){
    float d=host.getResources().getDisplayMetrics().density;
    return touchable(fill,0,MorphShape.all(radiusDp*d),pressedDp*d,fill==UiPalette.IRIS||fill==host.ACC,
        fill==UiPalette.IRIS||fill==host.ACC?0x26000000:0x24c6bcff);
  }

  /** Connected choices share one outline: full outer corners, tight inner ones, a pill for the selected. */
  void connected(TextView v,int index,int count,boolean selected,int fill,int color){
    float full=host.dp(28),tight=host.dp(8);
    float left=selected||index==0?full:tight,right=selected||index==count-1?full:tight;
    v.setTag(null);
    v.setBackground(touchable(fill,0,new float[]{left,right,right,left},host.dp(selected?16:5),
        fill==host.ACC||fill==UiPalette.IRIS,0x30c6bcff));
    v.setTextColor(color);
    if(v.getTypeface()==null||!selected)host.bold(v);else v.setTypeface(Typeface.DEFAULT_BOLD);
  }

  /** Lower half of a connected pair. */
  Drawable joined(int fill,float top,float bottom){
    return touchable(fill,0,new float[]{top,top,bottom,bottom},host.dp(14),fill==host.ACC,fill==host.ACC?0x26000000:0x24c6bcff);
  }

  /** Rows of one group are separate tonal shapes with a hair of space instead of ruled lines. */
  void segments(LinearLayout group,int fill){
    java.util.ArrayList<View> rows=new java.util.ArrayList<>();
    for(int i=0;i<group.getChildCount();i++)if(group.getChildAt(i).getVisibility()!=View.GONE)rows.add(group.getChildAt(i));
    for(int i=0;i<rows.size();i++){
      View row=rows.get(i);
      row.setBackground(segment(fill,i,rows.size()));
      LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)row.getLayoutParams();
      if(lp==null)lp=new LinearLayout.LayoutParams(-1,-2);
      lp.topMargin=i==0?0:host.dp(3);
      row.setLayoutParams(lp);
    }
  }

  Drawable segment(int fill,int index,int count){
    float big=host.dp(22),small=host.dp(5),top=index==0?big:small,bottom=index==count-1?big:small;
    return touchable(fill,0,new float[]{top,top,bottom,bottom},host.dp(16),false,0x24c6bcff);
  }

  /** Round tonal seat for an icon, as in the system settings. */
  View iconSeat(int symbol,int tint,int fill,int sideDp,int iconDp){
    FrameLayout well=new FrameLayout(host);
    well.setBackground(host.shape(fill,sideDp,0));
    well.addView(new ProductIcon(host,symbol,tint),new FrameLayout.LayoutParams(host.dp(iconDp),host.dp(iconDp),Gravity.CENTER));
    return well;
  }

  /** Small numbered cookie: steps and rule sections. */
  TextView cookie(String number,int sizeSp,int fill,int color){
    TextView badge=host.text(number,sizeSp,color);
    badge.setTypeface(Typeface.DEFAULT_BOLD);
    badge.setGravity(Gravity.CENTER);
    badge.setBackground(new Scallop(fill,8,.07f));
    return badge;
  }

  TextView text(String value, int size, int color) {
    TextView v = new TextView(host);
    v.setText(value);
    v.setTextSize(size);
    v.setTextColor(color);host.theme.track(v,color);
    v.setFontFeatureSettings("tnum");
    v.setLineSpacing(host.dp(2), 1.04f);
    v.setTextDirection(View.TEXT_DIRECTION_LOCALE);
    v.setIncludeFontPadding(false);
    return v;
  }

  void bold(TextView v) {
    v.setTypeface(Typeface.create("sans-serif-medium", 0));
  }

  void put(TextView v, String value) {
    if (!v.getText().toString().equals(value))
      { v.setText(value);
        for(TextView score:host.liveScores) if(score==v){Motion.pulse(v);break;}
      }
  }

  LinearLayout col() {
    LinearLayout l = new LinearLayout(host);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  LinearLayout row() {
    LinearLayout l = new LinearLayout(host);
    l.setGravity(Gravity.CENTER_VERTICAL);
    l.setBaselineAligned(false);
    return l;
  }

  void gap(LinearLayout l, int h) {
    l.addView(new View(host), new LinearLayout.LayoutParams(1, host.dp(h)));
  }

  // These controls use custom styling without inheriting android.widget.Button.
  // Keep Android's click, focus, enabled and label semantics, and expose the role.
  private static final View.AccessibilityDelegate BUTTON_ROLE = new View.AccessibilityDelegate() {
    @Override public void onInitializeAccessibilityNodeInfo(View view,
        android.view.accessibility.AccessibilityNodeInfo info) {
      super.onInitializeAccessibilityNodeInfo(view, info);
      info.setClassName(Button.class.getName());
    }
  };

  TextView button(String label, int fill, int color, View.OnClickListener listener) {
    TextView v = host.text(label, 15, color);
    host.bold(v);
    v.setGravity(Gravity.CENTER);
    v.setMinHeight(host.dp(52));
    v.setPadding(host.dp(16), host.dp(12), host.dp(16), host.dp(12));
    if (fill == host.ACC) {host.theme.text.remove(v);v.setTextColor(host.ON_ACC);v.setTypeface(Typeface.DEFAULT_BOLD);}
    host.style(v, fill == host.WHITE ? UiPalette.ROW : fill, 0);
    v.setFocusable(true);
    v.setAccessibilityDelegate(BUTTON_ROLE);
    v.setOnClickListener(activate(listener));
    Motion.press(v);
    return v;
  }

  /** Round 48dp icon control for headers: help, game menu. */
  View iconButton(int symbol,String description,View.OnClickListener listener){
    android.widget.FrameLayout box=new android.widget.FrameLayout(host);
    ProductIcon icon=new ProductIcon(host,symbol,host.INK);
    box.addView(icon,new android.widget.FrameLayout.LayoutParams(host.dp(22),host.dp(22),Gravity.CENTER));
    box.setBackground(surface(host.SOFT,24,14));
    box.setContentDescription(description);box.setFocusable(true);box.setClickable(true);
    box.setAccessibilityDelegate(BUTTON_ROLE);
    box.setOnClickListener(activate(listener));Motion.press(box);
    return box;
  }

  TextView textAction(String label,View.OnClickListener listener){
    TextView v=button(label,android.graphics.Color.TRANSPARENT,host.ACC,listener);
    v.setMinHeight(host.dp(48));v.setPadding(host.dp(12),host.dp(10),host.dp(12),host.dp(10));return v;
  }

  LinearLayout card() {
    LinearLayout l = host.col();
    int padding=host.dp(UiSpacing.card(host));
    l.setPadding(padding,padding,padding,padding);
    l.setBackground(host.shape(host.WHITE, 24, 0));l.setElevation(0);
    return l;
  }

  boolean compact() {
    return UiSpacing.compact(host);
  }

  void pair(LinearLayout target, View a, View b, int h) {
    LinearLayout r = host.compact() ? host.col() : host.row();
    a.setMinimumHeight(host.dp(Math.max(48, h)));
    b.setMinimumHeight(host.dp(Math.max(48, h)));
    if (host.compact()) {
      r.addView(a, new LinearLayout.LayoutParams(-1, -2));
      host.gap(r, 8);
      r.addView(b, new LinearLayout.LayoutParams(-1, -2));
    } else {
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
      p.rightMargin = host.dp(10);
      r.addView(a, p);
      r.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
    }
    target.addView(r);
  }

  /** One item of a connected group; the caller sets its place with {@link #connected}. */
  TextView tab(String label,boolean selected,View.OnClickListener listener) {
    TextView v=button(label,selected?UiPalette.IRIS:host.SOFT,selected?UiPalette.ON_IRIS:host.MUTED,listener);
    v.setMinHeight(host.dp(48));v.setPadding(host.dp(6),host.dp(10),host.dp(6),host.dp(10));
    v.setSelected(selected);return v;
  }

  ArrayAdapter<String> choices(String[] labels) {
    return new ProductChoices(host, labels);
  }

  void heading(LinearLayout parent, String title, String description) {
    TextView h = host.text(title, 17, host.INK);
    h.setTypeface(UiType.display(host));h.setTextSize(15);
    if(android.os.Build.VERSION.SDK_INT>=28)h.setAccessibilityHeading(true);
    parent.addView(h);
    if (description.length() > 0) {
      host.gap(parent, 5);
      parent.addView(host.text(description, 13, host.MUTED));
    }
    host.gap(parent, 12);
  }

  void divider(LinearLayout box) {
    View line = new View(host);
    line.setBackground(host.shape(host.LINE,0,0));
    box.addView(line, new LinearLayout.LayoutParams(-1, host.dp(1)));
  }

  void actionRow(LinearLayout target, int symbol, String title, String note, View.OnClickListener action) {
    LinearLayout item = host.row();
    item.setPadding(host.dp(14), host.dp(12), host.dp(14), host.dp(12));
    item.setMinimumHeight(host.dp(64));
    item.setBackground(segment(host.WHITE,0,1));
    int tint=symbol==ProductIcon.TRASH?UiPalette.DANGER:symbol==10||symbol==11?0xffffcb79:symbol==12||symbol==22?0xffbdaaff:
        symbol==14||symbol==7||symbol==3?UiPalette.INFO:host.ACC;
    int side=host.compact()?34:40;
    item.addView(iconSeat(symbol,tint,StageTheme.alpha(tint,38),side,22),new LinearLayout.LayoutParams(host.dp(side),host.dp(side)));
    LinearLayout copy = host.col();
    TextView h = host.text(title, 15, symbol==ProductIcon.TRASH?UiPalette.DANGER:host.INK);
    host.bold(h);
    copy.addView(h);
    if (!note.isEmpty()) {
      host.gap(copy, 3);
      copy.addView(host.text(note, 13, host.MUTED));
    }
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
    cp.leftMargin = host.dp(12);
    item.addView(copy, cp);
    item.addView(new ProductIcon(host, 21, UiPalette.FAINT), new LinearLayout.LayoutParams(host.dp(18), host.dp(18)));
    item.setFocusable(true);
    item.setAccessibilityDelegate(BUTTON_ROLE);
    item.setContentDescription(note.isEmpty() ? title : title + ". " + note);
    item.setOnClickListener(activate(action));
    Motion.press(item);
    target.addView(item);
  }

  void guideLine(LinearLayout target, String number, String title, String description) {
    LinearLayout line = host.row();
    TextView badge = cookie(number,13,host.ACC,host.ON_ACC);
    line.addView(badge, new LinearLayout.LayoutParams(host.dp(36), host.dp(36)));
    LinearLayout copy = host.col();
    TextView h = host.text(title, 14, host.INK);
    host.bold(h);
    copy.addView(h);
    host.gap(copy, 3);
    copy.addView(host.text(description, 12, host.MUTED));
    LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
    cp.leftMargin = host.dp(12);
    line.addView(copy, cp);
    target.addView(line);
    host.gap(target, 14);
  }
}
