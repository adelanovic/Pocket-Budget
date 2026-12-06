package com.thankmelater.app;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;

/**
 * Optional app lock. When it is on, the app asks for a fingerprint, face or the phone's screen
 * lock on a cold start and after it has been in the background for more than a minute. The grace
 * period keeps the file picker and the unlock prompt itself from locking the app again.
 */
final class AppLock implements Application.ActivityLifecycleCallbacks {
  static final long GRACE_MS = 60_000;
  private static AppLock instance;
  private int started;
  private long backgroundSince;
  private boolean locked = true;

  private AppLock() {}

  private static Application installedOn;

  /** Called once per process from {@link App}; a new process always starts locked. */
  static void install(Application app) {
    if (installedOn == app) return;
    instance = new AppLock();
    installedOn = app;
    app.registerActivityLifecycleCallbacks(instance);
  }

  static boolean enabled(Context c) {
    return c.getSharedPreferences("security", Context.MODE_PRIVATE).getBoolean("lock", false);
  }

  static void enabled(Context c, boolean on) {
    c.getSharedPreferences("security", Context.MODE_PRIVATE).edit().putBoolean("lock", on).apply();
    // The person turning it on is already in the app.
    if (on) unlocked();
  }

  /** The lock needs a fingerprint, face or screen lock set up on the phone. */
  static boolean available(Context c) {
    KeyguardManager k = c.getSystemService(KeyguardManager.class);
    return k != null && k.isDeviceSecure();
  }

  static void unlocked() {
    if (instance != null) instance.locked = false;
  }

  /** Locks immediately, as after a cold start. Used by tests. */
  static void lockNow() {
    if (instance != null) instance.locked = true;
  }

  /** True while the lock screen must be shown before anything else. */
  static boolean showing(Context c) {
    return instance != null && instance.locked && enabled(c) && available(c);
  }

  @Override
  public void onActivityStarted(Activity a) {
    if (started == 0
        && backgroundSince > 0
        && SystemClock.elapsedRealtime() - backgroundSince > GRACE_MS) locked = true;
    started++;
    // Hide the screen's contents until it is unlocked, so nothing shows before the lock screen.
    if (!(a instanceof LockActivity)) hide(a, showing(a));
  }

  @Override
  public void onActivityResumed(Activity a) {
    if (a instanceof LockActivity) return;
    if (showing(a)) {
      hide(a, true);
      a.startActivity(
          new Intent(a, LockActivity.class)
              .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NO_ANIMATION));
    } else hide(a, false);
  }

  /**
   * Hides the screen's content area. (Android makes the window itself visible again after every
   * resume, so the window can't be used for this.)
   */
  private static void hide(Activity a, boolean hidden) {
    View content = a.findViewById(android.R.id.content);
    if (content != null) content.setVisibility(hidden ? View.INVISIBLE : View.VISIBLE);
  }

  @Override
  public void onActivityStopped(Activity a) {
    started = Math.max(0, started - 1);
    if (started == 0) backgroundSince = SystemClock.elapsedRealtime();
  }

  @Override
  public void onActivityCreated(Activity a, Bundle b) {}

  @Override
  public void onActivityPaused(Activity a) {}

  @Override
  public void onActivitySaveInstanceState(Activity a, Bundle b) {}

  @Override
  public void onActivityDestroyed(Activity a) {}
}
