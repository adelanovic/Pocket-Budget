package com.thankmelater.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.view.View;
import android.widget.*;

/** A magnitude and a labelled, two-position sign switch. Stored money remains signed cents. */
final class AmountInput extends LinearLayout {
  final EditText magnitude;
  final Switch direction;
  private final String negativeLabel, positiveLabel;

  AmountInput(
      Context context,
      String label,
      Long value,
      boolean positive,
      String negativeLabel,
      String positiveLabel) {
    super(context);
    this.negativeLabel = negativeLabel;
    this.positiveLabel = positiveLabel;
    setOrientation(VERTICAL);
    setPadding(0, dp(12), 0, dp(6));
    TextView heading = new TextView(context);
    heading.setText(label);
    heading.setTextColor(MainActivity.MUTED);
    heading.setTextSize(13);
    heading.setTypeface(Ui.medium());
    heading.setPadding(0, 0, 0, dp(6));
    addView(heading);
    magnitude = new EditText(context);
    Ui.noLearning(magnitude);
    magnitude.setId(View.generateViewId());
    heading.setLabelFor(magnitude.getId());
    magnitude.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
    magnitude.setSingleLine(true);
    magnitude.setTextSize(20);
    magnitude.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
    magnitude.setFontFeatureSettings("tnum");
    magnitude.setHint("0.00");
    magnitude.setHintTextColor(MainActivity.LINE);
    magnitude.setMinHeight(dp(52));
    magnitude.setPadding(dp(14), dp(10), dp(14), dp(10));
    magnitude.setText(value == null ? "" : Finance.decimal(Math.abs(value)));
    addView(magnitude, new LayoutParams(-1, -2));
    direction = new Switch(context);
    direction.setMinHeight(dp(52));
    direction.setTextSize(15);
    direction.setTypeface(Ui.medium());
    direction.setShowText(true);
    direction.setTextOff("−");
    direction.setTextOn("+");
    direction.setSwitchPadding(dp(12));
    direction.setChecked(positive);
    addView(direction, new LayoutParams(-1, -2));
    direction.setOnCheckedChangeListener((button, checked) -> update());
    magnitude.setOnFocusChangeListener((v, focused) -> update());
    update();
  }

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private void update() {
    boolean positive = direction.isChecked();
    int color = positive ? MainActivity.GREEN : MainActivity.RED;
    direction.setText(
        (positive ? "Positive · " : "Negative · ") + (positive ? positiveLabel : negativeLabel));
    direction.setTextColor(color);
    direction.setThumbTintList(ColorStateList.valueOf(color));
    direction.setTrackTintList(
        ColorStateList.valueOf(positive ? MainActivity.GREEN_SOFT : MainActivity.RED_SOFT));
    magnitude.setTextColor(color);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(MainActivity.SURFACE);
    bg.setCornerRadius(dp(12));
    bg.setStroke(dp(magnitude.hasFocus() ? 2 : 1), color);
    magnitude.setBackground(bg);
  }

  long cents() {
    long value = Finance.cents(magnitude.getText().toString(), false);
    if (value < 0)
      throw new IllegalArgumentException(
          "Enter the amount without a minus sign; use the Positive / Negative switch.");
    return direction.isChecked() ? value : -value;
  }
}
