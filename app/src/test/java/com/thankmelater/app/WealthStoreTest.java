package com.thankmelater.app;

import static org.junit.Assert.*;

import java.time.LocalDate;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
public class WealthStoreTest {
  private BudgetDb db;
  private WealthStore store;

  @Before
  public void setup() {
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    store = new WealthStore(db);
  }

  @After
  public void close() {
    db.close();
  }

  private WealthStore.Valuation value(String date, long asset, long loan) {
    return new WealthStore.Valuation(date, asset, loan, "Manual test");
  }

  private void account(String name, long amount) {
    db.addName("accounts", name);
    Finance.Entry e = new Finance.Entry();
    e.account = name;
    e.amount = amount;
    e.payee = "Opening balance";
    e.date = "2025-01-01";
    db.save(e, false);
  }

  @Test
  public void homeEquityAndExistingAccountsCountExactlyOnce() {
    account("Checking", 1000000);
    account("Card", -200000);
    store.add("Home", "property", value("2025-01-01", 50000000, 30000000));
    store.add("Investments", "investment", value("2025-01-01", 2500000, 0));
    store.add("Student loan", "debt", value("2025-01-01", 1500000, 0));
    WealthStore.Snapshot s = store.snapshot("2025-02-01");
    assertEquals(53500000, s.assets());
    assertEquals(31700000, s.liabilities);
    assertEquals(21800000, s.net());
    assertEquals(800000, db.ready("2025-02")); // Noncash holdings never become budget money.
  }

  @Test
  public void historicalSnapshotsNeverUseFutureValuations() {
    WealthStore.Item home = store.add("Home", "property", value("2025-03-01", 40000000, 30000000));
    store.record(home, value("2025-06-01", 45000000, 29000000));
    assertEquals(1, store.snapshot("2025-02-28").missing);
    assertEquals(0, store.snapshot("2025-02-28").net());
    assertEquals(10000000, store.snapshot("2025-04-30").net());
    assertEquals(16000000, store.snapshot("2025-06-30").net());
  }

  @Test
  public void sameDateUpdatesReplaceInsteadOfDoubleCounting() {
    WealthStore.Item item = store.add("Fund", "investment", value("2025-01-01", 100000, 0));
    store.record(item, value("2025-01-01", 125000, 0));
    assertEquals(1, store.history(item).size());
    assertEquals(125000, store.snapshot("2025-01-31").net());
  }

  @Test
  public void negativeEquityIsRepresentedAsNegativeNetWorth() {
    store.add("Underwater home", "property", value("2025-01-01", 20000000, 25000000));
    assertEquals(-5000000, store.snapshot("2025-01-31").net());
  }

  @Test
  public void invalidHoldingsAreAtomic() {
    assertThrows(
        IllegalArgumentException.class, () -> store.add("Bad", "debt", value("2025-01-01", -1, 0)));
    assertThrows(
        IllegalArgumentException.class,
        () -> store.add("Bad", "investment", value("2025-01-01", 100, 100)));
    assertThrows(
        IllegalArgumentException.class,
        () -> store.add("Future", "asset", value(LocalDate.now().plusDays(1).toString(), 100, 0)));
    assertTrue(store.items().isEmpty());
  }

  @Test
  public void backupRoundTripPreservesHistoryAndRejectsCorruption() throws Exception {
    WealthStore.Item item = store.add("Home", "property", value("2025-01-01", 40000000, 30000000));
    store.record(item, value("2025-02-01", 41000000, 29900000));
    String backup = db.backup();
    store.remove(item);
    assertEquals(0, store.snapshot("2025-02-01").net());
    db.restore(backup);
    assertEquals(11100000, store.snapshot("2025-02-01").net());
    assertEquals(2, store.history(store.items().get(0)).size());
    JSONObject corrupt = new JSONObject(backup);
    corrupt.getJSONArray("wealth_values").getJSONObject(0).put("debt", 1.25);
    assertThrows(IllegalArgumentException.class, () -> db.restore(corrupt.toString()));
    assertEquals(11100000, store.snapshot("2025-02-01").net());
  }

  @Test
  public void legacyBackupsRestoreWithoutWealthFields() throws Exception {
    account("Checking", 12300);
    JSONObject old = new JSONObject(db.backup());
    old.put("version", 1);
    old.remove("wealth_items");
    old.remove("wealth_values");
    store.add("New", "asset", value("2025-01-01", 100, 0));
    db.restore(old.toString());
    assertTrue(store.items().isEmpty());
    assertEquals(12300, store.snapshot("2025-01-01").net());
  }

  @Test
  public void databaseUpgradeKeepsExistingTransactions() {
    db.close();
    android.content.Context context = RuntimeEnvironment.getApplication();
    context.deleteDatabase("pocket-budget.db");
    try (android.database.sqlite.SQLiteDatabase legacy =
        context.openOrCreateDatabase("pocket-budget.db", 0, null)) {
      legacy.execSQL("CREATE TABLE accounts(name TEXT PRIMARY KEY NOT NULL)");
      legacy.execSQL("INSERT INTO accounts VALUES('Checking')");
      legacy.execSQL("CREATE TABLE categories(name TEXT PRIMARY KEY NOT NULL)");
      legacy.execSQL(
          "CREATE TABLE entries(id TEXT PRIMARY KEY,date TEXT,account TEXT,category TEXT,payee"
              + " TEXT,memo TEXT,amount INTEGER,cleared INTEGER,transfer TEXT)");
      legacy.execSQL(
          "INSERT INTO entries VALUES('old','2025-01-01','Checking',NULL,'Opening','',12300,1,'')");
      legacy.setVersion(1);
    }
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    store = new WealthStore(db);
    assertEquals(12300, store.snapshot("2025-01-01").net());
    store.add("Fund", "investment", value("2025-01-01", 10000, 0));
    assertEquals(22300, store.snapshot("2025-01-01").net());
  }

  @Test
  public void deletingHoldingRemovesHistoryAndCsvEscapesNames() {
    WealthStore.Item item = store.add("=unsafe", "debt", value("2025-01-01", 10000, 0));
    assertTrue(store.csv().contains("'=unsafe"));
    assertTrue(store.csv().contains("-100.00"));
    store.remove(item);
    assertTrue(store.history(item).isEmpty());
  }
}
