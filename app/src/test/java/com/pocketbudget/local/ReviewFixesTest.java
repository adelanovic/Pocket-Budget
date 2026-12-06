package com.pocketbudget.local;

import static org.junit.Assert.*;

import com.pocketbudget.local.Finance.Entry;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/** Covers the fixes and features from the full app review. */
@RunWith(RobolectricTestRunner.class)
public class ReviewFixesTest {
  private BudgetDb db;

  @Before
  public void setup() {
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    db.addName("accounts", "Checking");
  }

  @After
  public void cleanup() {
    db.close();
  }

  private Entry entry(String payee, long amount, String category) {
    Entry e = new Entry();
    e.account = "Checking";
    e.date = "2026-01-05";
    e.payee = payee;
    e.amount = amount;
    e.category = category;
    return e;
  }

  @Test
  public void moveMoneyShiftsBothAssignmentsAtOnce() {
    db.allocate("2026-01", "Groceries", 10000);
    db.moveMoney("2026-01", "Groceries", "Bills", 2500);
    assertEquals(7500, db.assigned("2026-01", "Groceries"));
    assertEquals(2500, db.assigned("2026-01", "Bills"));
    assertThrows(
        IllegalArgumentException.class, () -> db.moveMoney("2026-01", "Bills", "Bills", 100));
    assertThrows(
        IllegalArgumentException.class, () -> db.moveMoney("2026-01", "Bills", "Groceries", 0));
  }

  @Test
  public void payeesRememberTheirLatestCategory() {
    db.save(entry("Corner Market", -1000, "Groceries"), false);
    Entry later = entry("corner market ", -500, "Personal");
    later.date = "2026-02-01";
    db.save(later, false);
    db.save(entry("Paycheck", 50000, ""), false);
    Map<String, String> remembered = db.payeeCategories();
    assertEquals("Personal", remembered.get("corner market"));
    assertFalse(remembered.containsKey("paycheck"));
    assertTrue(db.payees().contains("Paycheck"));
  }

  @Test
  public void reconcileHelpersSeparateClearedFromUncleared() {
    Entry a = entry("A", -1000, "");
    a.cleared = true;
    db.save(a, false);
    db.save(entry("B", -250, ""), false);
    Entry future = entry("Future", -5000, "");
    future.date = "2099-01-01";
    db.save(future, false);
    String today = "2026-06-01";
    assertEquals(-1000, db.clearedBalance("Checking", today));
    assertEquals(-1250, db.balance("Checking", today));
    db.clearAll("Checking", today);
    assertEquals(-1250, db.clearedBalance("Checking", today));
    // The future-dated transaction stays uncleared.
    assertEquals(-1250, db.clearedBalance("Checking", "2099-12-31"));
  }

  @Test
  public void importTrimsNamesSoBackupsStayRestorable() throws Exception {
    Entry e = entry("Shop", -100, " Groceries ");
    e.account = "Checking ";
    db.importEntries(List.of(e), true);
    assertEquals(List.of("Checking"), db.names("accounts"));
    db.restore(db.backup());
    assertEquals(-100, db.balance("Checking", "2099-01-01"));
    Entry blank = entry("Shop", -100, "");
    blank.account = "   ";
    assertThrows(IllegalArgumentException.class, () -> db.importEntries(List.of(blank), true));
  }

  @Test
  public void snapshotsRestoreAnEarlierState() throws Exception {
    android.content.Context context = RuntimeEnvironment.getApplication();
    db.save(entry("Before", -100, ""), false);
    Snapshots.take(context, db, "before-import");
    db.save(entry("After", -900, ""), false);
    List<Snapshots.Snapshot> all = Snapshots.list(context);
    assertTrue(all.get(0).label.endsWith("Before import"));
    db.restore(Snapshots.read(all.get(0)));
    assertEquals(-100, db.balance("Checking", "2099-01-01"));
  }

  private static List<List<String>> csv(String text) {
    return Finance.parseCsv(text, Finance.delimiter(text));
  }

  private static CsvImport.Mapping debitCredit() {
    CsvImport.Mapping m = new CsvImport.Mapping();
    m.date = 0;
    m.payee = 1;
    m.debit = 2;
    m.credit = 3;
    m.account = "Checking";
    return m;
  }

  @Test
  public void bankCsvQuirksDoNotBlockImport() {
    CsvImport.Preview p =
        CsvImport.preview(
            csv("Date,Description,Debit,Credit\n1/2/2026,Coffee,-4.50,,\n1/3/2026,Pay,,100\n"),
            debitCredit(),
            List.of());
    assertEquals(List.of(), p.errors);
    assertEquals(-450, p.entries.get(0).amount);
    assertEquals(10000, p.entries.get(1).amount);
    assertFalse(p.headerLooksLikeData);
  }

  @Test
  public void headerlessCsvOffersItsFirstRow() {
    CsvImport.Preview p =
        CsvImport.preview(
            csv("1/1/2026,Rent,1000,\n1/2/2026,Coffee,4.50,\n"), debitCredit(), List.of());
    assertTrue(p.headerLooksLikeData);
    assertEquals(2, p.entries.size());
    assertEquals(p.entries.get(0).id, p.firstRowId);
    assertEquals(-100000, p.entries.get(0).amount);
  }

  @Test
  public void aNegativeDebitAmongPositiveOnesIsNotSilentlyFlipped() {
    CsvImport.Preview p =
        CsvImport.preview(
            csv("Date,Description,Debit,Credit\n1/2/2026,Coffee,4.50,\n1/3/2026,Refund,-9.00,\n"),
            debitCredit(),
            List.of());
    assertEquals(1, p.errors.size());
    assertEquals(-450, p.entries.get(0).amount);
  }

  @Test
  public void ynabAssignmentsCannotOverwriteBySpellingDifferences() {
    db.allocate("2026-01", "Groceries", 5000);
    Entry e = entry("Shop", -100, "Groceries");
    e.account = "Ynab card";
    YnabImport.Preview p = new YnabImport.Preview();
    p.entries.add(e);
    p.accountKinds.put("Ynab card", "budget");
    p.allocations.add(new YnabImport.Allocation("2026-01", "groceries ", 9999));
    assertThrows(IllegalArgumentException.class, () -> YnabImport.commit(db, p));
    assertEquals(5000, db.assigned("2026-01", "Groceries"));

    YnabImport.Preview twice = new YnabImport.Preview();
    twice.entries.add(e);
    twice.accountKinds.put("Ynab card", "budget");
    twice.allocations.add(new YnabImport.Allocation("2026-02", "Bills", 100));
    twice.allocations.add(new YnabImport.Allocation("2026-02", "bills", 200));
    assertThrows(IllegalArgumentException.class, () -> YnabImport.commit(db, twice));
    assertEquals(0, db.assigned("2026-02", "Bills"));
  }

  @Test
  public void utf16BankFilesDecode() throws Exception {
    byte[] bytes = "﻿Date,Payee".getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
    assertTrue(YnabImport.decode(bytes).contains("Date,Payee"));
  }
}
