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
  static String stamp(MainActivity host) {
    String base=stamp(host.game);
    if(host.localMode||host.mini==null||!host.mini.supportsScoreHistory())return base;
    int[] board=host.mini.boardSnapshot;
    ControllerScoreHistory h=host.mini.scoreHistory;
    return base+"|controller:"+(board==null||board.length!=19?"none":board[17]+":"+board[0]+":"+board[15])+
      ":"+(h==null?"none":h.revision+":"+h.durable+":"+h.entries.size());
  }
  void journalView() {
    host.journalStamp = stamp(host);
    LinearLayout summary = host.card();
    host.heading(summary, "Рахунок", !host.localMode&&host.mini.supportsScoreHistory()?"Контролер":host.game.history.size() + " подій");
    for (int i = 0; i < host.game.teamCount; i++) {
      LinearLayout row=host.row();row.setMinimumHeight(host.dp(36));
      View dot=new View(host);dot.setBackground(host.shape(host.game.colors[i],8,0));
      LinearLayout.LayoutParams marker=new LinearLayout.LayoutParams(host.dp(10),host.dp(10));marker.rightMargin=host.dp(10);row.addView(dot,marker);
      row.addView(host.text(host.game.names[i],15,host.INK),new LinearLayout.LayoutParams(0,-2,1));TextView points=host.text(String.valueOf(host.game.scores[i]),19,host.INK);host.bold(points);row.addView(points);summary.addView(row);
    }
    if(!host.localMode){host.gap(summary,8);summary.addView(host.text(host.mini.supportsScoreHistory()?"Рахунок контролера.":"Події, отримані телефоном під час з’єднання; історія може бути неповною.",12,host.MUTED));}
    if(!host.localMode&&host.mini.supportsScoreHistory()){
      host.body.addView(summary);
      host.gap(host.body,16);
      controllerJournal();
      return;
    }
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

  private void controllerJournal(){
    final ControllerScoreHistory history=host.mini.scoreHistory;
    final int[] board=host.mini.boardSnapshot==null?null:host.mini.boardSnapshot.clone();
    LinearLayout list=host.card();
    host.heading(list,"Журнал рахунку","Останні 16 змін · з пам’яті контролера");
    if(history==null||!history.current(board)||!history.durable){
      host.mini.requestScoreHistory();
      list.addView(host.text("Оновлюємо підтверджену історію…",13,host.MUTED));
      if(history==null||!history.current(board)){host.body.addView(list);return;}
    }
    if(history.entries.isEmpty())list.addView(host.text("Ще немає збережених змін рахунку.",14,host.MUTED));
    for(int i=history.entries.size()-1;i>=0;i--){
      ControllerScoreHistory.Entry e=history.entries.get(i);
      LinearLayout row=host.row();LinearLayout copy=host.col();
      String team=e.team<host.game.teamCount?host.game.names[e.team]:"Команда "+(e.team+1);
      copy.addView(host.text(e.label()+" · "+team,14,host.INK));
      copy.addView(host.text("Питання "+e.question+" · #"+e.id+(e.reason==4?" · корекція #"+e.target:""),12,host.MUTED));
      row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
      TextView points=host.text((e.delta>0?"+":"")+e.delta,18,e.delta>0?UiPalette.SUCCESS:UiPalette.DANGER);host.bold(points);row.addView(points);
      list.addView(row);host.gap(list,9);
    }
    if(history.canUndo(board)){
      final ControllerScoreHistory.Entry last=history.entries.get(history.entries.size()-1);
      host.gap(list,8);
      list.addView(host.button("Скасувати останню зміну балів",host.SOFT,host.ACC,new View.OnClickListener(){
        public void onClick(View v){
          new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Скоригувати рахунок?")
            .setMessage("Компенсація операції #"+last.id+" ("+(last.delta>0?"+":"")+last.delta+"). Питання, спроби й таймер не зміняться.")
            .setNegativeButton("Залишити",null).setPositiveButton("Підтвердити",new DialogInterface.OnClickListener(){
              public void onClick(DialogInterface d,int w){
                if(host.destroyed||host.localMode||!host.mini.undoScore(history,board))host.toast("Стан змінився. Оновіть журнал і повторіть.");
                else host.mini.requestScoreHistory();
              }
            }).show();
        }
      }));
    }
    if(history.durable){host.gap(list,8);list.addView(host.textAction("Експортувати журнал рахунку",new View.OnClickListener(){
      public void onClick(View v){if(host.mini.scoreHistory!=history||!history.current(host.mini.boardSnapshot)){host.toast("Оновіть журнал");return;}export(history.json(),"brain-ring-score-history.json");}
    }));}
    host.body.addView(list);
  }

  void exportLog() {
    try {export(GameCodec.encode(host.game,host.now()),"brain-ring-game.json");}
    catch(Exception e){host.toast("Не вдалося підготувати журнал");}
  }

  private void export(String data,String filename) {
    try {
      host.exportData = data;
      Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
      i.addCategory(Intent.CATEGORY_OPENABLE);
      i.setType("application/json");
      i.putExtra(Intent.EXTRA_TITLE, filename);
      host.startActivityForResult(i, 71);
    } catch (Exception e) {
      host.toast("Не вдалося відкрити вибір файлу");
    }
  }
}
