package com.quizbuzzer.kolyademo;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONException;
import org.json.JSONObject;

/** One team, one versioned edit. The lamp's next projection, never a local
 * optimistic increment, marks an answer saved. All dialogs are scoped by the
 * console and are dismissed on a new revision, boot, question or session. */
final class RemoteEntryEditor {
  interface Send { void command(RemoteScope decided, String op, JSONObject args, String notice); }
  interface Ask { AlertDialog show(RemoteScope decided, AlertDialog.Builder dialog); }
  private final MainActivity host;
  private final Send send;
  private final Ask ask;

  RemoteEntryEditor(MainActivity host, Send send, Ask ask) {
    this.host=host; this.send=send; this.ask=ask;
  }

  void rows(LinearLayout panel, RemoteScope decided, RemoteEntryPlan plan, boolean ready) {
    for (RemoteEntryPlan.Row row : plan.rows) {
      TextView button=host.button(plan.label(row),host.SOFT,host.INK,
          v -> edit(decided,plan,row));
      button.setEnabled(ready);
      button.setAlpha(ready ? 1f : .5f);
      panel.addView(button);
      host.gap(panel,8);
    }
  }

  private void edit(RemoteScope decided, RemoteEntryPlan plan, RemoteEntryPlan.Row row) {
    if (plan.mode==RemoteEntryPlan.Mode.BID || plan.mode==RemoteEntryPlan.Mode.NUMERIC) {
      number(decided,plan,row);
      return;
    }
    String[] choices=plan.mode==RemoteEntryPlan.Mode.AUCTION ?
        new String[]{"Правильно","Неправильно","Прибрати оцінку"} :
        new String[]{"Правильно","Неправильно","Прибрати оцінку","Вказати бали"};
    ask.show(decided,new ProductDialog.Builder(host,R.style.ProductDialog)
        .setTitle("Питання "+(decided.question+1)+" · "+row.name)
        .setItems(choices,(d,i) -> {
          if (i==3) { number(decided,plan,row); return; }
          try {
            String mark=i==0 ? "correct" : i==1 ? "wrong" : "none";
            send.command(decided,"mark",args(decided,row).put("mark",mark),null);
          } catch (JSONException ignored) {}
        }).setNegativeButton("Назад",null));
  }

  private JSONObject args(RemoteScope decided, RemoteEntryPlan.Row row) throws JSONException {
    return new JSONObject().put("q",decided.question).put("team",row.id);
  }

  private void number(RemoteScope decided, RemoteEntryPlan plan, RemoteEntryPlan.Row row) {
    boolean bid=plan.mode==RemoteEntryPlan.Mode.BID;
    boolean points=plan.mode==RemoteEntryPlan.Mode.WRITTEN;
    String title=bid ? "Ставка" : points ? "Бали" : "Відповідь";
    String current=row.value(bid ? "bid" : points ? "points" : "value");
    EditText input=new EditText(host);
    input.setSingleLine(true);
    // Preserve pasted text verbatim until validation. A DigitsKeyListener
    // can silently turn "-50" into a valid bid of 50, or "1,5" into 15.
    input.setRawInputType(InputType.TYPE_CLASS_NUMBER | (bid?0:InputType.TYPE_NUMBER_FLAG_SIGNED) |
        (bid || points ? 0 : InputType.TYPE_NUMBER_FLAG_DECIMAL));
    input.setImeOptions(EditorInfo.IME_ACTION_DONE);
    input.setContentDescription(title+" · "+row.name);
    input.setHint(bid ? "Крок: "+plan.step : points ? "Ціле число" : "Наприклад, 12,5");
    input.setText(current);
    input.setSelectAllOnFocus(true);
    input.setTextColor(host.INK);
    input.setHintTextColor(host.MUTED);
    input.setMinHeight(host.dp(52));
    input.setPadding(host.dp(12),host.dp(8),host.dp(12),host.dp(8));
    LinearLayout body=host.col();
    body.setPadding(host.dp(20),0,host.dp(20),0);
    body.addView(input);
    TextView error=host.text("",14,UiPalette.DANGER);
    error.setVisibility(View.GONE);
    error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    body.addView(error);
    AlertDialog.Builder builder=new ProductDialog.Builder(host,R.style.ProductDialog)
        .setTitle(title+" · "+row.name).setView(body)
        .setPositiveButton("Зберегти",null).setNegativeButton("Назад",null);
    if (!current.isEmpty() && !points) builder.setNeutralButton(bid ? "Пас" : "Очистити",(d,w) -> {
      try { send.command(decided,bid?"bid":"value",args(decided,row).put("value",JSONObject.NULL),null); }
      catch (JSONException ignored) {}
    });
    AlertDialog dialog=ask.show(decided,builder);
    if (dialog==null) return;
    if (dialog.getWindow()!=null) dialog.getWindow().setSoftInputMode(
        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
    input.requestFocus();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
      if (!dialog.isShowing()) return;
      try {
        Number value=plan.parse(input.getText().toString(),row);
        JSONObject data=args(decided,row);
        if (points) data.put("mark","points").put("points",value.intValue());
        else data.put("value",value);
        send.command(decided,points?"mark":bid?"bid":"value",data,null);
        dialog.dismiss();
      } catch (IllegalArgumentException e) {
        error.setText(e.getMessage()); error.setVisibility(View.VISIBLE); input.requestFocus();
      } catch (JSONException ignored) {}
    });
    input.setOnEditorActionListener((view,action,event) -> {
      if (action!=EditorInfo.IME_ACTION_DONE) return false;
      dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      return true;
    });
  }

  void submit(RemoteScope decided, RemoteEntryPlan plan) {
    if (!plan.canCommit()) return;
    if (plan.mode==RemoteEntryPlan.Mode.BID && !plan.each && plan.tied.size()>1) {
      String[] options=new String[plan.tied.size()];
      for(int i=0;i<options.length;i++) options[i]=plan.tied.get(i).name;
      ask.show(decided,new ProductDialog.Builder(host,R.style.ProductDialog)
          .setTitle("Однакова найвища ставка. Хто відповідає?")
          .setItems(options,(d,i) -> confirm(decided,plan,plan.tied.get(i)))
          .setNegativeButton("Назад",null));
    } else confirm(decided,plan,null);
  }

  private void confirm(RemoteScope decided, RemoteEntryPlan plan, RemoteEntryPlan.Row tie) {
    boolean bid=plan.mode==RemoteEntryPlan.Mode.BID;
    String summary=plan.summary();
    if (tie!=null) summary+="\n\nВідповідає: "+tie.name;
    if (bid && plan.filled==0) summary+="\n\nНіхто не зробив ставку. Питання завершиться без зміни рахунку.";
    if (!bid && plan.filled<plan.rows.size()) summary+="\n\nКоманди без оцінки не отримають балів.";
    ask.show(decided,new ProductDialog.Builder(host,R.style.ProductDialog)
        .setTitle(plan.commitLabel()+"?").setMessage(summary)
        .setNegativeButton("Перевірити",null)
        .setPositiveButton(bid?"Закрити ставки":"Підтвердити",(d,w) -> {
          try {
            JSONObject data=new JSONObject().put("q",decided.question);
            if (bid) data.put("team",tie==null ? -1 : tie.id);
            send.command(decided,bid?"bids.close":"entries.commit",data,null);
          } catch (JSONException ignored) {}
        }));
  }
}
