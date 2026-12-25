package com.quizbuzzer.kolyademo;

import android.text.InputType;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The controls of a game made by AI. The game itself is a page on the laptop;
 * its pult sends the panel through the lamp, and a tap here is pressed there.
 */
final class RemotePagePanel {
  interface Choice { void send(JSONObject choice); }

  private final MainActivity host;
  private final Choice choice;
  private JSONObject values = new JSONObject();
  private String shape = "";

  RemotePagePanel(MainActivity host, Choice choice) { this.host = host; this.choice = choice; }

  /** What the lamp passes to the laptop; "v" ties it to the panel the host saw. */
  static JSONObject message(JSONObject sheet, String id, JSONObject values) throws JSONException {
    return new JSONObject().put("v", sheet.optLong("v")).put("id", id).put("values", new JSONObject(values.toString()));
  }

  void show(LinearLayout into, JSONObject sheet, boolean live, int perRow) {
    final String scope = sheet.optLong("session") + ":" + sheet.optLong("v");
    JSONArray fields = list(sheet, "fields"), board = list(sheet, "board"), actions = list(sheet, "actions");
    // What the host has typed stays until the page offers different fields.
    String now = sheet.optLong("session") + fields.toString();
    if (!now.equals(shape)) { shape = now; values = new JSONObject(); }
    for (int i = 0; i < fields.length(); i++) {
      JSONObject f = fields.optJSONObject(i);
      if (f != null) field(into, f, live);
    }
    for (int c = 0; c < board.length(); c++) {
      JSONObject column = board.optJSONObject(c);
      if (column == null) continue;
      LinearLayout card = host.col();
      card.setPadding(host.dp(12), host.dp(12), host.dp(12), host.dp(4));
      card.setBackground(host.shape(UiPalette.SURFACE, 22, 0));
      into.addView(card, new LinearLayout.LayoutParams(-1, -2));
      TextView title = host.text(column.optString("title"), 16, host.INK);
      host.bold(title);
      card.addView(title);
      host.gap(card, 8);
      grid(card, list(column, "cells"), column.optString("title"), perRow, sheet, scope, live);
      host.gap(into, 12);
    }
    // The main action first, over the full width: the thumb finds it without reading.
    JSONArray rest = new JSONArray();
    for (int i = 0; i < actions.length(); i++) {
      JSONObject b = actions.optJSONObject(i);
      if (b == null) continue;
      if (!"primary".equals(b.optString("style"))) { rest.put(b); continue; }
      into.addView(button(b, "", sheet, scope, live), new LinearLayout.LayoutParams(-1, -2));
      host.gap(into, 8);
    }
    grid(into, rest, "", Math.min(2, perRow), sheet, scope, live);
    JSONArray seasons = list(sheet, "seasons");
    if (seasons.length() > 0) {
      String current = "";
      final String[] names = new String[seasons.length()];
      for (int i = 0; i < names.length; i++) {
        JSONObject s = seasons.optJSONObject(i);
        names[i] = s == null ? "" : s.optString("label");
        if (s != null && s.optString("id").equals(sheet.optString("season"))) current = names[i];
      }
      TextView season = host.button("Сезон · " + current, host.SOFT, host.MUTED, v ->
          new ProductDialog.Builder(host, R.style.ProductDialog).setTitle("Сезон гри")
              .setItems(names, (d, w) -> {
                try { choice.send(new JSONObject().put("v", sheet.optLong("v")).put("season", seasons.optJSONObject(w).optString("id"))); }
                catch (JSONException ignored) {}
              }).setNegativeButton("Закрити", null).show());
      enable(season, live);
      season.setTextSize(13);
      LinearLayout.LayoutParams small = new LinearLayout.LayoutParams(-2, -2); // a base setting, not a step of the game
      small.gravity = android.view.Gravity.END;
      into.addView(season, small);
      host.gap(into, 12);
    }
  }

  private static JSONArray list(JSONObject o, String key) {
    JSONArray a = o.optJSONArray(key);
    return a == null ? new JSONArray() : a;
  }

  private void grid(LinearLayout into, JSONArray buttons, String group, int perRow, JSONObject sheet, String scope, boolean live) {
    LinearLayout line = null;
    int used = 0, columns = Math.max(1, perRow);
    for (int i = 0; i < buttons.length(); i++) {
      JSONObject b = buttons.optJSONObject(i);
      if (b == null) continue;
      if (line == null || used == columns) {
        line = host.row();
        into.addView(line);
        host.gap(into, 8);
        used = 0;
      }
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
      if (used++ > 0) lp.leftMargin = host.dp(8);
      line.addView(button(b, group, sheet, scope, live), lp);
    }
    // Board columns keep one cell width; a last single action may fill its row.
    if (!group.isEmpty()) for (; line != null && used < columns; used++) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
      lp.leftMargin = host.dp(8);
      line.addView(new View(host), lp);
    }
  }

  private TextView button(JSONObject b, String group, JSONObject sheet, String scope, boolean live) {
    final String id = b.optString("id"), label = b.optString("label"), style = b.optString("style");
    int fill = "primary".equals(style) ? host.ACC : "ok".equals(style) ? UiPalette.SUCCESS_SOFT :
        "bad".equals(style) ? UiPalette.DANGER_SOFT : host.SOFT;
    int ink = "primary".equals(style) ? host.ON_ACC : "ok".equals(style) ? UiPalette.SUCCESS :
        "bad".equals(style) ? UiPalette.DANGER : group.isEmpty() ? host.INK : host.ACC;
    TextView v = host.button(label, fill, ink, null);
    v.setMinHeight(host.dp("primary".equals(style) ? 60 : 52));
    if (!group.isEmpty()) v.setContentDescription(group + " · " + label);
    VerdictBar.protect(host, v, () -> scope, () -> {
      try { choice.send(message(sheet, id, values)); } catch (JSONException ignored) {}
    });
    enable(v, live && !b.optBoolean("off"));
    return v;
  }

  private static void enable(TextView v, boolean on) { v.setEnabled(on); v.setAlpha(on ? 1f : .5f); }

  private void remember(String id, Object value) {
    try { values.put(id, value); } catch (JSONException ignored) {}
  }

  private void field(LinearLayout into, JSONObject f, boolean live) {
    final String id = f.optString("id"), label = f.optString("label"), type = f.optString("type");
    Object value = values.has(id) ? values.opt(id) : f.opt("value");
    if ("checkbox".equals(type)) {
      CheckBox box = new CheckBox(host);
      box.setText(label);
      box.setTextColor(host.INK);
      box.setMinHeight(host.dp(48));
      box.setChecked(Boolean.TRUE.equals(value));
      box.setEnabled(live);
      box.setOnCheckedChangeListener((v, on) -> remember(id, on));
      into.addView(box);
      host.gap(into, 8);
      return;
    }
    JSONArray options = f.optJSONArray("options");
    if (options != null) {
      final String[] names = new String[options.length()];
      for (int i = 0; i < names.length; i++) names[i] = options.optString(i);
      int at = value instanceof Number ? ((Number) value).intValue() : -1;
      TextView pick = host.button(label + " · " + (at >= 0 && at < names.length ? names[at] : "оберіть"), host.SOFT, host.INK, null);
      pick.setOnClickListener(v -> new ProductDialog.Builder(host, R.style.ProductDialog).setTitle(label)
          .setItems(names, (d, w) -> { remember(id, w); pick.setText(label + " · " + names[w]); })
          .setNegativeButton("Закрити", null).show());
      enable(pick, live);
      into.addView(pick, new LinearLayout.LayoutParams(-1, -2));
      host.gap(into, 8);
      return;
    }
    into.addView(host.text(label, 15, host.MUTED));
    EditText input = new EditText(host);
    boolean number = "number".equals(type) || "range".equals(type);
    input.setInputType(number ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL :
        InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | ("textarea".equals(type) ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
    input.setImeOptions(EditorInfo.IME_ACTION_DONE);
    input.setText(value == null || value == JSONObject.NULL ? "" : String.valueOf(value));
    input.setTextColor(host.INK);
    input.setContentDescription(label);
    input.setMinHeight(host.dp(52));
    input.setEnabled(live);
    input.addTextChangedListener(new android.text.TextWatcher() {
      public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
      public void onTextChanged(CharSequence s, int a, int b, int c) {}
      public void afterTextChanged(android.text.Editable e) { remember(id, e.toString()); }
    });
    into.addView(input, new LinearLayout.LayoutParams(-1, -2));
    host.gap(into, 8);
  }
}
