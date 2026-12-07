package com.thankmelater.app;

import static org.junit.Assert.*;

import android.app.Application;
import com.thankmelater.app.Finance.Entry;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/**
 * Which accounts are savings decides what Reports and Spending & saving show, so it travels with
 * the budget in full backups and snapshots, and a restore never mixes one budget's choice with
 * another budget's accounts.
 */
@RunWith(RobolectricTestRunner.class)
public class SavingsSelectionBackupTest {
  private final Application app = RuntimeEnvironment.getApplication();
  private BudgetDb db;

  @Before
  public void setup() {
    app.deleteDatabase("pocket-budget.db");
    app.getSharedPreferences(CashFlowActivity.PREFS, 0).edit().clear().commit();
    db = new BudgetDb(app);
    for (String a : new String[] {"Checking", "Emergency fund", "Holiday pot"})
      db.addName("accounts", a);
    Entry e = new Entry();
    e.account = "Checking";
    e.payee = "Paycheck";
    e.amount = 100000;
    db.save(e, false);
  }

  @After
  public void cleanup() {
    db.close();
  }

  private void newInstall() {
    db.close();
    app.deleteDatabase("pocket-budget.db");
    app.getSharedPreferences(CashFlowActivity.PREFS, 0).edit().clear().commit();
    db = new BudgetDb(app);
  }

  @Test
  public void aBackupRestoredOnANewPhoneKeepsTheSavingsAccounts() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    String backup = db.backup();
    newInstall();
    assertTrue(CashFlowActivity.savingsAccounts(app, db).isEmpty());
    assertTrue(db.restore(backup));
    assertEquals(Set.of("Emergency fund"), CashFlowActivity.savingsAccounts(app, db));
  }

  @Test
  public void restoringReplacesTheCurrentSelection() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Holiday pot"));
    String withHoliday = db.backup();
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    db.restore(withHoliday);
    assertEquals(Set.of("Holiday pot"), CashFlowActivity.savingsAccounts(app, db));
    // A backup made with nothing chosen restores as nothing chosen.
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of());
    String none = db.backup();
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    db.restore(none);
    assertTrue(CashFlowActivity.savingsAccounts(app, db).isEmpty());
  }

  @Test
  public void anOlderBackupWithoutASelectionDoesNotInheritThisOne() throws Exception {
    JSONObject old = new JSONObject(db.backup());
    old.put("version", 8);
    old.remove("savings_accounts");
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    assertFalse(db.restore(old.toString()));
    assertTrue(CashFlowActivity.savingsAccounts(app, db).isEmpty());
    assertTrue(db.savingsChosenHere());
  }

  @Test
  public void aBadBackupChangesNeitherTheBudgetNorTheSelection() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    JSONObject bad = new JSONObject(db.backup());
    bad.put("savings_accounts", new JSONArray(List.of("Not an account")));
    String before = db.backup();
    try {
      db.restore(bad.toString());
      fail("A selection naming a missing account must be refused.");
    } catch (IllegalArgumentException expected) {
      // Refused.
    }
    JSONObject broken = new JSONObject(db.backup());
    broken.getJSONArray("entries").getJSONObject(0).put("amount", "lots");
    try {
      db.restore(broken.toString());
      fail("Non-integer amounts must be refused.");
    } catch (IllegalArgumentException expected) {
      // Refused.
    }
    assertEquals(before, db.backup());
    assertEquals(Set.of("Emergency fund"), CashFlowActivity.savingsAccounts(app, db));
  }

  /** An install upgraded from 0.15.0: the selection is still in preferences, not the budget. */
  private void upgradeWithOldSelection(String... chosen) {
    db.close();
    try (android.database.sqlite.SQLiteDatabase raw =
        app.openOrCreateDatabase("pocket-budget.db", 0, null)) {
      raw.execSQL("DELETE FROM settings WHERE name='savings_accounts'");
    }
    app.getSharedPreferences(CashFlowActivity.PREFS, 0)
        .edit()
        .putStringSet(CashFlowActivity.SAVINGS_KEY, new HashSet<>(List.of(chosen)))
        .commit();
    db = new BudgetDb(app);
  }

  @Test
  public void aSelectionFromAnEarlierVersionMovesIntoTheBudgetOnce() throws Exception {
    upgradeWithOldSelection("Emergency fund", "Gone");
    // Nothing reads the selection first: the very first backup already carries it.
    assertEquals(
        "[\"Emergency fund\"]", new JSONObject(db.backup()).getJSONArray("savings_accounts").toString());
    assertFalse(
        app.getSharedPreferences(CashFlowActivity.PREFS, 0)
            .contains(CashFlowActivity.SAVINGS_KEY));
    assertEquals(Set.of("Emergency fund"), CashFlowActivity.savingsAccounts(app, db));
  }

  @Test
  public void aBackupSavedRightAfterUpgradingRestoresTheSelectionOnANewPhone() throws Exception {
    upgradeWithOldSelection("Holiday pot");
    // Files > Save full backup, before Reports or Spending & saving were ever opened.
    String backup = db.backup();
    newInstall();
    assertTrue(db.restore(backup));
    assertEquals(Set.of("Holiday pot"), CashFlowActivity.savingsAccounts(app, db));
  }

  @Test
  public void theDailySnapshotRightAfterUpgradingCarriesTheSelection() throws Exception {
    upgradeWithOldSelection("Emergency fund");
    // The app takes today's snapshot when it starts, before any screen reads the selection.
    Snapshots.daily(app, db);
    String snapshot = Snapshots.read(Snapshots.list(app).get(0));
    newInstall();
    assertTrue(db.restore(snapshot));
    assertEquals(Set.of("Emergency fund"), CashFlowActivity.savingsAccounts(app, db));
  }

  @Test
  public void anOldSelectionNeverComesBackOverARestore() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Holiday pot"));
    String backup = db.backup();
    // A stale copy left in preferences, however it got there.
    app.getSharedPreferences(CashFlowActivity.PREFS, 0)
        .edit()
        .putStringSet(CashFlowActivity.SAVINGS_KEY, new HashSet<>(List.of("Emergency fund")))
        .commit();
    assertTrue(db.restore(backup));
    db.close();
    db = new BudgetDb(app);
    assertEquals(Set.of("Holiday pot"), CashFlowActivity.savingsAccounts(app, db));
    // An older backup clears the selection, and the stale copy stays gone.
    JSONObject old = new JSONObject(backup);
    old.put("version", 8);
    old.remove("savings_accounts");
    assertFalse(db.restore(old.toString()));
    db.close();
    db = new BudgetDb(app);
    assertTrue(CashFlowActivity.savingsAccounts(app, db).isEmpty());
  }

  @Test
  public void aCurrentBackupWithAMissingOrDamagedSelectionIsRefused() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Emergency fund"));
    String before = db.backup();
    JSONObject missing = new JSONObject(before);
    missing.remove("savings_accounts");
    JSONObject text = new JSONObject(before);
    text.put("savings_accounts", "Emergency fund");
    JSONObject number = new JSONObject(before);
    number.put("savings_accounts", new JSONArray(List.of(7)));
    JSONObject empty = new JSONObject(before);
    empty.getJSONArray("entries").remove(0);
    empty.put("savings_accounts", JSONObject.NULL);
    for (JSONObject bad : List.of(missing, text, number, empty)) {
      try {
        db.restore(bad.toString());
        fail("A version 9 backup must say which accounts are savings: " + bad.opt("savings_accounts"));
      } catch (IllegalArgumentException expected) {
        // Refused.
      }
      assertEquals(before, db.backup());
      assertEquals(Set.of("Emergency fund"), CashFlowActivity.savingsAccounts(app, db));
    }
  }

  @Test
  public void snapshotsCarryTheSelection() throws Exception {
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of("Holiday pot"));
    Snapshots.take(app, db, "before-import");
    CashFlowActivity.saveSavingsAccounts(app, db, Set.of());
    db.restore(Snapshots.read(Snapshots.list(app).get(0)));
    assertEquals(Set.of("Holiday pot"), CashFlowActivity.savingsAccounts(app, db));
  }
}
