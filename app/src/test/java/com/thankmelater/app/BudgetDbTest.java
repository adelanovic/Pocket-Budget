package com.thankmelater.app;

import static org.junit.Assert.*;

import com.thankmelater.app.Finance.Entry;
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
  public void renamePreservesHistoryAndRejectsCollisions() throws Exception {
    db.accountSubtype("Checking", "checking");
    db.addName("accounts", "Card");
    Entry out = entry("2026-01-02", -5000, "");
    out.transfer = "linked";
    out.payee = "Transfer to Card";
    out.memo = "Keep this";
    Entry in = entry("2026-01-02", 5000, "");
    in.account = "Card";
    in.transfer = "linked";
    in.payee = "Transfer from Checking";
    db.importEntries(Arrays.asList(out, in), false);
    db.rename("accounts", "Checking", " Daily bank ");
    assertEquals("checking", db.accountSubtype("Daily bank"));
    assertEquals("budget", db.accountKind("Daily bank"));
    assertEquals(-5000, db.scalar("SELECT SUM(amount) FROM entries WHERE account=?", "Daily bank"));
    assertEquals(
        1, db.scalar("SELECT COUNT(*) FROM entries WHERE id=? AND memo=?", out.id, "Keep this"));
    assertEquals(
        1, db.scalar("SELECT COUNT(*) FROM entries WHERE payee=?", "Transfer from Daily bank"));
    assertThrows(IllegalArgumentException.class, () -> db.rename("accounts", "Daily bank", "card"));
    assertThrows(IllegalArgumentException.class, () -> db.addName("accounts", "CARD"));
    db.rename("accounts", "Daily bank", "DAILY BANK");
    BudgetDb.validateTransfers(db.entries());
    String backup = db.backup();
    db.restore(backup);
    assertTrue(db.masterCsv().contains("DAILY BANK"));
    assertFalse(db.names("accounts").contains("Checking"));
  }

  @Test
  public void renameCategoryPreservesAllAssignments() {
    Entry e = entry("2026-01-02", -2500, "Groceries");
    db.save(e, false);
    db.allocate("2026-01", "Groceries", 10000);
    db.allocate("2026-02", "Groceries", 20000);
    db.rename("categories", "Groceries", "Food");
    assertEquals(-2500, db.activity("2026-01", "Food"));
    assertEquals(10000, db.assigned("2026-01", "Food"));
    assertEquals(20000, db.assigned("2026-02", "Food"));
    assertEquals(e.id, db.entries().get(0).id);
    assertThrows(IllegalArgumentException.class, () -> db.rename("categories", "Food", "Bills"));
  }

  @Test
  public void accountOrderIsCustomGroupedByTypeAndSurvivesRenameAndBackup() throws Exception {
    db.addName("accounts", "Amex");
    db.accountSubtype("Amex", "credit_card");
    db.addName("accounts", "Savings");
    db.addName("accounts", "Visa");
    db.accountSubtype("Visa", "credit_card");
    // Same-type accounts stay together even though Savings was created between them.
    assertEquals(List.of("Checking", "Savings", "Amex", "Visa"), db.names("accounts"));
    db.reorderAccounts(List.of("Visa", "Amex", "Savings", "Checking"));
    assertEquals(List.of("Visa", "Amex", "Savings", "Checking"), db.names("accounts"));
    db.rename("accounts", "Amex", "Gold card");
    assertEquals(List.of("Visa", "Gold card", "Savings", "Checking"), db.names("accounts"));
    db.addName("accounts", "Wallet");
    assertEquals("Wallet", db.names("accounts").get(4));
    String backup = db.backup();
    db.reorderAccounts(List.of("Wallet", "Checking", "Savings", "Gold card", "Visa"));
    db.restore(backup);
    assertEquals(
        List.of("Visa", "Gold card", "Savings", "Checking", "Wallet"), db.names("accounts"));
    assertThrows(
        IllegalArgumentException.class, () -> db.reorderAccounts(List.of("Visa", "Visa")));
  }

  @Test
  public void upgradeKeepsThePreviousTypeThenNameOrder() {
    db.close();
    android.app.Application app = RuntimeEnvironment.getApplication();
    app.deleteDatabase("pocket-budget.db");
    try (android.database.sqlite.SQLiteDatabase old =
        app.openOrCreateDatabase("pocket-budget.db", 0, null)) {
      old.execSQL(
          "CREATE TABLE accounts(name TEXT PRIMARY KEY NOT NULL,kind TEXT NOT NULL DEFAULT"
              + " 'budget',subtype TEXT NOT NULL DEFAULT 'unspecified')");
      old.execSQL(
          "CREATE TABLE entries(id TEXT PRIMARY KEY NOT NULL,date TEXT NOT NULL,account TEXT NOT"
              + " NULL,category TEXT,payee TEXT NOT NULL,memo TEXT NOT NULL,amount INTEGER NOT"
              + " NULL,cleared INTEGER NOT NULL,transfer TEXT NOT NULL)");
      old.execSQL("CREATE TABLE categories(name TEXT PRIMARY KEY NOT NULL)");
      old.execSQL("INSERT INTO accounts(name,subtype) VALUES('Visa','credit_card')");
      old.execSQL("INSERT INTO accounts(name,subtype) VALUES('bank','checking')");
      old.execSQL("INSERT INTO accounts(name,subtype) VALUES('Amex','credit_card')");
      old.execSQL("INSERT INTO accounts(name,subtype) VALUES('Brokerage','checking')");
      old.setVersion(4);
    }
    db = new BudgetDb(app);
    assertEquals(List.of("bank", "Brokerage", "Amex", "Visa"), db.names("accounts"));
  }

  @Test
  public void upgradeTurnsSlashNamesIntoGroups() {
    String old = "\uD83C\uDFE0 Needs / \uD83C\uDFE1 Rent";
    db.addName("categories", old);
    db.addName("categories", "Wants / Groceries"); // "Groceries" already exists
    db.importEntries(List.of(entry("2026-01-02", -90000, old)), true);
    db.allocate("2026-01", old, 90000);
    // Rewind to version 6, as an earlier import left it.
    android.database.sqlite.SQLiteDatabase sql = db.getWritableDatabase();
    sql.setForeignKeyConstraintsEnabled(false);
    sql.execSQL("CREATE TABLE c6(name TEXT PRIMARY KEY NOT NULL)");
    sql.execSQL("INSERT INTO c6 SELECT name FROM categories");
    sql.execSQL("DROP TABLE categories");
    sql.execSQL("ALTER TABLE c6 RENAME TO categories");
    sql.setVersion(6);
    db.close();
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    Map<String, String> groups = db.categoryGroups();
    assertEquals("Needs", groups.get("Rent"));
    assertEquals("Wants", groups.get("Wants / Groceries"));
    assertEquals(-90000, db.activity("2026-01", "Rent"));
    assertEquals(90000, db.assigned("2026-01", "Rent"));
    assertFalse(groups.containsKey(old));
  }

  @Test
  public void plainNameDropsEmojiAndDecoration() {
    assertEquals("Needs", BudgetDb.plainName("\uD83C\uDFE0 Needs"));
    assertEquals("Bills", BudgetDb.plainName("\u2014\u2014 Bills \u2014\u2014"));
    assertEquals("Kids' stuff", BudgetDb.plainName("\uD83D\uDC68\u200D\uD83D\uDC67 Kids' stuff"));
    assertEquals("Caf\u00e9 & dining", BudgetDb.plainName("Caf\u00e9 & dining \u2615\uFE0F"));
    assertEquals("\uD83C\uDF89", BudgetDb.plainName("\uD83C\uDF89"));
  }

  @Test
  public void groupsSurviveRenameAndBackup() throws Exception {
    db.categoryGroup("Groceries", "needs");
    db.categoryGroup("Housing", "Needs"); // joins the existing spelling
    db.rename("categories", "Groceries", "Food");
    assertEquals("needs", db.categoryGroups().get("Food"));
    assertEquals("needs", db.categoryGroups().get("Housing"));
    String json = db.backup();
    db.categoryGroup("Food", "");
    db.restore(json);
    assertEquals("needs", db.categoryGroups().get("Food"));
    assertEquals("", db.categoryGroups().get("Bills"));
  }

  private Entry opening(String account, long amount) {
    Entry e = entry("2026-01-01", amount, "");
    e.account = account;
    e.payee = "Opening balance";
    return e;
  }

  @Test
  public void cardEnvelopeHoldsTheOpeningDebtInsteadOfReadyToAssign() throws Exception {
    db.addName("accounts", "Visa");
    db.accountSubtype("Visa", "credit_card");
    db.importEntries(List.of(opening("Checking", 300000), opening("Visa", -100000)), false);
    assertEquals(200000, db.ready("2026-01"));
    assertEquals("Visa", db.addEnvelope("Visa"));
    assertEquals("Credit Card Payments", db.categoryGroups().get("Visa"));
    assertEquals(-100000, db.available("2026-01", "Visa"));
    assertEquals(300000, db.ready("2026-01"));
    db.allocate("2026-01", "Visa", 100000);
    assertEquals(0, db.available("2026-01", "Visa"));
    assertEquals(200000, db.ready("2026-01"));
    assertThrows(IllegalArgumentException.class, () -> db.addEnvelope("Visa"));
    // Renames keep the link, and so does a backup.
    db.rename("accounts", "Visa", "Chase Visa");
    assertEquals("Visa", db.envelope("Chase Visa"));
    db.rename("categories", "Visa", "Visa payoff");
    assertEquals("Visa payoff", db.envelope("Chase Visa"));
    db.restore(db.backup());
    assertEquals("Visa payoff", db.envelope("Chase Visa"));
    assertEquals(200000, db.ready("2026-01"));
  }

  @Test
  public void aCategoryMadeEarlierCanBecomeTheEnvelope() {
    db.addName("accounts", "AMEX");
    db.accountSubtype("AMEX", "credit_card");
    db.addName("categories", "AMEX debt");
    db.importEntries(List.of(opening("Checking", 300000), opening("AMEX", -50000)), false);
    assertEquals(0, db.available("2026-01", "AMEX debt"));
    assertEquals("AMEX debt", db.addEnvelope("AMEX", "AMEX debt"));
    assertEquals("AMEX debt", db.envelope("AMEX"));
    assertEquals("Credit Card Payments", db.categoryGroups().get("AMEX debt"));
    assertEquals(-50000, db.available("2026-01", "AMEX debt"));
    assertFalse(db.names("categories").contains("AMEX"));
    db.addName("accounts", "Visa");
    assertThrows(IllegalArgumentException.class, () -> db.addEnvelope("Visa", "AMEX debt"));
  }

  @Test
  public void debtEnvelopePaysTransfersToATrackedLoan() {
    db.addName("accounts", "Car loan");
    db.accountSubtype("Car loan", "loan");
    db.accountKind("Car loan", "debt");
    db.addName("categories", "Car loan"); // taken, so the envelope gets another name
    db.importEntries(List.of(opening("Checking", 300000), opening("Car loan", -900000)), false);
    String envelope = db.addEnvelope("Car loan");
    assertEquals("Car loan payment", envelope);
    assertEquals("Debt Payments", db.categoryGroups().get(envelope));
    assertEquals(0, db.available("2026-01", envelope));
    db.allocate("2026-01", envelope, 30000);
    assertEquals(270000, db.ready("2026-01"));
    assertEquals(envelope, db.transferCategory("Checking", "Car loan"));
    assertEquals("", db.transferCategory("Car loan", "Checking"));
    Entry out = entry("2026-01-15", -30000, envelope), in = entry("2026-01-15", 30000, "");
    in.account = "Car loan";
    out.transfer = in.transfer = "pay";
    db.importEntries(List.of(out, in), false);
    assertEquals(0, db.available("2026-01", envelope));
    assertEquals(270000, db.ready("2026-01"));
    db.editTransfer("pay", "Checking", "Car loan", "2026-01-16", 25000);
    assertEquals(5000, db.available("2026-01", envelope));
  }

  private void loanWithEnvelopePayment() {
    db.addName("accounts", "Car loan");
    db.accountSubtype("Car loan", "loan");
    db.accountKind("Car loan", "debt");
    db.importEntries(List.of(opening("Checking", 300000), opening("Car loan", -900000)), false);
    db.addEnvelope("Car loan");
    Entry out = entry("2026-01-15", -30000, "Car loan"), in = entry("2026-01-15", 30000, "");
    in.account = "Car loan";
    out.transfer = in.transfer = "pay";
    db.importEntries(List.of(out, in), false);
  }

  @Test
  public void movingADebtIntoTheBudgetKeepsBackupsRestorable() throws Exception {
    loanWithEnvelopePayment();
    db.accountKind("Car loan", "budget");
    for (Entry e : db.entries()) if (!e.transfer.isEmpty()) assertEquals("", e.category);
    db.restore(db.backup());
    assertEquals(2, db.scalar("SELECT COUNT(*) FROM entries WHERE transfer='pay'"));
  }

  @Test
  public void masterCsvOfALoanPaymentImportsIntoAFreshBudget() throws Exception {
    loanWithEnvelopePayment();
    String csv = db.masterCsv();
    db.close();
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    CsvImport.Preview p =
        CsvImport.preview(Finance.parseCsv(csv, ','), new CsvImport.Mapping(), List.of());
    assertEquals(Collections.emptyList(), p.errors);
    db.importEntries(p.entries, true);
    assertEquals("Car loan", db.envelope("Car loan"));
    assertEquals(-30000, db.activity("2026-01", "Car loan"));
    db.restore(db.backup());
    assertEquals("Car loan", db.envelope("Car loan"));
  }

  @Test
  public void importReusesNamesThatDifferOnlyByCase() {
    assertTrue(db.names("categories").contains("Groceries"));
    int categoryCount = db.names("categories").size();
    Entry e = entry("2026-01-02", -2500, "groceries");
    e.account = "CHECKING";
    db.importEntries(List.of(e), true);
    assertEquals(List.of("Checking"), db.names("accounts"));
    assertEquals(categoryCount, db.names("categories").size());
    assertEquals(-2500, db.activity("2026-01", "Groceries"));
  }

  @Test
  public void transferEditsAreAtomicAndKeepIdsNotesAndClearing() {
    db.addName("accounts", "Savings");
    Entry out = entry("2026-01-01", -10000, ""), in = entry("2026-01-01", 10000, "");
    out.transfer = in.transfer = "pair";
    in.account = "Savings";
    out.memo = "note";
    out.cleared = true;
    db.importEntries(Arrays.asList(out, in), false);
    db.editTransfer("pair", "Checking", "Savings", "2026-02-01", 25000);
    assertEquals(2, db.entries().size());
    assertEquals(
        1,
        db.scalar(
            "SELECT COUNT(*) FROM entries WHERE id=? AND amount=-25000 AND memo='note' AND"
                + " cleared=1",
            out.id));
    assertThrows(
        Exception.class, () -> db.editTransfer("pair", "Missing", "Savings", "2026-02-02", 40000));
    assertEquals(
        1,
        db.scalar(
            "SELECT COUNT(*) FROM entries WHERE id=? AND amount=-25000 AND date='2026-02-01'",
            out.id));
    BudgetDb.validateTransfers(db.entries());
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
