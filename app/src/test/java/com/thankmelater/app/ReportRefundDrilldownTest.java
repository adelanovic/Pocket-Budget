package com.thankmelater.app;

import static org.junit.Assert.*;

import android.view.*;
import android.widget.*;
import com.thankmelater.app.Finance.Entry;
import java.time.LocalDate;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

/**
 * A purchase one month and its refund the next show as spending and as a refund on Reports; each
 * opens only the transactions behind its own figure, not the same net-zero list twice.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReportRefundDrilldownTest {
  private final LocalDate thisMonth = LocalDate.now().withDayOfMonth(1);
  private final LocalDate lastMonth = thisMonth.minusMonths(1);

  private TextView first(View view, java.util.function.Predicate<TextView> match) {
    if (view instanceof TextView && match.test((TextView) view)) return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        TextView found = first(g.getChildAt(i), match);
        if (found != null) return found;
      }
    }
    return null;
  }

  private TextView text(View root, String exact) {
    return first(root, t -> t.getText().toString().equals(exact));
  }

  private TextView containing(View root, String part) {
    return first(root, t -> t.getText().toString().contains(part));
  }

  private View described(View view, String prefix, String suffix) {
    CharSequence d = view.getContentDescription();
    if (d != null && d.toString().startsWith(prefix) && d.toString().endsWith(suffix)) return view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        View found = described(g.getChildAt(i), prefix, suffix);
        if (found != null) return found;
      }
    }
    return null;
  }

  private void click(View target) {
    assertNotNull(target);
    while (!target.isClickable() && target.getParent() instanceof View)
      target = (View) target.getParent();
    target.performClick();
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  }

  private void add(BudgetDb db, LocalDate date, long amount, String category, String payee) {
    Entry e = new Entry();
    e.account = "Checking";
    e.date = date.toString();
    e.amount = amount;
    e.category = category;
    e.payee = payee;
    db.save(e, false);
  }

  @Before
  public void setup() {
    android.app.Application app = RuntimeEnvironment.getApplication();
    app.deleteDatabase("pocket-budget.db");
    app.getSharedPreferences(CashFlowActivity.PREFS, 0).edit().clear().commit();
    try (BudgetDb db = new BudgetDb(app)) {
      db.addName("accounts", "Checking");
      add(db, lastMonth, 500000, "", "Opening balance");
      add(db, lastMonth, -10000, "Groceries", "Market"); // bought last month
      add(db, thisMonth, 10000, "Groceries", "Market"); // returned this month
    }
  }

  @Test
  public void spendingAndRefundOfOneCategoryOpenDifferentTransactions() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      View root = controller.get().getWindow().getDecorView();
      click(text(root, "Reports"));
      root = controller.get().getWindow().getDecorView();

      // Spending by category: only last month's purchase.
      click(text(root, "Groceries"));
      root = controller.get().getWindow().getDecorView();
      assertNotNull(first(root, t -> t.getText().toString().startsWith("Report: Groceries · ")));
      assertNotNull(text(root, "1 transaction · tap one to edit"));
      assertNotNull(containing(root, "spent more than it got back"));
      assertNotNull(containing(root, "as in Spending by category"));
      // The tapped figure survives the activity being recreated.
      controller.recreate();
      root = controller.get().getWindow().getDecorView();
      assertNotNull(text(root, "1 transaction · tap one to edit"));
      assertNotNull(containing(root, "as in Spending by category"));

      click(text(root, "Reports"));
      root = controller.get().getWindow().getDecorView();
      // Refunds by category: only this month's refund.
      click(described(root, "Groceries, ", " refunded. Opens its transactions."));
      root = controller.get().getWindow().getDecorView();
      assertNotNull(
          first(root, t -> t.getText().toString().startsWith("Report: Groceries refunds · ")));
      assertNotNull(text(root, "1 transaction · tap one to edit"));
      assertNotNull(containing(root, "got back more than it spent"));
      assertNotNull(containing(root, "as in Refunds by category"));
    }
  }
}
