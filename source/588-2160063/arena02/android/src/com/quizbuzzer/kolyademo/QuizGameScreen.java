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
  private TextView returnHint,returnButton,retryQuestion,changeGame;
  private VerdictBar verdict;
  private FinalScores results;


  void refreshReturnToQuiz() {
    if(returnHint==null||returnButton==null||host.mini==null)return;
    boolean pending=host.mini.quizReturning();String problem=host.mini.quizReturnError();
    host.put(returnHint,pending?"Чекаємо підтвердження від лампи…":(!problem.isEmpty()?problem:"Лампа зараз у режимі світильника."));
    host.put(returnButton,pending?"Повертаємося…":(!problem.isEmpty()?"Повторити":"Повернутися до гри"));
    returnButton.setEnabled(!pending);
  }

  QuizGameScreen(MainActivity host) {
    this.host = host;
  }

  /** One wording for the link state on every tab: what is happening, never protocol details. */
  static String connectionBadge(MainActivity host) {
    if (host.localMode) return "";
    if (host.mini.connected()) return "● Лампа · Bluetooth";
    if (host.mini.active()) {
      String label = DeviceScreen.connectionLabel(host.mini.label(), true);
      return "● " + (label.isEmpty() ? "Підключаємося до лампи…" : label);
    }
    return "● Лампу не підключено";
  }
  LinearLayout secondaryRow;
  /** The question title shrinks on narrow screens and large system fonts so it never truncates. */
  private int titleSize() {
    android.content.res.Configuration c=host.getResources().getConfiguration();
    return c.screenWidthDp<=340||c.fontScale>1.3f?22:c.screenWidthDp<=380||c.fontScale>1.1f?25:28;
  }

  void roundView() {
    returnHint=returnButton=changeGame=null;secondaryRow=null;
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
      TextView change=host.textAction("Змінити гру",v->host.gameHub.backToChooser());
      change.setGravity(Gravity.CENTER);
      change.setContentDescription("Зараз гра лише з кнопками. Змінити гру");
      changeGame=change;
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
    if (header != null && host.compact()) {
      // The full question title needs its own line at large font scales.
      // Keep the mode and question limit together on a second line.
      ((ViewGroup) host.headerBadge.getParent()).removeView(host.headerBadge);
      meta.addView(host.headerBadge, new LinearLayout.LayoutParams(0, -2, 1));
      meta.addView(host.questionLimit, new LinearLayout.LayoutParams(-2, -2));
      host.body.addView(meta);
      host.brandTitle.setSingleLine(false);
      host.brandTitle.setMaxLines(2);
      host.brandTitle.setEllipsize(null);
    } else if (header != null) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
      lp.leftMargin = lp.rightMargin = host.dp(8);
      header.addView(host.questionLimit, header.indexOfChild(host.gameActions), lp);
      if (changeGame != null) {
        ((ViewGroup) host.headerBadge.getParent()).removeView(host.headerBadge);
        meta.addView(host.headerBadge, new LinearLayout.LayoutParams(0, -2, 1));
        meta.addView(changeGame, new LinearLayout.LayoutParams(-2, -2));
        host.body.addView(meta);
      }
    } else {
      meta.addView(host.questionLimit, new LinearLayout.LayoutParams(-2, -2));
      host.body.addView(meta);
    }
    // The question is already in a scroll view. Never cut off its final words.
    host.caption = host.text("", 17, host.INK);
    host.body.addView(host.caption);
    host.gap(host.body, 8);
    host.hero = host.col();
    int inset = host.dp(host.compact() ? 12 : 18);
    host.hero.setPadding(host.dp(14), inset, host.dp(14), inset);
    host.hero.setGravity(Gravity.START);
    host.hero.setBackground(host.shape(UiPalette.IRIS,28,0));
    LinearLayout details=host.hero;
    LinearLayout state=host.row();
    state.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    host.signal = new View(host);
    state.addView(host.signal, new LinearLayout.LayoutParams(host.dp(10), host.dp(10)));
    host.status = host.text("", 13, UiPalette.ON_IRIS);
    host.status.setGravity(Gravity.START);host.bold(host.status);
    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
    sp.leftMargin = host.dp(8);
    state.addView(host.status, sp);
    details.addView(state);
    host.gap(details, 8);
    host.title = host.text("",titleSize(),UiPalette.ON_IRIS);
    host.title.setGravity(Gravity.START);
    host.title.setTypeface(UiType.heavy(host));
    host.title.setLetterSpacing(-.01f);
    host.title.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    if (Build.VERSION.SDK_INT >= 28) host.title.setAccessibilityHeading(true);
    details.addView(host.title);
    host.hint = host.text("", 14, 0xff423b61);
    host.hint.setGravity(Gravity.START);
    host.hint.setPadding(0,host.dp(6),0,0);
    details.addView(host.hint);
    host.timerDial=new FrameLayout(host);
    host.clock=host.text("",56,UiPalette.ON_IRIS);
    host.clock.setTypeface(UiType.heavy(host));
    host.clock.setLetterSpacing(-.04f);
    host.clock.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
    host.meter=host.new Meter();
    host.meter.rail=true;
    host.timerDial.addView(host.meter,new FrameLayout.LayoutParams(-1,host.dp(14),Gravity.BOTTOM));
    FrameLayout.LayoutParams digits=new FrameLayout.LayoutParams(-1,-1);
    digits.bottomMargin=host.dp(16);
    host.timerDial.addView(host.clock,digits);
    host.hero.addView(host.timerDial,new LinearLayout.LayoutParams(-1,host.dp(88)));
    host.body.addView(host.hero);
    host.gap(host.body, 4);
    host.earlyBox = host.card();
    host.earlyBox.setBackground(host.shape(0xff3d2e1b, 22, 0));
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
    retryQuestion=host.button("Повторити питання",host.SOFT,host.ACC,null);
    VerdictBar.protect(host,retryQuestion,this::actionScope,this::confirmRetry);
    retryQuestion.setVisibility(View.GONE);
    verdict = new VerdictBar(host, this::actionScope, () -> host.judge(true), () -> host.judge(false));
    host.decisionRow = verdict;
    host.yes = verdict.yes;
    host.no = verdict.no;
    host.body.addView(host.decisionRow);
    boolean stackedHelpers = host.compact() && host.getResources().getConfiguration().fontScale > 1.3f;
    host.utilityRow = stackedHelpers ? host.col() : host.row();
    host.pause=host.button("Пауза",host.WHITE,host.INK,null);
    VerdictBar.protect(host,host.pause,this::actionScope,()->{
      host.game.pause(host.now());host.save(false);host.render();
    });
    host.undo=host.button("Скасувати",host.WHITE,host.INK,null);
    VerdictBar.protect(host,host.undo,this::actionScope,host::confirmUndo);
    host.finish=host.button("Пропустити питання",host.WHITE,host.MUTED,null);
    VerdictBar.protect(host,host.finish,this::actionScope,host::confirmFinish);
    host.addTime=host.button("+10 с",host.WHITE,host.ACC,null);
    VerdictBar.protect(host,host.addTime,this::actionScope,()->{
      if(host.game.answerLeft>=600000){host.messages.info("Максимум · 10 хвилин");return;}
      int winner=host.game.winner;
      host.game.addTime(host.now());host.timeoutPlayed=false;
      boolean saved=host.save(false);host.render();
      if(saved&&winner==host.game.winner&&host.game.phase==Game.WON)Motion.pulse(host.clock);
    });
    host.undo.setContentDescription("Скасувати останню дію");
    host.addTime.setContentDescription("Додати 10 секунд для відповіді");
    // Timer helpers live inside the timer card: quiet ghost chips right under the dial.
    host.utilityRow.setGravity(Gravity.CENTER);
    for (TextView v : new TextView[] { host.pause, host.undo, host.addTime }) {
      LinearLayout.LayoutParams u = stackedHelpers ? new LinearLayout.LayoutParams(-1, -2)
          : new LinearLayout.LayoutParams(0, -2, 1);
      if (stackedHelpers) u.topMargin = host.dp(4);
      else u.leftMargin = u.rightMargin = host.dp(3);
      host.style(v,v==host.addTime?UiPalette.ON_IRIS:0x25ffffff,0);
      v.setTextColor(v==host.addTime?host.INK:UiPalette.ON_IRIS);
      v.setPadding(host.dp(4),host.dp(10),host.dp(4),host.dp(10));
      v.setTextSize(13);
      v.setMinHeight(host.dp(48));
      host.utilityRow.addView(v, u);
    }
    LinearLayout.LayoutParams ul=new LinearLayout.LayoutParams(-1,-2);ul.topMargin=host.dp(14);if(!stackedHelpers)ul.leftMargin=ul.rightMargin=-host.dp(3);
    host.hero.addView(host.utilityRow,ul);
    host.gap(host.body,4);
    for(TextView v:new TextView[]{retryQuestion,host.finish}){
      LinearLayout.LayoutParams q=new LinearLayout.LayoutParams(0,-2,1);q.topMargin=host.dp(4);
      host.style(v,android.graphics.Color.TRANSPARENT,0);v.setTextColor(v==retryQuestion?host.ACC:host.MUTED);
      v.setTextSize(14);v.setMinHeight(host.dp(48));secondaryRow.addView(v,q);
    }
    LinearLayout.LayoutParams dl=new LinearLayout.LayoutParams(-1,-2);dl.bottomMargin=host.dp(4);
    secondaryRow.setBackground(host.shape(UiPalette.BG,16,0));
    host.root.addView(secondaryRow,dl);

    host.teamGrid=host.col();
    LinearLayout label = host.row();
    host.teamHeading = host.text("Кнопки команд", 16, host.INK);
    host.teamHeading.setTypeface(UiType.display(host));host.teamHeading.setTextSize(15);
    label.addView(host.teamHeading, new LinearLayout.LayoutParams(0, -2, 1));
    if(!host.compact()){
      TextView journal=host.textAction("Історія",v->host.selectPage(3));
      journal.setTextColor(UiPalette.IRIS);
      journal.setTextSize(14);
      label.addView(journal);
    }
    host.teamGrid.addView(label);
    host.teamInstruction = host.text("", 14, host.MUTED);
    host.teamInstruction.setPadding(0, host.dp(4), 0, 0);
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
          LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -1, 1);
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
    results = new FinalScores(host);
    host.body.addView(results);
    // Let the current question, not a second setup row, lead on short phones.
    if(changeGame!=null&&changeGame.getParent()==null)host.body.addView(changeGame);
    // Secondary actions are reachable through the game menu, not duplicate rows.
    host.endMatch = host.button("Завершити гру", host.WHITE, host.MUTED, null);
    host.endMatch.setOnClickListener(new View.OnClickListener() {

      public void onClick(View v) {
        if (host.game.phase == Game.GAME_OVER)
          return;
        ClassicDecision decision = new ClassicDecision();
        new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Завершити гру?").setMessage("Рахунок збережеться. Нові відповіді не прийматимуться.").setNegativeButton("Продовжити", null).setPositiveButton("Підсумки", new DialogInterface.OnClickListener() {

          public void onClick(DialogInterface d, int which) {
            if (!decision.current() || host.game.phase == Game.GAME_OVER) {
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

    host.gameActions.setOnClickListener(UiWidgets.activate(v->openGameActions()));
  }

  private AlertDialog actionsDialog;
  private void openGameActions(){
    if(actionsDialog!=null&&actionsDialog.isShowing())return;
    final ClassicDecision opened=new ClassicDecision();
    final int generation=host.mini.connectionGeneration;
    final Object connection=host.mini.gatt;
    ActionMenu menu=new ActionMenu(host);
    if(canRetry())menu.add(30,"Повторити це питання","Скинути спроби для цього питання",
        ()->opened.run(this::confirmRetry));
    if(host.finish.getVisibility()==View.VISIBLE)
      menu.add(23,"Пропустити питання","Перейти далі без відповіді",()->opened.run(host::confirmFinish));
    if(host.localMode&&host.editable())menu.add(24,"Назва питання","Змінити текст на екрані",()->opened.run(this::editQuestion));
    if(host.game.phase==Game.GAME_OVER)menu.add(2,"Кількість питань","Змінити ліміт гри",()->opened.run(this::questionLimitOptions));
    menu.add(3,"Історія гри","Рахунок і журнал подій",()->host.selectPage(3));
    if(changeGame!=null&&host.compact())menu.add(0,"Змінити гру","Повернутися до вибору режиму",()->{
      if(!host.gameHub.scenario()&&!host.gameHub.blocked()&&host.mini.connected()
          &&generation==host.mini.connectionGeneration&&connection==host.mini.gatt)host.gameHub.backToChooser();
      else host.toast("Підключення змінилося. Відкрийте меню знову");
    });
    if(host.endMatch.getVisibility()==View.VISIBLE)
      menu.danger(25,"Завершити гру","Зберегти рахунок і показати підсумки",()->opened.run(()->host.endMatch.performClick()));
    if(host.game.phase!=Game.GAME_OVER&&host.localMode)
      menu.danger(26,"Нова гра","Очистити рахунок і журнал",()->opened.run(host::confirmNewGame));
    if(host.mini.connected())menu.danger(27,"Від’єднати лампу","Гра залишиться на лампі",()->
        new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Від’єднати лампу?")
          .setMessage("Гра й рахунок залишаться на лампі. Щоб повернутися, натисніть «Відновити зв’язок».")
          .setNegativeButton("Скасувати",null)
          .setPositiveButton("Від’єднати",(dialog,index)->host.deviceScreen.leaveGame(generation,connection)).show());
    actionsDialog=menu.show("Дії гри");
    actionsDialog.setOnDismissListener(d->{if(d==actionsDialog)actionsDialog=null;});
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

  // Consult the actual queue. A failed command and a disconnected session
  // both release their entries without needing a second UI timeout.
  private boolean waitingForCommand;
  private boolean queued(int team){
    if(host.localMode||!host.mini.connected()||host.mini.commands.isEmpty())return false;
    for(byte[] packet:host.mini.commands){
      if(packet.length!=20||packet[0]!=0x55||packet[2]==4)continue;
      // A fresh board may arrive before the write acknowledgement. Do not
      // carry the previous question's pending state into the new one.
      int[] board=host.mini.boardSnapshot;
      if(board!=null&&board.length>=3){
        if((packet[4]&255)!=(board[2]&255)||(packet[5]&255)!=board[0]||(packet[6]&255)!=board[1])continue;
        if(packet[13]==1&&board.length>=19&&(FirmwareFile.word(packet,7)!=board[17]||
            ((packet[11]&255)|((packet[12]&255)<<8))!=board[18]))continue;
      }
      if(team<0?packet[2]!=2:packet[2]==2&&(packet[3]&255)==team)return true;
    }
    return false;
  }
  private final Runnable refreshCommand=this::refreshActions;
  private void refreshActions(){
    if(!host.destroyed&&host.foreground&&host.page==0&&host.dashboardReady&&host.ownsSession())host.render();
  }
  void transportChanged(){
    if(!waitingForCommand||host.destroyed||host.page!=0)return;
    host.handler.removeCallbacks(refreshCommand);
    host.handler.post(refreshCommand);
  }
  boolean sendGameCommand(int kind, int team) {
    if(queued(kind==2?team:-1)){
      host.messages.waiting("Очікуємо відповіді лампи");return false;
    }
    SessionRepository.CommandResult result=host.dispatchGameCommand(kind,team);
    if (result==SessionRepository.CommandResult.NOT_GAME || result==SessionRepository.CommandResult.RETIRED) {
      host.toast("Потрібна підключена лампа у режимі гри");
      return false;
    }
    if (result!=SessionRepository.CommandResult.ACCEPTED) {
      host.messages.warning("Лампа зайнята. Повторіть дію");
      return false;
    }
    if(kind==2&&team>=0&&team<host.game.teamCount)host.messages.waiting("Натискання · "+host.game.names[team]);
    else if(host.page==0&&host.dashboardReady)host.render();
    return true;
  }

  /** Stable across timer ticks. A different question, player, mode or lamp
   * must never inherit a gesture started on the previous screen. */
  String actionScope() {
    if (!host.dashboardReady || host.page != 0) return "";
    Game game = host.game;
    if ((game.phase == Game.WON || game.phase == Game.EXPIRED)
        && (game.winner < 0 || game.winner >= game.teamCount)) return "";
    String step = game.round + "/" + game.phase + "/" + game.winner;
    if (host.gameHub.scenario()) return "scenario/" + host.mini.connectionGeneration;
    if (host.localMode) return host.mini.connected() || game.externalControl ? "" : "local/" + step;
    if (!host.mini.connected() || !host.remoteMode || host.controllerLampMode) return "";
    int[] board = host.mini.boardSnapshot;
    if (board == null || board.length < 17 || board[0] != game.phase || board[15] != 0) return "";
    if ((game.phase == Game.WON || game.phase == Game.EXPIRED) && board[1] != game.winner + 1) return "";
    return host.mini.connectionGeneration + "/" + step + "/" + board[2]
        + (board.length >= 19 ? "/" + board[17] + "/" + board[18] : "");
  }

  private void primaryAction() {
    if (host.gameHub.scenario()) {
      host.remote.show();
      return;
    }
    if (noEligibleTeams()) return;
    host.messages.clear();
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
    if (t - host.lastVerdict < 400){
      host.messages.info("Перевірте команду й натисніть ще раз");return;
    }
    int team=host.shownWinner;
    int previous=team>=0&&team<host.game.teamCount?host.game.scores[team]:0;
    if (!host.game.decide(correct, host.shownWinner, host.shownRound, t)) {
      host.toast("Стан змінився. Перевірте команду на екрані");
      host.render();
      return;
    }
    host.lastVerdict=t;
    if (!correct && host.game.phase == Game.WON)
      host.ack();
    host.timeoutPlayed = false;
    boolean saved=host.save(false);
    host.render();
    if(saved&&team>=0&&team<host.game.teamCount){
      long delta=(long)host.game.scores[team]-previous;
      String result=host.game.names[team]+" · "+(correct?"Правильно":"Неправильно")+" · "+(delta==0?"без зміни балів":(delta>0?"+":"")+delta);
      if(correct)host.messages.done(result);else host.messages.warning(result);
    }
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
      host.messages.info("Гра на паузі");
    else if (host.game.blocked(i))
      host.messages.info(host.game.names[i]+" · команда не допущена до відповіді");
    else if (host.game.phase == Game.ARMING)
      host.messages.info("Відпустіть затиснуті кнопки");
    else if(host.game.winner==i)
      host.messages.info(host.game.names[i]+" вже відповідає");
    else if(host.game.pressTimes[i]>=0&&host.game.useQueue)
      host.messages.info(host.game.names[i]+" · у черзі №"+host.queuePlace(i));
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
    if (host.gameHub.recoveryNotice != host.gameHub.needsNotice()) {
      host.build();
      return;
    }
    if (host.gameHub.recoveryNotice) {
      host.mini.cancelScoreHistoryRequest();
      host.put(host.headerBadge, connectionBadge(host));
      if (host.primary != null) {
        int[] board = host.mini.boardSnapshot;
        host.primary.setEnabled(board != null && board.length >= 19 && board[0] == Game.GAME_OVER);
      }
      return;
    }
    if(host.page==3&&!host.localMode&&host.mini.supportsScoreHistory()){
      ControllerScoreHistory history=host.mini.scoreHistory;
      if(history==null||!history.current(host.mini.boardSnapshot)||!history.durable)host.mini.requestScoreHistory();
    }else if(host.mini!=null)host.mini.cancelScoreHistoryRequest();
    if (host.page == 3 && !host.journalStamp.equals(JournalScreen.stamp(host))) {
      host.build();
      return;
    }
    if (host.connectionProgress != null) {
      host.deviceScreen.renderConnectionStatus(host.mini.label());
    } else if (host.miniStatus != null) {
      String connectionNote = host.mini.label();
      host.put(host.miniStatus, connectionNote);
      boolean problem = connectionNote.startsWith("Не ") || connectionNote.startsWith("Лампа не прийняла") || connectionNote.contains("перервано");
      host.miniStatus.setVisibility(host.localMode || host.mini.connected() && !problem || !host.mini.active() && !problem && connectionNote.equals("Лампу не підключено") ? View.GONE : View.VISIBLE);
    }
    host.settingsScreen.sendSavedRules();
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
    boolean deviceSummary=host.page==2&&host.settingsSection==1&&!host.mini.active()&&!host.mini.connected();
    host.headerBadge.setVisibility(!host.localMode&&!deviceSummary&&host.connectionProgress==null?View.VISIBLE:View.GONE);
    if (host.page != 0) return;
    // A live ownership transition can arrive over BLE while the chooser is
    // visible. Rebuild only if switching surfaces, never for repeated rows.
    if (!host.localMode && host.mini.connected() && !host.controllerLampMode &&
        host.dashboardReady == host.gameHub.showing()) {
      host.build();
      return;
    }
    if (!host.dashboardReady) {
      host.gameHub.refreshNetwork();
      return;
    }
    for (int i=0; i<host.game.teamCount; i++) {
      if (host.game.active[i] != (host.tiles[i] != null)) {
        host.build();
        return;
      }
    }
    TeamRosterState.Owner owner = host.gameHub.owner();
    boolean classic = host.mini.connected() && !host.localMode &&
        (owner==TeamRosterState.Owner.CLASSIC || owner==TeamRosterState.Owner.UNKNOWN && host.game.points>0);
    if (changeGame != null) changeGame.setVisibility(owner.scenario() ? View.GONE : View.VISIBLE);
    host.gameActions.setVisibility(owner.scenario() ? View.GONE : View.VISIBLE);
    if (owner.scenario()) {
      ResponderCue.bind(host, host.hero, 22, -1, 0);
      renderScenario(owner);
      return;
    }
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
    if (host.brandTitle != null) host.put(host.brandTitle,
        p == Game.GAME_OVER ? "Підсумки" : "Питання " + host.game.round);
    host.put(host.questionLimit, host.game.maxQuestions > 0 ? "з " + host.game.maxQuestions : "без ліміту");
    boolean canSetLimit = host.game.phase == Game.READING || host.game.phase == Game.DONE || host.game.phase == Game.GAME_OVER;
    host.questionLimit.setVisibility(p == Game.GAME_OVER || classic && host.compact() &&
        !canSetLimit && host.game.maxQuestions == 0 ? View.GONE : View.VISIBLE);
    host.questionLimit.setEnabled(canSetLimit);
    host.questionLimit.setTextColor(canSetLimit?host.ACC:host.MUTED);
    String note = p == Game.GAME_OVER ? "" : host.game.question;
    if ((!host.localMode||host.game.outcome==3) && host.game.outcomeUntil > host.now() && host.game.phase == Game.READING)
      note = host.game.outcome == 1 ? "Правильна відповідь · бал зараховано" : host.game.outcome == 3 ? "Попереднє питання без відповіді" : "Попереднє питання завершено";
    host.put(host.caption, note);
    host.caption.setVisibility(note.length() > 0 ? View.VISIBLE : View.GONE);
    String state = screen.status;
    boolean reading = classic && p == Game.READING && !showingFalseStart;
    host.put(host.title, reading ? "Читайте вголос" :
        p==Game.EXPIRED&&host.game.winner>=0&&host.game.winner<host.game.teamCount?host.game.names[host.game.winner]:screen.title);
    String hint = host.mini.connected() && p == Game.EXPIRED && screen.answering
        ? "Час вийшов · оцініть відповідь" : screen.hint;
    boolean liveAnswer = classic && screen.answering;
    ResponderCue.bind(host, host.hero, 22, liveAnswer ? w : -1, liveAnswer ? host.game.colors[w] : 0);
    if (liveAnswer) {
      // The previous team's red lamp animation outlives a queue handoff.
      // Keep the name, colour and clock tied to the actual active responder.
      state = p == Game.EXPIRED ? "Час вийшов" : "Відповідає";
      if (host.gameHub.scoreSeen(w)) {
        int score = host.game.scores[w];
        state += " · " + score + " " + GameScreen.points(score);
      }
      hint = nextInLine();
    } else if (host.mini.connected()) {
      if (showingFalseStart) state = "Фальстарт · дочекайтесь дозволу";
      else if (host.lastBoardScene == 3) state = "Правильно · бал зараховано";
      else if (host.lastBoardScene == 4) state = "Попередня відповідь — помилка";
    }
    host.put(host.status, state);
    if (p == Game.READING && !showingFalseStart)
      hint = !host.localMode && host.gameHub.retainedClassicScore()
          ? GameHub.RETAINED_SCORE_HINT : reading ? "Потім відкрийте кнопки." : "Прочитайте питання й відкрийте кнопки.";
    if (p == Game.GAME_OVER)
      hint = host.game.endReason.isEmpty() ? "Гру завершено" : host.game.endReason;
    boolean noEligible=noEligibleTeams();
    if(noEligible)hint=canRetry()?"Немає доступних команд: повторіть це питання або пропустіть його через «Дії гри»."
        :(host.game.falseStartBlock?"Усі команди натиснули кнопку до дозволу й пропускають це питання. Повторіть питання або пропустіть його через «Дії гри»."
        :"Лампа не допускає жодної команди. Перевірте вкладку «Команди» (увімкнені команди й кнопки) або пропустіть питання через «Дії гри».");
    host.put(host.hint, hint);
    host.hint.setVisibility(hint.isEmpty() || showingFalseStart&&!noEligible ? View.GONE : View.VISIBLE);
    if(retryQuestion!=null)retryQuestion.setVisibility(noEligible&&canRetry()?View.VISIBLE:View.GONE);
    int color = p == Game.GAME_OVER ? host.game.resultColor(host.now()) : w >= 0 && w < host.game.teamCount && (screen.answering || p == Game.DONE) ? host.game.colors[w] : p == Game.OPEN ? 0xff80d6af : p == Game.EXPIRED || p == Game.PAUSED ? 0xffffd34f : 0xffb9c4c1;
    if (showingFalseStart)
      color = 0xffff1218;
    else if (!liveAnswer && host.mini.connected() && host.lastBoardScene == 3)
      color = 0xff00ff3e;
    else if (!liveAnswer && host.mini.connected() && host.lastBoardScene == 4)
      color = 0xffff1218;
    Object last = host.signal.getTag();
    if (!(last instanceof Integer) || ((Integer) last) != color) {
      host.signal.setTag(Integer.valueOf(color));
      host.signal.setBackground(host.shape(color, 8, 0x6619162b));
    }
    host.signal.setAlpha(host.game.brightness / 100f);
    boolean waiting = p == Game.OPEN && host.game.waitSeconds > 0;
    boolean answerTimer = screen.timed && host.game.seconds > 0;
    // On short screens the verdict bar already keeps the live clock in sight.
    // Avoid a second large dial pushing pause and extra time off the screen.
    boolean useVerdictClock = answerTimer && host.compact()
        && host.getResources().getConfiguration().screenHeightDp < 740
        && (host.localMode || host.remoteMode) && screen.answering;
    boolean showTimer = waiting || answerTimer && !useVerdictClock;
    host.timerDial.setVisibility(showTimer ? View.VISIBLE : View.GONE);
    host.put(host.clock, waiting
        ? host.time(Math.max(0, host.game.waitSeconds * 1000L - (host.now() - host.game.openedAt)))
        : host.time(host.game.answerLeft));
    // Width is known after the first layout. Fit the widest clock, including
    // at large font scales, without shifting the verdict controls every tick.
    int desired=host.dp(host.compact()?74:host.getResources().getConfiguration().screenHeightDp>=840?94:80);
    if(showTimer){
      int width=host.hero.getWidth()-host.hero.getPaddingLeft()-host.hero.getPaddingRight();
      if(width<=0)width=host.dp(host.getResources().getConfiguration().screenWidthDp-70);
      float fitted=Math.min((desired-host.dp(16))*.70f,
          host.clock.getTextSize()*width/Math.max(1f,host.clock.getPaint().measureText("00:00")));
      if(Math.abs(fitted-host.clock.getTextSize())>.5f)
        host.clock.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,fitted);
    }
    ViewGroup.LayoutParams dial = host.timerDial.getLayoutParams();
    if (dial.height != desired) {
      dial.height = desired;
      host.timerDial.setLayoutParams(dial);
    }
    int tint=w>=0&&w<host.game.teamCount?host.game.colors[w]:host.ACC;
    // Waiting for the first press uses digits alone. The rail indicates answer time.
    float fraction=answerTimer?Math.max(0,Math.min(1,host.game.answerLeft/(host.game.seconds*1000f))):0;
    boolean changedMeter=host.meter.tint!=tint||host.meter.fraction!=fraction;
    host.meter.tint=tint;host.meter.fraction=fraction;
    boolean ticking=answerTimer&&p==Game.WON;changedMeter|=host.meter.running!=ticking;host.meter.running=ticking;
    host.meter.setVisibility(answerTimer?View.VISIBLE:View.GONE);
    if(changedMeter&&answerTimer&&showTimer)host.meter.invalidate();
    boolean over = p == Game.GAME_OVER;
    boolean next = p == Game.DONE;
    boolean allow = p == Game.READING;
    boolean resume = p == Game.PAUSED;
    boolean showPrimary=allow||next||resume||over;boolean primaryWasVisible=host.primary.getVisibility()==View.VISIBLE;
    host.primary.setVisibility(showPrimary?View.VISIBLE:View.GONE);if(phaseChanged&&showPrimary&&!primaryWasVisible)Motion.appear(host.primary);
    boolean waitingForSync = showPrimary && host.mini.connected() && host.remoteMode && actionScope().isEmpty();
    waitingForCommand=queued(-1);
    host.primary.setEnabled(!noEligible&&!waitingForSync&&!waitingForCommand);
    host.put(host.primary, waitingForCommand ? "Очікуємо відповіді лампи…" : waitingForSync ? "Оновлюємо стан гри…" : over ? "Нова гра" :
        allow ? "Відкрити кнопки" : next ? "Наступне питання" : "Продовжити раунд");
    host.primary.setAlpha(host.primary.isEnabled() ? 1f : .6f);
    if (screen.answering && w >= 0 && w < host.game.teamCount) {
      verdict.bind(host.game.names[w], host.game.colors[w], !waitingForCommand&&!actionScope().isEmpty());
      verdict.pending(waitingForCommand);
      verdict.clock(answerTimer ? host.clock.getText().toString() : "");
    }
    boolean verdictWasVisible=host.decisionRow.getVisibility()==View.VISIBLE;
    host.decisionRow.setVisibility(screen.answering?View.VISIBLE:View.GONE);if(phaseChanged&&screen.answering&&!verdictWasVisible)Motion.appear(host.decisionRow);
    host.finish.setEnabled(!waitingForCommand);
    retryQuestion.setEnabled(!waitingForCommand);
    host.pause.setVisibility(p == Game.OPEN || p == Game.ARMING || screen.answering ? View.VISIBLE : View.GONE);
    host.undo.setVisibility(host.game.canUndo() ? View.VISIBLE : View.GONE);
    host.put(host.undo, over ? "Скасувати останню дію" : "Скасувати");
    boolean noAnswer = classic && p == Game.OPEN;
    host.put(host.finish, noAnswer ? "Ніхто не відповів" : "Пропустити питання");
    host.style(host.finish, noAnswer ? host.SOFT : Color.TRANSPARENT, noAnswer ? host.LINE : 0);
    int finishText = noAnswer ? host.INK : host.MUTED;
    if(host.finish.getCurrentTextColor()!=finishText)host.finish.setTextColor(finishText);
    host.finish.setVisibility(p != Game.GAME_OVER && p != Game.DONE && (!host.mini.connected() || host.remoteMode) ? View.VISIBLE : View.GONE);
    host.utilityRow.setVisibility(host.pause.getVisibility() == View.VISIBLE || host.undo.getVisibility() == View.VISIBLE || screen.answering ? View.VISIBLE : View.GONE);
    host.addTime.setVisibility(screen.answering ? View.VISIBLE : View.GONE);
    if (host.mini.connected()) {
      host.utilityRow.setVisibility(View.GONE);
      if (!host.remoteMode) {
        host.primary.setVisibility(View.GONE);
        host.decisionRow.setVisibility(View.GONE);
      }
    }
    if(secondaryRow!=null)
      secondaryRow.setVisibility(host.decisionRow.getVisibility()!=View.VISIBLE&&(retryQuestion.getVisibility()==View.VISIBLE||host.finish.getVisibility()==View.VISIBLE)?View.VISIBLE:View.GONE);
    // Short training screens keep skip in Дії гри. Live manual rounds
    // always have an exit if nobody buzzes in.
    if (secondaryRow != null && host.compact() && p == Game.OPEN && !classic)
      secondaryRow.setVisibility(View.GONE);
    host.earlyBox.setVisibility(showingFalseStart ? View.VISIBLE : View.GONE);
    if (showingFalseStart)
      host.put(host.earlyText, host.game.earlyTeam >= 0 && host.game.earlyTeam < host.game.teamCount
          ? GameScreen.falseStartHint(host.game, host.game.earlyTeam)
          : "Фальстарт · кнопку натиснуто до дозволу");
    host.put(host.teamHeading, liveAnswer ? "Рахунок" : "Команди");
    host.teamHeading.setVisibility(host.compact() && p == Game.OPEN ? View.GONE : View.VISIBLE);
    host.teamGrid.setVisibility(over ? View.GONE : View.VISIBLE);
    boolean guide = p == Game.OPEN;
    host.teamInstruction.setVisibility(guide ? View.VISIBLE : View.GONE);
    if (guide) {
      String instruction = host.localMode
          ? "Торкніться команди, яка відповідає."
          : host.remoteMode && host.led.pin == 48
              ? "Дотик до команди зараховується як натискання кнопки."
              : "Чекайте на натискання кнопки команди.";
      host.put(host.teamInstruction, instruction);
    }
    results.setVisibility(over ? View.VISIBLE : View.GONE);
    if (over) results.bind(host.game, screen.hint);
    host.endMatch.setVisibility(p == Game.GAME_OVER || host.mini.connected() && !host.remoteMode ? View.GONE : View.VISIBLE);
    for (int i = 0; i < host.game.teamCount; i++) if (host.tiles[i] != null)
      host.tiles[i].bind();
    host.queueText.setVisibility(host.waitingTeams() == 0 ? View.GONE : View.VISIBLE);
    host.put(host.queueText, "Черга · " + host.waitingTeams() + "  →");
  }

  private String nextInLine() {
    Game game=host.game;
    if(game.wrongMode==1)return "Помилка завершує питання";
    if(game.useQueue)for(int team:game.order)
      if(team>=0&&team<game.teamCount&&team!=game.winner&&!game.blocked(team))
        return "У черзі: "+game.names[team];
    return "Оцініть відповідь";
  }

  /** Scenario::project uses a classic result frame to freeze the buttons.
   * Keep the score visible and direct the host to the actual controls. */
  private void renderScenario(TeamRosterState.Owner owner) {
    boolean paused = owner == TeamRosterState.Owner.PAUSED || owner == TeamRosterState.Owner.TECHNICAL;
    boolean finished = host.game.phase == Game.GAME_OVER;
    host.put(host.brandTitle, "Гра з питаннями");
    host.put(host.status, finished ? "Підсумки" : paused ? "Прийом відповідей зупинено" : "Грою керує пульт");
    host.put(host.title, finished ? "Гру завершено" :
        owner == TeamRosterState.Owner.TECHNICAL ? "Технічна пауза" : paused ? "Гра на паузі" : "Гра триває");
    host.put(host.hint, finished ? "Закрийте гру на пульті, щоб перейти до режиму «Лише кнопки»." :
        "Відкрийте пульт через Wi‑Fi, щоб продовжити гру або завершити її й перейти до режиму «Лише кнопки».");
    host.hint.setVisibility(View.VISIBLE);
    int color = paused ? 0xffffba2d : host.ACC;
    if (!Integer.valueOf(color).equals(host.signal.getTag())) {
      host.signal.setTag(color);
      host.signal.setBackground(host.shape(color, 8, 0x6619162b));
    }
    host.signal.setAlpha(1f);
    host.questionLimit.setVisibility(View.GONE);
    host.caption.setVisibility(View.GONE);
    host.timerDial.setVisibility(View.GONE);
    host.utilityRow.setVisibility(View.GONE);
    host.earlyBox.setVisibility(View.GONE);
    host.decisionRow.setVisibility(View.GONE);
    secondaryRow.setVisibility(View.GONE);
    host.queueText.setVisibility(View.GONE);
    results.setVisibility(View.GONE);
    host.teamGrid.setVisibility(View.VISIBLE);
    host.teamHeading.setVisibility(View.VISIBLE);
    host.put(host.teamHeading, "Рахунок");
    host.teamInstruction.setVisibility(View.GONE);
    for (int i = 0; i < host.game.teamCount; i++) if (host.tiles[i] != null) host.tiles[i].bind();
    host.put(host.primary, "Відкрити пульт");
    host.primary.setVisibility(View.VISIBLE);
    host.primary.setEnabled(true);
    host.primary.setAlpha(1f);
  }

  String time(long ms) {
    long s = (ms + 999) / 1000;
    return String.format(java.util.Locale.ROOT, "%02d:%02d", s / 60, s % 60);
  }

  int blend(int a, int b, float f) {
    return Color.rgb((int) (Color.red(a) * (1 - f) + Color.red(b) * f), (int) (Color.green(a) * (1 - f) + Color.green(b) * f), (int) (Color.blue(a) * (1 - f) + Color.blue(b) * f));
  }

  // A confirmation targets the board that was shown, not whichever board the
  // transport sees on the later click. Round and phase alone both repeat.
  private final class ClassicDecision {
    private final Game displayed = host.game;
    private final Object connection = host.mini.gatt;
    private final String scope = actionScope();

    boolean current() {
      return !host.destroyed && host.foreground && host.ownsSession()
          && host.game == displayed && host.mini.gatt == connection
          && !host.gameHub.scenario() && !host.gameHub.blocked()
          && !scope.isEmpty() && scope.equals(actionScope());
    }

    void run(Runnable action){
      if(current())action.run();
      else host.toast("Стан гри змінився. Перевірте питання та команду.");
    }

    void restart(boolean useDraft) {
      if (current() && (host.localMode || host.game.phase == Game.GAME_OVER))
        host.resetGame(useDraft);
      else
        host.toast("Стан гри змінився. Перевірте рахунок");
    }
  }

  void confirmNewGame() {
    ClassicDecision decision = new ClassicDecision();
    AlertDialog.Builder dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Почати нову гру?");
    if (host.draftDirty()) {
      dialog.setMessage("Рахунок і журнал очистяться. У вас є змінені правила: застосувати їх до нової гри?")
          .setPositiveButton("Зберегти й почати", (d, w) -> decision.restart(true))
          .setNegativeButton("Старі правила", (d, w) -> decision.restart(false))
          .setNeutralButton("Скасувати", null);
    } else {
      dialog.setMessage("Рахунок і журнал очистяться. Назви команд і правила залишаться.")
          .setNegativeButton("Скасувати", null)
          .setPositiveButton("Нова гра", (d, w) -> decision.restart(false));
    }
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
      host.toast("Не вдалося зберегти нову гру. Поточну гру залишено"); return;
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
    ClassicDecision decision = new ClassicDecision();
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Пропустити питання?")
      .setMessage("Завершити це питання без балів за відповідь? Уже застосовані штрафи залишаться.")
      .setNegativeButton("Залишити", null).setPositiveButton("Пропустити", new DialogInterface.OnClickListener() {
        public void onClick(DialogInterface d, int w) {
          if (!decision.current() || host.game.phase == Game.DONE || host.game.phase == Game.GAME_OVER) {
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
    for (int i : host.game.order) if (i >= 0 && i < host.game.teamCount && i != host.game.winner && !host.game.blocked(i)) {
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
    for (int i : host.game.order) if (i >= 0 && i < host.game.teamCount && i != host.game.winner && !host.game.blocked(i))
      count++;
    return count;
  }

  void showOrder() {
    StringBuilder list = new StringBuilder();
    if (host.game.winner >= 0 && host.game.winner < host.game.teamCount)
      list.append("Зараз відповідає: ").append(host.game.names[host.game.winner]).append("\n\n");
    for (int i : host.game.order) if (i >= 0 && i < host.game.teamCount && i != host.game.winner && !host.game.blocked(i)) {
      list.append(host.queuePlace(i)).append(". ").append(host.game.names[i]);
      if (!host.game.externalControl)
        list.append(" · ").append(host.game.pressTimes[i]).append(" мс");
      list.append("\n");
    }
    list.append("\nПісля помилки: ").append(host.game.useQueue ? "наступна команда в черзі." : "команди натискають знову.");
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Черга відповіді").setMessage(list).setPositiveButton("Закрити", null).show();
  }
}
