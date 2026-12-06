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
  public void screensAndAccountDialogWork() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity activity = controller.get();
      View root = activity.getWindow().getDecorView();
      assertNotNull(find(root, "Net worth"));
      click(root, "Add account");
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
