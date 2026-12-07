package com.thankmelater.app;

import static org.junit.Assert.*;

import com.thankmelater.app.Finance.Entry;
import java.util.*;
import org.json.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

/**
 * Editing a recurring rule's date or interval restarts its schedule. Occurrences already entered
 * must stay, and every later one must be entered exactly once: never skipped because an old
 * transaction already holds its number, never entered twice.
 */
@RunWith(RobolectricTestRunner.class)
public class RecurringScheduleTest {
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

  private Recurring rent(String start) {
    Recurring r = new Recurring();
    r.id = "rent";
    r.account = "Checking";
    r.category = "Housing";
    r.payee = "Landlord";
    r.amount = -100000;
    r.every = "month";
    r.start = start;
    db.saveRecurring(r);
    return r;
  }

  private Recurring stored() {
    for (Recurring r : db.recurring()) if (r.id.equals("rent")) return r;
    throw new AssertionError("Rule missing");
  }

  private List<String> dates() {
    List<String> d = new ArrayList<>();
    for (Entry e : db.entries()) d.add(e.date);
    Collections.sort(d);
    return d;
  }

  /** Does what the Edit recurring dialog's Save does with the dates the owner typed. */
  private void editSchedule(String nextDate, String every) {
    Recurring r = stored();
    r.reschedule(nextDate, every);
    db.saveRecurring(r);
  }

  @Test
  public void changingTheDateAfterAnOccurrenceDoesNotSkipTheNextOne() {
    rent("2026-01-01");
    assertEquals(1, db.postDueRecurring("2026-01-15"));
    editSchedule("2026-02-10", "month");
    // Before the fix the February rent reused number 0, found January's entry, and was skipped.
    assertEquals(2, db.postDueRecurring("2026-03-15"));
    assertEquals(List.of("2026-01-01", "2026-02-10", "2026-03-10"), dates());
    assertEquals(0, db.postDueRecurring("2026-03-15"));
  }

  @Test
  public void changingTheIntervalAfterSeveralOccurrencesSkipsNone() {
    rent("2026-01-01");
    assertEquals(3, db.postDueRecurring("2026-03-05"));
    editSchedule("2026-03-06", "week");
    assertEquals(4, db.postDueRecurring("2026-03-27"));
    assertEquals(
        List.of(
            "2026-01-01", "2026-02-01", "2026-03-01", "2026-03-06", "2026-03-13", "2026-03-20",
            "2026-03-27"),
        dates());
    Set<String> ids = new HashSet<>();
    for (Entry e : db.entries()) assertTrue("Duplicate id " + e.id, ids.add(e.id));
  }

  @Test
  public void savingAnUnchangedScheduleChangesNothing() {
    rent("2026-01-01");
    db.postDueRecurring("2026-02-15");
    Recurring r = stored();
    String next = r.next().toString();
    assertFalse(r.reschedule(next, "month"));
    db.saveRecurring(r);
    r = stored();
    assertFalse(r.reschedule(next, "month"));
    db.saveRecurring(r);
    assertEquals(0, db.postDueRecurring("2026-02-15"));
    assertEquals(2, stored().posted);
    assertEquals(0, stored().base);
    assertEquals(1, db.postDueRecurring("2026-03-01"));
    assertEquals(3, db.entries().size());
  }

  @Test
  public void editedSchedulesSurviveRestartAndBackupRestore() throws Exception {
    rent("2026-01-01");
    db.postDueRecurring("2026-02-15");
    editSchedule("2026-02-20", "month");
    db.postDueRecurring("2026-02-25");
    db.close();
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    assertEquals(2, stored().base);
    assertEquals(1, stored().posted);
    String backup = db.backup();

    db.close();
    RuntimeEnvironment.getApplication().deleteDatabase("pocket-budget.db");
    db = new BudgetDb(RuntimeEnvironment.getApplication());
    db.restore(backup);
    assertEquals(2, stored().base);
    assertEquals(0, db.postDueRecurring("2026-03-19"));
    assertEquals(1, db.postDueRecurring("2026-03-20"));
    assertEquals(List.of("2026-01-01", "2026-02-01", "2026-02-20", "2026-03-20"), dates());
  }

  @Test
  public void anOlderBackupWithARestartedScheduleIsRepairedOnRestore() throws Exception {
    // What 0.15.0 left behind: two rents entered, then the date edited, numbering back at zero.
    rent("2026-01-01");
    db.postDueRecurring("2026-02-15");
    JSONObject old = new JSONObject(db.backup());
    old.put("version", 8);
    old.remove("savings_accounts");
    JSONObject rule = old.getJSONArray("recurring").getJSONObject(0);
    rule.remove("base");
    rule.put("posted", 0);
    rule.put("start", "2026-02-20");
    db.restore(old.toString());
    Recurring r = stored();
    assertEquals(2, r.base + r.posted);
    assertEquals(2, db.postDueRecurring("2026-03-20"));
    assertEquals(List.of("2026-01-01", "2026-02-01", "2026-02-20", "2026-03-20"), dates());
  }

  @Test
  public void numbersNeverRepeatAcrossSkipsAndEdits() {
    rent("2026-01-01");
    db.postDueRecurring("2026-01-01");
    Recurring r = stored();
    db.skipRecurring(r);
    editSchedule("2026-02-15", "2weeks");
    editSchedule("2026-03-01", "month"); // edited twice before anything new was entered
    assertEquals(2, db.postDueRecurring("2026-04-01"));
    assertEquals(List.of("2026-01-01", "2026-03-01", "2026-04-01"), dates());
    Set<String> ids = new HashSet<>();
    for (Entry e : db.entries()) assertTrue(ids.add(e.id));
  }
}
