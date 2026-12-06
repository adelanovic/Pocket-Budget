package com.pocketbudget.local;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MainActivityTest {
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

  private void click(View root, String label) {
    View target = find(root, label);
    assertNotNull("Missing control: " + label, target);
    while (!target.isClickable() && target.getParent() instanceof View)
      target = (View) target.getParent();
    assertTrue("Not clickable: " + label, target.isClickable());
    target.performClick();
  }

  @Test
  public void renameKeepsSavingsAndAccountFilterMatchesExactly() {
    android.content.Context context = RuntimeEnvironment.getApplication();
    context.deleteDatabase("pocket-budget.db");
    try (BudgetDb db = new BudgetDb(context)) {
      db.addName("accounts", "Card");
      db.addName("accounts", "Credit Card");
      for (String account : java.util.Arrays.asList("Card", "Credit Card")) {
        Finance.Entry e = new Finance.Entry();
        e.account = account;
        e.payee = "Purchase in " + account;
        e.amount = -100;
        db.save(e, false);
      }
    }
    CashFlowActivity.saveSavingsAccounts(
        context, new java.util.HashSet<>(java.util.Arrays.asList("Card")));
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      click(a.getWindow().getDecorView(), "Card");
      AlertDialog firstMenu = ShadowAlertDialog.getLatestAlertDialog();
      firstMenu.getListView().performItemClick(null, 0, 0);
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertNotNull(find(a.getWindow().getDecorView(), "1 transaction in Card · tap one to edit"));
      assertNull(find(a.getWindow().getDecorView(), "Purchase in Credit Card"));
      click(a.getWindow().getDecorView(), "Overview");
      click(a.getWindow().getDecorView(), "Card");
      AlertDialog menu = ShadowAlertDialog.getLatestAlertDialog();
      menu.getListView().performItemClick(null, 3, 3);
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      AlertDialog rename = ShadowAlertDialog.getLatestAlertDialog();
      TextView input = find(rename.getWindow().getDecorView(), "Card");
      assertTrue(input instanceof EditText);
      input.setText("Daily card");
      rename.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      try (BudgetDb db = new BudgetDb(context)) {
        assertTrue(db.names("accounts").contains("Daily card"));
        assertTrue(
            CashFlowActivity.savingsAccounts(context, db.names("accounts")).contains("Daily card"));
      }
      click(a.getWindow().getDecorView(), "Daily card");
      menu = ShadowAlertDialog.getLatestAlertDialog();
      menu.getListView().performItemClick(null, 0, 0);
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      assertNotNull(
          find(a.getWindow().getDecorView(), "1 transaction in Daily card · tap one to edit"));
      assertNull(find(a.getWindow().getDecorView(), "Purchase in Credit Card"));
      click(a.getWindow().getDecorView(), "Clear filters");
      assertNotNull(find(a.getWindow().getDecorView(), "Purchase in Credit Card"));
    }
  }

  @Test
  public void screensAndAccountDialogWork() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity activity = controller.get();
      View root = activity.getWindow().getDecorView();
      // A new install opens on the setup screen.
      assertNotNull(find(root, "Let’s set up your budget"));
      click(root, "Add your first account");
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      assertTrue(dialog.isShowing());
      dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
      click(root, "Budget");
      assertNotNull(find(activity.getWindow().getDecorView(), "Groceries"));
      click(activity.getWindow().getDecorView(), "Activity");
      assertNotNull(find(activity.getWindow().getDecorView(), "Only uncategorized outflows"));
      click(activity.getWindow().getDecorView(), "Files");
      assertNotNull(find(activity.getWindow().getDecorView(), "Save master CSV"));
    }
  }
}
