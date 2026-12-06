package com.pocketbudget.local;

import android.app.Activity;
import android.content.Context;

/**
 * Local appearance preference, shared by every activity and native dialog.
 *
 * <p>Palette ("tangerine pocket"): warm paper backgrounds, espresso ink, a burnt-orange accent that
 * matches the launcher icon, and clearly separated semantic hues — green for money in, raspberry
 * for debt and overspending, ochre for things that need attention. Night mode keeps the same roles
 * with lifted, desaturated values.
 */
final class AppAppearance {
  static boolean night(Context context) {
    return context
        .getSharedPreferences("appearance", Context.MODE_PRIVATE)
        .getBoolean("night", false);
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
    MainActivity.INK = dark ? 0xfff7ede5 : 0xff24160e;
    MainActivity.MUTED = dark ? 0xffc5b5a8 : 0xff6b5a4e;
    MainActivity.LINE = dark ? 0xff3f332b : 0xffece2d8;
    MainActivity.BG = dark ? 0xff171310 : 0xfffaf5f0;
    MainActivity.SURFACE = dark ? 0xff261f1a : 0xffffffff;
    MainActivity.ACCENT = dark ? 0xffffad78 : 0xffc2410c;
    MainActivity.ACCENT_SOFT = dark ? 0xff472a1b : 0xffffeddf;
    MainActivity.RED = dark ? 0xffff9cb3 : 0xffb4234a;
    MainActivity.RED_SOFT = dark ? 0xff482332 : 0xfffce8ee;
    MainActivity.AMBER = dark ? 0xfff1ce73 : 0xff8a6100;
    MainActivity.AMBER_SOFT = dark ? 0xff403517 : 0xfffff4d1;
    MainActivity.GREEN = dark ? 0xff7ee0a4 : 0xff16733d;
    MainActivity.GREEN_SOFT = dark ? 0xff193b2b : 0xffe5f5eb;
    // Hero gradient: espresso to burnt sienna. At night it is lifted so the card still reads as
    // a raised, warm surface against the near-black background.
    MainActivity.HERO = dark ? 0xff3a2418 : 0xff2a170d;
    MainActivity.INK_2 = dark ? 0xff7c3412 : 0xff7c2d0e;
    MainActivity.ON_DARK = dark ? 0xfff0d2bd : 0xffebcbb4;
  }
}
