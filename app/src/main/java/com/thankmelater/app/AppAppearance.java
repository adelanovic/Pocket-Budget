package com.thankmelater.app;

import android.app.Activity;
import android.content.Context;

/**
 * Local appearance preference, shared by every activity and native dialog.
 *
 * <p>Palette: a monochrome banking look. True black (night, the default) or white, ink-coloured
 * pill buttons, gold for highlights, and green/red/ochre only where they mean something.
 */
final class AppAppearance {
  static boolean night(Context context) {
    return context
        .getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .getBoolean("night", true);
  }

  static void night(Context context, boolean enabled) {
    context
        .getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .edit()
        .putBoolean("night", enabled)
        .apply();
  }

  static void apply(Activity activity) {
    boolean dark = night(activity);
    activity.setTheme(dark ? R.style.AppThemeNight : R.style.AppTheme);
    // Monochrome banking look: true black or white, ink-coloured pill buttons, and gold used
    // sparingly for highlights. Green and red only carry meaning (money in, debt, overspending).
    MainActivity.INK = dark ? 0xffffffff : 0xff0a0a0a;
    MainActivity.MUTED = dark ? 0xff9e9e9e : 0xff6b6b6b;
    MainActivity.LINE = dark ? 0xff262626 : 0xffe8e8e6;
    MainActivity.BG = dark ? 0xff000000 : 0xffffffff;
    MainActivity.SURFACE = dark ? 0xff111111 : 0xffffffff;
    MainActivity.ACCENT = dark ? 0xffffffff : 0xff0a0a0a;
    MainActivity.ACCENT_SOFT = dark ? 0xff222222 : 0xfff1f1ef;
    MainActivity.ACCENT_FILL = dark ? 0xffffffff : 0xff0a0a0a;
    MainActivity.ON_ACCENT = dark ? 0xff000000 : 0xffffffff;
    MainActivity.ACCENT_BRIGHT = dark ? 0xffe2c07a : 0xffb8892e;
    MainActivity.RED = dark ? 0xffff8a7a : 0xffc2362b;
    MainActivity.RED_SOFT = dark ? 0xff2e1714 : 0xfffdeeec;
    MainActivity.AMBER = dark ? 0xffe9c46a : 0xff8a6100;
    MainActivity.AMBER_SOFT = dark ? 0xff1f1a0e : 0xfffbf5e6;
    MainActivity.GREEN = dark ? 0xff7fd4a0 : 0xff1e7a46;
    MainActivity.GREEN_SOFT = dark ? 0xff112a1c : 0xffe9f6ee;
    // Chart series for money in and money out: a blue/orange pair checked for colour-blind
    // separation and 3:1 contrast on each surface. Gold stays the single-series colour.
    MainActivity.CHART_IN = dark ? 0xff3987e5 : 0xff2a78d6;
    MainActivity.CHART_OUT = dark ? 0xffd95926 : 0xffeb6834;
    // Headline figures sit straight on black at night, and on a black card by day.
    MainActivity.HERO = dark ? 0xff000000 : 0xff0a0a0a;
    MainActivity.INK_2 = MainActivity.HERO;
    MainActivity.ON_DARK = 0xffa3a3a3;
    MainActivity.ON_DARK_ACCENT = 0xffe2c07a;
    MainActivity.ON_DARK_RED = 0xffff8a7a;
  }
}
