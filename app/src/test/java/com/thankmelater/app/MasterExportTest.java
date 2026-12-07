package com.thankmelater.app;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import com.thankmelater.app.Finance.Entry;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.Executor;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.shadows.ShadowToast;

/**
 * Saving the master CSV or a full backup writes the chosen file once, says truthfully whether it
 * was checked, and never claims success after a failure.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class MasterExportTest {
  private static final int EXPORT = 12, BACKUP = 13;
  private final android.app.Application app = RuntimeEnvironment.getApplication();
  private final Map<Uri, byte[]> stored = new HashMap<>();
  private final Map<Uri, Integer> writes = new HashMap<>();
  private Executor original;

  /** A provider that won't let the app keep access to the file it just created. */
  @Implements(ContentResolver.class)
  public static class NoLastingAccess extends ShadowContentResolver {
    @Implementation
    @Override
    protected void takePersistableUriPermission(Uri uri, int flags) {
      throw new SecurityException("No lasting access");
    }
  }

  @Before
  public void setup() {
    original = MasterSave.executor;
    MasterSave.executor = Runnable::run;
    MasterSave.resetProcessForTest();
    app.deleteDatabase("pocket-budget.db");
    try (BudgetDb db = new BudgetDb(app)) {
      db.addName("accounts", "Checking");
      Entry e = new Entry();
      e.account = "Checking";
      e.payee = "Market";
      e.category = "Groceries";
      e.amount = -1234;
      db.save(e, false);
    }
  }

  @After
  public void cleanup() {
    MasterSave.executor = original;
    MasterSave.resetProcessForTest();
  }

  /** A file the test can see: counts each time it is opened for writing. */
  private Uri file(String name, boolean failing, boolean readable) {
    Uri uri = Uri.parse("content://drive/" + name);
    ShadowContentResolver resolver = Shadows.shadowOf(app.getContentResolver());
    resolver.registerOutputStreamSupplier(
        uri,
        () -> {
          writes.merge(uri, 1, Integer::sum);
          return new ByteArrayOutputStream() {
            @Override
            public void write(byte[] b) throws IOException {
              if (failing) throw new IOException("Drive is offline");
              super.write(b);
            }

            @Override
            public void close() {
              stored.put(uri, toByteArray());
            }
          };
        });
    resolver.registerInputStreamSupplier(
        uri,
        () -> {
          if (!readable) throw new SecurityException("Write only");
          return new ByteArrayInputStream(stored.getOrDefault(uri, new byte[0]));
        });
    return uri;
  }

  private String text(Uri uri) {
    return new String(stored.get(uri), StandardCharsets.UTF_8);
  }

  private void result(MainActivity activity, int request, Uri uri) {
    activity.onActivityResult(request, Activity.RESULT_OK, new Intent().setData(uri));
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
  }

  private SharedPreferences prefs(MainActivity activity) {
    return activity.getPreferences(0);
  }

  @Test
  public void savingTheMasterCsvWritesTheFileOnceAndRecordsTheCheck() {
    Uri uri = file("master.csv", false, true);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      result(a, EXPORT, uri);
      assertEquals(Integer.valueOf(1), writes.get(uri));
      assertTrue(text(uri).contains("Market"));
      assertEquals(uri.toString(), prefs(a).getString(MasterSave.URI, ""));
      assertEquals(MasterSave.SAVED, MasterSave.status(prefs(a)));
      assertEquals("Saved and checked.", ShadowToast.getTextOfLatestToast());
    }
  }

  @Test
  public void aMasterCsvThatCantBeReadBackIsNotCalledChecked() {
    Uri uri = file("master.csv", false, false);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      result(a, EXPORT, uri);
      assertEquals(Integer.valueOf(1), writes.get(uri));
      assertEquals(MasterSave.UNVERIFIED, MasterSave.status(prefs(a)));
      assertTrue(ShadowToast.getTextOfLatestToast().startsWith("Saved, but this location can't"));
    }
  }

  @Test
  public void aFailedMasterCsvSaveIsReportedNotAnnouncedAsSaved() {
    Uri uri = file("master.csv", true, true);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      ShadowToast.reset();
      result(a, EXPORT, uri);
      assertEquals(Integer.valueOf(1), writes.get(uri));
      assertEquals(MasterSave.FAILED, MasterSave.status(prefs(a)));
      assertNull(ShadowToast.getTextOfLatestToast());
      AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
      assertNotNull(dialog);
      assertTrue(dialog.isShowing());
    }
  }

  @Test
  @Config(shadows = NoLastingAccess.class)
  public void aFileTheAppCantKeepIsSavedOnceAndAutomaticUpdatesStop() {
    Uri old = file("old.csv", false, true), once = file("once.csv", false, true);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      // Automatic updates were going to an earlier file.
      MasterSave.choose(prefs(a), old.toString());
      prefs(a).edit().putBoolean("auto_master", true).commit();
      result(a, EXPORT, once);
      assertEquals(Integer.valueOf(1), writes.get(once));
      assertTrue(text(once).contains("Market"));
      assertEquals("", prefs(a).getString(MasterSave.URI, ""));
      assertFalse(prefs(a).getBoolean("auto_master", false));
      String said = ShadowToast.getTextOfLatestToast();
      assertTrue(said, said.startsWith("Saved and checked. This location can't be updated later"));
      assertTrue(said, said.contains("earlier master CSV is no longer updated"));
      // Leaving the app no longer touches either file.
      controller.pause().stop();
      assertNull(writes.get(old));
      assertEquals(Integer.valueOf(1), writes.get(once));
    }
  }

  @Test
  public void leavingTheAppUpdatesTheChosenFileThroughTheSameQueue() {
    Uri uri = file("master.csv", false, true);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      result(a, EXPORT, uri);
      prefs(a).edit().putBoolean("auto_master", true).commit();
      // Nothing changed: nothing is written again.
      controller.pause().stop();
      assertEquals(Integer.valueOf(1), writes.get(uri));
      controller.start().resume();
      try (BudgetDb db = new BudgetDb(app)) {
        Entry e = new Entry();
        e.account = "Checking";
        e.payee = "Bakery";
        e.category = "Groceries";
        e.amount = -500;
        db.save(e, false);
      }
      controller.pause().stop();
      assertEquals(Integer.valueOf(2), writes.get(uri));
      assertTrue(text(uri).contains("Bakery"));
      assertEquals(MasterSave.SAVED, MasterSave.status(prefs(a)));
    }
  }

  @Test
  public void aBackupThatCantBeReadBackSaysSo() {
    Uri checked = file("checked.json", false, true), unchecked = file("unchecked.json", false, false);
    try (var controller = Robolectric.buildActivity(MainActivity.class).setup()) {
      MainActivity a = controller.get();
      result(a, BACKUP, checked);
      assertEquals("Saved and checked.", ShadowToast.getTextOfLatestToast());
      result(a, BACKUP, unchecked);
      assertEquals(Integer.valueOf(1), writes.get(unchecked));
      assertTrue(
          ShadowToast.getTextOfLatestToast().startsWith("Saved, but this location can't"));
    }
  }
}
