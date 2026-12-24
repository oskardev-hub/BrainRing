package com.quizbuzzer.kolyademo;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.Locale;
/**
 * One colour chooser for the whole app: live preview, the wheel, twelve ready colours and an
 * always-visible HEX field (no hidden tap targets). The wheel shrinks on short screens so the
 * dialog does not need scrolling on most phones.
 */
final class ColorPad {
 static final int[] PRESETS={0xffff3b30,0xffff9500,0xffffd60a,0xff34c759,0xff00e5ff,0xff0a84ff,
   0xff5e5ce6,0xffbf5af2,0xffff2d95,0xffffffff,0xffa2e635,0xff00c7a8};
 final LinearLayout view;final ColorWheel wheel;
 private final MainActivity host;private final TextView preview;private final EditText hex;
 private int color;private boolean syncing;
 private final Dot[] dots=new Dot[PRESETS.length];

 /** Ready colour: a circle that becomes a rounded square under the finger; the chosen one has a ring. */
 private static final class Dot extends android.graphics.drawable.Drawable {
  private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
  private final int color;private final float d;
  private final PressMotion press=new PressMotion(this),ring=new PressMotion(this);
  Dot(int color,float d){this.color=color;this.d=d;}
  void chosen(boolean on){ring.set(on);}
  @Override public void draw(android.graphics.Canvas c){
   android.graphics.Rect b=getBounds();
   float full=Math.min(20*d,Math.min(b.width(),b.height())/2f-d),x=b.exactCenterX(),y=b.exactCenterY();
   float r=full-ring.value()*5*d,corner=r*(1-.55f*press.value());
   paint.setStyle(android.graphics.Paint.Style.FILL);paint.setColor(color);
   c.drawRoundRect(x-r,y-r,x+r,y+r,corner,corner,paint);
   if(ring.value()>0){
    paint.setStyle(android.graphics.Paint.Style.STROKE);paint.setStrokeWidth(2.5f*d);paint.setColor(UiPalette.INK);
    paint.setAlpha(Math.round(255*ring.value()));c.drawCircle(x,y,full-1.25f*d,paint);
   }
  }
  @Override public boolean isStateful(){return true;}
  @Override protected boolean onStateChange(int[] s){return press.set(PressMotion.has(s,android.R.attr.state_pressed)||PressMotion.has(s,android.R.attr.state_focused));}
  @Override public void jumpToCurrentState(){press.jump();ring.jump();}
  @Override public void setAlpha(int a){}
  @Override public void setColorFilter(android.graphics.ColorFilter f){paint.setColorFilter(f);}
  @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
 }

 ColorPad(MainActivity h,int initial){
  host=h;color=0xff000000|initial;
  view=host.col();view.setPadding(host.dp(16),host.dp(6),host.dp(16),host.dp(8));
  preview=host.text("",17,host.INK);preview.setGravity(Gravity.CENTER);host.bold(preview);
  view.addView(preview,new LinearLayout.LayoutParams(-1,host.dp(52)));
  host.gap(view,10);
  int heightDp=host.getResources().getConfiguration().screenHeightDp;
  int wheelDp=Math.max(120,Math.min(230,Math.round(heightDp*.22f)));
  wheel=new ColorWheel(host,color,c->{color=c;refresh(true);});
  LinearLayout.LayoutParams wl=new LinearLayout.LayoutParams(-1,host.dp(wheelDp));
  view.addView(wheel,wl);
  host.gap(view,10);
  for(int r=0;r<2;r++){
   LinearLayout row=host.row();
   for(int i=0;i<6;i++){
    final int c=PRESETS[r*6+i];
    View dot=new View(host);dot.setBackground(dots[r*6+i]=new Dot(c,host.getResources().getDisplayMetrics().density));dot.setClickable(true);dot.setFocusable(true);
    dot.setContentDescription(String.format(Locale.ROOT,"Колір #%06X",c&0xffffff));
    dot.setOnClickListener(v->{color=c;wheel.setColorSilently(c);refresh(true);});Motion.press(dot);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,host.dp(48),1);
    row.addView(dot,lp);
   }
   view.addView(row);
  }
  host.gap(view,8);
  LinearLayout hexRow=host.row();
  TextView label=host.text("HEX",14,host.MUTED);hexRow.addView(label,new LinearLayout.LayoutParams(host.dp(56),-2));
  hex=new EditText(host);hex.setSingleLine();hex.setTextColor(host.INK);hex.setTextSize(16);
  hex.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
  hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
  hex.setContentDescription("Код кольору HEX");
  hex.addTextChangedListener(new TextWatcher(){
   public void beforeTextChanged(CharSequence s,int a,int b,int c){}
   public void onTextChanged(CharSequence s,int a,int b,int c){}
   public void afterTextChanged(Editable e){
    if(syncing)return;String v=e.toString().trim();
    if(v.matches("#?[0-9a-fA-F]{6}")){color=0xff000000|Integer.parseInt(v.replace("#",""),16);wheel.setColorSilently(color);paint();}
   }
  });
  hexRow.addView(hex,new LinearLayout.LayoutParams(0,-2,1));
  view.addView(hexRow);
  refresh(true);
 }
 private void refresh(boolean writeHex){
  paint();
  if(writeHex){syncing=true;hex.setText(String.format(Locale.ROOT,"#%06X",color&0xffffff));syncing=false;}
 }
 private void paint(){
  preview.setText(String.format(Locale.ROOT,"#%06X",color&0xffffff));
  preview.setBackground(host.shape(color,26,0x22ffffff));
  for(int i=0;i<dots.length;i++)if(dots[i]!=null)dots[i].chosen((PRESETS[i]&0xffffff)==(color&0xffffff));
  preview.setTextColor(((Color.red(color)*299+Color.green(color)*587+Color.blue(color)*114)/1000)>145?0xff101828:0xffffffff);
 }
 int color(){return 0xff000000|color;}
}
