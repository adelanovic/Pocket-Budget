package com.pocketbudget.local;

import static org.junit.Assert.*;

import android.text.InputType;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class AmountInputTest {
  @Test
  public void switchChangesSignWithoutChangingMagnitude() {
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      AmountInput input =
          new AmountInput(controller.get(), "Amount", -12345L, false, "money out", "money in");
      assertEquals("123.45", input.magnitude.getText().toString());
      assertEquals(-12345, input.cents());
      assertEquals(0, input.magnitude.getInputType() & InputType.TYPE_NUMBER_FLAG_SIGNED);
      input.direction.setChecked(true);
      assertEquals(12345, input.cents());
      assertEquals(MainActivity.GREEN, input.magnitude.getCurrentTextColor());
      input.direction.setChecked(false);
      assertEquals(-12345, input.cents());
      assertEquals(MainActivity.RED, input.magnitude.getCurrentTextColor());
      input.magnitude.setText("0");
      assertEquals(0, input.cents());
      input.magnitude.setText("-12");
      assertThrows(IllegalArgumentException.class, input::cents);
    }
  }

  @Test
  public void nightPreferenceSurvivesActivitiesAndReturnsToLight() {
    var context = RuntimeEnvironment.getApplication();
    try {
      AppAppearance.night(context, true);
      try (var main = Robolectric.buildActivity(MainActivity.class).setup()) {
        assertTrue(AppAppearance.night(main.get()));
        assertEquals(0xff000000, MainActivity.BG);
        android.util.TypedValue value = new android.util.TypedValue();
        main.get().getTheme().resolveAttribute(android.R.attr.windowLightStatusBar, value, true);
        assertEquals(0, value.data);
      }
      try (var wealth = Robolectric.buildActivity(WealthActivity.class).setup()) {
        assertEquals(0xffffffff, MainActivity.INK);
      }
      AppAppearance.night(context, false);
      try (var main = Robolectric.buildActivity(MainActivity.class).setup()) {
        assertEquals(0xffffffff, MainActivity.BG);
        assertEquals(0xff0a0a0a, MainActivity.INK);
      }
    } finally {
      AppAppearance.night(context, false);
    }
  }
}
