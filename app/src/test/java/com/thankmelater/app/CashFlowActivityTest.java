package com.thankmelater.app;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import com.thankmelater.app.Finance.Entry;
import java.time.YearMonth;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class CashFlowActivityTest {
  private <T extends View> List<T> views(View root, Class<T> type) {
    List<T> list = new ArrayList<>();
    if (type.isInstance(root)) list.add(type.cast(root));
    if (root instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) root;
      for (int i = 0; i < group.getChildCount(); i++) list.addAll(views(group.getChildAt(i), type));
    }
    return list;
  }

  private boolean hasText(View root, String fragment) {
    return views(root, TextView.class).stream()
        .anyMatch(t -> t.getText().toString().contains(fragment));
  }

  private Button button(View root, String label) {
    return views(root, Button.class).stream()
        .filter(b -> b.getText().toString().equals(label))
        .findFirst()
        .orElseThrow();
  }

  @Test
  public void savingsSelectionIsExplicitAndPersisted() {
    android.app.Application app = RuntimeEnvironment.getApplication();
    app.deleteDatabase("pocket-budget.db");
    app.getSharedPreferences(CashFlowActivity.PREFS, 0).edit().clear().commit();
    String day = YearMonth.now().atDay(1).toString();
    try (BudgetDb db = new BudgetDb(app)) {
      db.addName("accounts", "Checking");
      db.addName("accounts", "Savings");
      Entry pay = new Entry(), a = new Entry(), b = new Entry();
      pay.date = a.date = b.date = day;
      pay.account = a.account = "Checking";
      pay.payee = "Employer";
      pay.amount = 100000;
      b.account = "Savings";
      a.payee = "To savings";
      b.payee = "From checking";
      a.amount = -25000;
      b.amount = 25000;
      a.transfer = b.transfer = UUID.randomUUID().toString();
      db.importEntries(Arrays.asList(pay, a, b), false);
    }
    try (var controller = Robolectric.buildActivity(CashFlowActivity.class).setup()) {
      View root = controller.get().getWindow().getDecorView();
      // No name guessing: an account called "Savings" is not a destination until chosen.
      assertTrue(hasText(root, "None selected"));
      assertEquals(1, views(root, CashFlowView.class).size());
      button(root, "Choose savings accounts").performClick();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      ListView list = dialog.getListView();
      list.setItemChecked(1,true);
      list.getOnItemClickListener().onItemClick(list,list.getAdapter().getView(1,null,list),1,1);
      dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      root = controller.get().getWindow().getDecorView();
      assertTrue(views(root,TextView.class).stream().map(t->t.getText().toString()).collect(java.util.stream.Collectors.joining(" | ")),hasText(root, "25% of this month's income"));
      try (BudgetDb db = new BudgetDb(app)) {
        assertEquals(Collections.singleton("Savings"), CashFlowActivity.savingsAccounts(app, db));
        // Deleted accounts silently drop out of the selection.
        db.getWritableDatabase().execSQL("DELETE FROM entries WHERE account='Savings'");
        db.getWritableDatabase().execSQL("DELETE FROM accounts WHERE name='Savings'");
        assertTrue(CashFlowActivity.savingsAccounts(app, db).isEmpty());
      }
    }
  }
}
