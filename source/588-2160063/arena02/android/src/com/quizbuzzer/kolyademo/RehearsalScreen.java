package com.quizbuzzer.kolyademo;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewTreeObserver;
import android.widget.ScrollView;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;

/** Phone-only Classic practice. File operations cannot replace a live lamp game. */
final class RehearsalScreen {
  static final int IMPORT = 886, EXPORT = 71;
  final MainActivity host;
  boolean busy;
  private long operation;
  private Thread reader;
  private AlertDialog confirmation, loading;
  private Runnable readDeadline;
  private static final class ReadWork { volatile InputStream input; }
  private ReadWork readWork;

  RehearsalScreen(MainActivity host) { this.host = host; }

  void show() {
    if (!available()) return;
    String[] items = host.localMode
        ? new String[]{"Нове тренування", "Імпортувати тренування", "Експортувати тренування"}
        : host.persistence != null && host.persistence.mayResumePractice()
            ? new String[]{"Продовжити тренування", "Нове тренування", "Імпортувати тренування"}
            : new String[]{"Нове тренування", "Імпортувати тренування"};
    new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Тренування")
        .setItems(items, (dialog, which) -> {
          String selected = items[which];
          if (selected.equals("Продовжити тренування")) restore();
          else if (selected.equals("Нове тренування")) confirmNew();
          else if (selected.equals("Імпортувати тренування")) pick();
          else if (host.localMode) host.exportLog();
        }).setNegativeButton("Закрити", null).show();
  }

  private boolean available() {
    if (host.destroyed || !host.ownsSession()) return false;
    if (busy) { host.toast("Зачекайте завершення роботи з файлом"); return false; }
    if (host.mini.connected() || UpdateCoordinator.firmwareBusy(host) || host.mini.ota != null) {
      host.toast("Від’єднайте лампу перед окремим тренуванням"); return false;
    }
    return true;
  }

  private boolean offline() {
    if (host.localMode) return true;
    SessionRepository.Lease lease = host.updateSessionLease();
    if (lease == null || !lease.repository.stopSearch(lease, SessionRepository.SearchStop.PRACTICE)) {
      host.toast("Стан лампи змінився. Спробуйте ще раз");
      return false;
    }
    host.cancelDestination();
    host.resumeAddress = null;
    host.pendingMiniScan = false;
    return true;
  }

  /** No destructive shortcuts: recheck on tap, never create over an existing
   * rehearsal (including a backup), even if the button was drawn earlier. */
  void quickStart() {
    if (!available() || !host.foreground || host.localMode || host.mini.active()) return;
    if (host.persistence == null) return;
    if (host.persistence.mayResumePractice()) restore();
    else beginNew(host.game, true);
  }

  /** Auto-reconnection must not turn practice into an unpair operation.
   * Offer it only on the exact, idle classic board the host is looking at.
   * No stop/pause/game packet is sent to the lamp. */
  private String practiceScope() {
    if (host.destroyed || !host.foreground || !host.ownsSession() || host.page != 0 ||
        host.practicing() || host.controllerLampMode || !host.mini.connected() ||
        host.gameHub.blocked() || host.gameHub.scenario() || host.remote.visible() ||
        host.mini.receivingSettings() || host.mini.ota != null || UpdateCoordinator.busy(host)) return "";
    String peer=SessionRepository.savedController(host);
    if (peer==null || !peer.equals(host.mini.reconnectAddress())) return "";
    int[] board=host.mini.boardSnapshot;
    ControllerSnapshot current=ControllerSnapshot.decode(board);
    if (current==null || current.lampMode() || !current.idleForUpdate() ||
        board[0]!=host.game.phase || board[2]!=host.game.lastToken ||
        board.length>=19 && board[18]!=host.game.round) return "";
    return peer+"/"+host.mini.connectionGeneration+"/"+board[0]+"/"+board[2]+"/"+
        (board.length>=19 ? board[17] : 0)+"/"+host.game.round;
  }

  void offerConnected() {
    if (!host.foreground || !host.ownsSession() || !host.mini.connected() || host.page!=0) return;
    final String displayed=practiceScope();
    final boolean saved=host.persistence!=null && host.persistence.mayResumePractice();
    final ProductDialog.Builder prompt=new ProductDialog.Builder(host,R.style.ProductDialog);
    prompt.setNegativeButton("Залишитися в грі",null);
    if (displayed.isEmpty()) {
      prompt.setTitle("Тренування між питаннями");
      prompt.setMessage("Завершіть поточне питання й дочекайтеся даних лампи. Телефон залишається підключеним.");
    } else {
      prompt.setTitle("Тренування без лампи?");
      prompt.setMessage("Телефон тимчасово від’єднається. Рахунок на лампі не зміниться. Після тренування натисніть «Відновити зв’язок».");
      prompt.setPositiveButton(saved?"Продовжити тренування":"Почати тренування",(dialog,which)->{
        if (!displayed.equals(practiceScope())) {
          host.toast("Стан гри змінився. Телефон не від’єднано");return;
        }
        if (host.mini.pendingChanges() || host.mini.writePending || host.mini.busy) {
          host.toast("Лампа зайнята. Дочекайтеся завершення дії");return;
        }
        if (!host.save(true)) return;
        SessionRepository.Lease lease=host.updateSessionLease();
        if (lease==null || !lease.repository.stopSearch(lease,SessionRepository.SearchStop.TEMPORARY)) {
          host.toast("Не вдалося від’єднатися. Перевірте зв’язок із лампою");return;
        }
        quickStart();
      });
    }
    prompt.show();
  }

  private void beginNew(Game source, boolean example) {
    Game next = source.detachedCopy();
    if (next.seconds < 5 || next.seconds > 300) next.seconds = 30;
    if (next.points < 1 || next.points > 20) next.points = 1;
    next.newGame(); next.externalControl = false;
    // A new host can actually read the first question and practise a verdict.
    // A saved or imported rehearsal always keeps its own question and teams.
    if (example) {
      next.question = "Скільки секунд в одній хвилині?";
      if (!next.anyEligible()) next.active[0] = true;
    }
    if (offline()) commit(next);
  }

  private void confirmNew() {
    if (!available()) return;
    final Game source = host.game;
    String note = "Це окрема гра на телефоні. Відкрийте кнопки, торкніться команди й оцініть відповідь. Гра на лампі не зміниться.";
    if (source.seconds < 5 || source.seconds > 300) note += " На відповідь буде 30 секунд.";
    if (source.points < 1 || source.points > 20) note += " За правильну відповідь — 1 бал.";
    if (host.localMode || host.persistence != null && host.persistence.mayResumePractice())
      note += " Попереднє тренування буде замінено.";
    confirmation = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Нове тренування?")
        .setMessage(note)
        .setNegativeButton("Скасувати", null).setPositiveButton("Почати", (d, w) -> {
          if (!available() || host.game != source) { host.toast("Стан змінився. Відкрийте тренування знову"); return; }
          beginNew(source, false);
        }).show();
  }

  private void restore() {
    if (!available() || !offline()) return;
    final long token = ++operation, now = host.now();
    final GamePersistence.Lease store = host.persistence;
    busy = true; host.toast("Відкриваємо збережене тренування…");
    reading(token,"Відкриваємо збережене тренування…");
    reader = new Thread(() -> {
      Game value = null; String failure = null;
      try { value = store.restore(true, now); }
      catch (Exception error) { failure = "Не вдалося прочитати тренування. Збережені копії залишено"; }
      final Game next = value; final String message = failure;
      host.handler.post(() -> {
        if (!current(token)) return;
        readFinished();
        busy = false;
        if (message != null) { host.toast(message); return; }
        if (next == null) { host.toast("Збереженого тренування немає. Почніть нове або імпортуйте файл"); return; }
        if (!available()) return;
        publish(next);
      });
    }, "br-rehearsal-read");
    reader.start();
  }

  private void pick() {
    if (!available()) return;
    // Merely browsing files, including cancellation, must not touch the kit.
    try {
      host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
          .addCategory(Intent.CATEGORY_OPENABLE).setType("application/json"), IMPORT);
    } catch (RuntimeException error) { host.toast("Не вдалося відкрити вибір файлу"); }
  }

  boolean result(int request, int result, Intent data) {
    if (request != IMPORT && request != EXPORT) return false;
    if (result != Activity.RESULT_OK) return true;
    if (data == null || data.getData() == null) { host.toast("Файл не вибрано"); return true; }
    if (request == EXPORT) { export(host, data.getData(), host.exportData); return true; }
    if (!available()) return true;
    final long token = ++operation, now = host.now();
    final Uri uri = data.getData(); final Context app = host.getApplicationContext();
    busy = true; host.toast("Перевіряємо файл тренування…");
    reading(token,"Перевіряємо файл тренування…");
    final ReadWork source=new ReadWork();readWork=source;
    reader = new Thread(() -> {
      Game value = null; String failure = null;
      try (InputStream input = app.getContentResolver().openInputStream(uri)) {
        source.input=input;
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException();
        value = RehearsalFile.read(input, now);
      }
      catch (Exception error) {
        String why=error.getMessage()==null?"некоректний файл":error.getMessage();
        failure = "Не вдалося імпортувати тренування: " + (why.length()>200?why.substring(0,200)+"…":why);
      }
      finally { source.input=null; }
      final Game next = value; final String message = failure;
      host.handler.post(() -> {
        if (!current(token)) return;
        readFinished();
        busy = false;
        if (message != null) { host.toast(message); return; }
        if (!available()) return;
        confirmation = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Імпортувати тренування?")
            .setMessage("Команд: " + next.teamCount + " · питання " + next.round +
                "\nФайл замінить лише тренування на цьому телефоні. Активні таймери відкриються на паузі; на лампу нічого не надсилається.")
            .setNegativeButton("Скасувати", null).setPositiveButton("Імпортувати", (d, w) -> {
              if (!current(token) || !available()) return;
              if (offline()) commit(next);
            }).show();
      });
    }, "br-rehearsal-import");
    reader.start();
    return true;
  }

  void commit(Game next) {
    if (!available()) return;
    final long token = ++operation, now = host.now();
    final GamePersistence.Lease store = host.persistence;
    busy = true;
    reader = new Thread(() -> {
      boolean saved = store.saveRules(next, true, now);
      host.handler.post(() -> {
        if (!current(token)) return;
        busy = false;
        if (!saved) { host.toast("Не вдалося зберегти тренування. Попередній стан не замінено"); return; }
        if (!available()) return;
        publish(next);
      });
    }, "br-rehearsal-save");
    reader.start();
  }

  private void publish(Game next) {
    if (!host.localMode) host.localBackup = host.game;
    host.game = next; host.game.externalControl = false;
    host.localMode = true; host.remoteMode = false; host.controllerLampMode = false;
    host.resumeAddress = null; host.pendingMiniScan = false; host.draftLoaded = false;
    host.timeoutPlayed = false; host.page = 0; host.lastSaved = host.now();
    host.build();
  }

  /** Move only after the host asks for the next step, never on the timer
   * ticks. At large font sizes the first team otherwise sits below the dock.
   * This is deliberately a one-shot layout adjustment, not a focus trap. */
  void revealStep() {
    if (!host.localMode || host.page != 0 || host.mainScroll == null) return;
    final ScrollView page=host.mainScroll;
    final Game game=host.game;
    final int phase=game.phase, round=game.round;
    page.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
      @Override public boolean onPreDraw() {
        page.getViewTreeObserver().removeOnPreDrawListener(this);
        if (page != host.mainScroll || !host.foreground || !host.localMode || host.game != game ||
            phase != game.phase || round != game.round || !host.ownsSession()) return true;
        int upper=host.body.getPaddingTop(), lower=page.getHeight()-host.body.getPaddingBottom();
        if (phase == Game.OPEN && host.teamGrid != null) {
          // Keep the instruction and at least one available team in view.
          for (int i=0;i<game.teamCount;i++) {
            View tile=host.tiles[i];
            if (tile == null || game.blocked(i) || !tile.isShown()) continue;
            Rect bounds=new Rect();
            tile.getDrawingRect(bounds);
            host.body.offsetDescendantRectToMyCoords(tile,bounds);
            if (bounds.bottom > page.getScrollY()+lower || bounds.top < page.getScrollY()+upper) {
              int y=Math.min(bounds.top-upper,Math.max(host.teamGrid.getTop()-upper,bounds.bottom-lower));
              page.scrollTo(0,Math.max(0,y));
            }
            break;
          }
        } else if (phase==Game.READING || phase==Game.GAME_OVER || phase==Game.DONE) {
          page.scrollTo(0,0);
        } else if (host.hero!=null && host.hero.getTop() < upper+page.getScrollY()) {
          page.scrollTo(0,Math.max(0,host.hero.getTop()-upper));
        }
        return true;
      }
    });
  }

  boolean exit() {
    if (!host.localMode || busy) return false;
    if (!host.save(true)) return false;
    host.game = host.localBackup == null ? new Game() : host.localBackup;
    host.localBackup = null; host.localMode = false; host.remoteMode = false;
    host.game.externalControl = true; host.draftLoaded = false; host.page = 0;
    host.build(); return true;
  }

  private boolean current(long token) { return token == operation && !host.destroyed && host.ownsSession(); }
  private void reading(long token,String message){
    readFinished();
    loading=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Тренування")
        .setMessage(message).setNegativeButton("Скасувати",(d,w)->cancelRead(token,"Читання скасовано. Попередню гру залишено"))
        .setOnCancelListener(d->cancelRead(token,"Читання скасовано. Попередню гру залишено")).show();
    readDeadline=()->cancelRead(token,"Файл не відповів вчасно. Спробуйте вибрати його знову");
    host.handler.postDelayed(readDeadline,20000);
  }
  private void readFinished(){
    if(readDeadline!=null)host.handler.removeCallbacks(readDeadline);
    readDeadline=null;
    if(loading!=null){loading.setOnCancelListener(null);loading.dismiss();loading=null;}
  }
  private void cancelRead(long token,String message){
    if(!current(token))return;
    ++operation;busy=false;readFinished();
    if(reader!=null)reader.interrupt();
    closeInput();host.toast(message);
  }
  private void closeInput(){
    final ReadWork source=readWork;readWork=null;
    final InputStream input=source==null?null:source.input;
    if(input!=null)new Thread(()->{try{input.close();}catch(Exception ignored){}},"br-rehearsal-close").start();
  }
  void destroy() {
    ++operation; busy = false;
    if (reader != null) reader.interrupt();
    readFinished();closeInput();
    if (confirmation != null) confirmation.dismiss();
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
