package com.thankmelater.app;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.util.*;

/**
 * Month columns drawn locally: one or two series side by side, growing from a zero baseline so
 * negative months drop below it. Tap, drag or use the arrow keys to inspect a month; the screen
 * shows that month's figures in text above the chart. No charting SDK.
 */
final class ColumnChart extends View {
  interface Selection {
    void select(int index);
  }

  static final class Series {
    final String name;
    final long[] values;
    final int color, negativeColor;

    /** {@code negativeColor} paints values below zero (a diverging series); else {@code color}. */
    Series(String name, long[] values, int color, int negativeColor) {
      this.name = name;
      this.values = values;
      this.color = color;
      this.negativeColor = negativeColor;
    }
  }

  private final String[] labels;
  private final List<Series> series;
  private final Selection selection;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final float density;
  private int selected;

  ColumnChart(
      Context context,
      String[] labels,
      List<Series> series,
      int selected,
      String description,
      Selection selection) {
    super(context);
    this.labels = labels;
    this.series = series;
    this.selection = selection;
    this.selected = selected;
    density = getResources().getDisplayMetrics().density;
    setFocusable(true);
    setClickable(true);
    setContentDescription(description);
  }

  private float px(float n) {
    return n * density;
  }

  /** A tidy step (1, 2 or 5 × 10ⁿ) so the axis reads in round numbers. */
  static long niceStep(long range, int ticks) {
    double raw = Math.max(1, range) / (double) ticks;
    double power = Math.pow(10, Math.floor(Math.log10(raw)));
    double unit = raw / power;
    double nice = unit <= 1 ? 1 : unit <= 2 ? 2 : unit <= 5 ? 5 : 10;
    return Math.max(1, Math.round(nice * power));
  }

  static String compact(long cents) {
    double n = cents / 100.0, a = Math.abs(n);
    if (a >= 1_000_000)
      return trim(String.format(Locale.getDefault(), "%.1f", n / 1_000_000)) + "M";
    if (a >= 10_000) return String.format(Locale.getDefault(), "%.0fK", n / 1000);
    if (a >= 1000) return trim(String.format(Locale.getDefault(), "%.1f", n / 1000)) + "K";
    return String.format(Locale.getDefault(), "%.0f", n);
  }

  private static String trim(String s) {
    return s.endsWith("0") && s.contains(".") ? s.substring(0, s.length() - 2) : s;
  }

  private float plotLeft() {
    return px(44);
  }

  private float plotRight() {
    return getWidth() - px(4);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    int n = labels.length;
    if (n == 0) return;
    long max = 0, min = 0;
    for (Series s : series)
      for (long v : s.values) {
        max = Math.max(max, v);
        min = Math.min(min, v);
      }
    long step = niceStep(max - min, 4);
    long top = (long) Math.ceil(max / (double) step) * step;
    long bottom = (long) Math.floor(min / (double) step) * step;
    if (top == bottom) top = bottom + step;
    float left = plotLeft(), right = plotRight(), y0 = px(10), y1 = getHeight() - px(26);
    paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    paint.setTextSize(px(11));
    paint.setFontFeatureSettings("tnum");
    // Hairline, solid, recessive grid; the zero line a step stronger.
    for (long v = bottom; v <= top; v += step) {
      float y = y(v, bottom, top, y0, y1);
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth(v == 0 ? px(1.2f) : px(1));
      paint.setColor(v == 0 ? MainActivity.MUTED & 0x80ffffff : MainActivity.LINE);
      canvas.drawLine(left, y, right, y, paint);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(MainActivity.MUTED);
      String tick = compact(v);
      canvas.drawText(tick, Math.max(0, left - px(6) - paint.measureText(tick)), y + px(4), paint);
    }
    float slot = (right - left) / n;
    // The inspected month gets a quiet band behind its columns.
    paint.setColor(MainActivity.LINE & 0x80ffffff);
    canvas.drawRoundRect(
        left + slot * selected + px(1), y0, left + slot * (selected + 1) - px(1), y1, px(6), px(6), paint);
    int k = series.size();
    float gap = px(2);
    float bar = Math.min(px(24), (slot * 0.7f - gap * (k - 1)) / k);
    float groupWidth = bar * k + gap * (k - 1);
    float zero = y(0, bottom, top, y0, y1);
    for (int i = 0; i < n; i++) {
      float x = left + slot * i + (slot - groupWidth) / 2;
      for (int j = 0; j < k; j++) {
        Series s = series.get(j);
        long v = s.values[i];
        if (v == 0) continue;
        float end = y(v, bottom, top, y0, y1);
        paint.setColor(v < 0 ? s.negativeColor : s.color);
        drawColumn(canvas, x + j * (bar + gap), zero, end, bar);
      }
    }
    // Month labels: every one when they fit, otherwise evenly thinned, always the last.
    paint.setColor(MainActivity.MUTED);
    float widest = 0;
    for (String l : labels) widest = Math.max(widest, paint.measureText(l));
    int every = Math.max(1, (int) Math.ceil((widest + px(8)) / slot));
    for (int i = n - 1; i >= 0; i -= every) {
      String l = labels[i];
      float w = paint.measureText(l);
      float cx = left + slot * (i + 0.5f);
      paint.setColor(i == selected ? MainActivity.INK : MainActivity.MUTED);
      canvas.drawText(
          l, Math.max(0, Math.min(getWidth() - w, cx - w / 2)), getHeight() - px(8), paint);
    }
  }

  private static float y(long v, long bottom, long top, float y0, float y1) {
    return (float) (y1 - (v - bottom) / (double) (top - bottom) * (y1 - y0));
  }

  /** A column with a 4dp rounded data end and a square end on the zero line. */
  private void drawColumn(Canvas canvas, float x, float zero, float end, float width) {
    float r = Math.min(px(4), Math.min(width / 2, Math.abs(zero - end)));
    Path p = new Path();
    if (end < zero) { // grows up
      p.moveTo(x, zero);
      p.lineTo(x, end + r);
      p.quadTo(x, end, x + r, end);
      p.lineTo(x + width - r, end);
      p.quadTo(x + width, end, x + width, end + r);
      p.lineTo(x + width, zero);
    } else { // grows down
      p.moveTo(x, zero);
      p.lineTo(x, end - r);
      p.quadTo(x, end, x + r, end);
      p.lineTo(x + width - r, end);
      p.quadTo(x + width, end, x + width, end - r);
      p.lineTo(x + width, zero);
    }
    p.close();
    paint.setStyle(Paint.Style.FILL);
    canvas.drawPath(p, paint);
  }

  private void pick(int index) {
    index = Math.max(0, Math.min(labels.length - 1, index));
    if (index == selected) return;
    selected = index;
    selection.select(index);
    invalidate();
  }

  private float downX, downY;
  private boolean dragging;

  private int at(float x) {
    float slot = (plotRight() - plotLeft()) / labels.length;
    return (int) Math.floor((x - plotLeft()) / slot);
  }

  /**
   * A tap picks a month and a sideways drag scrubs across months. Vertical swipes are left to the
   * page, so the chart never traps scrolling.
   */
  @Override
  public boolean onTouchEvent(MotionEvent event) {
    switch (event.getActionMasked()) {
      case MotionEvent.ACTION_DOWN:
        downX = event.getX();
        downY = event.getY();
        dragging = false;
        return true;
      case MotionEvent.ACTION_MOVE:
        float dx = Math.abs(event.getX() - downX), dy = Math.abs(event.getY() - downY);
        int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
        if (!dragging && dx > slop && dx > dy) {
          dragging = true;
          getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging) pick(at(event.getX()));
        return true;
      case MotionEvent.ACTION_UP:
        if (!dragging) pick(at(event.getX()));
        dragging = false;
        performClick();
        return true;
      case MotionEvent.ACTION_CANCEL:
        dragging = false;
        return true;
      default:
        return super.onTouchEvent(event);
    }
  }

  @Override
  public boolean performClick() {
    super.performClick();
    return true;
  }

  @Override
  public boolean onKeyDown(int keyCode, KeyEvent event) {
    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
      pick(selected + (keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1));
      return true;
    }
    return super.onKeyDown(keyCode, event);
  }
}
