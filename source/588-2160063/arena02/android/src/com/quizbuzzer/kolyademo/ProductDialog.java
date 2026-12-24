package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.*;

/**
 * Apply common layout without replacing validation OnShow listeners.
 */
public final class ProductDialog {

  private static final java.util.WeakHashMap<android.app.Activity, java.util.ArrayList<java.lang.ref.WeakReference<AlertDialog>>> owned = new java.util.WeakHashMap<>();

  public static void relayoutAll(android.app.Activity owner) {
    java.util.ArrayList<java.lang.ref.WeakReference<AlertDialog>> list=owned.get(owner);
    if(list!=null)for(java.lang.ref.WeakReference<AlertDialog> ref:list){AlertDialog d=ref.get();if(d!=null&&d.isShowing()){configureWindow(d);polish(d);if(d.getWindow().getDecorView().getTag(R.id.update_panel)!=null)resize(d,false);}}
  }

  public static boolean hasOpen(android.app.Activity owner) {
    java.util.ArrayList<java.lang.ref.WeakReference<AlertDialog>> list=owned.get(owner);
    if(list!=null)for(java.lang.ref.WeakReference<AlertDialog> ref:list){AlertDialog d=ref.get();if(d!=null&&d.isShowing())return true;}
    return false;
  }

  public static void closeAll(android.app.Activity owner) {
    java.util.ArrayList<java.lang.ref.WeakReference<AlertDialog>> list=owned.remove(owner);
    if(list!=null) for(java.lang.ref.WeakReference<AlertDialog> ref:list){AlertDialog d=ref.get();if(d!=null&&d.isShowing())d.dismiss();}
  }

  private ProductDialog() {
  }

  public static class Builder extends AlertDialog.Builder {

    public Builder(Context context, int theme) {
      super(context, theme);
    }

    // List choices auto-dismiss. Ignore an already queued second click after
    // the sheet has handed control to another screen or confirmation.
    private DialogInterface.OnClickListener once(DialogInterface.OnClickListener action){
      if(action==null)return null;
      return (dialog,index)->{
        AlertDialog owner=(AlertDialog)dialog;
        if(!owner.isShowing())return;
        ListView list=owner.getListView();
        if(list==null||!list.isEnabled()||index<0||index>=list.getCount())return;
        list.setEnabled(false);
        UiWidgets.tick(list);
        action.onClick(dialog,index);
      };
    }
    @Override public Builder setItems(CharSequence[] items,DialogInterface.OnClickListener action){
      super.setItems(items,once(action));return this;
    }
    @Override public Builder setAdapter(ListAdapter items,DialogInterface.OnClickListener action){
      super.setAdapter(items,once(action));return this;
    }

    @Override
    public AlertDialog create() {
      final AlertDialog dialog = super.create();
      if(getContext() instanceof android.content.ContextWrapper){
        android.content.Context context=getContext();
        while(context instanceof android.content.ContextWrapper && !(context instanceof android.app.Activity)) context=((android.content.ContextWrapper)context).getBaseContext();
        if(context instanceof android.app.Activity){
          android.app.Activity owner=(android.app.Activity)context;
          java.util.ArrayList<java.lang.ref.WeakReference<AlertDialog>> list=owned.get(owner);
          if(list==null){list=new java.util.ArrayList<>();owned.put(owner,list);}
          for(java.util.Iterator<java.lang.ref.WeakReference<AlertDialog>> it=list.iterator();it.hasNext();)if(it.next().get()==null)it.remove();
          list.add(new java.lang.ref.WeakReference<AlertDialog>(dialog));
        }
      }
      // AlertDialog.onCreate installs its default WRAP_CONTENT layout. Finish
      // creation, final placement and control sizing before WindowManager attach.
      dialog.create();
      // Product rule: a stray tap outside never closes a dialog; Back and the buttons still do.
      dialog.setCanceledOnTouchOutside(false);
      configureWindow(dialog);
      polish(dialog);
      StageTheme theme=StageTheme.of(getContext());
      Context ctx=getContext();while(ctx instanceof android.content.ContextWrapper&&!(ctx instanceof MainActivity))ctx=((android.content.ContextWrapper)ctx).getBaseContext();
      if(ctx instanceof MainActivity)((MainActivity)ctx).sceneFocus.register(dialog);
      onShow(dialog, null);
      return dialog;
    }

    @Override
    public AlertDialog show() {
      AlertDialog dialog = create();
      dialog.show();
      return dialog;
    }
  }

  // Window placement is set before show attaches it. Only content styling waits
  // for onCreate; validators share this callback and never replace preparation.
  public static void onShow(final AlertDialog dialog, final DialogInterface.OnShowListener action) {
    dialog.setOnShowListener(new DialogInterface.OnShowListener() {
      public void onShow(DialogInterface shown) {
        // Android posts this callback. On Activity recreation a retained OTA
        // operation may already have detached or replaced the old dialog.
        if (action != null && shown == dialog && dialog.isShowing()) action.onShow(shown);
      }
    });
  }

  private static final java.util.WeakHashMap<AlertDialog,android.animation.ValueAnimator> sizes=new java.util.WeakHashMap<>();
  private static final java.util.WeakHashMap<AlertDialog,Integer> sizeTargets=new java.util.WeakHashMap<>();
  static int contentHeight(AlertDialog dialog){
    Window w=dialog.getWindow();View decor=w.getDecorView();float density=dialog.getContext().getResources().getDisplayMetrics().density;
    int limit=Math.round(dialog.getContext().getResources().getConfiguration().screenHeightDp*density*.90f);
    int width=w.getAttributes().width;
    decor.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(limit,View.MeasureSpec.AT_MOST));
    return Math.max(Math.round(140*density),Math.min(limit,decor.getMeasuredHeight()));
  }
  static void resize(AlertDialog dialog,boolean animate){
    if(dialog==null||dialog.getWindow()==null)return;
    Window w=dialog.getWindow();View decor=w.getDecorView();int from=w.getAttributes().height;
    if(from<=0)from=decor.getHeight();
    int target=contentHeight(dialog);
    android.animation.ValueAnimator prior=sizes.get(dialog);
    if(prior!=null){
      if(animate&&prior.isRunning()&&Integer.valueOf(target).equals(sizeTargets.get(dialog)))return;
      sizes.remove(dialog);sizeTargets.remove(dialog);prior.cancel();
    }
    if(!animate||!dialog.isShowing()||!Motion.enabled(dialog.getContext())||from<=0||from==target){w.setLayout(w.getAttributes().width,target);return;}
    final android.animation.ValueAnimator a=android.animation.ValueAnimator.ofInt(from,target);
    sizes.put(dialog,a);sizeTargets.put(dialog,target);a.setDuration(330);a.setInterpolator(Motion.EASE);
    a.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener(){public void onAnimationUpdate(android.animation.ValueAnimator v){if(dialog.isShowing())w.setLayout(w.getAttributes().width,(Integer)v.getAnimatedValue());}});
    a.addListener(new android.animation.AnimatorListenerAdapter(){public void onAnimationEnd(android.animation.Animator v){if(sizes.get(dialog)==a){sizes.remove(dialog);sizeTargets.remove(dialog);if(dialog.isShowing())w.setLayout(w.getAttributes().width,target);}}});
    a.start();
  }
  static void centerUpdatePanel(AlertDialog dialog) {
    dialog.getWindow().getDecorView().setTag(R.id.update_panel, Boolean.TRUE);
    configureWindow(dialog);resize(dialog,false);
  }

  private static void configureWindow(AlertDialog dialog) {
    Window window = dialog.getWindow();
    FrameRatePolicy.window(window);
    if (window == null)
      return;
    int width = dialog.getContext().getResources().getDisplayMetrics().widthPixels;
    float density = dialog.getContext().getResources().getDisplayMetrics().density;
    boolean updatePanel = window.getDecorView().getTag(R.id.update_panel) != null;
    window.setGravity(updatePanel ? android.view.Gravity.CENTER : android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
    WindowManager.LayoutParams attributes=window.getAttributes();attributes.y=updatePanel ? 0 : (int)(12*density);window.setAttributes(attributes);
    window.setLayout(Math.min(width - (int) (24 * density), (int) (560 * density)), WindowManager.LayoutParams.WRAP_CONTENT);
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    window.setWindowAnimations(Motion.enabled(dialog.getContext())?R.style.ProductDialogMotion:0);
    window.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
    if(android.os.Build.VERSION.SDK_INT>=29)window.setNavigationBarContrastEnforced(false);
    window.setDimAmount(.55f);
    StageTheme theme=StageTheme.of(dialog.getContext());
    if(theme!=null)window.setBackgroundDrawable(theme.dialog(28*density,Math.max(1,(int)density)));
  }

  public static void polish(final AlertDialog dialog) {
    Window window=dialog.getWindow();
    if(window==null)return;
    float density=dialog.getContext().getResources().getDisplayMetrics().density;
    controls(window.getDecorView());
    int titleId=dialog.getContext().getResources().getIdentifier("alertTitle","id","android");
    View heading=titleId==0?null:window.findViewById(titleId);
    if(heading instanceof TextView){
      TextView title=(TextView)heading;
      title.setTextSize(20);
      title.setTypeface(android.graphics.Typeface.create("sans-serif-medium",0));
      title.setLetterSpacing(-.025f);
      if(title.length()<=20)title.setTypeface(UiType.heavy(dialog.getContext()));
      else{title.setTextSize(17);title.setTypeface(UiType.display(dialog.getContext()));title.setMaxLines(3);}
      title.setPadding(title.getPaddingLeft(),Math.max(title.getPaddingTop(),(int)(6*density)),title.getPaddingRight(),(int)(4*density));
    }
    android.widget.ListView list=null;
    try{list=dialog.getListView();}catch(RuntimeException ignored){}
    if(list!=null)rows(dialog,list,density);
    View custom=window.findViewById(android.R.id.custom);
    if(custom instanceof ViewGroup){
      ViewGroup container=(ViewGroup)custom;
      if(container.getChildCount()>0){View body=container.getChildAt(0);
        if(body instanceof ScrollView && ((ScrollView)body).getChildCount()>0)body=((ScrollView)body).getChildAt(0);
        if(body instanceof ViewGroup)body.setPadding((int)(16*density),Math.max(body.getPaddingTop(),(int)(8*density)),(int)(16*density),Math.max(body.getPaddingBottom(),(int)(6*density)));
        else container.setPadding((int)(24*density),(int)(12*density),(int)(24*density),(int)(16*density));
        spaceContent(body);
      }
    }
    int buttonPanelId=dialog.getContext().getResources().getIdentifier("buttonPanel","id","android");View footer=buttonPanelId==0?null:window.findViewById(buttonPanelId);if(footer!=null)footer.setPadding(footer.getPaddingLeft(),(int)(4*density),footer.getPaddingRight(),(int)(6*density));
    for (int id : new int[] { AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL }) {
      Button b = dialog.getButton(id);
      if (b != null) {
        b.setAllCaps(false);Motion.press(b);StageTheme theme=StageTheme.of(dialog.getContext());if(theme!=null)theme.track(b,UiPalette.ACC);
        b.setTextSize(15);
        b.setMinHeight((int) (48 * density));
        b.setMinimumWidth((int)(64*density));
        if(id==AlertDialog.BUTTON_POSITIVE&&!java.util.Arrays.asList("Закрити","Готово","OK","ОК","Назад").contains(b.getText().toString())){
          // A choice that erases something looks like one: tonal red, as the wrong-answer button.
          boolean erases=ERASING.contains(b.getText().toString());
          android.graphics.drawable.StateListDrawable fill=new android.graphics.drawable.StateListDrawable();
          fill.addState(new int[]{-android.R.attr.state_enabled},corner(UiPalette.SOFT,28*density));
          fill.addState(new int[]{},new MorphShape(erases?0xff5c2934:UiPalette.ACC,erases?0xff70323f:0xffc3e650,MorphShape.all(28*density),12*density,0,UiPalette.INK,Math.max(1,density)));
          b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x20000000),fill,null));
          b.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
          if(theme!=null)theme.text.remove(b);b.setTextColor(new ColorStateList(new int[][]{new int[]{-android.R.attr.state_enabled},new int[]{}},new int[]{UiPalette.FAINT,erases?0xffffc9cf:UiPalette.ON_ACC}));
          b.setPadding((int)(22*density),0,(int)(22*density),0);
        }else{
          b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x26d7fa59),null,corner(0xffffffff,24*density)));
          b.setTypeface(UiType.medium());
          b.setPadding((int)(14*density),0,(int)(14*density),0);
        }
      }
    }
  }

  private static final java.util.List<String> ERASING=java.util.Arrays.asList(
      "Видалити","Забути","Відв’язати","Скинути лампу","Почати з нуля","Нова гра");

  private static GradientDrawable corner(int color,float radius){
    GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(radius);return g;
  }

  static void rows(final AlertDialog dialog,ListView list,float density){
    // Separate tonal rows with a little air, not ruled lines.
    list.setDivider(new android.graphics.drawable.ColorDrawable(0));list.setDividerHeight(Math.round(4*density));
    list.setPadding(Math.round(12*density),Math.round(4*density),Math.round(12*density),Math.round(12*density));
    list.setClipToPadding(false);list.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);list.setDrawSelectorOnTop(true);
    list.setOverScrollMode(View.OVER_SCROLL_NEVER);
    list.setSelector(new android.graphics.drawable.RippleDrawable(
        ColorStateList.valueOf(0x49c6bcff),null,corner(0xffffffff,18*density)));
    final float scale=density;
    list.setOnHierarchyChangeListener(new ViewGroup.OnHierarchyChangeListener(){
      private boolean pending;
      public void onChildViewAdded(View parent,View child){
        row(child,scale);
        // Rows only get their final 54dp height here, after the first measure: refit the window once.
        if(!pending){pending=true;parent.post(new Runnable(){public void run(){pending=false;if(dialog.isShowing())resize(dialog,false);}});}
      }
      public void onChildViewRemoved(View parent,View child){}
    });
    for(int i=0;i<list.getChildCount();i++)row(list.getChildAt(i),scale);
  }

  /** One row of a list dialog: roomy touch target, destructive choices in red. */
  static void row(View child,float d){
    if(!(child.getBackground() instanceof MorphShape))
      child.setBackground(new MorphShape(UiPalette.ROW,0xff333341,MorphShape.all(18*d),12*d,0,0,1));
    if(!(child instanceof TextView))return;
    TextView t=(TextView)child;
    t.setTextSize(16);t.setMinHeight((int)(54*d));t.setGravity(android.view.Gravity.CENTER_VERTICAL);
    t.setSingleLine(false);t.setHorizontallyScrolling(false);
    t.setMaxLines(Integer.MAX_VALUE);t.setEllipsize(null);
    if(t.getLayoutParams()!=null&&t.getLayoutParams().height>0)t.getLayoutParams().height=ViewGroup.LayoutParams.WRAP_CONTENT;
    t.setPadding((int)(18*d),(int)(10*d),(int)(18*d),(int)(10*d));
    String text=String.valueOf(t.getText());
    boolean danger=text.startsWith("Завершити гру")||text.startsWith("Нова гра");
    t.setTextColor(danger?UiPalette.DANGER:UiPalette.INK);
  }

  // Custom dialog bodies share spacing; framework title/footer keep native insets.
  static void spaceContent(View view) {
    float d=view.getResources().getDisplayMetrics().density;
    if(view instanceof LinearLayout){
      LinearLayout box=(LinearLayout)view;
      if(box.getOrientation()==LinearLayout.VERTICAL && !(box instanceof RadioGroup)){
        for(int i=1;i<box.getChildCount();i++){
          View previous=box.getChildAt(i-1), current=box.getChildAt(i);
          if(previous.getVisibility()==View.GONE||current.getVisibility()==View.GONE||previous.getClass()==View.class||current.getClass()==View.class)continue;
          int gap=0;
          if(current instanceof EditText||current instanceof Spinner)gap=6;
          else if(previous instanceof EditText||previous instanceof Spinner||previous instanceof SeekBar)gap=10;
          else if(current instanceof TextView && current.isClickable() && !(current instanceof CompoundButton))gap=8;
          else if(previous instanceof TextView && previous.isClickable())gap=6;
          else if(previous instanceof TextView && current instanceof TextView)gap=4;
          if(gap>0 && current.getLayoutParams() instanceof LinearLayout.LayoutParams){
            LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)current.getLayoutParams();
            int margin=Math.max(p.topMargin,(int)(gap*d));if(margin!=p.topMargin){p.topMargin=margin;current.setLayoutParams(p);}
          }
        }
      }
    }
    if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)spaceContent(group.getChildAt(i));}
  }

  public static void controls(View view) {
    float d = view.getResources().getDisplayMetrics().density;
    ColorStateList tint = new ColorStateList(new int[][] { new int[] { android.R.attr.state_checked }, new int[] {} }, new int[] { UiPalette.ACC, 0xff7e8999 });
    if (view instanceof Switch) {
      Switch s = (Switch) view;
      s.setTextColor(UiPalette.INK);
      s.setTextSize(15);
      s.setMinHeight((int) (56 * d));
      s.setSwitchPadding((int) (14 * d));
      s.setSwitchMinWidth((int)(52*d));
      if(!(s.getThumbDrawable() instanceof SwitchKnob)){
        s.setThumbTintList(null);s.setTrackTintList(null);
        s.setThumbDrawable(new SwitchKnob(d));
        s.setTrackDrawable(new SwitchTrack(d));
      }
    } else if (view instanceof CheckBox) {
      CheckBox c=(CheckBox)view;c.setButtonTintList(tint);c.setMinHeight((int)(52*d));c.setTextColor(UiPalette.INK);
    } else if (view instanceof RadioButton) {
      RadioButton r = (RadioButton) view;
      r.setButtonTintList(tint);
      r.setMinHeight((int) (48 * d));
    } else if (view instanceof SeekBar) {
      SeekBar s = (SeekBar) view;
      s.setMinimumHeight((int) (48 * d));
      SliderLook.apply(s);
    } else if (view instanceof Spinner) {
      Spinner s=(Spinner)view;
      if(!(s.getBackground() instanceof SelectBox)){
        s.setBackground(new SelectBox(d));
        s.setPadding(0,0,(int)(40*d),0);
        s.setMinimumHeight((int)(52*d));
        s.setPopupBackgroundDrawable(corner(UiPalette.ROW,20*d));
      }
    } else if (view instanceof EditText) {
      EditText e = (EditText) view;
      e.setTextColor(UiPalette.INK);
      e.setHintTextColor(UiPalette.MUTED);
      e.setTextSize(16);
      e.setMinimumHeight((int) (52 * d));
      GradientDrawable idle=corner(UiPalette.DARK,16*d),typing=corner(UiPalette.DARK,16*d);
      idle.setStroke(Math.max(1,Math.round(d)),0xff747487);typing.setStroke(Math.max(2,Math.round(2*d)),UiPalette.ACC);
      android.graphics.drawable.StateListDrawable bg=new android.graphics.drawable.StateListDrawable();
      bg.addState(new int[]{android.R.attr.state_focused},typing);bg.addState(new int[]{},idle);
      e.setBackground(bg);
      e.setPadding((int) (14 * d), (int) (12 * d), (int) (14 * d), (int) (12 * d));
    }
    if (view instanceof TextView && view.isClickable() && !(view instanceof EditText)) {
      ViewGroup.LayoutParams p = view.getLayoutParams();
      if (p != null && p.height > 0) {
        view.setMinimumHeight(Math.max(p.height, (int) (48 * d)));
        p.height = ViewGroup.LayoutParams.WRAP_CONTENT;
        view.setLayoutParams(p);
      }
    }
    if (view instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) view;
      for (int i = 0; i < group.getChildCount(); i++) controls(group.getChildAt(i));
    }
  }
}
