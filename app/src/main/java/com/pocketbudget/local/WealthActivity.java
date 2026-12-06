package com.pocketbudget.local;

import static com.pocketbudget.local.MainActivity.*;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.*;
import java.util.*;

public final class WealthActivity extends Activity {
  private BudgetDb db;
  private WealthStore store;
  private LinearLayout content;
  private int months = 12;
  private int metric = 0;

  @Override
  public void onCreate(Bundle saved) {
    AppAppearance.apply(this);
    super.onCreate(saved);
    db = new BudgetDb(this);
    store = new WealthStore(db);
    if (saved != null) {
      months = saved.getInt("months", 12);
      metric = saved.getInt("metric", 0);
    }
    if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0)
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    render();
  }

  @Override
  protected void onDestroy() {
    db.close();
    super.onDestroy();
  }

  @Override
  protected void onSaveInstanceState(Bundle saved) {
    super.onSaveInstanceState(saved);
    saved.putInt("months", months);
    saved.putInt("metric", metric);
  }

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private LinearLayout col() {
    LinearLayout l = new LinearLayout(this);
    l.setOrientation(LinearLayout.VERTICAL);
    return l;
  }

  private LinearLayout row() {
    LinearLayout l = new LinearLayout(this);
    l.setGravity(Gravity.CENTER_VERTICAL);
    return l;
  }

  private GradientDrawable background(int color, int radius) {
    GradientDrawable d = new GradientDrawable();
    d.setColor(color);
    d.setCornerRadius(dp(radius));
    return d;
  }

  private TextView text(String value, int size, int color, boolean bold) {
    TextView t = new TextView(this);
    t.setText(value);
    t.setTextSize(size);
    t.setTextColor(color);
    t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
    t.setPadding(0, dp(4), 0, dp(4));
    t.setFontFeatureSettings("tnum");
    return t;
  }

  private String money(long value) {
    NumberFormat f = NumberFormat.getCurrencyInstance();
    f.setCurrency(Currency.getInstance(db.currency()));
    return f.format(java.math.BigDecimal.valueOf(value, 2));
  }

  private Button button(String label, boolean primary, Runnable action) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextSize(14);
    b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
    b.setTextColor(primary ? Color.WHITE : ACCENT);
    b.setStateListAnimator(null);
    b.setElevation(0);
    b.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x22c2410c),
            background(primary ? ACCENT_FILL : ACCENT_SOFT, 12),
            null));
    b.setMinHeight(dp(48));
    b.setPadding(dp(12), dp(4), dp(12), dp(4));
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(0, dp(8), 0, dp(8));
    b.setLayoutParams(p);
    b.setOnClickListener(v -> action.run());
    return b;
  }

  private LinearLayout card() {
    LinearLayout l = col();
    l.setPadding(dp(18), dp(16), dp(18), dp(16));
    GradientDrawable bg = background(SURFACE, 18);
    bg.setStroke(dp(1), LINE);
    l.setBackground(bg);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
    p.setMargins(0, 0, 0, dp(14));
    content.addView(l, p);
    return l;
  }

  private void render() {
    LinearLayout root = col();
    root.setBackgroundColor(BG);
    root.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i;
        });
    LinearLayout top = row();
    top.setPadding(dp(20), dp(10), dp(20), dp(10));
    Button back = button("‹  Overview", false, this::finish);
    back.setBackground(
        new RippleDrawable(
            ColorStateList.valueOf(0x22c2410c), background(Color.TRANSPARENT, 12), null));
    top.addView(back, new LinearLayout.LayoutParams(-2, dp(48)));
    root.addView(top);
    ScrollView scroll = new ScrollView(this);
    content = col();
    content.setPadding(dp(20), dp(8), dp(20), dp(28));
    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    root.requestApplyInsets();
    content.addView(text("Net worth", 32, INK, true));
    content.addView(text("Assets, debt, and the bigger picture", 14, MUTED, false));
    WealthStore.Snapshot now = store.snapshot(LocalDate.now().toString());
    LinearLayout hero = card();
    GradientDrawable heroBackground =
        new GradientDrawable(
            GradientDrawable.Orientation.TL_BR, new int[] {HERO, MainActivity.INK_2});
    heroBackground.setCornerRadius(dp(22));
    hero.setBackground(heroBackground);
    hero.addView(text("TOTAL NET WORTH  ·  " + db.currency(), 11, MainActivity.ON_DARK, true));
    TextView netFigure = text(money(now.net()), 36, Color.WHITE, true);
    netFigure.setMaxLines(1);
    netFigure.setAutoSizeTextTypeUniformWithConfiguration(
        10, 36, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
    hero.addView(netFigure);
    LinearLayout summary = row();
    summary.setOrientation(LinearLayout.VERTICAL);
    LinearLayout assets = col(), debts = col();
    assets.addView(text("Assets", 12, MainActivity.ON_DARK, false));
    assets.addView(text(money(now.assets()), 18, Color.WHITE, true));
    debts.addView(text("Liabilities", 12, MainActivity.ON_DARK, false));
    debts.addView(text(money(now.liabilities), 18, MainActivity.ON_DARK_RED, true));
    summary.addView(assets, new LinearLayout.LayoutParams(-1, -2));
    summary.addView(debts, new LinearLayout.LayoutParams(-1, -2));
    hero.addView(summary);
    LinearLayout chart = card();
    chart.addView(text("Balance history", 18, INK, true));
    LinearLayout metrics = row();
    String[] metricLabels = {"Net worth", "Assets", "Debt"};
    for (int i = 0; i < metricLabels.length; i++) {
      final int selectedMetric = i;
      Button b =
          button(
              metricLabels[i],
              i == metric,
              () -> {
                metric = selectedMetric;
                render();
              });
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
      p.setMargins(dp(2), dp(4), dp(2), dp(4));
      metrics.addView(b, p);
    }
    chart.addView(metrics);
    LinearLayout ranges = row();
    for (int n : new int[] {6, 12, 24}) {
      Button b =
          button(
              n + " months",
              n == months,
              () -> {
                months = n;
                render();
              });
      LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, dp(48), 1);
      p.setMargins(dp(2), dp(8), dp(2), dp(8));
      ranges.addView(b, p);
    }
    chart.addView(ranges);
    List<WealthStore.Snapshot> timeline = store.timeline(months);
    TextView selected = text("", 13, INK, true);
    java.util.function.IntConsumer show =
        i -> {
          WealthStore.Snapshot s = timeline.get(i);
          selected.setText(
              s.date
                  + (s.missing > 0
                      ? "\nIncomplete history · " + s.missing + " holdings missing"
                      : "  ·  "
                          + money(
                              metric == 1 ? s.assets() : metric == 2 ? s.liabilities : s.net())));
        };
    show.accept(timeline.size() - 1);
    chart.addView(selected);
    chart.addView(
        new WealthChart(this, timeline, db.currency(), metric, show::accept),
        new LinearLayout.LayoutParams(-1, dp(220)));
    chart.addView(
        text(
            "Tap a point to inspect. Gaps indicate incomplete history. Uses recorded balances, not"
                + " investment returns.",
            12,
            MUTED,
            false));
    LinearLayout breakdown = card();
    breakdown.addView(text("Assets & liabilities", 18, INK, true));
    long max = Math.max(1, Math.max(now.assets(), now.liabilities));
    bar(breakdown, "Cash & budget accounts", now.cash, max, ACCENT);
    bar(breakdown, "Investments", now.investments, max, 0xffe8900c);
    bar(
        breakdown,
        "Estimated property value",
        now.property,
        max,
        AppAppearance.night(this) ? 0xffdca382 : 0xff7c2d12);
    bar(breakdown, "Other assets", now.other, max, 0xffb3a397);
    bar(breakdown, "Total debt", now.liabilities, max, RED);
    content.addView(button("+ Add asset or debt", true, () -> edit(null, null)));
    content.addView(text("Tracked holdings", 20, INK, true));
    content.addView(
        text(
            "Budget accounts are already included. Add only holdings and debts not recorded there."
                + " A property's mortgage belongs to that property, not a second debt entry.",
            13,
            MUTED,
            false));
    if (store.items().isEmpty()) {
      LinearLayout empty = card();
      empty.addView(text("Start with your bigger balances", 18, INK, true));
      empty.addView(
          text(
              "Add an investment account, a loan, or a home with its estimated value and remaining"
                  + " mortgage.",
              14,
              MUTED,
              false));
    }
    for (WealthStore.Item item : store.items()) {
      WealthStore.Valuation v = store.latest(item, LocalDate.now().toString());
      LinearLayout c = card();
      c.addView(text(label(item.kind).toUpperCase(Locale.ROOT), 10, ACCENT, true));
      LinearLayout heading = row();
      heading.addView(text(item.name, 18, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
      heading.addView(text("›", 24, MUTED, false));
      c.addView(heading);
      if (v != null) {
        long net = item.kind.equals("debt") ? -v.value : v.value - v.debt;
        c.addView(
            text(
                money(net) + (item.kind.equals("property") ? " equity" : ""),
                25,
                net < 0 ? RED : INK,
                true));
        if (item.kind.equals("property"))
          c.addView(
              text("Value " + money(v.value) + "  ·  Mortgage " + money(v.debt), 12, MUTED, false));
        c.addView(text("Updated " + v.date, 12, MUTED, false));
      }
      c.setContentDescription(
          item.name + ", " + label(item.kind) + ". View history or update balance.");
      c.setFocusable(true);
      c.setOnClickListener(w -> details(item));
    }
    content.addView(button("Export valuation history CSV", false, this::export));
    content.addView(
        text(
            "Full backups in Files include these holdings and their history. Valuations are"
                + " estimates entered by you; there are no market feeds or bank connections.",
            12,
            MUTED,
            false));
  }

  private void bar(LinearLayout parent, String label, long amount, long max, int color) {
    LinearLayout r = row();
    r.setOrientation(LinearLayout.VERTICAL);
    r.addView(text(label, 12, MUTED, false), new LinearLayout.LayoutParams(-1, -2));
    r.addView(text(money(amount), 13, INK, true));
    parent.addView(r);
    FrameLayout track = new FrameLayout(this);
    track.setBackground(background(LINE, 4));
    View fill = new View(this);
    fill.setBackground(background(color, 4));
    track.addView(fill, new FrameLayout.LayoutParams(0, dp(5)));
    track.addOnLayoutChangeListener(
        (v, l, t, rr, b, ol, ot, or, ob) -> {
          android.view.ViewGroup.LayoutParams p = fill.getLayoutParams();
          int width = (int) ((rr - l) * (double) amount / max);
          if (p.width != width) {
            p.width = width;
            fill.setLayoutParams(p);
          }
        });
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(5));
    p.setMargins(0, dp(2), 0, dp(14));
    parent.addView(track, p);
  }

  private String label(String kind) {
    switch (kind) {
      case "investment":
        return "Investment";
      case "property":
        return "Property";
      case "debt":
        return "Debt";
      default:
        return "Other asset";
    }
  }

  private EditText field(LinearLayout form, String label, String value, boolean number) {
    form.addView(text(label, 12, MUTED, true));
    EditText e = new EditText(this);
    e.setText(value);
    e.setTextSize(16);
    e.setSingleLine(true);
    e.setMinHeight(dp(48));
    if (number)
      e.setInputType(
          android.text.InputType.TYPE_CLASS_NUMBER
              | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
    form.addView(e);
    return e;
  }

  private void dialog(String title, LinearLayout body, String save, Runnable action) {
    ScrollView scroll = new ScrollView(this);
    body.setPadding(dp(20), dp(8), dp(20), dp(20));
    scroll.addView(body);
    AlertDialog d =
        new AlertDialog.Builder(this)
            .setTitle(title)
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton(save, null)
            .create();
    d.setOnShowListener(
        x ->
            d.getButton(-1)
                .setOnClickListener(
                    v -> {
                      try {
                        action.run();
                        d.dismiss();
                      } catch (Exception ex) {
                        error(ex);
                      }
                    }));
    d.show();
  }

  private void edit(WealthStore.Item item, WealthStore.Valuation historical) {
    LinearLayout form = col();
    EditText name = item == null ? field(form, "Name", "", false) : null;
    Spinner type = new Spinner(this);
    String[] kinds = {"investment", "property", "debt", "asset"};
    type.setAdapter(
        new ArrayAdapter<>(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            new String[] {"Investment", "Property", "Debt", "Other asset"}));
    type.setMinimumHeight(dp(48));
    if (item == null) {
      form.addView(text("Type", 12, MUTED, true));
      form.addView(type);
    } else type.setSelection(Arrays.asList(kinds).indexOf(item.kind));
    WealthStore.Valuation current =
        historical != null
            ? historical
            : item == null ? null : store.latest(item, LocalDate.now().toString());
    EditText date =
        field(
            form,
            "Valuation date (YYYY-MM-DD)",
            historical == null ? LocalDate.now().toString() : historical.date,
            false);
    EditText value =
        field(
            form,
            "Value / balance owed (positive amount)",
            current == null ? "" : Finance.decimal(current.value),
            true);
    LinearLayout mortgage = col();
    EditText loan =
        field(
            mortgage,
            "Remaining mortgage balance",
            current == null ? "0.00" : Finance.decimal(current.debt),
            true);
    form.addView(mortgage);
    mortgage.setVisibility(
        kinds[type.getSelectedItemPosition()].equals("property") ? View.VISIBLE : View.GONE);
    type.setOnItemSelectedListener(
        new android.widget.AdapterView.OnItemSelectedListener() {
          public void onNothingSelected(android.widget.AdapterView<?> p) {}

          public void onItemSelected(android.widget.AdapterView<?> p, View v, int pos, long id) {
            mortgage.setVisibility(kinds[pos].equals("property") ? View.VISIBLE : View.GONE);
          }
        });
    EditText note =
        field(form, "Note / valuation source", current == null ? "" : current.note, false);
    form.addView(
        text(
            "One record per date; saving the same date replaces it. For a property, enter its full"
                + " estimated value and outstanding mortgage. Equity is calculated automatically.",
            13,
            MUTED,
            false));
    dialog(
        item == null ? "Add asset or debt" : "Update " + item.name,
        form,
        "Save",
        () -> {
          String kind = item == null ? kinds[type.getSelectedItemPosition()] : item.kind;
          WealthStore.Valuation v =
              new WealthStore.Valuation(
                  Finance.date(date.getText().toString(), "uuuu-MM-dd"),
                  Finance.cents(value.getText().toString(), false),
                  kind.equals("property") ? Finance.cents(loan.getText().toString(), false) : 0,
                  note.getText().toString());
          if (item == null) store.add(name.getText().toString(), kind, v);
          else store.record(item, v);
          render();
        });
  }

  private void details(WealthStore.Item item) {
    LinearLayout body = col();
    body.setPadding(dp(20), dp(8), dp(20), dp(20));
    ScrollView scroll = new ScrollView(this);
    scroll.addView(body);
    AlertDialog dialog =
        new AlertDialog.Builder(this)
            .setTitle(item.name)
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create();
    body.addView(
        button(
            "Update value",
            true,
            () -> {
              dialog.dismiss();
              edit(item, null);
            }));
    body.addView(text("Valuation history · tap to correct", 13, MUTED, false));
    for (WealthStore.Valuation value : store.history(item)) {
      long net = item.kind.equals("debt") ? -value.value : value.value - value.debt;
      Button entry =
          button(
              value.date + "  ·  " + money(net),
              false,
              () -> {
                dialog.dismiss();
                edit(item, value);
              });
      body.addView(entry);
      if (!value.note.isEmpty()) body.addView(text(value.note, 12, MUTED, false));
    }
    body.addView(
        button(
            "Delete holding & history",
            false,
            () ->
                new AlertDialog.Builder(this)
                    .setTitle("Delete " + item.name + "?")
                    .setMessage(
                        "This deletes all its valuations and changes historical net-worth totals."
                            + " It cannot be undone.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton(
                        "Delete",
                        (d, w) -> {
                          store.remove(item);
                          dialog.dismiss();
                          render();
                        })
                    .show()));
    dialog.show();
  }

  private void export() {
    Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
    i.setType("text/csv");
    i.addCategory(Intent.CATEGORY_OPENABLE);
    i.putExtra(Intent.EXTRA_TITLE, "pocket-budget-valuations.csv");
    startActivityForResult(i, 20);
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != 20 || result != RESULT_OK || data == null || data.getData() == null) return;
    try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
      if (out == null) throw new java.io.IOException("Could not open the export file.");
      out.write(store.csv().getBytes(StandardCharsets.UTF_8));
      Toast.makeText(this, "Valuation history exported", Toast.LENGTH_LONG).show();
    } catch (Exception ex) {
      error(ex);
    }
  }

  private void error(Exception ex) {
    new AlertDialog.Builder(this)
        .setTitle("Check your entry")
        .setMessage(ex.getMessage())
        .setPositiveButton("OK", null)
        .show();
  }
}
