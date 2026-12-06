package com.thankmelater.app;

import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

import android.app.KeyguardManager;
import android.content.Intent;
import android.view.View;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class AppLockTest {
  @After
  public void cleanup() {
    AppLock.enabled(RuntimeEnvironment.getApplication(), false);
  }

  /**
   * After Android closes the app in the background, it recreates whichever screen was on top,
   * without the main screen. That screen must still be locked and hidden.
   */
  @Test
  public void anyScreenOpenedFirstIsLockedAndHidden() {
    var app = RuntimeEnvironment.getApplication();
    shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(true);
    AppLock.enabled(app, true);
    AppLock.lockNow();
    try (var wealth = Robolectric.buildActivity(WealthActivity.class).setup()) {
      Intent next = shadowOf(wealth.get()).getNextStartedActivity();
      assertNotNull("The lock screen should open", next);
      assertEquals(LockActivity.class.getName(), next.getComponent().getClassName());
      assertEquals(View.INVISIBLE, wealth.get().findViewById(android.R.id.content).getVisibility());
    }
    AppLock.unlocked();
    try (var main = Robolectric.buildActivity(MainActivity.class).setup()) {
      assertNull(shadowOf(main.get()).getNextStartedActivity());
      assertEquals(View.VISIBLE, main.get().findViewById(android.R.id.content).getVisibility());
    }
  }

  @Test
  public void turningTheLockOnNeedsAScreenLock() {
    var app = RuntimeEnvironment.getApplication();
    shadowOf(app.getSystemService(KeyguardManager.class)).setIsDeviceSecure(false);
    AppLock.enabled(app, true);
    AppLock.lockNow();
    assertFalse(AppLock.showing(app));
  }
}
