package com.quizbuzzer.kolyademo;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.*;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.ArrayList;

/**
 * Internal TeamScreen module. Session/activity state is owned by MainActivity.
 */
final class TeamScreen {

  private final MainActivity host;
  // Keep the same focusable Views when another host changes a team. The
  // accessibility label and swatch must follow the same evidence as its score.
  private static final class Row {
    final View panel; final TextView swatch, score;
    String name; int points, color; boolean active;
    Row(View panel, TextView swatch, TextView score) { this.panel=panel; this.swatch=swatch; this.score=score; }
  }
  private final Row[] visibleRows=new Row[Game.MAX_TEAMS];
  private TextView emptySearch;
  private String query="";
  private static String normal(String name){return name.trim().toLowerCase(java.util.Locale.ROOT);}
  void detachRows(){java.util.Arrays.fill(visibleRows,null);dots=new View[0];emptySearch=null;query="";}
  private void filterTeams(){
    if(emptySearch==null)return;
    int matches=0;
    for(Row row:visibleRows){
      if(row==null)continue;
      boolean show=query.isEmpty()||normal(row.name).contains(query);
      if(show)matches++;
      row.panel.setVisibility(show?View.VISIBLE:View.GONE);
    }
    emptySearch.setVisibility(matches>0?View.GONE:View.VISIBLE);
  }

  private void searchField(){
    EditText search=new EditText(host);
    search.setHint("Знайти команду");search.setHintTextColor(host.MUTED);
    search.setTextSize(16);search.setTextColor(host.INK);
    search.setSingleLine();search.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    search.setPadding(host.dp(20),host.dp(8),host.dp(16),host.dp(8));
    search.setBackground(host.shape(UiPalette.SOFT,28,0));search.setMinHeight(host.dp(56));
    emptySearch=host.text("Команд із такою назвою немає",14,host.MUTED);
    emptySearch.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    emptySearch.setVisibility(View.GONE);
    search.addTextChangedListener(new android.text.TextWatcher(){
      public void beforeTextChanged(CharSequence s,int a,int b,int c){}
      public void onTextChanged(CharSequence s,int a,int b,int c){}
      public void afterTextChanged(android.text.Editable text){
        query=normal(text.toString());filterTeams();
      }
    });
    host.body.addView(search);host.gap(host.body,8);host.body.addView(emptySearch);
  }
  private View[] dots=new View[0];
  private void bindDot(int i){
    if(i>=dots.length)return;
    int color=host.game.colors[i];boolean plays=host.game.active[i];long key=((long)color<<1)|(plays?1:0);
    if(Long.valueOf(key).equals(dots[i].getTag()))return;
    dots[i].setTag(key);
    dots[i].setBackground(host.shape(plays?color:0,10,plays?0:color));
  }
  private void bindRow(int i){
    bindDot(i);
    Row row=visibleRows[i];if(row==null)return;
    Game game=host.game;String name=game.names[i];boolean renamed=!name.equals(row.name);
    if(renamed||game.scores[i]!=row.points||game.active[i]!=row.active){
      row.points=game.scores[i];row.active=game.active[i];
      row.panel.setContentDescription("Команда "+name+", рахунок "+row.points+(row.active?"":", не бере участі"));
    }
    if(renamed){row.name=name;if(!query.isEmpty())filterTeams();row.swatch.setContentDescription("Колір команди "+name);
      if(host.localMode)row.score.setContentDescription("Змінити рахунок "+name);}
    if(row.color!=game.colors[i]){row.color=game.colors[i];row.swatch.setTextColor(row.color);
      int backing=swatchBackground(row.color);
      row.swatch.setBackground(host.shape(backing,24,row.color));}
  }
  private static double linear(int channel){
    double s=channel/255.0;
    return s<=.04045 ? s/12.92 : Math.pow((s+.055)/1.055,2.4);
  }

  // The number uses the actual LED colour. Choose the higher-contrast backing,
  // including when a custom colour is almost black or almost white.
  static int swatchBackground(int rgb){
    double y=.2126*linear(Color.red(rgb))+.7152*linear(Color.green(rgb))+.0722*linear(Color.blue(rgb));
    return y<.179 ? 0xffffffff : y<.22 ? 0xff000000 : UiPalette.DARK;
  }

  void refreshRows(){for(int i=0;i<host.game.teamCount;i++)bindRow(i);}
  private LinearLayout trash;
  private DraggedTeam dragging;
  private AlertDialog editDialog;
  private EditConfirmation editConfirmation;
  private int editGeneration;
  private long editDeadline;
  private interface EditConfirmation { boolean matches(); }

  private static final class TeamSelection {
    final Game game;
    final int index, count;
    final String name;
    final boolean connected;
    final android.bluetooth.BluetoothGatt connection;
    final int generation;

    TeamSelection(MainActivity host, int index) {
      game = host.game;
      this.index = index;
      count = game.teamCount;
      name = game.names[index];
      connected = host.mini.connected();
      connection = host.mini.gatt;
      generation = host.mini.connectionGeneration;
    }

    boolean current(MainActivity host) {
      return host.game == game && game.teamCount == count && name.equals(game.names[index])
          && connected == host.mini.connected() && connection == host.mini.gatt && generation == host.mini.connectionGeneration;
    }
  }

  private static final class DraggedTeam {
    final TeamSelection team;
    final View row;

    DraggedTeam(TeamSelection team, View row) {
      this.team = team;
      this.row = row;
    }
  }

  TeamScreen(MainActivity host) {
    this.host = host;
  }

  void attachDropTarget(LinearLayout header) {
    trash = host.row();
    trash.setGravity(Gravity.CENTER);
    trash.setContentDescription("Видалити команду");
    trash.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    ProductIcon icon = new ProductIcon(host, ProductIcon.TRASH, 0xffffb4ab);
    trash.addView(icon, new LinearLayout.LayoutParams(host.dp(24), host.dp(24)));
    highlightTrash(false);

    LinearLayout.LayoutParams placement = new LinearLayout.LayoutParams(host.dp(48), host.dp(48));
    placement.gravity = Gravity.CENTER_VERTICAL;
    placement.setMarginStart(host.dp(12));
    trash.setVisibility(View.INVISIBLE);
    header.addView(trash, Math.min(1, header.getChildCount()), placement);
    trash.setOnDragListener(new View.OnDragListener() {
      public boolean onDrag(View view, DragEvent event) {
        return onTrashDrag(event);
      }
    });
  }

  private void highlightTrash(boolean active) {
    trash.setBackground(host.shape(active ? 0xff601d24 : 0xff322126, 16, 0xffffb4ab));
  }

  private boolean onTrashDrag(DragEvent event) {
    if (dragging == null)
      return false;
    if (event.getAction() == DragEvent.ACTION_DRAG_ENDED) {
      finishDrag();
      return true;
    }
    if (event.getLocalState() != dragging)
      return false;
    switch (event.getAction()) {
      case DragEvent.ACTION_DRAG_ENTERED:
        highlightTrash(true);
        break;
      case DragEvent.ACTION_DRAG_EXITED:
        highlightTrash(false);
        break;
      case DragEvent.ACTION_DROP:
        TeamSelection team = dragging.team;
        finishDrag();
        confirmRemove(team);
        break;
    }
    return true;
  }

  private boolean beginDrag(View source, View row, int index) {
    if (dragging != null || host.page != 1 || !row.isAttachedToWindow() || row.getWidth() == 0 || index >= host.game.teamCount)
      return false;
    TeamSelection team = new TeamSelection(host, index);
    if (!canRemove(team))
      return true;

    TextView shadow = host.text(String.format(java.util.Locale.ROOT, "%02d", index + 1), 15, host.INK);
    host.bold(shadow);
    shadow.setGravity(Gravity.CENTER);
    shadow.setBackground(host.shape(UiPalette.SURFACE, 14, host.game.colors[index]));
    int size = host.dp(42);
    int spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY);
    shadow.measure(spec, spec);
    shadow.layout(0, 0, size, size);

    dragging = new DraggedTeam(team, row);
    highlightTrash(false);
    trash.setVisibility(View.VISIBLE);
    View.DragShadowBuilder preview = new View.DragShadowBuilder(shadow);
    boolean started = Build.VERSION.SDK_INT >= 24
        ? source.startDragAndDrop(null, preview, dragging, 0)
        : source.startDrag(null, preview, dragging, 0);
    if (started)
      row.setAlpha(.4f);
    else
      finishDrag();
    return started;
  }

  boolean cancelDrag() {
    if (dragging == null)
      return false;
    View row = dragging.row;
    finishDrag();
    if (Build.VERSION.SDK_INT >= 24 && row.isAttachedToWindow())
      row.cancelDragAndDrop();
    return true;
  }

  private void finishDrag() {
    dragging.row.setAlpha(1f);
    dragging = null;
    trash.setVisibility(View.INVISIBLE);
  }

  private void enableRemoval(View row, View color, View score, int index) {
    View.OnLongClickListener lift = new View.OnLongClickListener() {
      public boolean onLongClick(View source) {
        return beginDrag(source, row, index);
      }
    };
    row.setOnLongClickListener(lift);
    color.setOnLongClickListener(lift);
    score.setOnLongClickListener(lift);
    View.AccessibilityDelegate accessibility = new View.AccessibilityDelegate() {
      @Override
      public void onInitializeAccessibilityNodeInfo(View view, AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(view, info);
        info.setLongClickable(false);
        info.removeAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_LONG_CLICK);
        if (view == row && host.game.teamCount > 1 && host.teamEditable()) {
          info.addAction(new AccessibilityNodeInfo.AccessibilityAction(
              AccessibilityNodeInfo.ACTION_DISMISS, "Видалити команду"));
        }
      }

      @Override
      public boolean performAccessibilityAction(View view, int action, Bundle args) {
        if (view == row && action == AccessibilityNodeInfo.ACTION_DISMISS && index < host.game.teamCount) {
          confirmRemove(new TeamSelection(host, index));
          return true;
        }
        return super.performAccessibilityAction(view, action, args);
      }
    };
    row.setAccessibilityDelegate(accessibility);
    color.setAccessibilityDelegate(accessibility);
    score.setAccessibilityDelegate(accessibility);
  }

  void hexColor(final ColorWheel wheel, int color) {
    final EditText input = new EditText(host);
    input.setSingleLine();
    input.setTextColor(host.INK);
    input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
    input.setFilters(new android.text.InputFilter[] { new android.text.InputFilter.LengthFilter(7) });
    input.setText(String.format(java.util.Locale.ROOT, "#%06X", color & 0xffffff));
    input.setSelectAllOnFocus(true);
    input.setPadding(host.dp(20), host.dp(14), host.dp(20), host.dp(14));
    final AlertDialog dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Точний колір").setMessage("Шість символів, наприклад #5FC8FF").setView(input).setNegativeButton("Скасувати", null).setPositiveButton("Застосувати", null).create();
    ProductDialog.onShow(dialog, new DialogInterface.OnShowListener() {

      public void onShow(DialogInterface d) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {

          public void onClick(View v) {
            String code = input.getText().toString().trim().replace("#", "");
            if (!code.matches("[0-9a-fA-F]{6}")) {
              input.setError("Введіть 6 символів: 0–9, A–F");
              return;
            }
            wheel.setColor(0xff000000 | Integer.parseInt(code, 16));
            dialog.dismiss();
          }
        });
      }
    });
    dialog.show();
  }

  void teamsView() {
    int activeCount = 0;
    for (int i = 0; i < host.game.teamCount; i++) if (host.game.active[i]) activeCount++;
    LinearLayout summary = host.col();
    host.teamCountSummary=host.text(activeCount + " / " + host.game.teamCount + " у грі",24,UiPalette.IRIS);
    host.teamCountSummary.setTypeface(UiType.display(host));
    if(android.os.Build.VERSION.SDK_INT>=28)host.teamCountSummary.setAccessibilityHeading(true);
    LinearLayout line=host.row();line.setGravity(Gravity.CENTER_VERTICAL);
    line.addView(host.teamCountSummary,new LinearLayout.LayoutParams(0,-2,1));
    // The line-up at a glance: one dot per team, a ring for the ones sitting out.
    if(!host.compact()&&host.game.teamCount<=6){
      dots=new View[host.game.teamCount];
      for(int i=0;i<dots.length;i++){
        dots[i]=new View(host);dots[i].setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dp=new LinearLayout.LayoutParams(host.dp(18),host.dp(18));dp.leftMargin=host.dp(6);
        line.addView(dots[i],dp);bindDot(i);
      }
    }
    summary.addView(line);
    summary.setPadding(host.dp(18),host.dp(16),host.dp(18),host.dp(16));
    summary.setBackground(host.shape(UiPalette.VIOLET,26,0));
    host.body.addView(summary);
    if(host.mini.connected()&&!host.localMode) {
      TextView link=host.textAction("Кнопки команд · підключити або перевірити",v->host.settingsScreen.openTool(7,"Кнопки команд і ведучого","Додати кнопки, перевірити заряд і ролі",host.wirelessScreen::show));
      link.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);link.setPadding(0,0,0,0);
      summary.addView(link);
    }
    host.gap(host.body,12);
    if (host.teamEditable() && host.game.teamCount > 1) {
      host.body.addView(host.text("Торкніться назви для змін, кольору для палітри. Утримуйте команду для видалення.", 12, host.MUTED));
      host.gap(host.body, 8);
    }
    if(host.game.teamCount>6)searchField();
    LinearLayout teamList=host.col();teamList.setPadding(0,host.dp(4),0,host.dp(4));teamList.setBackgroundColor(android.graphics.Color.TRANSPARENT);
    for(int i=0;i<host.game.teamCount;i++){
      final int n=i;LinearLayout panel=host.row();panel.setMinimumHeight(host.dp(74));panel.setPadding(host.dp(12),host.dp(12),host.dp(14),host.dp(12));
      panel.setBackground(host.uiWidgets.surface(host.WHITE,22,12));
      TextView color=host.text(String.format(java.util.Locale.ROOT,"%02d",i+1),14,host.game.colors[i]);host.bold(color);color.setGravity(Gravity.CENTER);color.setFocusable(true);color.setOnClickListener(new View.OnClickListener(){public void onClick(View v){host.colorPicker(n);}});
      LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(host.dp(48),host.dp(48));cp.rightMargin=host.dp(12);panel.addView(color,cp);
      LinearLayout copy=host.col();TextView name=host.liveTeamNames[i]=host.text(host.game.names[i],17,host.INK);host.bold(name);name.setMaxLines(2);name.setEllipsize(android.text.TextUtils.TruncateAt.END);copy.addView(name);
      host.liveTeamStates[i]=host.text(!host.mini.connected()&&!host.localMode?"Збережена команда":!host.game.active[i]?"Не бере участі":"У грі",12,host.MUTED);host.liveTeamStates[i].setPadding(0,host.dp(3),0,0);copy.addView(host.liveTeamStates[i]);panel.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
      LinearLayout result=host.col();result.setGravity(Gravity.CENTER);final TextView score=host.liveScores[i]=host.text(String.valueOf(host.game.scores[i]),28,host.INK);score.setTypeface(UiType.display(host));score.setTextSize(24);score.setGravity(Gravity.CENTER);score.setMinWidth(host.dp(48));score.setMinHeight(host.dp(48));result.addView(score);panel.addView(result);
      if(host.localMode){score.setFocusable(true);score.setOnClickListener(new View.OnClickListener(){public void onClick(View anchor){new ProductDialog.Builder(host,R.style.ProductDialog).setTitle("Рахунок · "+host.game.names[n]).setItems(new String[]{"+1 бал","−1 бал"},new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int choice){host.game.adjustScore(n,choice==0?1:-1,host.now());host.save(false);host.build();}}).show();}});}
      View arrow=new ProductIcon(host,21,host.MUTED);LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(host.dp(16),host.dp(16));ap.leftMargin=host.dp(8);panel.addView(arrow,ap);
      panel.setFocusable(true);
      visibleRows[i]=new Row(panel,color,score);bindRow(i);
      panel.setOnClickListener(new View.OnClickListener() {
        public void onClick(View view) {
          host.teamOptions(n);
        }
      });
      enableRemoval(panel, color, score, n);
      Motion.press(panel);
      LinearLayout.LayoutParams item=new LinearLayout.LayoutParams(-1,-2);
      item.bottomMargin=host.dp(6);
      teamList.addView(panel,item);
    }
    TextView add=host.button("+ Додати команду",host.ACC,host.ON_ACC,new View.OnClickListener(){public void onClick(View v){
      if(!host.mini.connected()&&!host.localMode){host.toast("Підключіть лампу, щоб додати команду");return;}
      if(host.game.teamCount>=Game.MAX_TEAMS){host.toast("Досягнуто межу 32 команд");return;}
      if(!rosterOpen()){host.toast(rosterClosed());return;}
      if(pending()){host.toast("Очікуємо підтвердження лампи");return;}
      if(duringGame()){laneEdit(GameLane.TEAM_ADD,0,false,problem->{if(problem!=null)host.toast(problem);else host.messages.done("Команду додано");});return;}
      if(host.mini.connected()){if(!host.mini.suiteSupported()){host.toast("Оновіть лампу до 3.81 або новішого");return;}if(!host.sendTeamCommand(2,host.game.teamCount+1,0,0))host.toast("Передача зайнята. Спробуйте ще раз");}
      else{host.game.resize(host.game.teamCount+1);host.save(false);host.build();}
    }});
    boolean canAdd=host.game.teamCount<Game.MAX_TEAMS&&rosterOpen()&&(host.localMode||host.mini.suiteSupported());add.setEnabled(canAdd);add.setAlpha(canAdd?1:.55f);host.body.addView(teamList);host.gap(host.body,8);
    // Without a lamp the roster is read-only, so the only action offered is connecting it.
    boolean offline=!host.mini.connected()&&!host.localMode;
    if(!offline)host.body.addView(add);
    if(!canAdd&&!offline){
      String reason=host.game.teamCount>=Game.MAX_TEAMS?"Досягнуто межу команд.":!rosterOpen()?rosterClosed():"Потрібне оновлення або дані лампи.";
      host.body.addView(host.text(reason,12,host.MUTED));
    }
    host.gap(host.body,8);
    if(offline){
      TextView note=host.text("Щоб змінити склад команд, підключіть лампу.",13,host.MUTED);
      note.setGravity(Gravity.CENTER);host.body.addView(note);host.gap(host.body,10);
      host.body.addView(host.connectButton());
    }
  }

  void chooseFinalists() {
    final TeamSelection selected=new TeamSelection(host,0);
    final boolean[] chosen = new boolean[Game.MAX_TEAMS];
    int active = 0;
    for (boolean b : host.game.active) if (b)
      active++;
    if (active == 2)
      for (int i = 0; i < host.game.teamCount; i++) chosen[i] = host.game.active[i];
    final AlertDialog dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Оберіть дві команди").setMultiChoiceItems(java.util.Arrays.copyOf(host.game.names,host.game.teamCount), chosen, new DialogInterface.OnMultiChoiceClickListener() {

      public void onClick(DialogInterface d, int which, boolean checked) {
        chosen[which] = checked;
      }
    }).setNegativeButton("Скасувати", null).setPositiveButton("Зберегти склад", null).create();
    ProductDialog.onShow(dialog, new DialogInterface.OnShowListener() {

      public void onShow(DialogInterface d) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {

          public void onClick(View v) {
            if(!selected.current(host)||pending()){host.toast("Склад або підключення змінилися. Відкрийте склад знову");return;}
            int count = 0;
            for (boolean b : chosen) if (b)
              count++;
            if (count != 2) {
              host.toast("Оберіть саме дві команди");
              return;
            }
            if(host.mini.suiteSupported()&&host.mini.commands.size()>=32){host.toast("Передача зайнята. Спробуйте ще раз");return;}
            if(host.mini.suiteSupported()){
              int mask=0;for(int n=0;n<host.game.teamCount;n++)if(chosen[n])mask|=1<<n;
              if(!host.sendTeamCommand(3,0,mask,0)){host.toast("Передача зайнята. Склад не змінено");return;}
              waitForEdit(dialog,()->{for(int n=0;n<host.game.teamCount;n++)if(host.game.active[n]!=chosen[n])return false;return true;});return;
            }
            if (!host.game.selectTeams(chosen, host.now())) {
              host.toast("Склад змінюється між питаннями");
              return;
            }

            if(host.mini.suiteSupported()){int mask=0;for(int n=0;n<host.game.teamCount;n++)if(host.game.active[n])mask|=1<<n;host.sendTeamCommand(3,0,mask,0);}
            host.save(false);
            if(!host.mini.suiteSupported())host.sendControllerSettings();
            dialog.dismiss();
            host.build();
          }
        });
      }
    });
    dialog.show();
  }

  void colorPicker(final int team) {
    if (pending()) {
      host.toast("Очікуємо підтвердження лампи");
      return;
    }
    final TeamSelection selected = new TeamSelection(host, team);
    final int openedColor = host.game.colors[team];
    final ColorPad pad = new ColorPad(host, openedColor);
    LinearLayout box = pad.view;
    ScrollView scroll = new ProductScrollView(host);
    scroll.addView(box);
    final AlertDialog editor=new ProductDialog.Builder(host,R.style.ProductDialog).setTitle(host.game.names[team]+" · колір").setView(scroll).setNegativeButton("Скасувати",null).setPositiveButton("Зберегти",null).create();
    ProductDialog.onShow(editor,new DialogInterface.OnShowListener(){public void onShow(DialogInterface ignored){editor.getButton(-1).setOnClickListener(new View.OnClickListener(){public void onClick(View v){
      if (!selected.current(host) || pending()) {
        host.toast("Склад або підключення змінилися. Відкрийте колір знову");
        return;
      }
      if(!host.requireEsp())return;
      final int color=pad.color();
      if(color==openedColor||color==host.game.colors[team]){editor.dismiss();return;}
      if(host.mini.suiteSupported()){
        if(!host.sendTeamCommand(1,team,color,host.game.active[team]?1:0)){host.toast("Передача зайнята. Колір залишився у вікні");return;}
        waitForEdit(editor,()->host.game.colors[team]==color);return;
      }
      host.game.setColor(team,pad.color(),host.now());host.save(false);if(!host.mini.suiteSupported())host.sendControllerSettings();editor.dismiss();host.build();
    }});}});editor.show();
  }

  boolean arbitraryRemovalSupported(){return FirmwareVersion.build(host.mini.firmwareVersion)>=2160005;}
  private boolean laneEdit;
  boolean pending(){return host.teamRemovalPending()||editDialog!=null||laneEdit;}
  /** A scenario owns its team slots; new lamps still take additions and seats over their own lane. */
  private boolean duringGame(){return host.mini.connected()&&!host.localMode&&host.gameHub.scenario();}
  private boolean rosterOpen(){return host.teamEditable()||duringGame()&&GameLane.supported(host);}
  private String rosterClosed(){
    return duringGame()?"Щоб змінювати склад під час гри з телефону, оновіть лампу. Зараз це можна зробити в пульті на ноутбуці.":"Склад можна змінити після цього питання.";
  }
  private void laneEdit(int action,int team,boolean on,GameLane.Outcome after){
    laneEdit=true;
    GameLane.team(host,action,team,on,problem->{laneEdit=false;after.done(problem);});
  }
  void clearPending(){host.clearTeamRemoval();}
  boolean applyConfirmedRemoval(int count){return host.applyTeamRemoval(count);}
  void confirmedRosterCount(int count){host.confirmTeamRemovalCount(count);}
  void transportStatus(String value){
    if(editDialog!=null&&(!host.mini.linkEstablished()&&!host.mini.connected()||value.contains("не прийня")||value.contains("Не вдалося зберегти"))){finishEdit(false,"Збереження не підтверджено. Введені значення залишено; перевірте стан гри та підключення");}
    if(!host.teamRemovalPending())return;
    if(!host.mini.linkEstablished()&&!host.mini.connected()){clearPending();return;}
    if(value.contains("не прийня")||value.contains("Не вдалося зберегти")){
      clearPending();host.toast("Команду не видалено. Перевірте прив’язки кнопок і спробуйте між питаннями.");
    }
  }
  private CharSequence waitingButtonLabel;
  private void waitForEdit(AlertDialog dialog,EditConfirmation confirmation){
    editDialog=dialog;editConfirmation=confirmation;editGeneration=host.mini.connectionGeneration;
    editDeadline=SystemClock.elapsedRealtime()+20000;dialog.getButton(-1).setEnabled(false);
    View content=dialog.findViewById(android.R.id.custom);if(content!=null)EffectEditor.setEnabled(content,false);if(dialog.getListView()!=null)dialog.getListView().setEnabled(false);
    waitingButtonLabel=dialog.getButton(-1).getText();
    dialog.getButton(-1).setText("Зберігаємо…");
    host.handler.post(editPoll);
  }
  private void finishEdit(boolean success,String message){
    AlertDialog dialog=editDialog;editDialog=null;editConfirmation=null;host.handler.removeCallbacks(editPoll);
    if(dialog!=null&&dialog.isShowing()){dialog.getButton(-1).setText(waitingButtonLabel);dialog.getButton(-1).setEnabled(true);View content=dialog.findViewById(android.R.id.custom);if(content!=null)EffectEditor.setEnabled(content,true);if(dialog.getListView()!=null)dialog.getListView().setEnabled(true);if(success)dialog.dismiss();}
    if(success){
      boolean saved=host.save(false);host.build();
      if(saved&&message!=null)host.messages.done(message);
    }else if(message!=null)host.toast(message);
  }
  private final Runnable editPoll=new Runnable(){public void run(){
    if(editDialog==null)return;
    if(!editDialog.isShowing()||host.destroyed){finishEdit(false,null);return;}
    if(editGeneration!=host.mini.connectionGeneration||SystemClock.elapsedRealtime()>=editDeadline){finishEdit(false,"Лампа не підтвердила зміну. Перевірте підключення та повторіть");return;}
    if(host.mini.connected()&&!host.mini.pendingChanges()&&editConfirmation.matches()){finishEdit(true,"Команду підтверджено лампою");return;}
    host.handler.postDelayed(this,250);
  }};
  private boolean canRemove(TeamSelection team) {
    String problem = null;
    if (host.page != 1 || !team.current(host))
      problem = "Склад або підключення змінилися. Спробуйте ще раз";
    else if (team.count <= 1)
      problem = "Має залишитися хоча б одна команда";
    else if (!host.mini.connected() && !host.localMode)
      problem = "Спочатку підключіть лампу";
    else if (!host.teamEditable())
      problem = duringGame() ? "Видалити команду можна після гри. Зараз її можна вимкнути: торкніться команди" : "Видалення доступне між питаннями";
    else if (team.connected && !host.mini.suiteSupported())
      problem = "Лампа не підтримує зміну складу команд";
    else if (team.connected && !arbitraryRemovalSupported() && team.index != team.count - 1)
      problem = "Ця версія ПЗ лампи дозволяє видалити лише останню команду";
    else if (pending())
      problem = "Очікуємо підтвердження лампи";
    if (problem != null)
      host.toast(problem);
    return problem == null;
  }

  private void confirmRemove(TeamSelection team) {
    if (!canRemove(team))
      return;
    String warning = "";
    if (team.connected) {
      warning = team.index < team.count - 1
          ? "\n\nНаступні команди змістяться на одну позицію. Спочатку відв’яжіть безпроводові кнопки від цих позицій та від команди, яку видаляєте."
          : "\n\nЯкщо до команди прив’язана безпроводова кнопка, спочатку відв’яжіть її.";
    }
    new ProductDialog.Builder(host, R.style.ProductDialog)
        .setTitle("Видалити команду?")
        .setMessage("«" + team.name + "» буде видалено разом із її балами." + warning)
        .setNegativeButton("Скасувати", null)
        .setPositiveButton("Видалити", new DialogInterface.OnClickListener() {
          public void onClick(DialogInterface dialog, int which) {
            removeConfirmed(team);
          }
        })
        .show();
  }

  private void removeConfirmed(TeamSelection team) {
    if (!canRemove(team))
      return;
    if (!team.connected) {
      if (host.game.removeTeam(team.index, false)) {
        host.save(true);
        host.build();
      }
      return;
    }

    boolean sent=host.requestTeamRemoval(team.index,team.count,arbitraryRemovalSupported());
    if(!sent){
      host.toast("Передача зайнята. Команду не видалено");
      return;
    }
    host.toast("Видаляємо команду…");
  }

  void teamOptions(final int i) {
    if (pending()) {
      host.toast("Очікуємо підтвердження лампи");
      return;
    }
    final TeamSelection selected = new TeamSelection(host, i);
    final boolean openedActive=host.game.active[i],openedExcluded=host.game.excluded[i],openedLock=host.game.manual[i];
    final int openedRound=host.game.round;
    LinearLayout box = host.col();
    box.setPadding(host.dp(20), host.dp(8), host.dp(20), host.dp(8));
    final EditText name = new EditText(host);
    name.setSingleLine();
    name.setText(host.game.names[i]);
    name.setEnabled(host.localMode || host.mini.namesSupported());
    name.setHint("Назва команди");
    final int nameLimit=host.localMode?TeamNames.MAX_CODEPOINTS:host.mini.teamNameCodepoints;
    name.setFilters(new android.text.InputFilter[] { new TeamNameFilter(nameLimit) });
    name.setTextColor(host.INK);
    name.setHintTextColor(host.MUTED);
    name.setPadding(host.dp(12), host.dp(12), host.dp(12), host.dp(12));
    box.addView(host.text("Назва команди", 12, host.MUTED));
    host.gap(box, 6);
    box.addView(name);
    box.addView(host.text("До "+nameLimit+" символів, до 96 байтів UTF-8",12,host.MUTED));
    if (host.mini.connected() && !host.mini.namesSupported()) {
      host.gap(box, 6);
      box.addView(host.text("На цій лампі зміна назв недоступна.", 12, host.MUTED));
    }
    host.gap(box, 16);
    final Switch active = new Switch(host);
    active.setTextColor(host.INK);
    active.setMinHeight(host.dp(48));
    active.setText("Бере участь у грі");
    active.setChecked(host.game.active[i]);
    active.setEnabled(rosterOpen());
    box.addView(active);
    if (!rosterOpen())
      box.addView(host.text(rosterClosed(), 12, host.MUTED));
    if(host.localMode)host.gap(box, 8);
    final Switch excluded = new Switch(host);
    excluded.setText("Пропускає поточне питання");
    excluded.setChecked(host.game.excluded[i]);
    boolean leader = host.game.winner == i && (host.game.phase == Game.WON || host.game.phase == Game.EXPIRED || host.game.phase == Game.PAUSED && (host.game.pausedPhase == Game.WON || host.game.pausedPhase == Game.EXPIRED));
    excluded.setEnabled(!leader);
    if (host.localMode)
      box.addView(excluded);
    if (leader)
      box.addView(host.text("Команда вже відповідає — спочатку оцініть відповідь.", 12, host.MUTED));
    if(host.localMode)host.gap(box, 8);
    final Switch manual = new Switch(host);
    manual.setText("Заблокована до розблокування");
    manual.setChecked(host.game.manual[i]);
    if (host.localMode)
      box.addView(manual);
    host.gap(box, 5);
    if (host.localMode)
      box.addView(host.text("Блокування діє на нові натискання. Прийняту відповідь оцінює ведучий.", 12, host.MUTED));
    else
      box.addView(host.text("Зміни зберігаються на пристрої.", 12, host.MUTED));
    ScrollView scroll = new ProductScrollView(host);
    scroll.addView(box);
    final AlertDialog dialog = new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Команда " + (i + 1)).setView(scroll).setNegativeButton("Скасувати", null).setPositiveButton("Зберегти", null).create();
    ProductDialog.onShow(dialog, new DialogInterface.OnShowListener() {

      public void onShow(DialogInterface d) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {

          public void onClick(View v) {
            if (!selected.current(host) || pending()) {
              host.toast("Склад або підключення змінилися. Відкрийте команду знову");
              return;
            }
            String value = name.getText().toString().trim();
            boolean rename = !value.equals(host.game.names[i]);
            if (!host.requireEsp())
              return;
            try{TeamNames.encode(value);}catch(IllegalArgumentException error){name.setError("Введіть назву до "+nameLimit+" символів і 96 байтів UTF-8");return;}
            if(rename&&value.codePointCount(0,value.length())>nameLimit){name.setError("Ця лампа підтримує до "+nameLimit+" символів");return;}
            // An unchanged switch is not an instruction to undo another host's edit.
            final boolean participates=active.isChecked()==openedActive ? host.game.active[i] : active.isChecked();
            final boolean changeActive=participates!=host.game.active[i];
            boolean editSkip=host.localMode && excluded.isChecked()!=openedExcluded;
            if(editSkip&&host.game.round!=openedRound){host.toast("Питання змінилося. Відкрийте команду знову");return;}
            boolean skip=editSkip?excluded.isChecked():host.game.excluded[i];
            boolean lock=host.localMode && manual.isChecked()!=openedLock ? manual.isChecked() : host.game.manual[i];
            if(!rename&&!changeActive&&skip==host.game.excluded[i]&&lock==host.game.manual[i]){dialog.dismiss();return;}
            if (host.mini.connected() && !rosterOpen() && changeActive) {
              host.toast(rosterClosed());
              return;
            }
            int enabled = 0;
            for (int n = 0; n < host.game.teamCount; n++) if (n == i ? participates : host.game.active[n])
              enabled++;
            if (enabled == 0) {
              host.toast("Залиште хоча б одну команду");
              return;
            }
            if (host.mini.connected() && rename && !host.canSendTeamName(i, value)) {
              host.toast("Передача зайнята. Зачекайте завершення запису");
              return;
            }
            if(changeActive&&duringGame()){
              // First the seat, confirmed by the lamp; then the ordinary name edit.
              dialog.getButton(-1).setEnabled(false);
              laneEdit(GameLane.TEAM_ACTIVE,i,participates,problem->{
                if(host.destroyed||!dialog.isShowing())return;
                dialog.getButton(-1).setEnabled(true);
                if(problem!=null){host.toast(problem);return;}
                if(rename&&!host.sendTeamName(i,value)){host.toast("Участь змінено. Назву не передано — збережіть ще раз");return;}
                waitForEdit(dialog,()->(!rename||value.equals(host.game.names[i]))&&host.game.active[i]==participates);
              });
              return;
            }
            if(host.mini.suiteSupported()&&host.mini.commands.size()+(rename?TeamNames.packets(i,value).size():0)+(changeActive?1:0)>32){host.toast("Передача зайнята. Зміни залишилися у вікні");return;}
            if(host.mini.suiteSupported()){
              if(rename&&!host.sendTeamName(i,value)){host.toast("Передача зайнята. Назву не змінено");return;}
              if(changeActive&&!host.sendTeamCommand(1,i,host.game.colors[i],participates?1:0)){host.toast("Склад не надіслано. Перевірте підключення");return;}
              waitForEdit(dialog,()->(!rename||value.equals(host.game.names[i]))&&(!changeActive||host.game.active[i]==participates));return;
            }
            if (!host.game.configureTeam(i, value, participates, skip, lock, host.now())) {
              host.toast("Стан питання змінився. Перевірте параметри");
              return;
            }
            if (host.mini.connected() && rename && !host.sendTeamName(i, value)) {
              host.toast("Передача зайнята. Спробуйте ще раз");
              return;
            }
            host.save(false);
            if(changeActive)host.sendControllerSettings();
            dialog.dismiss();
            host.build();
          }
        });
      }
    });
    dialog.show();
  }
}
