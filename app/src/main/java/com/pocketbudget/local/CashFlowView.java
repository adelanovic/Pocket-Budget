package com.pocketbudget.local;

import android.content.Context;
import android.graphics.*;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import com.pocketbudget.local.CashFlowData.Node;
import java.util.*;
import java.util.function.LongFunction;

/**
 * Sankey-style month flow: sources → budget accounts → uses. Native Canvas only.
 *
 * <p>Ribbon thickness is proportional to amount on both ends; the center bar is the exact total.
 * Side columns add spacing and reserve label room, so the ribbons fan out rather than distorting
 * values. Flows too small to see are drawn at a 2dp minimum and still labelled with their value.
 * Colors are read from the live palette at draw time so night mode applies without a restart.
 */
final class CashFlowView extends View {
  interface Selection {
    void select(Node node);
  }

  private static final int[] CATEGORY_LIGHT = {
    0xff0a0a0a, 0xffb8892e, 0xff5c5c5c, 0xff8a6a2a, 0xff8f8f8f, 0xff3d3d3d, 0xffc9a865
  };
  private static final int[] CATEGORY_DARK = {
    0xfff2f2f2, 0xffe2c07a, 0xffa3a3a3, 0xffc9a24f, 0xff6e6e6e, 0xffd6d6d6, 0xfff0dcae
  };

  private final CashFlowData.Result data;
  private final LongFunction<String> money;
  private final Selection selection;
  private final boolean night;
  private final float dp;
  private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
  private final TextPaint label = new TextPaint(Paint.ANTI_ALIAS_FLAG),
      value = new TextPaint(Paint.ANTI_ALIAS_FLAG),
      header = new TextPaint(Paint.ANTI_ALIAS_FLAG);
  private final Path path = new Path();
  private final List<Node> left, right;
  private float[] leftTop, leftHeight, leftSlot, rightTop, rightHeight, rightSlot;
  private float centerTop, scale;
  private Node selected;
  private int focusIndex = -1;

  CashFlowView(
      Context context,
      CashFlowData.Result data,
      LongFunction<String> money,
      boolean night,
      Selection selection) {
    super(context);
    this.data = data;
    this.money = money;
    this.selection = selection;
    this.night = night;
    dp = getResources().getDisplayMetrics().density;
    left = data.sources;
    right = data.uses;
    float sp =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP, 1, getResources().getDisplayMetrics());
    label.setTextSize(12 * sp);
    label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    value.setTextSize(12 * sp);
    value.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
    value.setFontFeatureSettings("tnum");
    header.setTextSize(10 * sp);
    header.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    header.setLetterSpacing(0.09f);
    setFocusable(true);
    setClickable(true);
    setContentDescription(describe());
  }

  /** Spoken summary; the full list is rendered as text beneath the diagram. */
  private String describe() {
    if (data.empty()) return "No budget account activity this month.";
    StringBuilder s =
        new StringBuilder("Cash flow diagram. Money in, total " + money.apply(data.total()) + ": ");
    for (Node n : left) s.append(n.label).append(' ').append(money.apply(n.amount)).append(". ");
    s.append("Money out: ");
    for (Node n : right) s.append(n.label).append(' ').append(money.apply(n.amount)).append(". ");
    s.append("Tap a flow to inspect it.");
    return s.toString();
  }

  private int color(Node n) {
    return color(data, n, night);
  }

  /** Node color from the live palette; categories cycle a neutral and gold ramp in list order. */
  static int color(CashFlowData.Result data, Node n, boolean night) {
    switch (n.role) {
      case CashFlowData.CATEGORY:
        int index = 0;
        for (Node other : data.uses) {
          if (other == n) break;
          if (other.role == CashFlowData.CATEGORY) index++;
        }
        int[] palette = night ? CATEGORY_DARK : CATEGORY_LIGHT;
        return palette[index % palette.length];
      case CashFlowData.INCOME:
        return MainActivity.GREEN;
      case CashFlowData.REFUNDS:
        return blend(MainActivity.GREEN, MainActivity.SURFACE, 0.35f);
      case CashFlowData.SAVINGS:
        return night ? 0xff5fd4c0 : 0xff0f766e;
      case CashFlowData.FROM_SAVINGS:
      case CashFlowData.REVIEW:
        return MainActivity.AMBER;
      case CashFlowData.FROM_DEBT:
      case CashFlowData.TO_DEBT:
      case CashFlowData.DRAWN:
      case CashFlowData.OPENING_OWED:
        return MainActivity.RED;
      case CashFlowData.KEPT:
        return night ? 0xff8ab8f0 : 0xff2b5f9e;
      default:
        return MainActivity.MUTED;
    }
  }

  static int blend(int a, int b, float t) {
    int ar = (a >> 16) & 0xff, ag = (a >> 8) & 0xff, ab = a & 0xff;
    int br = (b >> 16) & 0xff, bg = (b >> 8) & 0xff, bb = b & 0xff;
    return 0xff000000
        | Math.round(ar + (br - ar) * t) << 16
        | Math.round(ag + (bg - ag) * t) << 8
        | Math.round(ab + (bb - ab) * t);
  }

  private float headerHeight() {
    return 28 * dp;
  }

  private float slotMin() {
    return 40 * dp;
  }

  private float gap() {
    return 8 * dp;
  }

  private float centerHeight() {
    return Math.max(200 * dp, Math.min(320 * dp, 48 * dp * Math.max(left.size(), right.size())));
  }

  /** Lays out one column; returns its total height. */
  private float column(List<Node> nodes, float[] top, float[] height, float[] slot) {
    float y = 0;
    for (int i = 0; i < nodes.size(); i++) {
      height[i] = Math.max(2 * dp, nodes.get(i).amount * scale);
      slot[i] = Math.max(height[i], slotMin());
      top[i] = y + (slot[i] - height[i]) / 2; // bar centered in its label slot
      y += slot[i] + (i + 1 < nodes.size() ? gap() : 0);
    }
    return y;
  }

  private float layout() {
    long total = Math.max(1, data.total());
    float center = centerHeight();
    scale = center / total;
    leftTop = new float[left.size()];
    leftHeight = new float[left.size()];
    leftSlot = new float[left.size()];
    rightTop = new float[right.size()];
    rightHeight = new float[right.size()];
    rightSlot = new float[right.size()];
    float lh = column(left, leftTop, leftHeight, leftSlot);
    float rh = column(right, rightTop, rightHeight, rightSlot);
    float tallest = Math.max(center, Math.max(lh, rh));
    float base = headerHeight();
    shift(leftTop, base + (tallest - lh) / 2);
    shift(rightTop, base + (tallest - rh) / 2);
    centerTop = base + (tallest - center) / 2;
    return base + tallest + 34 * dp;
  }

  private static void shift(float[] values, float by) {
    for (int i = 0; i < values.length; i++) values[i] += by;
  }

  @Override
  protected void onMeasure(int widthSpec, int heightSpec) {
    int width = MeasureSpec.getSize(widthSpec);
    int height = data.empty() ? Math.round(120 * dp) : Math.round(layout());
    setMeasuredDimension(width, height);
  }

  private float labelWidth() {
    return Math.min(150 * dp, getWidth() * 0.32f);
  }

  private float barWidth() {
    return 10 * dp;
  }

  private float leftBar() {
    return labelWidth() + 6 * dp;
  }

  private float rightBar() {
    return getWidth() - labelWidth() - 6 * dp - barWidth();
  }

  private float centerBarWidth() {
    return 16 * dp;
  }

  private float centerX() {
    return (leftBar() + barWidth() + rightBar()) / 2 - centerBarWidth() / 2;
  }

  @Override
  protected void onDraw(Canvas c) {
    if (scale == 0 && !data.empty()) layout();
    if (data.empty()) {
      value.setColor(MainActivity.MUTED);
      value.setTextAlign(Paint.Align.CENTER);
      c.drawText("No budget account activity this month", getWidth() / 2f, 60 * dp, value);
      value.setTextAlign(Paint.Align.LEFT);
      return;
    }
    float bw = barWidth(), cx = centerX(), cw = centerBarWidth();
    // Ribbons first, so bars sit on top.
    float y = centerTop;
    for (int i = 0; i < left.size(); i++) {
      float h = left.get(i).amount * scale;
      ribbon(c, left.get(i), leftBar() + bw, leftTop[i], leftHeight[i], cx, y, Math.max(h, 2 * dp));
      y += h;
    }
    y = centerTop;
    for (int i = 0; i < right.size(); i++) {
      float h = right.get(i).amount * scale;
      ribbon(c, right.get(i), cx + cw, y, Math.max(h, 2 * dp), rightBar(), rightTop[i], rightHeight[i]);
      y += h;
    }
    // Center pool.
    fill.setColor(MainActivity.ACCENT);
    c.drawRoundRect(cx, centerTop, cx + cw, centerTop + centerHeight(), 4 * dp, 4 * dp, fill);
    // Nodes and labels.
    for (int i = 0; i < left.size(); i++) node(c, left.get(i), leftBar(), leftTop[i], leftHeight[i], leftSlot[i], true);
    for (int i = 0; i < right.size(); i++)
      node(c, right.get(i), rightBar(), rightTop[i], rightHeight[i], rightSlot[i], false);
    // Headers and center total.
    header.setColor(MainActivity.MUTED);
    header.setTextAlign(Paint.Align.RIGHT);
    c.drawText("MONEY IN", leftBar() + bw, 14 * dp, header);
    header.setTextAlign(Paint.Align.LEFT);
    c.drawText("MONEY OUT", rightBar(), 14 * dp, header);
    header.setTextAlign(Paint.Align.CENTER);
    c.drawText("BUDGET", cx + cw / 2, 14 * dp, header);
    header.setTextAlign(Paint.Align.LEFT);
    value.setColor(MainActivity.INK);
    value.setTextAlign(Paint.Align.CENTER);
    value.setFakeBoldText(true);
    c.drawText(
        money.apply(data.total()), cx + cw / 2, centerTop + centerHeight() + 20 * dp, value);
    value.setFakeBoldText(false);
    value.setTextAlign(Paint.Align.LEFT);
  }

  private int ribbonAlpha(Node n) {
    if (selected == null) return night ? 0x66 : 0x52;
    return selected == n ? (night ? 0xb0 : 0x99) : 0x1c;
  }

  private void ribbon(Canvas c, Node n, float x1, float y1, float h1, float x2, float y2, float h2) {
    float mid = (x1 + x2) / 2;
    path.reset();
    path.moveTo(x1, y1);
    path.cubicTo(mid, y1, mid, y2, x2, y2);
    path.lineTo(x2, y2 + h2);
    path.cubicTo(mid, y2 + h2, mid, y1 + h1, x1, y1 + h1);
    path.close();
    fill.setColor((color(n) & 0x00ffffff) | (ribbonAlpha(n) << 24));
    c.drawPath(path, fill);
  }

  private void node(Canvas c, Node n, float x, float top, float h, float slot, boolean leftSide) {
    boolean dim = selected != null && selected != n;
    int color = color(n);
    fill.setColor(dim ? blend(color, MainActivity.SURFACE, 0.6f) : color);
    c.drawRoundRect(x, top, x + barWidth(), top + h, 3 * dp, 3 * dp, fill);
    float lw = labelWidth();
    float textX = leftSide ? x - 6 * dp : x + barWidth() + 6 * dp;
    Paint.Align align = leftSide ? Paint.Align.RIGHT : Paint.Align.LEFT;
    float mid = top + h / 2;
    label.setTextAlign(align);
    value.setTextAlign(align);
    label.setColor(dim ? MainActivity.MUTED : MainActivity.INK);
    value.setColor(MainActivity.MUTED);
    label.setFakeBoldText(selected == n);
    // "Group / Category" names from YNAB: the diagram shows the category; the full name is in
    // the tap detail and the breakdown list.
    String shown = n.label.contains(" / ") ? n.label.substring(n.label.lastIndexOf(" / ") + 3) : n.label;
    CharSequence name = TextUtils.ellipsize(shown, label, lw - 4 * dp, TextUtils.TruncateAt.END);
    c.drawText(name, 0, name.length(), textX, mid - 2 * dp, label);
    long total = Math.max(1, data.total());
    String figure = money.apply(n.amount) + "  " + percent(n.amount, total);
    CharSequence fig = TextUtils.ellipsize(figure, value, lw - 4 * dp, TextUtils.TruncateAt.END);
    c.drawText(fig, 0, fig.length(), textX, mid + 13 * dp, value);
    label.setFakeBoldText(false);
    label.setTextAlign(Paint.Align.LEFT);
    value.setTextAlign(Paint.Align.LEFT);
  }

  static String percent(long part, long total) {
    double p = part * 100.0 / total;
    return p > 0 && p < 1 ? "<1%" : Math.round(p) + "%";
  }

  private Node hit(float x, float y) {
    boolean leftSide = x < getWidth() / 2f;
    List<Node> nodes = leftSide ? left : right;
    float[] top = leftSide ? leftTop : rightTop, slot = leftSide ? leftSlot : rightSlot;
    if (top == null) return null;
    float[] height = leftSide ? leftHeight : rightHeight;
    for (int i = 0; i < nodes.size(); i++) {
      float center = top[i] + height[i] / 2, reach = (slot[i] + gap()) / 2;
      if (y >= center - reach && y <= center + reach) return nodes.get(i);
    }
    return null;
  }

  private void choose(Node n) {
    selected = selected == n ? null : n;
    invalidate();
    if (selection != null) selection.select(selected);
  }

  @Override
  public boolean onTouchEvent(MotionEvent e) {
    if (data.empty()) return false;
    if (e.getAction() == MotionEvent.ACTION_DOWN) return true;
    if (e.getAction() == MotionEvent.ACTION_UP) {
      Node n = hit(e.getX(), e.getY());
      if (n != null) {
        choose(n);
        performClick();
      }
      return true;
    }
    return super.onTouchEvent(e);
  }

  @Override
  public boolean performClick() {
    return super.performClick();
  }

  /** D-pad / keyboard: step through every flow. */
  @Override
  public boolean onKeyDown(int keyCode, KeyEvent event) {
    int count = left.size() + right.size();
    if (count == 0) return super.onKeyDown(keyCode, event);
    if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
      int step = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : -1;
      focusIndex = ((focusIndex + step) % count + count) % count;
      Node n = focusIndex < left.size() ? left.get(focusIndex) : right.get(focusIndex - left.size());
      selected = null;
      choose(n);
      announceForAccessibility(n.label + " " + money.apply(n.amount));
      return true;
    }
    return super.onKeyDown(keyCode, event);
  }

  Node selected() {
    return selected;
  }
}
