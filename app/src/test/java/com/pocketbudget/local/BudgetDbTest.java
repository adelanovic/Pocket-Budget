package com.pocketbudget.local;

import static org.junit.Assert.*;

import com.pocketbudget.local.Finance.Entry;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class BudgetDbTest {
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

  private Entry entry(String date, long amount, String category) {
    Entry e = new Entry();
    e.account = "Checking";
    e.date = date;
    e.amount = amount;
    e.payee = "Test";
    e.category = category;
    return e;
  }

  @Test
  public void accountLabelsPreserveBudgetAndRoundTrip() throws Exception {
    db.save(entry("2026-01-01", 100000, ""), false);
    db.accountSubtype("Checking", "savings");
    assertEquals(100000, db.ready("2026-01"));
    String backup = db.backup();
    String csv = db.masterCsv();
    db.accountSubtype("Checking", "loan");
    db.restore(backup);
    assertEquals("savings", db.accountSubtype("Checking"));
    CsvImport.Preview preview =
        CsvImport.preview(
            Finance.parseCsv(csv, ','), new CsvImport.Mapping(), Collections.emptyList());
    assertTrue(preview.errors.toString(), preview.errors.isEmpty());
    assertEquals("savings", preview.entries.get(0).accountSubtype);
    db.getWritableDatabase().delete("entries", null, null);
    db.getWritableDatabase().delete("accounts", null, null);
    db.importEntries(preview.entries, true);
    assertEquals("savings", db.accountSubtype("Checking"));
    assertEquals("budget", db.accountKind("Checking"));
    assertEquals("debt", AccountTypes.defaultKind("loan"));
    assertEquals("budget", AccountTypes.defaultKind("credit_card"));
  }

  @Test
  public void envelopesRollOverAndIncomeIsNotDoubleCounted() {
    db.save(entry("2026-01-01", 100000, ""), false);
    db.allocate("2026-01", "Groceries", 20000);
    db.save(entry("2026-01-10", -5000, "Groceries"), false);
    assertEquals(80000, db.ready("2026-01"));
    assertEquals(15000, db.available("2026-01", "Groceries"));
    db.allocate("2026-02", "Groceries", 10000);
    db.save(entry("2026-02-05", -30000, "Groceries"), false);
    assertEquals(-5000, db.available("2026-02", "Groceries"));
    assertEquals(70000, db.ready("2026-02"));
    assertEquals(15000, db.available("2026-01", "Groceries"));
    db.save(entry("2026-02-06", -2000, ""), false);
    assertEquals(68000, db.ready("2026-02"));
  }

  @Test
  public void transferIsNeutralAndDeleteRemovesBothSides() {
    db.addName("accounts", "Savings");
    Entry a = entry("2026-01-01", -10000, ""), b = entry("2026-01-01", 10000, "");
    b.account = "Savings";
    a.transfer = b.transfer = "transfer-1";
    db.importEntries(Arrays.asList(a, b), false);
    assertEquals(0, db.total("2026-01-31"));
    db.delete(a);
    assertTrue(db.entries().isEmpty());
  }

  @Test
  public void partialImportRollsBackAllRows() {
    Entry a = entry("2026-01-01", 100, ""), bad = entry("2026-01-01", 200, "");
    bad.account = "Missing";
    assertThrows(Exception.class, () -> db.importEntries(Arrays.asList(a, bad), false));
    assertTrue(db.entries().isEmpty());
  }

  @Test
  public void invalidTransferRollsBack() {
    Entry a = entry("2026-01-01", 100, "");
    a.transfer = "orphan";
    assertThrows(IllegalArgumentException.class, () -> db.importEntries(List.of(a), false));
    assertTrue(db.entries().isEmpty());
  }

  @Test
  public void fullBackupRestoresAllocationsCurrencyAndEmptyAccounts() throws Exception {
    db.save(entry("2026-01-01", 100000, ""), false);
    db.addName("accounts", "Empty");
    db.currency("EUR");
    db.allocate("2026-01", "Groceries", 10000);
    String backup = db.backup();
    db.save(entry("2026-01-10", -1000, ""), false);
    db.restore(backup);
    assertEquals(1, db.entries().size());
    assertEquals("EUR", db.currency());
    assertTrue(db.names("accounts").contains("Empty"));
    assertEquals(10000, db.assigned("2026-01", "Groceries"));
  }

  @Test
  public void malformedBackupCannotDestroyCurrentBudget() throws Exception {
    db.save(entry("2026-01-01", 1000, ""), false);
    JSONObject backup = new JSONObject(db.backup());
    backup.getJSONArray("entries").getJSONObject(0).put("amount", 1.25);
    assertThrows(IllegalArgumentException.class, () -> db.restore(backup.toString()));
    assertEquals(1000, db.total("2026-01-31"));
    assertEquals(1, db.entries().size());
  }

  @Test
  public void masterCsvRoundTripsAndRecognizesExistingIds() {
    Entry e = entry("2026-01-01", -1234, "Groceries");
    e.payee = "=formula";
    e.memo = "line 1\nline 2, \"quotes\"";
    e.cleared = true;
    db.save(e, false);
    List<List<String>> rows = Finance.parseCsv(db.masterCsv(), ',');
    CsvImport.Preview p = CsvImport.preview(rows, new CsvImport.Mapping(), List.of());
    assertTrue(p.errors.toString(), p.errors.isEmpty());
    assertEquals(e.payee, p.entries.get(0).payee);
    assertEquals(e.memo, p.entries.get(0).memo);
    assertEquals(e.amount, p.entries.get(0).amount);
    assertEquals(
        1, CsvImport.preview(rows, new CsvImport.Mapping(), db.entries()).existingIds.size());
  }

  @Test
  public void editingTransactionPreservesIdAndRecalculates() {
    Entry e = entry("2026-01-01", -1000, "");
    db.save(e, false);
    e.category = "Groceries";
    e.amount = -500;
    db.save(e, true);
    assertEquals(1, db.entries().size());
    assertEquals(-500, db.activity("2026-01", "Groceries"));
    assertEquals(0, db.ready("2026-01"));
  }
}
