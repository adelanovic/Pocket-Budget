package com.pocketbudget.local;

import static org.junit.Assert.*;

import com.pocketbudget.local.Finance.Entry;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

@RunWith(RobolectricTestRunner.class)
public class SplitsAndRecurringTest {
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

  private Entry part(String category, long amount) {
    Entry e = new Entry();
    e.account = "Checking";
    e.date = "2026-03-04";
    e.payee = "Costco";
    e.category = category;
    e.amount = amount;
    return e;
  }

  private List<Entry> costco() {
    return new ArrayList<>(
        List.of(part("Groceries", -8000), part("Personal", -2000), part("Bills", -500)));
  }

  @Test
  public void splitPartsCountTowardEachCategory() {
    db.saveSplit(null, costco());
    assertEquals(-8000, db.activity("2026-03", "Groceries"));
    assertEquals(-2000, db.activity("2026-03", "Personal"));
    assertEquals(-10500, db.balance("Checking", "2026-12-31"));
    List<Entry> parts = db.splitParts(db.entries().get(0).split);
    assertEquals(3, parts.size());
    assertEquals("Groceries", parts.get(0).category);
  }

  @Test
  public void editingASplitReplacesAllItsParts() {
    db.saveSplit(null, costco());
    String split = db.entries().get(0).split;
    List<Entry> edited = new ArrayList<>(List.of(part("Groceries", -9000), part("Bills", -1500)));
    edited.get(0).split = split;
    db.saveSplit(null, edited);
    assertEquals(2, db.splitParts(split).size());
    assertEquals(-10500, db.balance("Checking", "2026-12-31"));
    assertEquals(0, db.activity("2026-03", "Personal"));
  }

  @Test
  public void anOrdinaryTransactionCanBecomeASplit() {
    Entry single = part("Groceries", -10500);
    db.save(single, false);
    db.saveSplit(single.id, costco());
    assertEquals(3, db.entries().size());
    assertEquals(-10500, db.balance("Checking", "2026-12-31"));
  }

  @Test
  public void deletingOnePartDeletesTheWholeSplitAndClearingCoversAll() {
    db.saveSplit(null, costco());
    Entry any = db.entries().get(1);
    db.cleared(any);
    for (Entry e : db.entries()) assertTrue(e.cleared);
    db.delete(any);
    assertTrue(db.entries().isEmpty());
  }

  @Test
  public void bankDuplicatesStillMatchASplitTransaction() {
    db.saveSplit(null, costco());
    List<Entry> bank = db.bankView();
    assertEquals(1, bank.size());
    assertEquals(-10500, bank.get(0).amount);
    CsvImport.Mapping m = new CsvImport.Mapping();
    m.date = 0;
    m.payee = 1;
    m.amount = 2;
    m.account = "Checking";
    String csv = "Date,Description,Amount\n3/4/2026,Costco,-105.00\n";
    CsvImport.Preview p =
        CsvImport.preview(Finance.parseCsv(csv, Finance.delimiter(csv)), m, db.bankView());
    assertEquals(1, p.duplicates.size());
  }

  @Test
  public void splitsSurviveMasterCsvAndBackup() throws Exception {
    db.saveSplit(null, costco());
    String csv = db.masterCsv();
    assertTrue(csv.startsWith(CsvImport.MASTER_HEADER));
    String backup = db.backup();

    db.restore(backup);
    assertEquals(3, db.splitParts(db.entries().get(0).split).size());

    db.close();
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    CsvImport.Preview p =
        CsvImport.preview(
            Finance.parseCsv(csv, Finance.delimiter(csv)), new CsvImport.Mapping(), db.entries());
    assertTrue(p.master);
    db.importEntries(p.entries, true);
    assertEquals(1, db.bankView().size());
    assertEquals(3, db.entries().size());
  }

  @Test
  public void aSplitWithOnePartIsRejectedOnImport() {
    Entry lonely = part("Groceries", -100);
    lonely.split = "abc";
    assertThrows(IllegalArgumentException.class, () -> db.importEntries(List.of(lonely), true));
    assertThrows(
        IllegalArgumentException.class, () -> db.saveSplit(null, List.of(part("Bills", -1))));
  }

  private Recurring rent() {
    Recurring r = new Recurring();
    r.account = "Checking";
    r.category = "Housing";
    r.payee = "Rent";
    r.amount = -150000;
    r.every = "month";
    r.start = "2026-01-31";
    return r;
  }

  @Test
  public void recurringEntersEachDueOccurrenceOnce() {
    db.saveRecurring(rent());
    assertEquals(3, db.postDueRecurring("2026-03-31"));
    assertEquals(0, db.postDueRecurring("2026-03-31"));
    List<String> dates = new ArrayList<>();
    for (Entry e : db.entries()) dates.add(e.date);
    // Month-end rules land on the last day of shorter months without drifting.
    assertEquals(List.of("2026-03-31", "2026-02-28", "2026-01-31"), dates);
    assertFalse(db.entries().get(0).cleared);
    assertEquals("Housing", db.entries().get(0).category);
    assertEquals("2026-04-30", db.recurring().get(0).next().toString());
  }

  @Test
  public void skippingDeletingAndRenamingRecurring() {
    Recurring r = rent();
    db.saveRecurring(r);
    db.skipRecurring(r);
    assertEquals(0, db.postDueRecurring("2026-02-01"));
    assertEquals(1, db.postDueRecurring("2026-02-28"));
    db.rename("accounts", "Checking", "Main");
    db.rename("categories", "Housing", "Home");
    Recurring renamed = db.recurring().get(0);
    assertEquals("Main", renamed.account);
    assertEquals("Home", renamed.category);
    db.deleteRecurring(r.id);
    assertTrue(db.recurring().isEmpty());
    assertEquals(1, db.entries().size());
  }

  @Test
  public void recurringRulesAreBackedUp() throws Exception {
    Recurring weekly = rent();
    weekly.every = "2weeks";
    weekly.amount = 200000;
    weekly.payee = "Paycheck";
    weekly.category = "";
    db.saveRecurring(weekly);
    db.postDueRecurring("2026-02-14");
    String backup = db.backup();
    db.deleteRecurring(weekly.id);
    db.restore(backup);
    Recurring back = db.recurring().get(0);
    assertEquals("2weeks", back.every);
    assertEquals(2, back.posted);
    assertEquals("2026-02-28", back.next().toString());
    assertThrows(
        IllegalArgumentException.class,
        () -> {
          Recurring bad = rent();
          bad.account = "Nowhere";
          db.saveRecurring(bad);
        });
  }
}
