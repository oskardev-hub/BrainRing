package com.quizbuzzer.kolyademo;

import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/** Read-only scoreboard. Never feed the presentation order back into team IDs. */
final class FinalScores extends LinearLayout {
  private final MainActivity host;
  private final LinearLayout rows;
  private String lastSummary;
  private int lastColors;

  FinalScores(MainActivity host) {
    super(host);
    this.host = host;
    setOrientation(VERTICAL);
    rows = host.col();
    addView(rows);
    host.gap(this, 12);
    addView(host.button("Історія гри", host.SOFT, host.INK, v -> host.selectPage(3)));
    setVisibility(GONE);
  }

  void bind(Game game, String summary) {
    // The main screen renders on every timer tick, including the animated
    // tie color. Keep rows and accessibility focus stable until a correction.
    int colors = Arrays.hashCode(game.colors);
    if (summary.equals(lastSummary) && colors == lastColors) return;
    lastSummary = summary;
    lastColors = colors;
    ArrayList<Entry> active = new ArrayList<>();
    for (int i = 0; i < game.teamCount; i++) {
      if (game.active[i]) active.add(new Entry(game.names[i], game.scores[i], game.colors[i]));
    }
    render(host, rows, active);
  }

  static void scoreBar(MainActivity host,LinearLayout parent,int score,int maximum,int color){
    if(maximum<=0||score<0)return;
    LinearLayout line=host.row();
    line.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    line.setBackground(host.shape(UiPalette.TRACK,4,0));
    line.setWeightSum(1f);
    if(score>0){
      View amount=new View(host);
      amount.setBackground(host.shape(color,4,0));
      line.addView(amount,new LayoutParams(0,-1,(float)score/maximum));
    }
    LayoutParams inset=new LayoutParams(-1,host.dp(8));
    inset.setMargins(0,host.dp(4),0,host.dp(6));
    parent.addView(line,inset);
  }

  static final class Entry {
    final String name;
    final int score, color;
    Entry(String name, int score, int color) {
      this.name = name;
      this.score = score;
      this.color = color;
    }
  }

  /** Only sort display entries. The same competition ranks apply to classic
   * and projected games; the activity's team order never changes. */
  static void render(MainActivity host, LinearLayout rows, ArrayList<Entry> active) {
    rows.removeAllViews();
    Collections.sort(active, (a,b) -> Integer.compare(b.score, a.score));
    if (active.isEmpty()) {
      rows.addView(host.text("Немає активних команд", 15, host.MUTED));
      return;
    }
    int rank = 0;
    for (int n = 0; n < active.size(); n++) {
      Entry item = active.get(n);
      int score = item.score;
      if (n == 0 || score != active.get(n - 1).score) rank = n + 1;
      LinearLayout row = host.row();
      row.setGravity(Gravity.CENTER_VERTICAL);
      LinearLayout panel = host.col();
      panel.setPadding(host.dp(14), host.dp(10), host.dp(14), host.dp(10));
      row.setMinimumHeight(host.dp(40));
      View marker = new View(host);
      marker.setBackground(host.shape(item.color, 3, 0));
      marker.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      row.addView(marker, new LayoutParams(host.dp(5), host.dp(24)));
      TextView team = host.text(rank + ". " + item.name, 16, host.INK);
      if (rank == 1) {
        host.bold(team);
      }
      TextView points = host.text(String.valueOf(score), 21, rank == 1 ? UiPalette.IRIS : host.INK);
      points.setGravity(Gravity.END);
      points.setTypeface(UiType.display(host));
      points.setFontFeatureSettings("tnum");
      int width = host.dp(host.getResources().getConfiguration().screenWidthDp);
      boolean stack = points.getPaint().measureText(points.getText().toString()) > width * .27f;
      LinearLayout details = stack ? host.col() : host.row();
      details.setGravity(Gravity.CENTER_VERTICAL);
      LayoutParams inset = new LayoutParams(0, -2, 1);
      inset.leftMargin = host.dp(12);
      row.addView(details, inset);
      LayoutParams name = stack ? new LayoutParams(-1,-2) : new LayoutParams(0,-2,1);
      if (!stack) name.rightMargin = host.dp(12);
      details.addView(team, name);
      details.addView(points, new LayoutParams(stack ? -1 : -2, -2));
      if (Build.VERSION.SDK_INT >= 28) panel.setScreenReaderFocusable(true);
      panel.setContentDescription(rank + " місце. " + item.name + ". Рахунок: " + score);
      panel.addView(row);
      scoreBar(host,panel,score,active.get(0).score,item.color);
      rows.addView(panel);
    }
    host.uiWidgets.segments(rows,host.WHITE);
    // Every leader of a tie gets the same highlighted panel.
    for (int n = 0; n < active.size() && active.get(n).score == active.get(0).score; n++)
      rows.getChildAt(n).setBackground(host.uiWidgets.segment(UiPalette.VIOLET,n,active.size()));
  }
}
