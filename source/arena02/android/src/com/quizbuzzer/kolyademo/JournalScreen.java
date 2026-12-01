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
 * Internal JournalScreen module. Session/activity state is owned by MainActivity.
 */
final class JournalScreen {

  private final MainActivity host;

  JournalScreen(MainActivity host) {
    this.host = host;
  }

  static String stamp(Game game) {
    StringBuilder key=new StringBuilder().append(game.teamCount).append(':').append(game.history.hashCode());
    for(int i=0;i<game.teamCount;i++)key.append('|').append(game.names[i]).append(':').append(game.scores[i]);
    return key.toString();
  }
  void journalView() {
    host.journalStamp = stamp(host.game);
    LinearLayout summary = host.card();
    host.heading(summary, "Рахунок", host.game.history.size() + " подій");
    for (int i = 0; i < host.game.teamCount; i++) {
      LinearLayout row=host.row();row.setMinimumHeight(host.dp(36));
      View dot=new View(host);dot.setBackground(host.shape(host.game.colors[i],8,0));
      LinearLayout.LayoutParams marker=new LinearLayout.LayoutParams(host.dp(10),host.dp(10));marker.rightMargin=host.dp(10);row.addView(dot,marker);
      row.addView(host.text(host.game.names[i],15,host.INK),new LinearLayout.LayoutParams(0,-2,1));TextView points=host.text(String.valueOf(host.game.scores[i]),19,host.INK);host.bold(points);row.addView(points);summary.addView(row);
    }
    if(!host.localMode){host.gap(summary,8);summary.addView(host.text("Події, отримані під час з’єднання.",12,host.MUTED));}
    host.gap(summary,8);
    summary.addView(host.textAction("Експортувати журнал", new View.OnClickListener() {

      public void onClick(View v) {
        host.exportLog();
      }
    }));
    host.body.addView(summary);
    host.gap(host.body, 16);
    LinearLayout filters = host.compact() ? host.col() : host.row();
    String[] labels = { "Усі", "Відповіді", "Система" };
    for (int i = 0; i < 3; i++) {
      final int filter = i;
      TextView chip = host.uiTab(labels[i], host.journalFilter == i, new View.OnClickListener() {

        public void onClick(View v) {
          host.journalFilter = filter;
          host.build();
        }
      });
      LinearLayout.LayoutParams lp=host.compact()?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1);
      if(i<2){if(host.compact())lp.bottomMargin=host.dp(8);else lp.rightMargin=host.dp(8);}
      filters.addView(chip,lp);
    }
    host.body.addView(filters);
    host.gap(host.body, 14);
    int shown = 0;
    LinearLayout list = host.card();
    for (String entry : host.game.history) {
      String normalized=entry.toLowerCase(java.util.Locale.ROOT);
      boolean answer = !normalized.contains("відповіді відкриті") && (normalized.contains("відповід") || normalized.contains("правиль"));
      if (host.journalFilter == 1 && !answer || host.journalFilter == 2 && answer)
        continue;
      shown++;
      LinearLayout event = host.row(), copy = host.col();
      int color = entry.contains("Неправиль") || entry.contains("помил") ? 0xffff8599 : entry.contains("Правиль") ? 0xff75ddbb : host.ACC;
      ProductIcon icon = new ProductIcon(host, answer ? (color == 0xffff8599 ? 5 : 4) : 3, color);
      event.addView(icon, new LinearLayout.LayoutParams(host.dp(22), host.dp(22)));
      TextView category = host.text(answer ? "ВІДПОВІДЬ" : "ПОДІЯ ГРИ", 10, color);
      category.setLetterSpacing(.1f);
      copy.addView(category);
      host.gap(copy, 5);
      copy.addView(host.text(entry, 14, host.INK));
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
      cp.leftMargin = host.dp(14);
      event.addView(copy, cp);
      list.addView(event);
      host.gap(list, 9);
      host.divider(list);
      host.gap(list, 9);
    }
    if (shown == 0) {
      host.heading(list, host.game.history.isEmpty() ? "Ще немає подій" : "Немає подій у цьому розділі", host.game.history.isEmpty() ? "Події з’являться після початку гри." : "Виберіть інший фільтр.");
    }
    host.body.addView(list);
  }

  void exportLog() {
    try {
      host.exportData = GameCodec.encode(host.game, host.now());
      Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType("application/json");
      i.putExtra(Intent.EXTRA_TITLE, "brain-ring-game.json");
      host.startActivityForResult(i, 71);
    } catch (Exception e) {
      host.toast("Не вдалося відкрити вибір файлу");
    }
  }
}
