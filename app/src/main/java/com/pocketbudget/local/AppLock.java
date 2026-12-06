package com.pocketbudget.local;

import android.app.Activity;
import android.app.Application;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;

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

  static void install(Application app) {
    if (instance != null) return;
    instance = new AppLock();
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

  @Override
  public void onActivityStarted(Activity a) {
    if (started == 0
        && backgroundSince > 0
        && SystemClock.elapsedRealtime() - backgroundSince > GRACE_MS) locked = true;
    started++;
  }

  @Override
  public void onActivityResumed(Activity a) {
    if (locked && !(a instanceof LockActivity) && enabled(a) && available(a))
      a.startActivity(new Intent(a, LockActivity.class));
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
