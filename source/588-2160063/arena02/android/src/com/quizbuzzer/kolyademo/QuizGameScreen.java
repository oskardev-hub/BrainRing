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
 * Internal QuizGameScreen module. Session/activity state is owned by MainActivity.
 */
final class QuizGameScreen {

  private final MainActivity host;
  final RehearsalScreen rehearsal;
  private TextView returnHint,returnButton,retryQuestion;
  private VerdictBar verdict;

  void refreshReturnToQuiz() {
    if(returnHint==null||returnButton==null||host.mini==null)return;
    boolean pending=host.mini.quizReturning();String problem=host.mini.quizReturnError();
    host.put(returnHint,pending?"Чекаємо підтвердження від лампи…":(!problem.isEmpty()?problem:"Лампа зараз у режимі світильника."));
    host.put(returnButton,pending?"Повертаємося…":(!problem.isEmpty()?"Повторити":"Повернутися до гри"));
    returnButton.setEnabled(!pending);
  }

  QuizGameScreen(MainActivity host) {
    this.host = host;
    rehearsal = new RehearsalScreen(host);
  }

  void trainingOptions() { rehearsal.show(); }

  /** One wording for the link state on every tab: what is happening, never protocol details. */
  static String connectionBadge(MainActivity host) {
    if (host.localMode) return "Тренування · без лампи";
    if (host.mini.connected()) return "● Лампа на зв’язку";
    if (host.mini.active()) {
      String label = DeviceScreen.connectionLabel(host.mini.label(), true);
      return "● " + (label.isEmpty() ? "Підключаємося до лампи…" : label);
    }
    return "● Лампу не підключено · торкніться, щоб знайти";
  }
  boolean result(int request, int result, Intent data) { return rehearsal.result(request, result, data); }
  void destroy() { rehearsal.destroy(); }

  LinearLayout secondaryRow;
  /** The question title shrinks on narrow screens and large system fonts so it never truncates. */
  private int titleSize() {
    android.content.res.Configuration c=host.getResources().getConfiguration();
    return c.screenWidthDp<=340||c.fontScale>1.3f?22:c.screenWidthDp<=380||c.fontScale>1.1f?25:28;
  }

  void roundView() {
    returnHint=returnButton=null;secondaryRow=null;
    if(BuildInfo.TOUR&&GameHub.tourPreview){host.gameHub.render();return;}
    if (!host.mini.connected() && !host.localMode) {
      host.connectionView();
      return;
    }
    if(host.mini.connected()&&host.controllerLampMode){
      host.dashboardReady=false;
      LinearLayout panel=host.card();
      host.heading(panel,"Повернення до гри","");
      returnHint=host.text("",14,host.MUTED);panel.addView(returnHint);host.gap(panel,10);
      returnButton=host.button("Повернутися до гри",host.ACC,host.ON_ACC,v->{
        if(!host.mini.returnToQuiz(host.lamp))host.toast("Зачекайте завершення поточної дії");
        refreshReturnToQuiz();
      });
      panel.addView(returnButton);
      refreshReturnToQuiz();host.body.addView(panel);return;
    }
    if(host.gameHub.showing()){host.gameHub.render();return;}
    host.dashboardReady = true;
    if(!host.localMode && host.mini.connected()){
      TextView change=host.textAction("Лише кнопки · змінити гру",v->host.gameHub.backToChooser());
      change.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);
      change.setContentDescription("Зараз гра лише з кнопками. Змінити гру");
      host.body.addView(change);host.gap(host.body,6);
    }
    TextView localExit=null;
    if (host.localMode) {
      localExit=host.textAction("Завершити тренування", new View.OnClickListener() {

        public void onClick(View v) {
          rehearsal.exit();
        }
      });
    }
    host.miniStatus=host.text(host.mini.label(),12,host.MUTED);
    host.miniStatus.setMaxLines(2);host.miniStatus.setVisibility(View.GONE);host.body.addView(host.miniStatus);
    LinearLayout meta = host.row();
    host.questionTitle = host.text("", 16, host.INK);
    host.bold(host.questionTitle);
    host.questionTitle.setVisibility(View.GONE);
    meta.addView(host.questionTitle,new LinearLayout.LayoutParams(0,-2,1));
    host.questionLimit = host.button("", host.SOFT, host.ACC, new View.OnClickListener() {
      public void onClick(View v) { questionLimitOptions(); }
    });
    host.questionLimit.setMaxLines(1);
    host.questionLimit.setTextSize(13);
    host.questionLimit.setMinHeight(host.dp(48));
    host.questionLimit.setPadding(host.dp(14),0,host.dp(14),0);
    host.questionLimit.setContentDescription("Кількість питань у грі");
    // The limit sits beside the question number in the page header: "Питання 3 · з 10".
    ViewGroup header=host.gameActions!=null&&host.gameActions.getParent() instanceof ViewGroup?(ViewGroup)host.gameActions.getParent():null;
    if(header!=null){
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,host.dp(48));lp.rightMargin=host.dp(8);
      header.addView(host.questionLimit,header.indexOfChild(host.gameActions),lp);
    }else{
      meta.addView(host.questionLimit, new LinearLayout.LayoutParams(-2, -2));
      host.body.addView(meta);
    }
    // The question is already in a scroll view. Never cut off its final words.
    host.caption = host.text("", 17, host.INK);
    host.body.addView(host.caption);
    host.gap(host.body, 8);
    host.hero = host.col();
    host.hero.setPadding(host.dp(16),host.dp(24),host.dp(16),host.dp(24));
    host.hero.setGravity(Gravity.CENTER_HORIZONTAL);
    host.hero.setBackground(host.shape(host.DARK,26,host.LINE));
    LinearLayout state = host.row();state.setGravity(Gravity.CENTER);
    host.signal = new View(host);
    state.addView(host.signal, new LinearLayout.LayoutParams(host.dp(10), host.dp(10)));
    host.status = host.text("", 12, host.MUTED);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
    sp.leftMargin = host.dp(8);
    state.addView(host.status, sp);
    host.hero.addView(state);
    host.gap(host.hero, 10);
    host.title = host.text("",titleSize(),host.TEXT);
    host.title.setGravity(Gravity.CENTER);
    host.title.setTypeface(UiType.display(host));
    host.title.setLetterSpacing(-.01f);
    host.title.setMaxLines(2);
    host.title.setEllipsize(android.text.TextUtils.TruncateAt.END);
    host.hero.addView(host.title);
    host.hint = host.text("", 14, host.MUTED);
    host.hint.setGravity(Gravity.CENTER);host.hero.addView(host.hint);
    host.timerDial=new FrameLayout(host);
    host.clock=host.text("",40,host.TEXT);host.clock.setTypeface(UiType.display(host));host.clock.setGravity(Gravity.CENTER);
    host.meter=host.new Meter();
    host.timerDial.addView(host.meter,new FrameLayout.LayoutParams(-1,-1));
    host.timerDial.addView(host.clock,new FrameLayout.LayoutParams(-1,-1));
    host.hero.addView(host.timerDial,new LinearLayout.LayoutParams(-1,host.dp(84)));
    host.body.addView(host.hero);
    host.gap(host.body, 4);
    host.earlyBox = host.card();
    host.earlyBox.setBackground(host.shape(0xff332819, 18, 0xff735528));
    host.earlyText = host.text("", 14, 0xffffcf83);
    host.bold(host.earlyText);
    host.earlyBox.addView(host.earlyText);

    host.body.addView(host.earlyBox);
    host.primary = host.button("", host.ACC, host.ON_ACC, null);
    VerdictBar.protect(host, host.primary, this::actionScope, this::primaryAction);
    host.primary.setMinHeight(host.dp(60));host.primary.setTextSize(17);
    // MainActivity floats the primary button and the verdict row above the tab bar;
    // the secondary actions (repeat / skip) float right above them.
    host.body.addView(host.primary);
    secondaryRow=host.row();
    retryQuestion=host.button("Повторити питання",host.SOFT,host.ACC,v->confirmRetry());
    retryQuestion.setVisibility(View.GONE);
    verdict = new VerdictBar(host, this::actionScope, () -> host.judge(true), () -> host.judge(false));
    host.decisionRow = verdict;
    host.yes = verdict.yes;
    host.no = verdict.no;
    host.body.addView(host.decisionRow);
    host.utilityRow = host.row();
    host.pause = host.button("Пауза", host.WHITE, host.INK, new View.OnClickListener() {

      public void onClick(View v) {
        host.game.pause(host.now());
        host.save(false);
        host.render();
      }
    });
    host.undo = host.button("Скасувати", host.WHITE, host.INK, new View.OnClickListener() {

      public void onClick(View v) {
        host.confirmUndo();
      }
    });
    host.finish = host.button("Пропустити питання", host.WHITE, host.MUTED, new View.OnClickListener() {

      public void onClick(View v) {
        host.confirmFinish();
      }
    });
    host.addTime = host.button("+10 с", host.WHITE, host.ACC, new View.OnClickListener() {

      public void onClick(View v) {
        host.game.addTime(host.now());
        host.timeoutPlayed = false;
        host.save(false);
        host.render();
      }
    });
    // Timer helpers live inside the timer card: quiet ghost chips right under the dial.
    host.utilityRow.setGravity(Gravity.CENTER);
    for (TextView v : new TextView[] { host.pause, host.undo, host.addTime }) {
      LinearLayout.LayoutParams u=new LinearLayout.LayoutParams(0,-2,1);u.leftMargin=host.dp(4);u.rightMargin=host.dp(4);
      host.style(v,0x14ffffff,0);
      v.setTextColor(v==host.addTime?host.ACC:host.INK);
      v.setPadding(host.dp(4),host.dp(10),host.dp(4),host.dp(10));
      v.setTextSize(13);
      v.setMinHeight(host.dp(44));
      host.utilityRow.addView(v, u);
    }
    LinearLayout.LayoutParams ul=new LinearLayout.LayoutParams(-1,-2);ul.topMargin=host.dp(14);
    host.hero.addView(host.utilityRow,ul);
    host.gap(host.body,12);
    for(TextView v:new TextView[]{retryQuestion,host.finish}){
      LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.topMargin=host.dp(4);
      host.style(v,android.graphics.Color.TRANSPARENT,0);v.setTextColor(v==retryQuestion?host.ACC:host.MUTED);
      v.setTextSize(14);v.setMinHeight(host.dp(44));secondaryRow.addView(v,q);
    }
    LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(-1,-2);dl.bottomMargin=host.dp(4);
    secondaryRow.setBackground(host.shape(0xe60b0c10,16,0));
    host.root.addView(secondaryRow,dl);

    host.teamGrid=host.col();
    LinearLayout label = host.row();
    host.teamHeading = host.text("Кнопки команд", 16, host.INK);
    host.bold(host.teamHeading);
    label.addView(host.teamHeading, new LinearLayout.LayoutParams(0, -2, 1));
    host.teamGrid.addView(label);
    host.teamInstruction = host.text("Дотик — натиснути. Утримання — затиснути кнопку.", 12, host.MUTED);
    host.teamGrid.addView(host.teamInstruction);
    host.gap(host.teamGrid, 8);
    ArrayList<Integer> playing = new ArrayList<Integer>();
    for (int i = 0; i < host.game.teamCount; i++) if (host.game.active[i])
      playing.add(i);
    if (playing.isEmpty())
      host.teamGrid.addView(host.button("Додати команди", host.WHITE, host.ACC, new View.OnClickListener() {

        public void onClick(View v) {
          host.selectPage(1);
        }
      }));
    int columns = host.compact() ? 1 : 2;
    for (int n = 0; n < playing.size(); n += columns) {
      LinearLayout rr = host.row();
      for (int k = 0; k < columns; k++) {
        if (n + k < playing.size()) {
          int i = playing.get(n + k);
          host.tiles[i] = host.new TeamTile(i);
          host.tiles[i].setMinimumHeight(host.dp(host.compact()?64:92));
          LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
          if (k == 0 && columns > 1)
            tp.rightMargin = host.dp(10);
          rr.addView(host.tiles[i], tp);
        } else
          rr.addView(new View(host), new LinearLayout.LayoutParams(0, 1, 1));
      }
      host.teamGrid.addView(rr);
      host.gap(host.teamGrid, 10);
    }
    host.queueText = host.button("", host.WHITE, host.MUTED, new View.OnClickListener() {

      public void onClick(View v) {
        host.showOrder();
      }
    });
    host.queueText.setTextSize(12);
    host.teamGrid.addView(host.queueText);
    host.body.addView(host.teamGrid);
    // Secondary actions are reachable through the game menu, not duplicate rows.
    host.endMatch = host.button("Завершити гру", host.WHITE, host.MUTED, new View.OnClickListener() {

      public void onClick(View v) {
        if (host.game.phase == Game.GAME_OVER)
          return;
        final Game displayed = host.game;
        final Object connection = host.mini.gatt;
        new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Завершити гру?").setMessage("Рахунок збережеться. Нові відповіді не прийматимуться.").setNegativeButton("Продовжити", null).setPositiveButton("Підсумки", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            if (host.game != displayed || host.mini.gatt != connection || displayed.phase == Game.GAME_OVER) {
              host.toast("Стан гри змінився. Перевірте рахунок");
              return;
            }
            if (host.mini.connected()) {
              sendGameCommand(5, 255);
              return;
            }
            if (!host.localMode) return;
            host.game.endGame(host.now());
            host.save(false);
            host.render();
          }
        }).show();
      }
    });

    final TextView exitTraining=localExit;
    host.gameActions.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
      final boolean canFinish=host.endMatch.getVisibility()==View.VISIBLE;
      final ArrayList<String> items=new ArrayList<String>();
      // Order: this question, then the whole game, then the session (training or lamp link).
      if(canRetry())items.add("Повторити це питання");
      if(host.finish.getVisibility()==View.VISIBLE)items.add("Пропустити питання");
      if(host.localMode&&host.editable())items.add("Назва питання");
      items.add("Історія гри");
      if(canFinish)items.add("Завершити гру");
      if(host.game.phase!=Game.GAME_OVER&&host.localMode)items.add("Нова гра");
      if(host.localMode)items.add("Файл тренування");
      if(exitTraining!=null)items.add("Завершити тренування");
      if(host.mini.connected())items.add("Пауза й скасування");
      if(host.mini.connected())items.add("Від’єднати лампу");
      new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Дії гри").setItems(items.toArray(new String[0]),new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){
        String action=items.get(which);
        if(action.equals("Історія гри"))host.selectPage(3);
        else if(action.equals("Повторити це питання"))confirmRetry();
        else if(action.equals("Завершити гру"))host.endMatch.performClick();
        else if(action.equals("Нова гра"))host.confirmNewGame();
        else if(action.equals("Файл тренування"))trainingOptions();
        else if(action.equals("Назва питання"))editQuestion();
        else if(action.equals("Пропустити питання"))host.finish.performClick();
        else if(action.equals("Завершити тренування")&&exitTraining!=null)exitTraining.performClick();
        else if(action.equals("Пауза й скасування"))new ProductDialog.Builder(host,R.style.ProductDialog)
          .setTitle("Дії під час гри")
          .setMessage("Гра на лампі триває незалежно від телефона. Пауза, +10 секунд і скасування всього питання доступні в окремому тренуванні на телефоні. На лампі з підтримкою журналу рахунку можна компенсувати останню підтверджену зміну балів через історію; спроби й таймер при цьому не повертаються.")
          .setNegativeButton("Закрити",null).setPositiveButton("Історія рахунку",(dialog,whichButton)->host.selectPage(3)).show();
        else new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Від’єднати лампу?").setMessage("Гра й рахунок залишаться на лампі.").setNegativeButton("Скасувати",null).setPositiveButton("Від’єднати",new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int w){host.disconnectController();}}).show();
      }}).setNegativeButton("Закрити",null).show();
    }});


  }

  boolean canRetry() {
    if(host.game.phase!=Game.READING)return false;
    if(host.localMode)return !host.mini.connected()&&!host.game.externalControl;
    int[] board=host.mini.boardSnapshot;
    return host.remoteMode&&!host.controllerLampMode&&host.game.points>0&&host.mini.classicRetrySupported()
        &&board!=null&&board.length>=19&&board[0]==Game.READING&&board[15]==0;
  }

  boolean noEligibleTeams() {
    if(host.game.phase!=Game.READING)return false;
    if(host.localMode&&!host.mini.connected())return !host.game.anyEligible();
    TeamRosterState roster=host.rosterState();
    return host.mini.connected()&&roster!=null&&roster.confirmedNoEligible(host.mini.boardSnapshot,host.game.teamCount);
  }

  void confirmRetry() {
    if(!canRetry())return;
    final Game displayed=host.game,previous=displayed.undoState();
    final Object connection=host.mini.gatt;
    final int generation=host.mini.connectionGeneration,question=displayed.round;
    final boolean training=host.localMode;
    final int[] board=host.mini.boardSnapshot==null?null:host.mini.boardSnapshot.clone();
    new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Повторити це питання?")
      .setMessage("Номер і текст питання, рахунок та журнал залишаться. Спроби, фальстарти й черга очистяться. Уже застосовані штрафи не повертаються.")
      .setNegativeButton("Скасувати",null).setPositiveButton("Повторити",(dialog,which)->{
        int[] current=host.mini.boardSnapshot;
        boolean sameBoard=training||board!=null&&current!=null&&current.length>=19&&board[17]==current[17]&&board[18]==current[18];
        if(host.destroyed||!host.ownsSession()||host.game!=displayed||host.localMode!=training||displayed.round!=question
            ||host.mini.gatt!=connection||host.mini.connectionGeneration!=generation||!sameBoard||!canRetry()
            ||training&&displayed.undoState()!=previous){host.toast("Питання змінилося. Перевірте стан гри");return;}
        if(!training){sendGameCommand(1,255);return;}
        Game next=displayed.detachedCopy();
        if(!next.retrySameQuestion(host.now()))return;
        if(host.persistence==null||!host.persistence.save(next,true,host.now(),true)){
          host.toast("Не вдалося зберегти повторення. Стан питання залишено");return;
        }
        host.game=next;host.lastSaved=host.now();host.timeoutPlayed=false;host.render();
      }).show();
  }

  String signalNote(int scene, int effect) {
    return "WLED · "+WledCatalog.NAMES[effect]+" · яскравість і колір події";
  }

  boolean sendGameCommand(int kind, int team) {
    SessionRepository.CommandResult result=host.dispatchGameCommand(kind,team);
    if (result==SessionRepository.CommandResult.NOT_GAME || result==SessionRepository.CommandResult.RETIRED) {
      host.toast("Потрібна підключена лампа у режимі гри");
      return false;
    }
    if (result!=SessionRepository.CommandResult.ACCEPTED) {
      host.toast("Лампа зайнята. Повторіть дію");
      return false;
    }
    return true;
  }

  /** Stable across timer ticks. A different question, player, mode or lamp
   * must never inherit a gesture started on the previous screen. */
  private String actionScope() {
    if (!host.dashboardReady || host.page != 0) return "";
    Game game = host.game;
    String step = game.round + "/" + game.phase + "/" + game.winner;
    if (host.localMode) return host.mini.connected() || game.externalControl ? "" : "local/" + step;
    if (!host.mini.connected() || !host.remoteMode || host.controllerLampMode) return "";
    int[] board = host.mini.boardSnapshot;
    if (board == null || board.length < 17 || board[0] != game.phase || board[15] != 0) return "";
    if ((game.phase == Game.WON || game.phase == Game.EXPIRED) && board[1] != game.winner + 1) return "";
    return host.mini.connectionGeneration + "/" + step + "/" + board[2]
        + (board.length >= 19 ? "/" + board[17] + "/" + board[18] : "");
  }

  private void primaryAction() {
    if (noEligibleTeams()) return;
    if (host.game.phase == Game.GAME_OVER) {
      host.confirmNewGame();
      return;
    }
    if (host.mini.connected()) {
      sendGameCommand(0, 255);
      return;
    }
    if (!host.localMode) return;
    switch (GameScreen.from(host.game).primary) {
      case GameScreen.ALLOW:
        host.game.open(host.now());
        break;
      case GameScreen.RESUME:
        host.game.resume(host.now());
        break;
      case GameScreen.NEXT:
        host.game.next(host.now());
        host.timeoutPlayed = false;
        break;
      default:
        return;
    }
    host.save(false);
    host.render();
  }

  void judge(boolean correct) {
    if (host.mini.connected()) {
      if (host.remoteMode)
        sendGameCommand(correct ? 0 : 1, 255);
      else
        host.toast("кнопка ведучого: коротко — правильно, утримати — неправильно");
      return;
    }
    if (!host.localMode || host.game.externalControl) return;
    long t = host.now();
    if (t - host.lastVerdict < 400)
      return;
    host.lastVerdict = t;
    if (!host.game.decide(correct, host.shownWinner, host.shownRound, t)) {
      host.toast("Стан змінився. Перевірте команду на екрані");
      host.render();
      return;
    }
    if (!correct && host.game.phase == Game.WON)
      host.ack();
    host.timeoutPlayed = false;
    host.save(false);
    host.render();
  }

  void tap(int i) {
    if (host.mini.connected() && host.remoteMode && host.led.pin == 48) {
      sendGameCommand(2, i);
      return;
    }
    if (host.mini.connected()) {
      host.toast("Натисніть фізичну кнопку команди");
      return;
    }
    if (!host.localMode || host.game.externalControl) return;
    boolean accepted = host.game.press(i, host.now());
    if (accepted) {
      host.ack();
      host.timeoutPlayed = false;
    } else
      host.feedback(i);
    host.game.release(i, host.now());
    host.save(false);
    host.render();
  }

  void feedback(int i) {
    if (host.game.phase == Game.PAUSED)
      host.toast("Гра на паузі");
    else if (host.game.blocked(i))
      host.toast("Команда не допущена до відповіді");
    else if (host.game.phase == Game.ARMING)
      host.toast("Відпустіть затиснуті кнопки");
  }

  void ack() {
    if (host.game.sound && host.tone != null)
      host.tone.startTone(ToneGenerator.TONE_PROP_ACK, 140);
    if (host.root != null)
      host.root.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
  }

  void render() {
    if (host.root == null)
      return;
    if(host.page==3&&!host.localMode&&host.mini.supportsScoreHistory()){
      ControllerScoreHistory history=host.mini.scoreHistory;
      if(history==null||!history.current(host.mini.boardSnapshot)||!history.durable)host.mini.requestScoreHistory();
    }else if(host.mini!=null)host.mini.cancelScoreHistoryRequest();
    if (host.page == 3 && !host.journalStamp.equals(JournalScreen.stamp(host))) {
      host.build();
      return;
    }
    if (host.miniStatus != null) {
      if(host.localMode)host.miniStatus.setVisibility(View.GONE);
      String connectionNote = host.mini.label();
      host.put(host.miniStatus, connectionNote);
      boolean problem = connectionNote.startsWith("Не ") || connectionNote.startsWith("Лампа не прийняла") || connectionNote.contains("перервано");
      host.miniStatus.setVisibility(host.localMode || host.mini.connected() && !problem || !host.mini.active() && !problem && connectionNote.equals("Лампу не підключено") ? View.GONE : View.VISIBLE);
    }
    if (host.page == 2) {
      host.draftStatus();
      if (host.editable() != host.rulesEditable) {
        host.build();
        return;
      }
    }
    if (host.page == 1) {
      if(host.teamCountSummary!=null){int count=0;for(int i=0;i<host.game.teamCount;i++)if(host.game.active[i])count++;host.put(host.teamCountSummary,count+" / "+host.game.teamCount+" у грі");}
      for (int i = 0; i < host.game.teamCount; i++) {
        if (host.liveScores[i] != null)
          host.put(host.liveScores[i], String.valueOf(host.game.scores[i]));
        if (host.liveTeamStates[i] != null){
          String teamStatus=!host.mini.connected()&&!host.localMode?"Збережена команда":!host.game.active[i]?"Не бере участі":host.game.excluded[i]?(host.game.falseStartBlock?"Фальстарт · пропуск питання":"Лампа не допускає"):host.game.rejected[i]?"Спроби вичерпано":host.game.winner==i?"Відповідає":"У грі";
          host.put(host.liveTeamStates[i],teamStatus);
          host.liveTeamStates[i].setVisibility(teamStatus.equals("У грі")||teamStatus.equals("Збережена команда")?View.GONE:View.VISIBLE);
        }
      }
    }
    host.put(host.headerBadge, connectionBadge(host));
    host.headerBadge.setTextColor(host.localMode ? host.MUTED : host.mini.connected() ? UiPalette.SUCCESS : host.mini.active() ? host.ACC : host.MUTED);
    host.headerBadge.setVisibility(View.VISIBLE);
    if (host.page != 0 || !host.dashboardReady) return;
    GameScreen screen = GameScreen.from(host.game);
    int p = host.game.phase, w = host.game.winner;
    boolean showingFalseStart = p == Game.READING &&
        (host.game.earlyTeam >= 0 || host.mini.connected() && host.lastBoardScene == 8);
    if (showingFalseStart && host.game.earlyTeam < 0) {
      screen.title = "ФАЛЬСТАРТ";
      screen.status = "Натискання до дозволу";
      screen.hint = "Команда натиснула кнопку до дозволу відповідей.";
    }
    boolean phaseChanged=host.motionPhase>=0&&(p!=host.motionPhase||w!=host.motionWinner||host.game.round!=host.motionRound);
    host.motionPhase=p;host.motionWinner=w;host.motionRound=host.game.round;
    host.shownWinner = w;
    host.shownRound = host.game.round;
    host.put(host.questionTitle, "Питання " + host.game.round);
    if (host.brandTitle != null) host.put(host.brandTitle, "Питання " + host.game.round);
    host.put(host.questionLimit, host.game.maxQuestions > 0 ? "з " + host.game.maxQuestions : "без ліміту");
    boolean canSetLimit = host.game.phase == Game.READING || host.game.phase == Game.DONE || host.game.phase == Game.GAME_OVER;
    host.questionLimit.setEnabled(canSetLimit);
    host.questionLimit.setAlpha(canSetLimit ? 1f : .5f);
    String note = host.game.question;
    if (host.game.outcomeUntil > host.now() && host.game.phase == Game.READING)
      note = host.game.outcome == 1 ? "Правильна відповідь · бал зараховано" : host.game.outcome == 3 ? "Попереднє питання без відповіді" : "Попереднє питання завершено";
    host.put(host.caption, note);
    host.caption.setVisibility(note.length() > 0 ? View.VISIBLE : View.GONE);
    host.put(host.status, screen.status);
    host.put(host.title, p==Game.EXPIRED&&host.game.winner>=0&&host.game.winner<host.game.teamCount?host.game.names[host.game.winner]:screen.title);
    String hint = host.mini.connected() && p == Game.EXPIRED
        ? "Час вийшов · оцініть відповідь" : screen.hint;
    boolean noEligible=noEligibleTeams();
    if(noEligible)hint=canRetry()?"Немає доступних команд: повторіть це питання або пропустіть його через «Дії гри»."
        :(host.game.falseStartBlock?"Усі команди натиснули кнопку до дозволу й пропускають це питання. Повторіть питання або пропустіть його через «Дії гри»."
        :"Лампа не допускає жодної команди. Перевірте вкладку «Команди» (увімкнені команди й кнопки) або пропустіть питання через «Дії гри».");
    host.put(host.hint, hint);
    host.hint.setVisibility(hint.isEmpty() || showingFalseStart&&!noEligible ? View.GONE : View.VISIBLE);
    if(retryQuestion!=null)retryQuestion.setVisibility(noEligible&&canRetry()?View.VISIBLE:View.GONE);
    int color = p == Game.GAME_OVER ? host.game.resultColor(host.now()) : w >= 0 && (screen.answering || p == Game.DONE) ? host.game.colors[w] : p == Game.OPEN ? 0xff80d6af : p == Game.EXPIRED || p == Game.PAUSED ? 0xffffd34f : 0xffb9c4c1;
    if (showingFalseStart)
      color = 0xffff1218;
    else if (host.mini.connected() && host.lastBoardScene == 3)
      color = 0xff00ff3e;
    else if (host.mini.connected() && host.lastBoardScene == 4)
      color = 0xffff1218;
    Object last = host.signal.getTag();
    if (!(last instanceof Integer) || ((Integer) last) != color) {
      host.signal.setTag(Integer.valueOf(color));
      host.signal.setBackground(host.shape(color, 8, 0));
    }
    host.signal.setAlpha(host.game.brightness / 100f);
    int maxLines=p==Game.GAME_OVER?4:3;if(host.title.getMaxLines()!=maxLines)host.title.setMaxLines(maxLines);
    boolean waiting = p == Game.OPEN && host.game.waitSeconds > 0;
    boolean answerTimer = screen.timed && host.game.seconds > 0;
    boolean showTimer = waiting || answerTimer;
    host.timerDial.setVisibility(showTimer ? View.VISIBLE : View.GONE);
    host.put(host.clock, waiting
        ? host.time(Math.max(0, host.game.waitSeconds * 1000L - (host.now() - host.game.openedAt)))
        : host.time(host.game.answerLeft));
    boolean largeText = host.getResources().getConfiguration().fontScale > 1.3f;
    float clockSp=largeText?28:answerTimer?42:36;if(Math.abs(host.clock.getTextSize()-android.util.TypedValue.applyDimension(android.util.TypedValue.COMPLEX_UNIT_SP,clockSp,host.getResources().getDisplayMetrics()))>.1f)host.clock.setTextSize(clockSp);
    int desired = host.dp(answerTimer ? (largeText ? 150 : 168) : 64);
    ViewGroup.LayoutParams dial = host.timerDial.getLayoutParams();
    if (dial.height != desired) {
      dial.height = desired;
      host.timerDial.setLayoutParams(dial);
    }
    int tint=w>=0&&w<host.game.teamCount?host.game.colors[w]:host.ACC;
    float fraction=answerTimer?Math.min(1,host.game.answerLeft/(host.game.seconds*1000f)):0;
    boolean changedMeter=host.meter.tint!=tint||host.meter.fraction!=fraction;
    host.meter.tint=tint;host.meter.fraction=fraction;
    host.meter.setVisibility(answerTimer?View.VISIBLE:View.GONE);if(changedMeter&&answerTimer)host.meter.invalidate();
    boolean over = p == Game.GAME_OVER;
    boolean next = p == Game.DONE;
    boolean allow = p == Game.READING;
    boolean resume = p == Game.PAUSED;
    boolean showPrimary=allow||next||resume||over;boolean primaryWasVisible=host.primary.getVisibility()==View.VISIBLE;
    host.primary.setVisibility(showPrimary?View.VISIBLE:View.GONE);if(phaseChanged&&showPrimary&&!primaryWasVisible)Motion.appear(host.primary);
    host.primary.setEnabled(!noEligible);
    host.put(host.primary, over ? "Нова гра" : allow ? "Відкрити кнопки" : next ? "Наступне питання" : "Продовжити раунд");
    host.primary.setAlpha(allow&&noEligible?.5f:1f);
    if (screen.answering && w >= 0 && w < host.game.teamCount) {
      verdict.bind(host.game.names[w], host.game.colors[w], !actionScope().isEmpty());
      verdict.clock(answerTimer ? host.clock.getText().toString() : "");
    }
    boolean verdictWasVisible=host.decisionRow.getVisibility()==View.VISIBLE;
    host.decisionRow.setVisibility(screen.answering?View.VISIBLE:View.GONE);if(phaseChanged&&screen.answering&&!verdictWasVisible)Motion.appear(host.decisionRow);
    host.pause.setVisibility(p == Game.OPEN || p == Game.ARMING || screen.answering ? View.VISIBLE : View.GONE);
    host.undo.setVisibility(host.game.canUndo() ? View.VISIBLE : View.GONE);
    host.finish.setVisibility(p != Game.GAME_OVER && p != Game.DONE && (!host.mini.connected() || host.remoteMode) ? View.VISIBLE : View.GONE);
    host.utilityRow.setVisibility(host.pause.getVisibility() == View.VISIBLE || host.undo.getVisibility() == View.VISIBLE || screen.answering ? View.VISIBLE : View.GONE);
    host.addTime.setVisibility(screen.answering ? View.VISIBLE : View.GONE);
    if (host.mini.connected()) {
      if (host.lastBoardScene == 3) {
        host.put(host.status, "Правильно · бал зараховано");
      } else if (host.lastBoardScene == 4) {
        host.put(host.status, "Попередня відповідь — помилка");
      }
      if (showingFalseStart)
        host.put(host.status, "Фальстарт · дочекайтесь дозволу");
      host.utilityRow.setVisibility(View.GONE);
      if (!host.remoteMode) {
        host.primary.setVisibility(View.GONE);
        host.decisionRow.setVisibility(View.GONE);
      }
      host.endMatch.setVisibility(host.remoteMode ? View.VISIBLE : View.GONE);
      host.put(host.teamHeading, "Команди · рахунок");
      host.put(host.teamInstruction, !host.remoteMode || host.led.pin == 10 ? "Натискайте фізичні кнопки команд. Ведучий керує кнопкою ведучого." : "Торкніться команди, щоб перевірити її кнопку.");
    }
    if(secondaryRow!=null)
      secondaryRow.setVisibility(host.decisionRow.getVisibility()!=View.VISIBLE&&(retryQuestion.getVisibility()==View.VISIBLE||host.finish.getVisibility()==View.VISIBLE)?View.VISIBLE:View.GONE);
    host.earlyBox.setVisibility(showingFalseStart ? View.VISIBLE : View.GONE);
    if (showingFalseStart)
      host.put(host.earlyText, host.game.earlyTeam >= 0 && host.game.earlyTeam < host.game.teamCount
          ? GameScreen.falseStartHint(host.game, host.game.earlyTeam)
          : "Фальстарт · кнопку натиснуто до дозволу");
    host.put(host.teamHeading,"Команди");
    host.teamGrid.setVisibility(p==Game.GAME_OVER?View.GONE:View.VISIBLE);
    host.teamInstruction.setVisibility(View.GONE);
    host.endMatch.setVisibility(p == Game.GAME_OVER || host.mini.connected() && !host.remoteMode ? View.GONE : View.VISIBLE);
    for (int i = 0; i < host.game.teamCount; i++) if (host.tiles[i] != null)
      host.tiles[i].bind();
    host.queueText.setVisibility(host.waitingTeams() == 0 ? View.GONE : View.VISIBLE);
    host.put(host.queueText, "Черга · " + host.waitingTeams() + "  →");
  }

  String time(long ms) {
    long s = (ms + 999) / 1000;
    return String.format(java.util.Locale.ROOT, "%02d:%02d", s / 60, s % 60);
  }

  int blend(int a, int b, float f) {
    return Color.rgb((int) (Color.red(a) * (1 - f) + Color.red(b) * f), (int) (Color.green(a) * (1 - f) + Color.green(b) * f), (int) (Color.blue(a) * (1 - f) + Color.blue(b) * f));
  }

  void confirmNewGame() {
    final Game displayed = host.game;
    final Object connection = host.mini.gatt;
    final int phase=displayed.phase, round=displayed.round;
    final boolean training=host.localMode;
    AlertDialog.Builder dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Почати нову гру?");
    if (host.draftDirty()) {
      dialog.setMessage("Рахунок і журнал очистяться. У вас є змінені правила: застосувати їх до нової гри?").setPositiveButton("Зберегти й почати", new DialogInterface.OnClickListener() {

        public void onClick(DialogInterface d, int w) {
          if (host.game == displayed && host.mini.gatt == connection && displayed.phase == phase && displayed.round == round
              && ((training && host.localMode && !host.mini.connected()) || (!training && phase==Game.GAME_OVER && host.mini.connected())))
            host.resetGame(true);
          else
            host.toast("Стан гри змінився. Перевірте рахунок");
        }
      }).setNegativeButton("Старі правила", new DialogInterface.OnClickListener() {

        public void onClick(DialogInterface d, int w) {
          if (host.game == displayed && host.mini.gatt == connection && displayed.phase == phase && displayed.round == round
              && ((training && host.localMode && !host.mini.connected()) || (!training && phase==Game.GAME_OVER && host.mini.connected())))
            host.resetGame(false);
          else
            host.toast("Стан гри змінився. Перевірте рахунок");
        }
      }).setNeutralButton("Скасувати", null);
    } else
      dialog.setMessage("Рахунок і журнал очистяться. Назви команд і правила залишаться.").setNegativeButton("Скасувати", null).setPositiveButton("Нова гра", new DialogInterface.OnClickListener() {

        public void onClick(DialogInterface d, int w) {
          if (host.game == displayed && host.mini.gatt == connection && displayed.phase == phase && displayed.round == round
              && ((training && host.localMode && !host.mini.connected()) || (!training && phase==Game.GAME_OVER && host.mini.connected())))
            host.resetGame(false);
          else
            host.toast("Стан гри змінився. Перевірте рахунок");
        }
      });
    dialog.show();
  }

  void resetGame(boolean useDraft) {
    if (host.mini.connected()) {
      if(host.mini.pendingChanges()||host.mini.busy||host.mini.writePending||host.mini.receivingSettings()||host.mini.ota!=null){
        host.toast("Дочекайтеся підтвердження правил перед новою грою");return;
      }
      if (!host.remoteMode) {
        host.toast("На підсумках коротко натисніть кнопку ведучого — нова гра");
        return;
      }
      if (useDraft && !host.applyRules())
        return;
      if (sendGameCommand(3, 255))
        host.toast("Запит на нову гру надіслано");
      return;
    }
    if (!host.localMode) return;
    if (useDraft && !host.validRules()) {
      host.toast("Перевірте межі значень у правилах");
      return;
    }
    final Game next=host.game.detachedCopy();
    next.newGame();
    if (useDraft) {
      next.falseStartBlock = host.dFalseBlock;
      next.falseStartPoint = host.dFalsePoint;
      next.falseStartPenalty = host.dFalsePenalty;
      next.autoAdvance = host.dAuto;
      next.waitSeconds = host.dWait;
      next.attemptLimit = host.dAttempts;
      next.wrongMode = host.dWrongMode;
      next.timeoutMode = host.dTimeout;
      next.maxQuestions = host.dQuestions;
      next.targetScore = host.dTarget;
      next.seconds = host.dSeconds;
      next.points = host.dPoints;
      next.wrongPenalty = host.dWrong;
      next.useQueue = host.dQueue;
      next.brightness = 100;
      next.sound = host.dSound;
    }
    next.penalty = false;
    next.answerLeft = next.seconds * 1000L;
    if (host.persistence == null || !host.persistence.saveRules(next, true, host.now())) {
      host.toast("Не вдалося зберегти нове тренування. Поточну гру залишено"); return;
    }
    host.game = next;
    host.timeoutPlayed = false;
    host.draftLoaded = false;
    host.lastSaved = host.now();
    host.page = 0;
    host.build();
  }

  void questionLimitOptions() {
    if (host.game.phase != Game.READING && host.game.phase != Game.DONE && host.game.phase != Game.GAME_OVER) {
      host.toast("Кількість питань можна змінити між питаннями або після гри");
      return;
    }
    final Game displayed=host.game;
    final Object connection=host.mini.gatt;
    final boolean training=host.localMode;
    LinearLayout box = host.col();
    box.setPadding(host.dp(20), host.dp(12), host.dp(20), host.dp(12));
    box.addView(host.text("Скільки питань зіграти?", 14, host.INK));
    final EditText input = new EditText(host);
    input.setSingleLine();
    input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
    input.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(4)});
    input.setText(String.valueOf(host.game.maxQuestions));
    input.selectAll();
    box.addView(input);
    box.addView(host.text("0 — без обмежень. Від 1 до 500 — кількість питань до підсумків.", 12, host.MUTED));
    final AlertDialog dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Кількість питань")
      .setView(box).setNegativeButton("Скасувати", null).setPositiveButton("Зберегти", null).create();
    ProductDialog.onShow(dialog, new DialogInterface.OnShowListener() {
      public void onShow(DialogInterface shown) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
          public void onClick(View v) {
            if(host.destroyed||!host.ownsSession()||host.game!=displayed||host.mini.gatt!=connection||host.localMode!=training){
              host.toast("Лампа або гра змінилися. Відкрийте налаштування знову");return;
            }
            int value;
            try { value = Integer.parseInt(input.getText().toString().trim()); }
            catch (Exception e) { input.setError("Введіть число від 0 до 500"); return; }
            if (value < 0 || value > 500) { input.setError("Від 0 до 500"); return; }
            if (host.game.phase != Game.READING && host.game.phase != Game.DONE && host.game.phase != Game.GAME_OVER) {
              host.toast("Питання вже почалося. Змініть кількість після його завершення"); return;
            }
            if (!host.requireEsp()) return;
            if(!host.localMode){
              Game candidate=host.game.detachedCopy();candidate.maxQuestions=value;
              if(!ControllerRulesDraft.submit(host,candidate))return;
              host.dQuestions=value;host.draftLoaded=true;dialog.dismiss();host.render();return;
            }
            int prior = host.game.maxQuestions, priorDraft = host.dQuestions;
            host.game.maxQuestions = value;
            host.dQuestions = value;
            if (!host.save(true)) { host.game.maxQuestions = prior; host.dQuestions = priorDraft; return; }
            dialog.dismiss();
            host.render();
          }
        });
      }
    });
    dialog.show();
  }

  void editQuestion() {
    if (!host.localMode || host.mini.connected() || !host.editable()) return;
    final Game source = host.game;
    final int question = source.round;
    final EditText input = new EditText(host);
    input.setText(host.game.question);
    input.setHint("Назва або текст питання");
    input.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(200) });
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Питання " + host.game.round).setView(input).setNegativeButton("Скасувати", null).setPositiveButton("Зберегти", new DialogInterface.OnClickListener() {

      public void onClick(DialogInterface d, int w) {
        if (!host.localMode || host.mini.connected() || host.game != source || source.round != question || !host.editable()) {
          host.toast("Питання змінилося. Відкрийте назву знову"); return;
        }
        String q = input.getText().toString().trim();
        if (!q.equals(host.game.question)) {
          Game next = source.detachedCopy();
          next.checkpoint(host.now(), "Назва питання"); next.question = q;
          if (host.persistence == null || !host.persistence.save(next, true, host.now(), true)) {
            host.toast("Не вдалося зберегти назву питання"); return;
          }
          host.game = next; host.lastSaved = host.now();
        }
        host.render();
      }
    }).show();
  }

  void confirmUndo() {
    final Game displayed = host.game;
    final Game previous = displayed.undoState();
    if (!host.localMode || host.mini.connected() || previous == null) return;
    final String label = displayed.undoLabel;
    new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Скасувати останню дію?")
        .setMessage(label)
        .setNegativeButton("Залишити", null)
        .setPositiveButton("Скасувати дію", (dialog, which) -> {
          if (host.destroyed || !host.ownsSession() || !host.localMode || host.mini.connected()
              || host.game != displayed || displayed.undoState() != previous) {
            host.toast("Стан гри змінився. Перевірте останню дію.");
            return;
          }
          Game next = displayed.detachedCopy();
          long now = host.now();
          if (!next.undo(now) || host.persistence == null || !host.persistence.save(next, true, now, true)) {
            host.toast("Не вдалося зберегти зміни. Дію залишено.");
            return;
          }
          host.game = next;
          host.lastSaved = now;
          host.timeoutPlayed = false;
          host.build();
          host.toast("Скасовано · " + label);
        }).show();
  }
  void confirmFinish() {
    final Game displayed = host.game;
    final Object connection = host.mini.gatt;
    final int question = host.game.round;
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Пропустити питання?")
      .setMessage("Перейти до наступного питання без балів за відповідь? Уже застосовані штрафи залишаться.")
      .setNegativeButton("Залишити", null).setPositiveButton("Пропустити", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) {
          if (host.game != displayed || host.mini.gatt != connection || host.game.round != question
              || host.game.phase == Game.DONE || host.game.phase == Game.GAME_OVER) {
            host.toast("Питання вже змінилося");
            return;
          }
          if (host.mini.connected()) {
            sendGameCommand(6, 255);
            return;
          }
          if (!host.localMode) return;
          host.game.skip(host.now());
          host.timeoutPlayed = false;
          host.save(false);
          host.render();
        }
      }).show();
  }

  int queuePlace(int team) {
    int place = 0;
    for (int i : host.game.order) if (i != host.game.winner && !host.game.blocked(i)) {
      place++;
      if (i == team)
        return place;
    }
    return 0;
  }

  int waitingTeams() {
    if (host.game.phase != Game.WON && host.game.phase != Game.EXPIRED && host.game.phase != Game.PAUSED)
      return 0;
    int count = 0;
    for (int i : host.game.order) if (i != host.game.winner && !host.game.blocked(i))
      count++;
    return count;
  }

  void showOrder() {
    StringBuilder list = new StringBuilder();
    if (host.game.winner >= 0)
      list.append("Зараз відповідає: ").append(host.game.names[host.game.winner]).append("\n\n");
    for (int i : host.game.order) if (i != host.game.winner && !host.game.blocked(i)) {
      list.append(host.queuePlace(i)).append(". ").append(host.game.names[i]);
      if (!host.game.externalControl)
        list.append(" · ").append(host.game.pressTimes[i]).append(" мс");
      list.append("\n");
    }
    list.append("\nПісля помилки: ").append(host.game.useQueue ? "наступна команда в черзі." : "команди натискають знову.");
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Черга відповіді").setMessage(list).setPositiveButton("Закрити", null).show();
  }
}
