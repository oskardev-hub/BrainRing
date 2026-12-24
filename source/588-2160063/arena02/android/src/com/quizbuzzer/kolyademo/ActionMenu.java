package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** A choice owns its callback. Localized text is never a command identifier. */
final class ActionMenu extends BaseAdapter {
  private static final class Choice {
    final int icon;
    final String title,note;
    final boolean danger;
    final Runnable action;
    Choice(int icon,String title,String note,boolean danger,Runnable action){
      this.icon=icon;this.title=title;this.note=note;this.danger=danger;this.action=action;
    }
  }
  private final MainActivity host;
  private final ArrayList<Choice> items=new ArrayList<>();
  ActionMenu(MainActivity host){this.host=host;}
  void add(int icon,String title,String note,Runnable action){items.add(new Choice(icon,title,note,false,action));}
  void danger(int icon,String title,String note,Runnable action){items.add(new Choice(icon,title,note,true,action));}
  @Override public int getCount(){return items.size();}
  @Override public String getItem(int position){return items.get(position).title;}
  @Override public long getItemId(int position){return position;}
  @Override public View getView(int position,View recycled,ViewGroup parent){
    Choice item=items.get(position);
    int accent=item.danger?UiPalette.DANGER:UiPalette.IRIS;
    LinearLayout row=host.row();
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(host.dp(18),host.dp(12),host.dp(18),host.dp(12));
    row.setMinimumHeight(host.dp(60));
    ProductIcon icon=new ProductIcon(host,item.icon,accent);
    android.widget.FrameLayout well=new android.widget.FrameLayout(host);
    well.setBackground(host.shape(item.danger?UiPalette.DANGER_SOFT:UiPalette.VIOLET,12,0));
    well.addView(icon,new android.widget.FrameLayout.LayoutParams(host.dp(21),host.dp(21),Gravity.CENTER));
    row.addView(well,new LinearLayout.LayoutParams(host.dp(38),host.dp(38)));
    LinearLayout copy=host.col();
    TextView title=host.text(item.title,16,item.danger?UiPalette.DANGER:host.INK);
    host.bold(title);copy.addView(title);
    if(!item.note.isEmpty()){
      host.gap(copy,3);copy.addView(host.text(item.note,13,host.MUTED));
    }
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
    lp.setMargins(host.dp(12),0,host.dp(6),0);
    row.addView(copy,lp);
    row.addView(new ProductIcon(host,21,host.MUTED),new LinearLayout.LayoutParams(host.dp(18),host.dp(18)));
    return row;
  }
  AlertDialog show(String title){
    return new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(title)
        .setAdapter(this,(d,i)->items.get(i).action.run())
        .setNegativeButton("Закрити",null).show();
  }
}
