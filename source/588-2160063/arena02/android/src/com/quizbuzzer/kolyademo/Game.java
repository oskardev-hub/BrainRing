package com.quizbuzzer.kolyademo;

import java.util.ArrayList;

public final class Game {

  public static final int MAX_TEAMS=32;
  public int teamCount=4;
  public Game(){names[0]="Сині";names[1]="Бірюзові";names[2]="Малинові";names[3]="Бурштинові";int[] initial={0xff008cff,0xff00e5ff,0xffff21c9,0xffffb000};System.arraycopy(initial,0,colors,0,4);for(int i=0;i<MAX_TEAMS;i++){if(names[i]==null)names[i]="Команда "+(i+1);if(i>=4)colors[i]=new int[]{0xff008cff,0xff00e5ff,0xffff21c9,0xffffb000,0xff55ff55,0xffa855ff,0xffffffff,0xffff5555}[i%8];active[i]=i<4;pressTimes[i]=-1;}}
  public void resize(int count){
    count=Math.max(1,Math.min(MAX_TEAMS,count));
    // Match the lamp's resizeTeams: labels and colours are slot presets, but
    // removed competitors cannot recover points or penalties by rejoining.
    for(int i=count;i<teamCount;i++){
      scores[i]=attempts[i]=falseStarts[i]=penaltyThrough[i]=0;
      manual[i]=excluded[i]=rejected[i]=false;
    }
    for(int i=teamCount;i<count;i++)active[i]=true;
    for(int i=count;i<MAX_TEAMS;i++){active[i]=held[i]=false;pressTimes[i]=-1;}
    teamCount=count;
    wideScoreMask&=count==MAX_TEAMS?-1:(1<<count)-1;
    for(java.util.Iterator<Integer> it=order.iterator();it.hasNext();)if(it.next()>=count)it.remove();
    if(earlyTeam>=count)earlyTeam=-1;
    if(winner>=count){winner=-1;resolved=false;if(phase==WON||phase==EXPIRED||phase==PAUSED){phase=READING;pausedPhase=READING;}}
  }
  // Apply only for a local confirmed deletion or an authoritative controller roster.
  boolean removeTeam(int index,boolean controllerConfirmed){
    if(teamCount<=1||index<0||index>=teamCount||(!controllerConfirmed&&phase!=READING&&phase!=DONE&&phase!=GAME_OVER))return false;
    final String removed=names[index];int last=teamCount-1;
    for(int i=index;i<last;i++){
      names[i]=names[i+1];colors[i]=colors[i+1];scores[i]=scores[i+1];attempts[i]=attempts[i+1];
      active[i]=active[i+1];held[i]=held[i+1];manual[i]=manual[i+1];rejected[i]=rejected[i+1];excluded[i]=excluded[i+1];
      penaltyThrough[i]=penaltyThrough[i+1];falseStarts[i]=falseStarts[i+1];pressTimes[i]=pressTimes[i+1];
    }
    names[last]="Команда "+(last+1);colors[last]=new int[]{0xff008cff,0xff00e5ff,0xffff21c9,0xffffb000,0xff55ff55,0xffa855ff,0xffffffff,0xffff5555}[last%8];
    scores[last]=attempts[last]=penaltyThrough[last]=falseStarts[last]=0;active[last]=held[last]=manual[last]=rejected[last]=excluded[last]=false;pressTimes[last]=-1;
    teamCount=last;
    int lower=(1<<index)-1;wideScoreMask=(wideScoreMask&lower)|((wideScoreMask>>>1)&~lower);
    if(!controllerConfirmed){
      for(int i=order.size()-1;i>=0;i--){int team=order.get(i);if(team==index)order.remove(i);else if(team>index)order.set(i,team-1);}
      winner=winner==index?-1:winner>index?winner-1:winner;
      earlyTeam=earlyTeam==index?-1:earlyTeam>index?earlyTeam-1:earlyTeam;
    }else{order.clear();earlyTeam=-1;if(winner>=teamCount)winner=-1;}
    boolean any=false;for(int i=0;i<teamCount;i++)any|=active[i];if(!any)active[0]=true;
    backup=null;undoLabel="";log("Видалено команду: "+removed);return true;
  }
  public static final int READING = 0, ARMING = 1, OPEN = 2, WON = 3, DONE = 4, PAUSED = 5, EXPIRED = 6, GAME_OVER = 7;

  public final String[] names = new String[MAX_TEAMS];

  public final int[] colors = new int[MAX_TEAMS];

  public final boolean[] held = new boolean[MAX_TEAMS], manual = new boolean[MAX_TEAMS], rejected = new boolean[MAX_TEAMS], active = new boolean[MAX_TEAMS], excluded = new boolean[MAX_TEAMS];

  public final int[] attempts = new int[MAX_TEAMS];

  public int attemptLimit = 1, wrongMode = 0, timeoutMode = 0, maxQuestions = 0, targetScore = 0;

  public String endReason = "";

  public final int[] penaltyThrough = new int[MAX_TEAMS], scores = new int[MAX_TEAMS], falseStarts = new int[MAX_TEAMS];
  // Session-only evidence: a later legacy clamped frame must not narrow a score.
  int wideScoreMask;
  static int scoreValue(long value){return (int)Math.max(-Integer.MAX_VALUE,Math.min(Integer.MAX_VALUE,value));}

  public final long[] pressTimes = new long[MAX_TEAMS];

  public final ArrayList<Integer> order = new ArrayList<Integer>();

  public final ArrayList<String> history = new ArrayList<String>();

  public int phase = READING, pausedPhase = READING, round = 1, winner = -1, seconds = 30, points = 1, wrongPenalty = 0, falseStartPenalty = 1, brightness = 100;

  public boolean falseStartBlock = false, falseStartPoint = false;

  public boolean penalty = false, sound = true, resolved = false, useQueue = true;

  public boolean externalControl = false;

  public boolean autoAdvance = true;

  public int waitSeconds = 0, outcome = 0, outcomeColor = 0;

  public long outcomeUntil = 0;
  public long resultsAt = 0;

  private boolean ticking = false;

  public String question = "", result = "";

  public long openedAt = 0, wonAt = 0, reactionMs = 0, answerLeft = 30000, lastTick = 0, pausedAt = 0;

  private Game backup;

  private long checkpointAt;

  public String undoLabel = "";

  public int earlyTeam = -1;

  public boolean blocked(int i) {
    return !active[i] || manual[i] || excluded[i] || penaltyThrough[i] >= round || rejected[i];
  }

  public void log(String s) {
    history.add(0, s);
    if (history.size() > 150)
      history.remove(150);
  }

  public boolean allReleased() {
    for (int i = 0; i < teamCount; i++) if (held[i] && !blocked(i))
      return false;
    return true;
  }

  public boolean anyEligible() {
    for (int i = 0; i < teamCount; i++) if (!blocked(i))
      return true;
    return false;
  }

  public void tick(long now) {
    if (externalControl)
      return;
    if (ticking)
      return;
    ticking = true;
    try {
      if (phase == OPEN && waitSeconds > 0 && now - openedAt >= waitSeconds * 1000L)
        finish(now);
      else if (phase == WON) {
        answerLeft = Math.max(0, answerLeft - Math.max(0, now - lastTick));
        lastTick = now;
        if (answerLeft == 0) {
          phase = EXPIRED;
          log("Питання " + round + ": час вийшов");
          if (timeoutMode == 1)
            wrong(now);
          else if (timeoutMode == 2)
            finish(now);
        }
      }
    } finally {
      ticking = false;
    }
  }

  public long remaining(long now) {
    tick(now);
    return phase == WON || phase == EXPIRED || phase == PAUSED && (pausedPhase == WON || pausedPhase == EXPIRED) ? answerLeft : seconds * 1000L;
  }

  public void checkpoint(long now, String label) {
    tick(now);
    backup = new Game();
    backup.copyFrom(this);
    checkpointAt = now;
    undoLabel = label;
  }

  public boolean canUndo() {
    return backup != null;
  }

  public boolean undo(long now) {
    if (backup == null)
      return false;
    Game prev = backup;
    long shift = Math.max(0, now - checkpointAt);
    copyFrom(prev);
    openedAt += shift;
    pausedAt += shift;
    backup = null;
    undoLabel = "";
    lastTick = now;
    if (phase == OPEN && waitSeconds > 0 && now - openedAt >= waitSeconds * 1000L)
      openedAt = now - waitSeconds * 1000L + 1000;
    for (int i = 0; i < teamCount; i++) held[i] = false;
    if (phase == ARMING)
      gate(now);
    log("Останню дію ведучого скасовано");
    return true;
  }

  private void copyFrom(Game s) {
    resize(s.teamCount);
    falseStartBlock = s.falseStartBlock;
    falseStartPoint = s.falseStartPoint;
    falseStartPenalty = s.falseStartPenalty;
    autoAdvance = s.autoAdvance;
    waitSeconds = s.waitSeconds;
    outcome = s.outcome;
    outcomeColor = s.outcomeColor;
    outcomeUntil = s.outcomeUntil;
    attemptLimit = s.attemptLimit;
    wrongMode = s.wrongMode;
    timeoutMode = s.timeoutMode;
    maxQuestions = s.maxQuestions;
    targetScore = s.targetScore;
    endReason = s.endReason;
    earlyTeam = s.earlyTeam;
    phase = s.phase;
    pausedPhase = s.pausedPhase;
    round = s.round;
    winner = s.winner;
    resultsAt = s.resultsAt;
    seconds = s.seconds;
    points = s.points;
    wrongPenalty = s.wrongPenalty;
    brightness = s.brightness;
    penalty = s.penalty;
    sound = s.sound;
    resolved = s.resolved;
    useQueue = s.useQueue;
    question = s.question;
    result = s.result;
    openedAt = s.openedAt;
    wonAt = s.wonAt;
    reactionMs = s.reactionMs;
    answerLeft = s.answerLeft;
    lastTick = s.lastTick;
    pausedAt = s.pausedAt;
    for (int i = 0; i < teamCount; i++) {
      attempts[i] = s.attempts[i];
      names[i] = s.names[i];
      colors[i] = s.colors[i];
      held[i] = s.held[i];
      manual[i] = s.manual[i];
      rejected[i] = s.rejected[i];
      active[i] = s.active[i];
      excluded[i] = s.excluded[i];
      falseStarts[i] = s.falseStarts[i];
      penaltyThrough[i] = s.penaltyThrough[i];
      scores[i] = s.scores[i];
      pressTimes[i] = s.pressTimes[i];
    }
    order.clear();
    order.addAll(s.order);
    history.clear();
    history.addAll(s.history);
  }

  /** A detached candidate for an explicit local transaction. No timer advances. */
  Game detachedCopy() {
    Game value = new Game();
    value.copyFrom(this);
    value.externalControl = externalControl;
    value.wideScoreMask = wideScoreMask;
    value.checkpointAt = checkpointAt;
    value.undoLabel = undoLabel;
    if (backup != null) {
      value.backup = new Game();
      value.backup.copyFrom(backup);
    }
    return value;
  }

  private void clearOrder() {
    order.clear();
    for (int i = 0; i < teamCount; i++) pressTimes[i] = -1;
  }

  private void gate(long now) {
    if (!anyEligible()) {
      phase = DONE;
      result = "Доступних команд не залишилось";
      log("Питання " + round + ": " + result);
      completeQuestion(now, 3, 0);
      return;
    }
    phase = allReleased() ? OPEN : ARMING;
    if (phase == OPEN)
      openedAt = now;
  }

  public void open(long now) {
    if (phase != READING)
      return;
    if (!anyEligible()) {
      log("Немає доступних команд");
      return;
    }
    checkpoint(now, "Дозвіл відповідей");
    outcome = 0;
    outcomeUntil = 0;
    earlyTeam = -1;
    clearOrder();
    gate(now);
    log("Питання " + round + (question.length() > 0 ? " [" + question + "]" : "") + ": " + (phase == OPEN ? "відповіді дозволено" : "очікуємо відпускання кнопок"));
  }

  /** Prepare the same question again. Already applied score changes remain. */
  public boolean retrySameQuestion(long now) {
    if (externalControl || phase != READING) return false;
    checkpoint(now, "Повторення питання");
    winner = earlyTeam = -1;
    resolved = false;
    outcome = 0; outcomeUntil = 0;
    reactionMs = wonAt = openedAt = 0;
    result = "";
    answerLeft = seconds * 1000L; lastTick = now;
    clearOrder();
    for (int i = 0; i < teamCount; i++) {
      attempts[i] = falseStarts[i] = 0;
      rejected[i] = excluded[i] = false;
    }
    // A physically held button still has to be released before opening.
    log("Питання " + round + ": повторна підготовка; рахунок збережено");
    return true;
  }

  private void choose(int i, long now) {
    outcome = 0;
    outcomeUntil = 0;
    winner = i;
    reactionMs = pressTimes[i];
    wonAt = lastTick = now;
    answerLeft = seconds * 1000L;
    phase = WON;
    resolved = false;
    result = "";
    log("Питання " + round + ": відповідають " + names[i] + " (" + reactionMs + " мс)");
  }

  public boolean press(int i, long now) {
    int pressedRound = round;
    tick(now);
    if (i < 0 || i >= teamCount || held[i])
      return false;
    held[i] = true;
    // A timeout may have moved us to Reading for the next question. Keep
    // the release guard, but never charge this contact as a new false start.
    if (round != pressedRound)
      return false;
    if (phase == PAUSED || phase == DONE || phase == GAME_OVER)
      return false;
    if (blocked(i)) {
      log(names[i] + ": натискання заблокованої команди");
      return false;
    }
    if (phase == ARMING) {
      log(names[i] + ": натискання під час очікування відпускання — не зараховано");
      return false;
    }
    if (phase == READING) {
      boolean first = falseStarts[i] == 0;
      if (!first && (falseStartBlock || falseStartPoint))
        return false;
      earlyTeam = i;
      falseStarts[i]++;
      if (first) {
        if (falseStartBlock)
          excluded[i] = true;
        if (falseStartPoint)
          scores[i] = scoreValue((long)scores[i] - falseStartPenalty);
      }
      log(names[i] + ": фальстарт" + (falseStartBlock ? " — пропуск цього питання" : "") + (falseStartPoint ? " — −" + falseStartPenalty + " балів" : ""));
      return false;
    }
    if (phase != OPEN && phase != WON && phase != EXPIRED || pressTimes[i] >= 0)
      return false;
    pressTimes[i] = Math.max(0, now - openedAt);
    order.add(i);
    if (phase == OPEN) {
      choose(i, now);
      return true;
    }
    log(names[i] + ": натиснули після першої команди (" + pressTimes[i] + " мс)");
    return false;
  }

  public void release(int i, long now) {
    if (i < 0 || i >= teamCount)
      return;
    held[i] = false;
    if (phase == ARMING && allReleased())
      gate(now);
  }

  public void releaseAll(long now) {
    for (int i = 0; i < teamCount; i++) release(i, now);
  }

  public void toggleBlock(int i, long now) {
    checkpoint(now, "Блокування команди");
    manual[i] = !manual[i];
    log(names[i] + (manual[i] ? ": заблоковано" : ": розблоковано"));
    reconcile(now);
  }

  public void setActive(int i, boolean on, long now) {
    checkpoint(now, "Участь команди");
    active[i] = on;
    held[i] = false;
    reconcile(now);
  }

  public void correct() {
    correct(lastTick);
  }

  private boolean canJudge(int expected) {
    return winner == expected && winner >= 0 && winner < teamCount
        && (phase == WON || phase == EXPIRED) && !resolved;
  }

  public void correct(long now) {
    int expected = winner;
    tick(now);
    if (!canJudge(expected))
      return;
    checkpoint(now, "Правильна відповідь");
    int oldScore = scores[winner];
    scores[winner] = scoreValue((long)oldScore + points);
    int awarded = scores[winner] - oldScore;
    resolved = true;
    phase = DONE;
    result = awarded == 0 ? "Правильна відповідь · ліміт рахунку" : "Правильна відповідь · +" + awarded + (awarded == 1 ? " бал" : " бали");
    log(names[winner] + ": " + result);
    completeQuestion(now, 1, colors[winner]);
  }

  public void wrong(long now) {
    int expected = winner;
    tick(now);
    if (!canJudge(expected))
      return;
    checkpoint(now, "Неправильна відповідь");
    int target = scoreValue((long)scores[winner] - wrongPenalty);
    int deducted = scores[winner] - target;
    log(names[winner] + ": неправильна відповідь" + (deducted > 0 ? " · −" + deducted + " бал" : wrongPenalty > 0 ? " · ліміт рахунку" : ""));
    scores[winner] = target;
    outcome = 2;
    outcomeColor = 0xffff2d41;
    outcomeUntil = now + 900;
    int previous = winner;
    if (attempts[previous] < 255)
      attempts[previous]++;
    rejected[previous] = attemptLimit > 0 && attempts[previous] >= attemptLimit;
    winner = -1;
    resolved = false;
    order.remove(Integer.valueOf(previous));
    pressTimes[previous] = -1;
    if (wrongMode == 1) {
      phase = DONE;
      result = "Питання завершено після помилки";
      clearOrder();
      completeQuestion(now, 2, 0xffff2d41);
      return;
    }
    if (useQueue) {
      for (Integer i : order) if (i != previous && !blocked(i)) {
        choose(i, now);
        return;
      }
    }
    clearOrder();
    gate(now);
    if (phase == OPEN || phase == ARMING)
      log("Повторний прийом: допущені команди можуть натиснути знову");
  }

  public void close() {
    close(lastTick);
  }

  public void close(long now) {
    int expectedRound=round;
    tick(now);
    if(round!=expectedRound)return;
    if (phase == OPEN || phase == ARMING) {
      checkpoint(now, "Закриття прийому");
      phase = READING;
      clearOrder();
      log("Прийом відповідей закрито");
    }
  }

  public void finish(long now) {
    int expectedRound=round;
    tick(now);
    if(round!=expectedRound)return;
    if (phase == GAME_OVER || phase == DONE)
      return;
    checkpoint(now, "Завершення питання");
    phase = DONE;
    winner = -1;
    resolved = false;
    result = "Завершено без відповіді";
    log("Питання " + round + ": " + result);
    completeQuestion(now, 3, 0xffffc36a);
  }

  public void skip(long now) {
    if (phase == GAME_OVER || phase == DONE) return;
    finish(now);
    if (phase == DONE) advance(now);
  }

  public void next() {
    next(lastTick);
  }

  public void next(long now) {
    int expectedRound=round;
    tick(now);
    if(round!=expectedRound)return;
    if (phase == GAME_OVER)
      return;
    checkpoint(now, "Наступне питання");
    advance(now);
    outcome = 0;
    outcomeUntil = 0;
  }

  private void advance(long now) {
    round++;
    winner = -1;
    phase = READING;
    resolved = false;
    reactionMs = 0;
    wonAt = 0;
    question = result = "";
    clearOrder();
    answerLeft = seconds * 1000L;
    lastTick = now;
    earlyTeam = -1;
    for (int i = 0; i < teamCount; i++) {
      attempts[i] = 0;
      rejected[i] = false;
      excluded[i] = false;
      falseStarts[i] = 0;
    }
    log("Питання " + round + ": читання");
  }

  private void completeQuestion(long now, int kind, int color) {
    outcome = kind;
    outcomeColor = color;
    outcomeUntil = now + 900;
    checkEnd();
    if (autoAdvance && phase == DONE)
      advance(now);
  }

  public int visualScene(long now) {
    if (phase == PAUSED)
      return 5;
    if (phase == READING && earlyTeam >= 0)
      return 8;
    if (now < outcomeUntil) {
      if (outcome == 1)
        return 3;
      if (outcome == 2)
        return 4;
      if (outcome == 3)
        return 9;
    }
    if (phase == EXPIRED)
      return 6;
    if (phase == GAME_OVER)
      return 7;
    if (phase == WON)
      return 2;
    if (phase == OPEN)
      return 1;
    if (phase == DONE)
      return resolved ? 3 : 9;
    if (phase == READING && earlyTeam >= 0)
      return 8;
    return 0;
  }

  public void setColor(int i, int color, long now) {
    if (i < 0 || i >= teamCount)
      return;
    color |= 0xff000000;
    if (colors[i] == color)
      return;
    checkpoint(now, "Колір команди");
    colors[i] = color;
    log(names[i] + ": колір оновлено");
  }

  public void pause(long now) {
    tick(now);
    if (phase != OPEN && phase != ARMING && phase != WON && phase != EXPIRED)
      return;
    pausedPhase = phase;
    pausedAt = now;
    phase = PAUSED;
    log("Гру призупинено");
  }

  public void resume(long now) {
    if (phase != PAUSED)
      return;
    phase = pausedPhase;
    openedAt += Math.max(0, now - pausedAt);
    lastTick = now;
    if (phase == ARMING && allReleased())
      gate(now);
    log("Гру продовжено");
  }

  public void addTime(long now) {
    int answering = winner;
    tick(now);
    if (winner != answering || (phase != WON && phase != EXPIRED))
      return;
    checkpoint(now, "Додатковий час");
    answerLeft = Math.min(600000, answerLeft + 10000);
    lastTick = now;
    phase = WON;
    log(names[winner] + ": додано 10 секунд");
  }

  public void newGame() {
    outcome = 0;
    outcomeUntil = 0;
    endReason = "";
    round = 1; anchorQuestion = 0; anchorToken = lastToken = -1;
    phase = READING;
    winner = -1;
    resolved = false;
    openedAt = wonAt = reactionMs = lastTick = pausedAt = 0;
    answerLeft = seconds * 1000L;
    question = result = "";
    history.clear();
    clearOrder();
    backup = null;
    undoLabel = "";
    earlyTeam = -1;
    pausedPhase=READING;
    resultsAt=0;
    for (int i = 0; i < MAX_TEAMS; i++) {
      pressTimes[i]=-1;
      held[i] = manual[i] = rejected[i] = excluded[i] = false;
      attempts[i] = 0;
      falseStarts[i] = 0;
      penaltyThrough[i] = scores[i] = 0;
    }
  }

  private void checkEnd() {
    if (phase != DONE)
      return;
    if (targetScore > 0)
      for (int i = 0; i < teamCount; i++) if (active[i] && scores[i] >= targetScore) {
        completeGame("Досягнуто " + targetScore + " балів");
        return;
      }
    if (maxQuestions > 0 && round >= maxQuestions)
      completeGame("Зіграно " + maxQuestions + " питань");
  }

  private void completeGame(String why) {
    endReason = why;
    phase = GAME_OVER;
    resultsAt = lastTick;
    releaseAll(lastTick);
    log("Гру завершено: " + why);
  }

  public void endGame(long now) {
    if (phase == GAME_OVER)
      return;
    checkpoint(now, "Завершення гри");
    completeGame("Завершено ведучим");
    resultsAt = now;
  }

  public int leadingTeams() {
    int best = Integer.MIN_VALUE, mask = 0;
    for (int i = 0; i < teamCount; i++) if (active[i]) {
      if (scores[i] > best) { best = scores[i]; mask = 1 << i; }
      else if (scores[i] == best) mask |= 1 << i;
    }
    return mask;
  }

  public int resultColor(long now) {
    int[] ids = new int[MAX_TEAMS]; int count = 0, mask = leadingTeams();
    for (int i = 0; i < teamCount; i++) if ((mask & (1 << i)) != 0) ids[count++] = i;
    if (count == 0) return 0xffffffff;
    if (count == 1) return colors[ids[0]] | 0xff000000;
    long elapsed = Math.max(0, now - resultsAt);
    int step = (int)((elapsed / 2800) % count), local = (int)(elapsed % 2800);
    int x = local < 1200 ? 0 : (local - 1200) * 255 / 1600;
    int amount = x * x * (765 - 2 * x) / 65025;
    int a = colors[ids[step]], b = colors[ids[(step+1)%count]], color = 0xff000000;
    for (int shift = 0; shift < 24; shift += 8)
      color |= ((((a >>> shift) & 255) * (255-amount) + ((b >>> shift) & 255) * amount) / 255) << shift;
    return color;
  }

  public String resultTitle() {
    int mask = leadingTeams();
    if (mask == 0) return "Гру завершено";
    if ((mask & (mask-1)) != 0) return "Нічия";
    for (int i = 0; i < teamCount; i++) if ((mask & (1 << i)) != 0) return "Перемога: " + names[i];
    return "Гру завершено";
  }

  public String standings() {
    ArrayList<Integer> ids = new ArrayList<Integer>();
    for (int i = 0; i < teamCount; i++) if (active[i])
      ids.add(i);
    java.util.Collections.sort(ids, new java.util.Comparator<Integer>() {

      public int compare(Integer a, Integer b) {
        return Integer.compare(scores[b], scores[a]);
      }
    });
    StringBuilder out = new StringBuilder();
    int rank = 0, previous = 10000;
    for (int n = 0; n < ids.size(); n++) {
      int i = ids.get(n);
      if (n == 0 || scores[i] != previous)
        rank = n + 1;
      previous = scores[i];
      if (n > 0)
        out.append("\n");
      out.append(rank).append(". ").append(names[i]).append(" · ").append(scores[i]).append(" балів");
    }
    return out.toString();
  }

  // Transient (not persisted): last full question number reported by the lamp and the token it matched.
  public int anchorQuestion = 0, anchorToken = -1, lastToken = -1;

  public void adoptController(int p, int team, int token, long now) {
    adoptController(p, team, token, -1, now);
  }

  public void timeoutFromController(long now) {
    if (phase == PAUSED && pausedPhase == WON) {
      answerLeft = 0;
      pausedPhase = EXPIRED;
      return;
    }
    if (phase == WON) {
      answerLeft = 0;
      lastTick = now;
      tick(now);
    }
  }

  public void adoptController(int p, int team, int token, int remaining, long now) {
    int previousRound = round, previousPhase=phase, previousWinner=winner;
    lastToken = token;
    int candidate;
    if (anchorQuestion > 0) {
      // The lamp's 8-bit round token can run at an offset from its full question number
      // (e.g. after session recovery). Follow the token relative to the last full number
      // instead of re-deriving the high bits, which made the number flip 38 <-> 4.
      if (anchorToken < 0) anchorToken = token;
      int delta = (token - anchorToken) & 255;
      if (delta > 128) delta -= 256;
      candidate = anchorQuestion + delta;
    } else {
      candidate = (round & ~255) | token;
      if (candidate < round - 128)
        candidate += 256;
      else if (candidate > round + 128 && candidate > 256)
        candidate -= 256;
    }
    round = Math.max(1, candidate);
    if (round != previousRound) {
      earlyTeam = -1;
      java.util.Arrays.fill(falseStarts, 0);
    }
    boolean same = round == previousRound && (phase == WON || phase == PAUSED && pausedPhase == WON) && winner == team - 1;
    if (p == GAME_OVER && phase != GAME_OVER) resultsAt = now;
    phase = Math.max(READING,Math.min(GAME_OVER,p));
    winner = team > 0 && team <= teamCount ? team - 1 : -1;
    resolved = false;
    clearOrder();
    for (int i = 0; i < teamCount; i++) held[i] = false;
    lastTick = openedAt = now;
    if ((phase == WON || phase == EXPIRED) && winner >= 0) {
      if (phase == EXPIRED)
        answerLeft = 0;
      else if (remaining >= 0)
        answerLeft = remaining;
      else if (!same)
        answerLeft = seconds * 1000L;
      pressTimes[winner] = 0;
      order.add(winner);
    } else if (phase == WON || phase == EXPIRED) {
      phase = READING;
      winner = -1;
    }
    if (phase == OPEN && remaining >= 0 && waitSeconds > 0)
      openedAt = now - Math.max(0, waitSeconds * 1000L - remaining);
    // Compare the resolved question, not the raw 8-bit token. After a lamp
    // recovery these can stay offset for the entire game.
    if (round != previousRound || phase != previousPhase || winner != previousWinner) {
      String prefix="Питання "+round+" · ";
      if(phase==WON&&winner>=0)log(prefix+names[winner]+" відповідає"+(previousRound==round&&previousPhase==WON&&previousWinner!=winner?" · перехід черги":""));
      else if(phase==OPEN)log(prefix+"Відповіді відкриті");
      else if(phase==EXPIRED)log(prefix+"Час відповіді вичерпано");
      else if(phase==PAUSED)log(prefix+"Пауза");
      else if(phase==GAME_OVER)log("Гру завершено");
      else if(phase==ARMING)log(prefix+"Очікуємо відпускання кнопок");
      else if(phase==DONE)log(prefix+"Питання завершено");
      else if(phase==READING&&previousRound!=round)log(prefix+"Нове питання");
      else log(prefix+"Кнопки закриті");
    }
  }

  public void resetAnswer(long now) {
    int expectedRound=round;
    tick(now);
    if(round!=expectedRound)return;
    if (phase == GAME_OVER || phase == DONE)
      return;
    checkpoint(now, "Скидання відповіді");
    winner = -1;
    resolved = false;
    phase = READING;
    reactionMs = 0;
    result = "";
    clearOrder();
    answerLeft = seconds * 1000L;
    earlyTeam = -1;
    log("Питання " + round + ": відповідь скинута, кнопки закриті");
  }

  private void reconcile(long now) {
    if ((phase == OPEN || phase == ARMING) && !anyEligible()) {
      phase = READING;
      log("Прийом закрито: немає допущених команд");
    } else if (phase == ARMING && allReleased())
      gate(now);
  }

  public Game undoState() {
    return backup;
  }

  public long undoReference() {
    return checkpointAt;
  }

  public void restoreUndo(Game previous, String label, long now) {
    backup = previous;
    undoLabel = label;
    checkpointAt = now;
  }

  public boolean setExcluded(int i, boolean value, long now) {
    if (i < 0 || i >= teamCount)
      return false;
    int expectedRound = round;
    tick(now);
    if (round != expectedRound)
      return false;
    if (value && i == winner && (phase == WON || phase == EXPIRED || phase == PAUSED && (pausedPhase == WON || pausedPhase == EXPIRED)))
      return false;
    if (excluded[i] == value)
      return true;
    checkpoint(now, "Допуск до питання");
    excluded[i] = value;
    held[i] = false;
    log(names[i] + (value ? ": пропуск цього питання" : ": знову допущена до питання"));
    if (earlyTeam == i)
      earlyTeam = -1;
    reconcile(now);
    return true;
  }

  public void allowEarly(long now) {
    if (earlyTeam < 0)
      return;
    checkpoint(now, "Рішення щодо фальстарту");
    log(names[earlyTeam] + ": раннє натискання без штрафу");
    earlyTeam = -1;
  }

  public void teamCount(int count, long now) {
    if (count < 1 || count > MAX_TEAMS)
      return;
    if(phase!=READING&&phase!=DONE&&phase!=GAME_OVER)return;
    if(count>teamCount){checkpoint(now,"Склад команд");resize(count);log("У грі "+count+" команди");}
    boolean[] chosen = new boolean[MAX_TEAMS];
    for (int i = 0; i < MAX_TEAMS; i++) chosen[i] = i < count;
    selectTeams(chosen, now);
  }

  public boolean selectTeams(boolean[] chosen, long now) {
    if (phase != READING && phase != DONE && phase != GAME_OVER || chosen == null || chosen.length != MAX_TEAMS)
      return false;
    int count = 0;
    boolean changed = false;
    for (int i = 0; i < teamCount; i++) {
      if (chosen[i])
        count++;
      if (chosen[i] != active[i])
        changed = true;
    }
    if (count < 1 || count > MAX_TEAMS)
      return false;
    if (!changed)
      return true;
    checkpoint(now, "Склад команд");
    for (int i = 0; i < teamCount; i++) {
      active[i] = chosen[i];
      held[i] = false;
    }
    log("У грі " + count + " команди");
    reconcile(now);
    return true;
  }

  public void adjustScore(int i, int delta, long now) {
    if (i < 0 || i >= teamCount)
      return;
    // Settle any due timeout before computing the target and checkpoint.
    // Otherwise a correction can overwrite the penalty applied by checkpoint().
    tick(now);
    int target = scoreValue((long)scores[i] + delta);
    if (target == scores[i])
      return;
    checkpoint(now, "Корекція рахунку");
    scores[i] = target;
    log(names[i] + ": рахунок " + target);
  }

  public boolean decide(boolean yes, int expectedWinner, int expectedRound, long now) {
    tick(now);
    if (expectedRound != round || !canJudge(expectedWinner))
      return false;
    if (yes)
      correct(now);
    else
      wrong(now);
    return true;
  }

  public boolean configureTeam(int i, String name, boolean on, boolean skip, boolean lock, long now) {
    if (i < 0 || i >= teamCount)
      return false;
    // An expiry may promote this team or advance to a different question.
    // Validate the roster after that transition, not just before checkpoint().
    int expectedRound = round;
    tick(now);
    if (round != expectedRound)
      return false;
    if (active[i] != on && phase != READING && phase != DONE && phase != GAME_OVER)
      return false;
    boolean answering = i == winner && (phase == WON || phase == EXPIRED || phase == PAUSED && (pausedPhase == WON || pausedPhase == EXPIRED));
    if (skip && !excluded[i] && answering)
      return false;
    if (names[i].equals(name) && active[i] == on && excluded[i] == skip && manual[i] == lock)
      return true;
    checkpoint(now, "Параметри команди");
    names[i] = name;
    active[i] = on;
    excluded[i] = skip;
    manual[i] = lock;
    if (!on || skip || lock)
      held[i] = false;
    log(names[i] + ": параметри оновлено");
    reconcile(now);
    return true;
  }
}
