package com.thankmelater.app;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Covers the app until the owner unlocks it with a fingerprint, face or screen lock. */
public final class LockActivity extends Activity {
  private static final int CONFIRM = 1;
  private TextView status;
  private boolean prompted;

  @Override
  protected void onCreate(Bundle state) {
    AppAppearance.apply(this);
    super.onCreate(state);
    if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0)
      getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    LinearLayout page = new LinearLayout(this);
    page.setOrientation(LinearLayout.VERTICAL);
    page.setGravity(Gravity.CENTER);
    page.setBackgroundColor(MainActivity.BG);
    int pad = Ui.dp(this, 32);
    page.setPadding(pad, pad, pad, pad);
    ImageView icon = new ImageView(this);
    icon.setImageDrawable(
        new MainActivity.Glyph(MainActivity.Glyph.SHIELD, MainActivity.INK, Ui.dp(this, 40)));
    page.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 64)));
    TextView title = new TextView(this);
    title.setText("Thank Me Later is locked");
    title.setTextSize(22);
    title.setTypeface(Ui.medium());
    title.setTextColor(MainActivity.INK);
    title.setGravity(Gravity.CENTER);
    page.addView(title);
    status = new TextView(this);
    status.setText("Use your fingerprint, face or screen lock to open it.");
    status.setTextSize(15);
    status.setTextColor(MainActivity.MUTED);
    status.setGravity(Gravity.CENTER);
    status.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 24));
    page.addView(status);
    Button unlock = new Button(this);
    unlock.setText("Unlock");
    unlock.setAllCaps(false);
    unlock.setTextSize(16);
    unlock.setTypeface(Ui.medium());
    unlock.setTextColor(MainActivity.ON_ACCENT);
    unlock.setStateListAnimator(null);
    unlock.setBackground(Ui.pressable(this, MainActivity.ACCENT_FILL, 24, false));
    unlock.setOnClickListener(v -> prompt());
    page.addView(unlock, new LinearLayout.LayoutParams(Ui.dp(this, 200), Ui.dp(this, 52)));
    setContentView(page);
  }

  @Override
  protected void onResume() {
    super.onResume();
    if (!prompted) {
      prompted = true;
      prompt();
    }
  }

  private void done() {
    AppLock.unlocked();
    finish();
    overridePendingTransition(0, 0);
  }

  @SuppressWarnings("deprecation")
  private void prompt() {
    if (!AppLock.available(this)) {
      // The screen lock was removed from the phone, so there is nothing to check against.
      done();
      return;
    }
    if (Build.VERSION.SDK_INT >= 29) {
      BiometricPrompt.Builder b =
          new BiometricPrompt.Builder(this)
              .setTitle("Unlock Thank Me Later")
              .setSubtitle("Fingerprint, face or screen lock");
      if (Build.VERSION.SDK_INT >= 30)
        b.setAllowedAuthenticators(
            BiometricManager.Authenticators.BIOMETRIC_STRONG
                | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
      else b.setDeviceCredentialAllowed(true);
      b.build()
          .authenticate(
              new CancellationSignal(),
              getMainExecutor(),
              new BiometricPrompt.AuthenticationCallback() {
                @Override
                public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult r) {
                  done();
                }

                @Override
                public void onAuthenticationError(int code, CharSequence message) {
                  String m = String.valueOf(message).trim();
                  status.setText(m + (m.endsWith(".") ? "" : ".") + " Tap Unlock to try again.");
                }
              });
    } else {
      KeyguardManager k = getSystemService(KeyguardManager.class);
      Intent confirm =
          k.createConfirmDeviceCredentialIntent("Unlock Thank Me Later", "Use your screen lock.");
      if (confirm == null) done();
      else startActivityForResult(confirm, CONFIRM);
    }
  }

  @Override
  protected void onActivityResult(int request, int result, Intent data) {
    super.onActivityResult(request, result, data);
    if (request == CONFIRM && result == RESULT_OK) done();
    else status.setText("Not unlocked. Tap Unlock to try again.");
  }

  @Override
  public void onBackPressed() {
    // Leaving the lock screen leaves the app, without revealing it.
    finishAffinity();
  }
}
