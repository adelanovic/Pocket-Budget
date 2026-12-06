package com.thankmelater.app;

import android.app.Application;

/**
 * Starts the app lock before any screen is created. Android can recreate any screen first after
 * it has closed the app in the background, so installing the lock from one activity is not enough.
 */
public final class App extends Application {
  @Override
  public void onCreate() {
    super.onCreate();
    AppLock.install(this);
  }
}
