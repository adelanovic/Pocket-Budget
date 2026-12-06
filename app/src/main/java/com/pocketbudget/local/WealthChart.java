package com.pocketbudget.local;

import android.content.Context;
import android.graphics.*;
import android.view.*;
import java.text.NumberFormat;
import java.util.*;

/** Local, touch-inspectable chart. No network, WebView, or charting SDK. */
public final class WealthChart extends View {
  public interface Selection {
    void select(int index);
  }

  private final List<WealthStore.Snapshot> data;
  private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final String currency;
  private final Selection selection;
  private final int metric;
  private int selected;
  private final float density;
  private final DashPathEffect dash;

  public WealthChart(
      Context context,
      List<WealthStore.Snapshot> data,
      String currency,
      int metric,
      Selection selection) {
    super(context);
    this.data = data;
    this.currency = currency;
    this.selection = selection;
    this.metric = metric;
    selected = data.size() - 1;
    density = getResources().getDisplayMetrics().density;
    dash = new DashPathEffect(new float[] {px(3), px(4)}, 0);
    setFocusable(true);
    setClickable(true);
    setContentDescription(
        (metric == 1 ? "Asset" : metric == 2 ? "Debt" : "Net worth")
            + " history. Tap the chart to inspect a month. "
            + description());
  }

  private long value(WealthStore.Snapshot s) {
    return metric == 1 ? s.assets() : metric == 2 ? s.liabilities : s.net();
  }

  private String description() {
    StringBuilder s = new StringBuilder();
    for (WealthStore.Snapshot p : data)
      s.append(p.date)
          .append(": ")
          .append(p.missing > 0 ? "Incomplete records" : format(value(p)))
          .append(". ");
    return s.toString();
  }

  private String format(long cents) {
    NumberFormat f = NumberFormat.getCurrencyInstance();
    f.setCurrency(Currency.getInstance(currency));
    return f.format(java.math.BigDecimal.valueOf(cents, 2));
  }

  private float px(float n) {
    return n * density;
  }

  private String compact(double cents) {
    double n = cents / 100;
    return String.format(
        Locale.getDefault(),
        Math.abs(n) >= 1e6 ? "%.1fm" : Math.abs(n) >= 1000 ? "%.0fk" : "%.0f",
        Math.abs(n) >= 1e6 ? n / 1e6 : Math.abs(n) >= 1000 ? n / 1000 : n);
  }

  @Override
  protected void onDraw(Canvas canvas) {
    super.onDraw(canvas);
    if (data.isEmpty()) return;
    float left = px(53), right = getWidth() - px(12), top = px(20), bottom = getHeight() - px(32);
    long min = Long.MAX_VALUE, max = Long.MIN_VALUE;
    int firstComplete = 0;
    while (firstComplete < data.size() && data.get(firstComplete).missing > 0) firstComplete++;
    for (WealthStore.Snapshot point : data) {
      if (point.missing > 0) continue;
      min = Math.min(min, value(point));
      max = Math.max(max, value(point));
    }
    if (min == Long.MAX_VALUE) {
      min = 0;
      max = 0;
    }
    double spread = Math.max(10000, (double) max - min),
        low = min - spread * .12,
        high = max + spread * .12;
    paint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    paint.setTextSize(px(11));
    paint.setStrokeWidth(px(1));
    for (int i = 0; i < 4; i++) {
      float y = top + (bottom - top) * i / 3;
      paint.setColor(MainActivity.LINE);
      // Baseline solid, interior gridlines dashed so the series stays the loudest thing.
      paint.setPathEffect(i == 3 ? null : dash);
      canvas.drawLine(left, y, right, y, paint);
      paint.setPathEffect(null);
      paint.setColor(MainActivity.MUTED);
      String tick = compact(high - (high - low) * i / 3);
      canvas.drawText(
          tick, Math.max(0, left - px(8) - paint.measureText(tick)), y + px(4), paint);
    }
    float[] xs = new float[data.size()], ys = new float[data.size()];
    Path path = new Path();
    for (int i = 0; i < data.size(); i++) {
      xs[i] = left + (right - left) * i / Math.max(1, data.size() - 1);
      ys[i] = (float) (bottom - (value(data.get(i)) - low) / (high - low) * (bottom - top));
      if (i == firstComplete) path.moveTo(xs[i], ys[i]);
      else if (i > firstComplete) path.lineTo(xs[i], ys[i]);
    }
    Path fill = new Path(path);
    fill.lineTo(right, bottom);
    fill.lineTo(firstComplete < data.size() ? xs[firstComplete] : right, bottom);
    fill.close();
    int series = (metric == 2 ? MainActivity.RED : MainActivity.ACCENT_BRIGHT) & 0x00ffffff;
    paint.setShader(
        new LinearGradient(0, top, 0, bottom, series | 0x47000000, series, Shader.TileMode.CLAMP));
    paint.setStyle(Paint.Style.FILL);
    canvas.drawPath(fill, paint);
    paint.setShader(null);
    paint.setColor(metric == 2 ? MainActivity.RED : MainActivity.ACCENT);
    paint.setStyle(Paint.Style.STROKE);
    paint.setStrokeWidth(px(2.5f));
    paint.setStrokeJoin(Paint.Join.ROUND);
    paint.setStrokeCap(Paint.Cap.ROUND);
    canvas.drawPath(path, paint);
    paint.setStyle(Paint.Style.FILL);
    paint.setColor(MainActivity.MUTED & 0x66ffffff);
    paint.setStrokeWidth(px(1));
    paint.setPathEffect(dash);
    canvas.drawLine(xs[selected], top, xs[selected], bottom, paint);
    paint.setPathEffect(null);
    if (data.get(selected).missing == 0) {
      int seriesColor = metric == 2 ? MainActivity.RED : MainActivity.ACCENT;
      paint.setColor((seriesColor & 0x00ffffff) | 0x33000000);
      canvas.drawCircle(xs[selected], ys[selected], px(11), paint);
      paint.setColor(seriesColor);
      canvas.drawCircle(xs[selected], ys[selected], px(5.5f), paint);
      paint.setColor(MainActivity.SURFACE);
      canvas.drawCircle(xs[selected], ys[selected], px(2.5f), paint);
    }
    if (firstComplete > 0) {
      paint.setColor(MainActivity.MUTED);
      canvas.drawText("Incomplete records", left + px(4), top + px(16), paint);
    }
    paint.setColor(MainActivity.MUTED);
    int[] ticks = {0, data.size() / 2, data.size() - 1};
    for (int i : ticks) {
      String label =
          java.time.LocalDate.parse(data.get(i).date)
              .format(java.time.format.DateTimeFormatter.ofPattern("MMM yy"));
      float width = paint.measureText(label);
      canvas.drawText(
          label,
          Math.max(0, Math.min(getWidth() - width, xs[i] - width / 2)),
          getHeight() - px(7),
          paint);
    }
  }

  @Override
  public boolean onTouchEvent(android.view.MotionEvent event) {
    if (event.getAction() == MotionEvent.ACTION_DOWN
        || event.getAction() == MotionEvent.ACTION_MOVE
        || event.getAction() == MotionEvent.ACTION_UP) {
      selected =
          Math.max(
              0,
              Math.min(
                  data.size() - 1,
                  Math.round((event.getX() - px(53)) / (getWidth() - px(65)) * (data.size() - 1))));
      selection.select(selected);
      invalidate();
      if (event.getAction() == MotionEvent.ACTION_UP) performClick();
      return true;
    }
    return super.onTouchEvent(event);
  }

  @Override
  public boolean performClick() {
    super.performClick();
    announceForAccessibility(
        data.get(selected).date
            + ", "
            + (data.get(selected).missing > 0
                ? "Incomplete records"
                : format(value(data.get(selected)))));
    return true;
  }

  @Override
  public boolean onKeyDown(int keyCode, android.view.KeyEvent event) {
    if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
      selected =
          Math.max(
              0,
              Math.min(
                  data.size() - 1, selected + (keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1)));
      selection.select(selected);
      invalidate();
      performClick();
      return true;
    }
    return super.onKeyDown(keyCode, event);
  }
}
