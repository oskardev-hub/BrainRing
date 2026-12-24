package com.quizbuzzer.kolyademo;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

/**
 * Same readable palette for a collapsed selector and its popup.
 */
public final class ProductChoices extends ArrayAdapter<String> {

  public ProductChoices(Context context, String[] labels) {
    super(context, android.R.layout.simple_spinner_item, labels);
  }

  private View item(int position, View recycled, ViewGroup parent, boolean popup) {
    TextView view = recycled instanceof TextView ? (TextView) recycled : new TextView(getContext());
    float density = getContext().getResources().getDisplayMetrics().density;
    view.setText(getItem(position));
    view.setTextSize(15);
    view.setTextColor(UiPalette.INK);
    view.setBackgroundColor(popup ? android.graphics.Color.TRANSPARENT : android.graphics.Color.TRANSPARENT);
    view.setPadding((int) (14 * density), (int) (14 * density), (int) (14 * density), (int) (14 * density));
    view.setMinHeight((int) (52 * density));
    view.setMaxLines(3);
    view.setGravity(android.view.Gravity.CENTER_VERTICAL);
    return view;
  }

  @Override
  public View getView(int p, View v, ViewGroup parent) {
    return item(p, v, parent, false);
  }

  @Override
  public View getDropDownView(int p, View v, ViewGroup parent) {
    return item(p, v, parent, true);
  }
}
