package com.thankmelater.app;

import static org.junit.Assert.*;

import com.thankmelater.app.Finance.Entry;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/**
 * Everything the app saves must load back exactly: full backups, the master CSV, and the file
 * decoding in between. The budget built here uses every feature and awkward text on purpose.
 */
@RunWith(RobolectricTestRunner.class)
public class SaveAndLoadTest {
  private BudgetDb db;

  @Before
  public void setup() {
    fresh();
  }

  @After
  public void cleanup() {
    db.close();
  }

  private void fresh() {
    if (db != null) db.close();
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
  }

  private static int ids;

  private Entry entry(String account, String date, long amount, String category, String payee) {
    Entry e = new Entry();
    e.id = "e" + (++ids);
    e.account = account;
    e.date = date;
    e.amount = amount;
    e.category = category;
    e.payee = payee;
    return e;
  }

  private static final String CARD = "Visa, \"Gold\"", CAFE = "Café 💳 wallet";

  /** A budget that uses every feature, with text that tends to break files. */
  private void buildEverything() throws Exception {
    db.currency("EUR");
    for (String a : new String[] {"Checking", CARD, "Car loan", "Brokerage", CAFE, "=Joint"})
      db.addName("accounts", a);
    db.accountSubtype("Checking", "checking");
    db.accountSubtype(CARD, "credit_card");
    db.accountSubtype("Car loan", "loan");
    db.accountKind("Car loan", "debt");
    db.accountSubtype("Brokerage", "investment");
    db.accountKind("Brokerage", "investment");
    db.accountSubtype(CAFE, "cash");
    db.reorderAccounts(List.of("Checking", "=Joint", CARD, "Car loan", "Brokerage", CAFE));
    db.addName("categories", "Kids' stuff 👧");
    db.addName("categories", "-Misc");
    db.categoryGroup("Groceries", "Needs");
    db.categoryGroup("Kids' stuff 👧", "Wants, \"fun\"");
    db.categoryGroup("-Misc", "Wants, \"fun\"");

    List<Entry> rows = new ArrayList<>();
    Entry opening = entry("Checking", "2026-01-01", 500000, "", "Opening balance");
    opening.cleared = true;
    rows.add(opening);
    rows.add(entry(CARD, "2026-01-01", -120000, "", "Opening balance"));
    rows.add(entry("Car loan", "2026-01-01", -900000, "", "Opening balance"));
    rows.add(entry("Brokerage", "2026-01-01", 2500000, "", "Opening balance"));
    rows.add(entry(CAFE, "2026-01-01", 4000, "", "Opening balance"));
    Entry weird = entry("Checking", "2026-01-05", -1234, "Groceries", "  Marché \"Bio\", Ltd  ");
    weird.memo = "line one\nline two, with \"quotes\"\r\nand =SUM(A1) +1 @x -2 'q";
    rows.add(weird);
    Entry formula = entry("=Joint", "2026-01-05", -500, "-Misc", "=HYPERLINK(\"x\")");
    formula.memo = "\ttabbed";
    rows.add(formula);
    // Same-day transactions keep their order.
    rows.add(entry("Checking", "2026-01-06", -100, "Groceries", "First of the day"));
    rows.add(entry("Checking", "2026-01-06", -200, "Groceries", "Second of the day"));
    rows.add(entry("Checking", "2027-03-01", -999, "", "Future-dated"));
    db.importEntries(rows, false);

    Entry a = entry("Checking", "2026-01-10", -50000, "", "Transfer to " + CARD),
        b = entry(CARD, "2026-01-10", 50000, "", "Transfer from Checking");
    a.transfer = b.transfer = "card-payment";
    db.importEntries(List.of(a, b), false);

    Entry part1 = entry("Checking", "2026-01-12", -6420, "Groceries", "Warehouse Club"),
        part2 = entry("Checking", "2026-01-12", -1880, "Kids' stuff 👧", "Warehouse Club");
    part1.memo = "Food";
    part2.memo = "Towels";
    db.saveSplit(null, List.of(part1, part2));

    db.addEnvelope(CARD);
    String loanEnvelope = db.addEnvelope("Car loan");
    Entry pay = entry("Checking", "2026-01-15", -30000, loanEnvelope, "Transfer to Car loan"),
        paid = entry("Car loan", "2026-01-15", 30000, "", "Transfer from Checking");
    pay.transfer = paid.transfer = "loan-payment";
    db.importEntries(List.of(pay, paid), false);

    db.allocate("2026-01", "Groceries", 45000);
    db.allocate("2026-01", CARD, 120000);
    db.allocate("2026-02", "Groceries", -5000);
    db.allocate("2026-01", loanEnvelope, 30000);

    Recurring rent = new Recurring();
    rent.account = "Checking";
    rent.category = "Housing";
    rent.payee = "Rent № 4";
    rent.memo = "monthly, \"due\" 1st";
    rent.amount = -180000;
    rent.every = "month";
    rent.start = "2027-01-01";
    db.saveRecurring(rent);

    WealthStore wealth = new WealthStore(db);
    wealth.add(
        "Home \"Maple\", unit 2",
        "property",
        new WealthStore.Valuation("2026-01-01", 42500000, 29000000, "Appraisal,\n2026"));
  }

  @Test
  public void fullBackupRestoresExactly() throws Exception {
    buildEverything();
    String first = db.backup();
    long ready = db.ready("2026-01");
    fresh();
    db.restore(first);
    assertEquals(first, db.backup());
    assertEquals(ready, db.ready("2026-01"));
    // And once more, from the restored copy.
    db.restore(db.backup());
    assertEquals(first, db.backup());
  }

  @Test
  public void restoreReplacesEverythingThatWasThere() throws Exception {
    buildEverything();
    String backup = db.backup();
    fresh();
    db.addName("accounts", "Leftover");
    db.addName("categories", "Leftover category");
    db.importEntries(List.of(entry("Leftover", "2026-02-02", -1, "", "Old")), false);
    db.restore(backup);
    assertFalse(db.names("accounts").contains("Leftover"));
    assertFalse(db.names("categories").contains("Leftover category"));
    assertEquals(backup, db.backup());
  }

  @Test
  public void aDamagedBackupChangesNothing() throws Exception {
    buildEverything();
    String before = db.backup();
    String[] damaged = {
      before.substring(0, before.length() / 2),
      before.replace("\"amount\": -1234", "\"amount\": -12.34"),
      before.replace("\"Opening balance\"", "\"\""),
      // Only one side of a transfer renamed: the pair no longer matches.
      before.replaceFirst("\"transfer\": \"card-payment\"", "\"transfer\": \"broken\""),
      before.replaceFirst("\"category\": \"Car loan\"", "\"category\": \"Nowhere\""),
    };
    for (int i = 0; i < damaged.length; i++) {
      String bad = damaged[i];
      assertNotEquals("case " + i + " changed nothing", before, bad);
      try {
        db.restore(bad);
        fail("case " + i + " restored");
      } catch (Exception expected) {
        // rejected, as it should be
      }
      assertEquals("case " + i, before, db.backup());
    }
  }

  @Test
  public void masterCsvRebuildsTheTransactionsExactly() throws Exception {
    buildEverything();
    String csv = db.masterCsv();
    fresh();
    CsvImport.Preview p =
        CsvImport.preview(Finance.parseCsv(csv, ','), new CsvImport.Mapping(), List.of());
    assertEquals(Collections.emptyList(), p.errors);
    assertTrue(p.master);
    List<Entry> rows = new ArrayList<>(p.entries);
    Collections.reverse(rows); // as the app does: oldest first
    db.importEntries(rows, true);
    assertEquals(csv, db.masterCsv());
    // The loan's envelope link comes back from its payment.
    assertEquals("Car loan", db.envelope("Car loan"));

    // Importing the same file again adds nothing.
    CsvImport.Preview again =
        CsvImport.preview(Finance.parseCsv(csv, ','), new CsvImport.Mapping(), db.entries());
    assertEquals(again.entries.size(), again.existingIds.size());
  }

  @Test
  public void filesWithAByteOrderMarkOrUtf16StillLoad() throws Exception {
    buildEverything();
    String backup = db.backup();
    byte[] utf8 = backup.getBytes(StandardCharsets.UTF_8);
    byte[] withBom = new byte[utf8.length + 3];
    withBom[0] = (byte) 0xef;
    withBom[1] = (byte) 0xbb;
    withBom[2] = (byte) 0xbf;
    System.arraycopy(utf8, 0, withBom, 3, utf8.length);
    assertEquals(backup, YnabImport.decode(withBom));
    assertEquals(backup, YnabImport.decode(backup.getBytes(StandardCharsets.UTF_16)));
    fresh();
    db.restore(YnabImport.decode(withBom));
    assertEquals(backup, db.backup());
  }

  @Test
  public void aLargeHistoryFitsTheFileLimit() throws Exception {
    db.addName("accounts", "Checking");
    List<Entry> rows = new ArrayList<>();
    for (int i = 0; i < 50000; i++)
      rows.add(
          entry(
              "Checking",
              String.format(Locale.ROOT, "20%02d-%02d-%02d", 10 + i / 4000, 1 + i / 400 % 12, 1 + i % 28),
              -(1000 + i),
              i % 3 == 0 ? "Groceries" : "",
              "Payee number " + i));
    db.importEntries(rows, false);
    int backupBytes = db.backup().getBytes(StandardCharsets.UTF_8).length;
    int csvBytes = db.masterCsv().getBytes(StandardCharsets.UTF_8).length;
    assertTrue("backup " + backupBytes, backupBytes < MainActivity.MAX_FILE_BYTES);
    assertTrue("csv " + csvBytes, csvBytes < MainActivity.MAX_FILE_BYTES);
  }

  @Test
  public void everyOlderBackupVersionStillRestores() throws Exception {
    buildEverything();
    JSONObject current = new JSONObject(db.backup());
    for (int version = 1; version <= 8; version++) {
      JSONObject old = new JSONObject(current.toString());
      old.put("version", version);
      if (version < 8) old.remove("account_envelopes");
      if (version < 7) old.remove("category_groups");
      if (version < 6) {
        old.remove("recurring");
        for (int i = 0; i < old.getJSONArray("entries").length(); i++)
          old.getJSONArray("entries").getJSONObject(i).remove("split");
        // Version 5 and earlier had no splits or categorized transfers.
        org.json.JSONArray kept = new org.json.JSONArray();
        for (int i = 0; i < old.getJSONArray("entries").length(); i++) {
          JSONObject e = old.getJSONArray("entries").getJSONObject(i);
          if (!e.getString("payee").equals("Warehouse Club")
              && !e.getString("transfer").equals("loan-payment")) kept.put(e);
        }
        old.put("entries", kept);
      }
      if (version < 4) old.remove("account_subtypes");
      if (version < 3) old.remove("account_kinds");
      fresh();
      db.restore(old.toString());
      assertEquals("version " + version, current.getJSONArray("accounts").length(),
          db.names("accounts").size());
    }
  }
}
