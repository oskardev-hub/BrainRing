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
import android.net.Uri;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;

/**
 * Internal JournalScreen module. Session/activity state is owned by MainActivity.
 */
final class JournalScreen {

  static final int EXPORT = 71;
  private final MainActivity host;

  JournalScreen(MainActivity host) {
    this.host = host;
  }

  static String stamp(Game game) {
    StringBuilder key=new StringBuilder().append(game.teamCount).append(':').append(game.phase).append(':').append(game.history.hashCode());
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
    int origin = host.historyOrigin == 1 || host.historyOrigin == 2 ? host.historyOrigin : 0;
    TextView back = host.textAction(origin == 1 ? "До команд" : origin == 2 ? host.settingsSection == 1 ? "До пристроїв" : "До правил"
        : host.game.phase == Game.GAME_OVER ? "До підсумків" : "До гри", v -> host.selectPage(origin));
    back.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
    back.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.arrow_back,0,0,0);
    back.setCompoundDrawablePadding(host.dp(8));
    back.setPadding(host.dp(2),host.dp(10),host.dp(12),host.dp(10));
    host.body.addView(back);
    LinearLayout summary = host.card();
    summary.setBackground(host.shape(host.WHITE,26,0));
    boolean fromLamp = !host.localMode && host.mini.supportsScoreHistory();
    host.heading(summary, fromLamp ? "Рахунок лампи" : "Рахунок",
        fromLamp ? "" : "Записів у журналі: " + host.game.history.size());
    int topScore=0;
    for(int i=0;i<host.game.teamCount;i++)topScore=Math.max(topScore,host.game.scores[i]);
    for (int i = 0; i < host.game.teamCount; i++) {
      LinearLayout row=host.row();row.setMinimumHeight(host.dp(36));
      View dot=new View(host);dot.setBackground(host.shape(host.game.colors[i],8,0));
      LinearLayout.LayoutParams marker=new LinearLayout.LayoutParams(host.dp(10),host.dp(10));marker.rightMargin=host.dp(10);row.addView(dot,marker);
      row.addView(host.text(host.game.names[i],15,host.INK),new LinearLayout.LayoutParams(0,-2,1));TextView points=host.text(String.valueOf(host.game.scores[i]),19,host.INK);points.setTypeface(UiType.display(host));row.addView(points);summary.addView(row);
      FinalScores.scoreBar(host,summary,host.game.scores[i],topScore,host.game.colors[i]);
    }
    if (!host.localMode && !fromLamp) {
      host.gap(summary, 8);
      summary.addView(host.text("Лише події, отримані телефоном під час з’єднання. Історія може бути неповною.", 14, host.MUTED));
    }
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
    boolean stack = host.compact();
    LinearLayout filters = stack ? host.col() : host.row();
    String[] labels = { "Усі", "Відповіді", "Система" };
    for (int i = 0; i < 3; i++) {
      final int filter = i;
      TextView chip = host.uiTab(labels[i], host.journalFilter == i, new View.OnClickListener() {

        public void onClick(View v) {
          host.journalFilter = filter;
          host.build();
        }
      });
      LinearLayout.LayoutParams lp = stack ? new LinearLayout.LayoutParams(-1, -2)
          : new LinearLayout.LayoutParams(0, -2, 1);
      if (!stack && i < 2) lp.rightMargin = host.dp(3);
      if (!stack) host.uiWidgets.connected(chip,i,3,host.journalFilter==i,host.journalFilter==i?host.ACC:UiPalette.SOFT,host.journalFilter==i?host.ON_ACC:host.INK);
      filters.addView(chip,lp);
    }
    if(!host.game.history.isEmpty()){host.body.addView(filters);
    host.gap(host.body, 14);}
    int shown = 0;
    LinearLayout list = host.col();
    for (String entry : host.game.history) {
      String normalized=entry.toLowerCase(java.util.Locale.ROOT);
      boolean answer = !normalized.contains("відповіді відкриті") && (normalized.contains("відповід") || normalized.contains("правиль"));
      if (host.journalFilter == 1 && !answer || host.journalFilter == 2 && answer)
        continue;
      shown++;
      LinearLayout event = host.row(), copy = host.col();
      event.setPadding(host.dp(14),host.dp(12),host.dp(14),host.dp(12));
      int color = entry.contains("Неправиль") || entry.contains("помил") ? 0xffff8599 : entry.contains("Правиль") ? 0xff75ddbb : host.ACC;
      View icon = host.uiWidgets.iconSeat(answer ? (color == 0xffff8599 ? 28 : 4) : 3, color, StageTheme.alpha(color,34), 40, 20);
      event.addView(icon, new LinearLayout.LayoutParams(host.dp(40), host.dp(40)));
      icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      TextView category = host.text(answer ? "Відповідь" : "Подія гри", 13, color);
      host.bold(category);
      copy.addView(category);
      host.gap(copy, 2);
      copy.addView(host.text(entry, 14, host.INK));
      LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, -2, 1);
      cp.leftMargin = host.dp(14);
      event.addView(copy, cp);
      list.addView(event);
    }
    if (shown > 0) host.uiWidgets.segments(list,host.WHITE);
    else {
      list = host.card();
      host.heading(list, host.game.history.isEmpty() ? "Ще немає подій" : "Немає подій у цьому розділі", host.game.history.isEmpty() ? "Події з’являться після початку гри." : "Виберіть інший фільтр.");
    }
    host.body.addView(list);
  }

  private void controllerJournal(){
    final ControllerScoreHistory history=host.mini.scoreHistory;
    final int[] board=host.mini.boardSnapshot==null?null:host.mini.boardSnapshot.clone();
    LinearLayout list=host.card();
    host.heading(list,"Журнал рахунку","Останні 16 змін · з пам’яті лампи");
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
      host.startActivityForResult(i, EXPORT);
    } catch (Exception e) {
      host.toast("Не вдалося відкрити вибір файлу");
    }
  }

  // The journal shares request 71 with older builds. Keep the result handler
  // with its live owner; retired phone-only import results are never opened.
  void exportResult(int result, Intent data) {
    if (result != Activity.RESULT_OK) return;
    if (data == null || data.getData() == null) { host.toast("Файл не вибрано"); return; }
    export(host, data.getData(), host.exportData);
  }

  private static void export(MainActivity screen, Uri uri, String value) {
    if (value == null || value.isEmpty()) { screen.toast("Немає даних для експорту"); return; }
    screen.toast("Зберігаємо журнал…");
    final Context app = screen.getApplicationContext();
    final WeakReference<MainActivity> target = new WeakReference<>(screen);
    final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
    new Thread(() -> {
      boolean saved = false;
      try {
        try (OutputStream output = app.getContentResolver().openOutputStream(uri, "wt")) {
          if (output == null) throw new java.io.IOException();
          output.write(bytes); output.flush();
        }
        saved = true;
      } catch (Exception ignored) {}
      final boolean success = saved;
      new Handler(Looper.getMainLooper()).post(() -> {
        MainActivity host = target.get();
        if (host != null && !host.destroyed && host.ownsSession())
          host.toast(success ? "Журнал збережено" : "Не вдалося зберегти журнал");
      });
    }, "br-game-export").start();
  }
}
