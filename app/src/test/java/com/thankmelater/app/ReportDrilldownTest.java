package com.thankmelater.app;

import static org.junit.Assert.*;

import android.view.*;
import android.widget.*;
import com.thankmelater.app.Finance.Entry;
import java.time.LocalDate;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

/** Tapping a figure on Reports lists exactly the transactions behind it, and nothing else. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class ReportDrilldownTest {
  private final LocalDate today = LocalDate.now();

  private TextView find(View view, String text) {
    if (view instanceof TextView && ((TextView) view).getText().toString().equals(text))
      return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = g.getChildCount() - 1; i >= 0; i--) {
        TextView found = find(g.getChildAt(i), text);
        if (found != null) return found;
      }
    }
    return null;
  }

  /** The first match in screen order, e.g. the category card before the plan card. */
  private TextView first(View view, String text) {
    if (view instanceof TextView && ((TextView) view).getText().toString().equals(text))
      return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        TextView found = first(g.getChildAt(i), text);
        if (found != null) return found;
      }
    }
    return null;
  }

  private TextView startingWith(View view, String prefix) {
    if (view instanceof TextView && ((TextView) view).getText().toString().startsWith(prefix))
      return (TextView) view;
    if (view instanceof ViewGroup) {
      ViewGroup g = (ViewGroup) view;
      for (int i = 0; i < g.getChildCount(); i++) {
        TextView found = startingWith(g.getChildAt(i), prefix);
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

  private void add(BudgetDb db, String account, LocalDate date, long amount, String payee) {
    Entry e = new Entry();
    e.account = account;
    e.date = date.toString();
    e.amount = amount;
    e.category = amount > 0 && payee.startsWith("Opening") ? "" : "Groceries";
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
      db.addName("accounts", "Emergency");
      db.addName("accounts", "Brokerage");
      db.accountKind("Brokerage", "investment");
      LocalDate first = today.withDayOfMonth(1);
      add(db, "Checking", today.minusYears(3), 500000, "Opening balance");
      add(db, "Checking", today.minusYears(2), -9000, "Shop"); // long before the range
      add(db, "Checking", first, -1000, "Shop"); // the one behind the figure
      add(db, "Checking", first, -2000, "Workshop"); // contains "Shop", isn't Shop
      add(db, "Checking", today.plusDays(1), -9000, "Shop"); // hasn't happened yet
      add(db, "Brokerage", first, -9000, "Shop"); // tracking account
      add(db, "Emergency", first, -9000, "Shop"); // chosen savings account
      CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency"));
    }
  }

  @Test
  public void aPayeeOpensOnlyItsOwnTransactionsInTheReportRange() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      View root = controller.get().getWindow().getDecorView();
      click(find(root, "Reports"));
      root = controller.get().getWindow().getDecorView();
      click(find(root, "Shop"));
      root = controller.get().getWindow().getDecorView();
      assertNotNull(startingWith(root, "Report: Shop · "));
      assertNotNull(find(root, "1 transaction · tap one to edit"));

      // The filter survives the activity being recreated, e.g. on rotation.
      controller.recreate();
      root = controller.get().getWindow().getDecorView();
      assertNotNull(startingWith(root, "Report: Shop · "));
      assertNotNull(find(root, "1 transaction · tap one to edit"));

      click(startingWith(root, "Report: Shop · "));
      root = controller.get().getWindow().getDecorView();
      assertNull(startingWith(root, "Report: "));
      assertNotNull(find(root, "7 transactions · tap one to edit"));
    }
  }

  @Test
  public void aCategoryOpensItsSpendingInTheReportRangeOnly() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      View root = controller.get().getWindow().getDecorView();
      click(find(root, "Reports"));
      root = controller.get().getWindow().getDecorView();
      click(first(root, "Groceries"));
      root = controller.get().getWindow().getDecorView();
      assertNotNull(startingWith(root, "Report: Groceries · "));
      // Shop and Workshop this month; not the old, future, tracking or savings ones.
      assertNotNull(find(root, "2 transactions · tap one to edit"));
      click(find(root, "Clear filters"));
      root = controller.get().getWindow().getDecorView();
      assertNull(startingWith(root, "Report: "));
    }
  }
}
