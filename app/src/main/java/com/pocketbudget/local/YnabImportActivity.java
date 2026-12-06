package com.pocketbudget.local;

import android.app.*;
import android.content.*;
import android.content.pm.ApplicationInfo;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.*;
import android.widget.*;
import java.io.InputStream;
import java.util.*;

/** File-only migration: the system picker grants access only to the selected exports. */
public final class YnabImportActivity extends Activity {
  private LinearLayout content;
  private YnabImport.Sources source;
  private final Map<String, Spinner> types = new LinkedHashMap<>();
  private static final String[] KINDS = {"budget", "investment", "debt", "asset"};
  private Spinner dates;
  private CheckBox comma, assignments;
  private boolean busy;
  private final Map<String, String> selectedKinds = new LinkedHashMap<>();
  private int selectedDate;
  private boolean decimalComma;
  private boolean includeAssignments = true;

  private static final class ImportState {
    YnabImport.Sources source;
    Map<String, String> kinds;
    int date;
    boolean comma, assignments;
  }

  @Override
  public void onCreate(Bundle saved) {
    AppAppearance.apply(this);
    super.onCreate(saved);
    if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0)
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    ImportState retained = (ImportState) getLastNonConfigurationInstance();
    if (retained != null) {
      source = retained.source;
      selectedKinds.putAll(retained.kinds);
      selectedDate = retained.date;
      decimalComma = retained.comma;
      includeAssignments = retained.assignments;
    }
    configure();
  }

  @Override
  public Object onRetainNonConfigurationInstance() {
    if (dates != null) {
      selectedDate = dates.getSelectedItemPosition();
      decimalComma = comma.isChecked();
      includeAssignments = assignments.isChecked();
      for (Map.Entry<String, Spinner> e : types.entrySet())
        selectedKinds.put(e.getKey(), KINDS[e.getValue().getSelectedItemPosition()]);
    }
    ImportState state = new ImportState();
    state.source = source;
    state.kinds = new LinkedHashMap<>(selectedKinds);
    state.date = selectedDate;
    state.comma = decimalComma;
    state.assignments = includeAssignments;
    return state;
  }

  private int dp(int n) {
    return Math.round(n * getResources().getDisplayMetrics().density);
  }

  private void screen(String title) {
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    scroll.setBackgroundColor(MainActivity.BG);
    scroll.setOnApplyWindowInsetsListener(
        (v, i) -> {
          v.setPadding(
              i.getSystemWindowInsetLeft(),
              i.getSystemWindowInsetTop(),
              i.getSystemWindowInsetRight(),
              i.getSystemWindowInsetBottom());
          return i;
        });
    content = new LinearLayout(this);
    content.setOrientation(LinearLayout.VERTICAL);
    content.setPadding(dp(22), dp(16), dp(22), dp(24));
    scroll.addView(content);
    setContentView(scroll);
    button(
        "Back",
        () -> {
          if (!busy) finish();
        });
    text(title, 26, MainActivity.INK);
  }

  private void text(String value, int size, int color) {
    TextView v = new TextView(this);
    v.setText(value);
    v.setTextSize(size);
    v.setTextColor(color);
    v.setPadding(0, dp(8), 0, dp(8));
    content.addView(v);
  }

  private Button button(String label, Runnable action) {
    Button b = new Button(this);
    b.setText(label);
    b.setAllCaps(false);
    b.setTextColor(Color.WHITE);
    GradientDrawable bg = new GradientDrawable();
    bg.setColor(MainActivity.ACCENT_FILL);
    bg.setCornerRadius(dp(12));
    b.setBackground(bg);
    b.setMinHeight(dp(48));
    b.setStateListAnimator(null);
    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
    lp.setMargins(0, dp(8), 0, dp(8));
    content.addView(b, lp);
    b.setOnClickListener(
        v -> {
          if (!busy) action.run();
        });
    return b;
  }

  private Spinner choice(String label, String[] options) {
    TextView heading = new TextView(this);
    heading.setText(label);
    heading.setTextColor(MainActivity.INK);
    heading.setPadding(0, dp(12), 0, dp(4));
    content.addView(heading);
    Spinner s = new Spinner(this);
    s.setId(View.generateViewId());
    heading.setLabelFor(s.getId());
    s.setMinimumHeight(dp(48));
    ArrayAdapter<String> adapter =
        new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, options);
    adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
    s.setAdapter(adapter);
    content.addView(s);
    return s;
  }

  private CheckBox check(String label, boolean selected) {
    CheckBox c = new CheckBox(this);
    c.setText(label);
    c.setTextColor(MainActivity.INK);
    c.setMinHeight(dp(48));
    c.setChecked(selected);
    content.addView(c);
    return c;
  }

  private void configure() {
    screen("Import from YNAB");
    types.clear();
    text(
        "Export your complete plan from YNAB on a computer. Choose its ZIP, or select both the"
            + " Register and Plan/Budget CSV or TSV files. Files are processed on this device; no"
            + " YNAB login or connection is used.",
        15,
        MainActivity.MUTED);
    button(
        "Choose YNAB export",
        () -> {
          Intent intent =
              new Intent(Intent.ACTION_OPEN_DOCUMENT)
                  .setType("*/*")
                  .addCategory(Intent.CATEGORY_OPENABLE);
          intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
          startActivityForResult(intent, 1);
        });
    if (source == null) return;
    if (source.register == null) {
      text(
          "No register found. Select the complete ZIP or include the Register file.",
          16,
          MainActivity.RED);
      return;
    }
    text(
        (source.register.size() - 1)
            + " register rows · "
            + (source.plan == null ? "no plan file" : "plan file included"),
        16,
        MainActivity.INK);
    dates =
        choice(
            "Dates in this export",
            new String[] {"Month / day / year", "Day / month / year", "Year-month-day"});
    dates.setSelection(selectedDate);
    comma = check("Amounts use a decimal comma (1.234,56)", decimalComma);
    assignments =
        check("Import monthly assigned amounts", source.plan != null && includeAssignments);
    assignments.setEnabled(source.plan != null);
    text(
        "Account types are not included in YNAB exports. Set tracking accounts below so their"
            + " balances stay out of your budget. Credit cards used for spending are budget"
            + " accounts. Do not add a separate holding for an account imported here.",
        15,
        MainActivity.MUTED);
    for (String account : source.accounts())
      types.put(
          account,
          choice(
              account,
              new String[] {
                "Budget account", "Investment tracking", "Debt tracking", "Other asset tracking"
              }));
    for (Map.Entry<String, Spinner> e : types.entrySet()) {
      int index = Arrays.asList(KINDS).indexOf(selectedKinds.get(e.getKey()));
      if (index >= 0) e.getValue().setSelection(index);
    }
    button(
        "Review import",
        () -> {
          Map<String, String> kinds = new LinkedHashMap<>();
          for (Map.Entry<String, Spinner> e : types.entrySet())
            kinds.put(e.getKey(), KINDS[e.getValue().getSelectedItemPosition()]);
          String pattern =
              new String[] {"M/d/uuuu", "d/M/uuuu", "uuuu-MM-dd"}[dates.getSelectedItemPosition()];
          selectedKinds.clear();
          selectedKinds.putAll(kinds);
          selectedDate = dates.getSelectedItemPosition();
          decimalComma = comma.isChecked();
          includeAssignments = assignments.isChecked();
          busy = true;
          text("Preparing review…", 16, MainActivity.MUTED);
          new Thread(
                  () -> {
                    try {
                      YnabImport.Preview p =
                          YnabImport.preview(
                              source, pattern, decimalComma, kinds, includeAssignments);
                      runOnUiThread(
                          () -> {
                            busy = false;
                            if (!isDestroyed() && !isFinishing()) review(p);
                          });
                    } catch (Exception ex) {
                      runOnUiThread(
                          () -> {
                            busy = false;
                            if (!isDestroyed() && !isFinishing()) {
                              configure();
                              error(ex);
                            }
                          });
                    }
                  },
                  "ynab-review")
              .start();
        });
  }

  private void review(YnabImport.Preview p) {
    screen("Review YNAB import");
    button("Change import options", this::configure);
    text(
        p.entries.size()
            + " transactions · "
            + p.transferPairs
            + " linked transfers\n"
            + p.categories.size()
            + " categories · "
            + p.allocations.size()
            + " monthly assignments",
        17,
        MainActivity.INK);
    text("Ending account balances", 20, MainActivity.INK);
    for (Map.Entry<String, Long> e : p.balances.entrySet())
      text(
          e.getKey()
              + "  ·  "
              + p.accountKinds.get(e.getKey())
              + "\n"
              + Finance.decimal(e.getValue()),
          16,
          MainActivity.INK);
    for (String warning : p.warnings) text(warning, 14, MainActivity.MUTED);
    if (!p.errors.isEmpty()) {
      text(p.errors.size() + " errors — nothing will be saved.", 18, MainActivity.RED);
      for (String error : p.errors.subList(0, Math.min(20, p.errors.size())))
        text(error, 14, MainActivity.RED);
      return;
    }
    text(
        "This creates new accounts. Existing account names or monthly assignments are never"
            + " overwritten. Save a full backup from Files before migrating if you already have"
            + " data.",
        15,
        MainActivity.MUTED);
    CheckBox checked = check("I checked account types and ending balances", false);
    Button save =
        button(
            "Import " + p.entries.size() + " transactions",
            () -> {
              if (!checked.isChecked()) return;
              busy = true;
              text("Saving import…", 16, MainActivity.MUTED);
              new Thread(
                      () -> {
                        try (BudgetDb db = new BudgetDb(getApplicationContext())) {
                          YnabImport.commit(db, p);
                          runOnUiThread(
                              () -> {
                                busy = false;
                                if (!isDestroyed() && !isFinishing()) {
                                  Toast.makeText(this, "YNAB import saved", Toast.LENGTH_LONG)
                                      .show();
                                  finish();
                                }
                              });
                        } catch (Exception ex) {
                          runOnUiThread(
                              () -> {
                                busy = false;
                                if (!isDestroyed() && !isFinishing()) error(ex);
                              });
                        }
                      },
                      "ynab-save")
                  .start();
            });
    save.setEnabled(false);
    checked.setOnCheckedChangeListener((b, on) -> save.setEnabled(on));
  }

  private void error(Exception ex) {
    new AlertDialog.Builder(this)
        .setTitle("Import needs attention")
        .setMessage(ex.getMessage())
        .setPositiveButton("OK", null)
        .show();
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request != 1 || result != RESULT_OK || data == null) return;
    List<Uri> uris = new ArrayList<>();
    if (data.getClipData() != null) {
      for (int i = 0; i < data.getClipData().getItemCount(); i++)
        uris.add(data.getClipData().getItemAt(i).getUri());
    } else if (data.getData() != null) uris.add(data.getData());
    if (uris.size() > 2) {
      error(new IllegalArgumentException("Choose one ZIP or up to two CSV/TSV files."));
      return;
    }
    busy = true;
    text("Reading export…", 16, MainActivity.MUTED);
    new Thread(
            () -> {
              try {
                YnabImport.Sources loaded = new YnabImport.Sources();
                for (Uri uri : uris)
                  try (InputStream input = getContentResolver().openInputStream(uri)) {
                    if (input == null) throw new java.io.IOException("Cannot open file.");
                    loaded.add(input);
                  }
                runOnUiThread(
                    () -> {
                      busy = false;
                      if (isDestroyed() || isFinishing()) return;
                      source = loaded;
                      configure();
                    });
              } catch (Exception ex) {
                runOnUiThread(
                    () -> {
                      busy = false;
                      if (!isDestroyed() && !isFinishing()) {
                        configure();
                        error(ex);
                      }
                    });
              }
            },
            "ynab-file-reader")
        .start();
  }
}
