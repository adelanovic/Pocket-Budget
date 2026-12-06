package com.pocketbudget.local;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class WealthActivityTest {
  private <T extends View> List<T> views(View root, Class<T> type) {
    List<T> list = new ArrayList<>();
    if (type.isInstance(root)) list.add(type.cast(root));
    if (root instanceof ViewGroup) {
      ViewGroup group = (ViewGroup) root;
      for (int i = 0; i < group.getChildCount(); i++) list.addAll(views(group.getChildAt(i), type));
    }
    return list;
  }

  private Button button(View root, String label) {
    return views(root, Button.class).stream()
        .filter(b -> b.getText().toString().equals(label))
        .findFirst()
        .orElseThrow();
  }

  @Test
  public void propertyFormSavesValueMortgageAndHistory() {
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    try (var controller = Robolectric.buildActivity(WealthActivity.class).setup()) {
      WealthActivity activity = controller.get();
      button(activity.getWindow().getDecorView(), "+ Add asset or debt").performClick();
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      View root = dialog.getWindow().getDecorView();
      Spinner spinner = views(root, Spinner.class).get(0);
      spinner.setSelection(1);
      org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
      List<EditText> fields = views(root, EditText.class);
      assertEquals(5, fields.size());
      fields.get(0).setText("My home");
      fields.get(2).setText("400000.00");
      fields.get(3).setText("275000.00");
      fields.get(4).setText("Local estimate");
      assertEquals(View.VISIBLE, ((View) fields.get(3).getParent()).getVisibility());
      dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
      assertFalse(dialog.isShowing());
      try (BudgetDb db = new BudgetDb(activity)) {
        WealthStore store = new WealthStore(db);
        assertEquals(1, store.items().size());
        assertEquals(12500000, store.snapshot(java.time.LocalDate.now().toString()).net());
        assertEquals("Local estimate", store.history(store.items().get(0)).get(0).note);
      }
      button(activity.getWindow().getDecorView(), "Debt").performClick();
      assertNotNull(views(activity.getWindow().getDecorView(), WealthChart.class).get(0));
    }
  }
}
