package com.thankmelater.app;

import static org.junit.Assert.*;

import com.thankmelater.app.Finance.Entry;
import java.time.YearMonth;
import java.util.*;
import org.junit.Test;

public class ReportDataTest {
  private int ids;

  private Entry e(String account, String date, long amount, String category, String payee) {
    Entry x = new Entry();
    x.id = "t" + (++ids);
    x.account = account;
    x.accountKind = account.equals("Brokerage") ? "investment" : "budget";
    x.date = date;
    x.amount = amount;
    x.category = category;
    x.payee = payee;
    return x;
  }

  private List<Entry> sample() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-01-01", 100000, "", "Opening balance")); // not income
    all.add(e("Checking", "2026-01-02", 300000, "", "Paycheck"));
    all.add(e("Checking", "2026-01-05", -50000, "Groceries", "Market"));
    all.add(e("Checking", "2026-01-06", -20000, "Fun", "Cinema"));
    all.add(e("Checking", "2026-01-07", 5000, "Groceries", "Market")); // refund
    all.add(e("Checking", "2026-01-08", -7000, "", "Unlinked card payment")); // not spending
    Entry out = e("Checking", "2026-01-10", -40000, "", "Transfer to Savings"),
        in = e("Savings", "2026-01-10", 40000, "", "Transfer from Checking");
    out.transfer = in.transfer = "s1";
    all.add(out);
    all.add(in);
    all.add(e("Checking", "2026-02-02", 300000, "", "Paycheck"));
    all.add(e("Checking", "2026-02-05", -400000, "Fun", "Airline")); // overspent month
    all.add(e("Brokerage", "2026-02-09", -9999, "Fun", "Fee")); // tracking: ignored
    all.add(e("Checking", "2026-04-01", -1000, "Fun", "Outside the range"));
    return all;
  }

  @Test
  public void monthsAddUpAndMatchTheFlowDiagram() {
    List<Entry> all = sample();
    ReportData.Result r =
        ReportData.compute(all, YearMonth.of(2026, 3), 3, Set.of("Savings"));
    assertEquals(3, r.months.size());
    assertEquals(YearMonth.of(2026, 1), r.months.get(0).month);
    ReportData.Month jan = r.months.get(0), feb = r.months.get(1), mar = r.months.get(2);
    assertEquals(300000, jan.income);
    assertEquals(65000, jan.spending); // 50,000 + 20,000 − 5,000 refund
    assertEquals(40000, jan.saved);
    assertEquals(235000, jan.leftOver());
    assertEquals(-100000, feb.leftOver());
    assertEquals(0, mar.income + mar.spending + mar.saved);
    assertEquals(600000, r.income);
    assertEquals(465000, r.spending);
    assertEquals(Integer.valueOf(23), r.leftOverPercent());
    for (ReportData.Month m : r.months) {
      CashFlowData.Result c = CashFlowData.compute(all, m.month, Set.of("Savings"));
      assertEquals(c.income, m.income);
      assertEquals(c.spending, m.spending);
      assertEquals(c.netSaved(), m.saved);
    }
  }

  @Test
  public void categoriesAndPayeesRankLargestFirstNetOfRefunds() {
    ReportData.Result r =
        ReportData.compute(sample(), YearMonth.of(2026, 3), 3, Set.of("Savings"));
    assertEquals(List.of("Fun", "Groceries"), new ArrayList<>(r.categories.keySet()));
    assertEquals(Long.valueOf(420000), r.categories.get("Fun"));
    assertEquals(Long.valueOf(45000), r.categories.get("Groceries"));
    assertEquals(List.of("Airline", "Market", "Cinema"), new ArrayList<>(r.payees.keySet()));
    assertEquals(Long.valueOf(45000), r.payees.get("Market"));
    long payeeTotal = 0;
    for (long v : r.payees.values()) payeeTotal += v;
    assertEquals(r.spending, payeeTotal);
  }

  @Test
  public void withoutSavingsAccountsNothingCountsAsSaved() {
    ReportData.Result r = ReportData.compute(sample(), YearMonth.of(2026, 2), 2, Set.of());
    assertFalse(r.savingsChosen);
    assertEquals(0, r.saved);
  }

  @Test
  public void aRangeLongerThanTheHistoryStartsAtTheFirstRecords() {
    ReportData.Result r = ReportData.compute(sample(), YearMonth.of(2026, 3), 24, Set.of());
    assertTrue(r.trimmed);
    assertEquals(YearMonth.of(2026, 1), r.months.get(0).month);
    assertEquals(3, r.months.size());
    assertEquals(600000, r.income);
  }

  @Test
  public void anEmptyRangeIsEmpty() {
    ReportData.Result r = ReportData.compute(sample(), YearMonth.of(2030, 1), 6, Set.of());
    assertTrue(r.empty());
    assertNull(r.leftOverPercent());
    assertTrue(r.categories.isEmpty());
  }

  private static long sum(Map<String, Long> m) {
    long s = 0;
    for (long v : m.values()) s += v;
    return s;
  }

  @Test
  public void aRefundInALaterMonthIsShownAsARefundNotDropped() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-01-05", -10000, "Groceries", "Market"));
    all.add(e("Checking", "2026-02-05", 10000, "Groceries", "Market"));
    ReportData.Result r = ReportData.compute(all, YearMonth.of(2026, 2), 2, Set.of());
    assertEquals(10000, r.spending);
    assertEquals(10000, r.refunds);
    assertEquals(0, r.leftOver());
    assertEquals(-10000, r.months.get(0).leftOver());
    assertEquals(10000, r.months.get(1).leftOver());
    // Categories add up to spending, refunds to refunds: nothing silently disappears.
    assertEquals(Map.of("Groceries", 10000L), r.categories);
    assertEquals(Map.of("Groceries", 10000L), r.categoryRefunds);
    assertEquals(r.spending, sum(r.categories));
    assertEquals(r.refunds, sum(r.categoryRefunds));
    // Over the range the payee broke even.
    assertTrue(r.payees.isEmpty());
    assertTrue(r.payeeRefunds.isEmpty());
    assertFalse(r.empty());
  }

  @Test
  public void aRefundFromAnotherPayeeNeverMakesASharePassAHundredPercent() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-03-02", -10000, "Home", "Shop A"));
    all.add(e("Checking", "2026-03-09", 9000, "Home", "Shop B"));
    ReportData.Result r = ReportData.compute(all, YearMonth.of(2026, 3), 1, Set.of());
    assertEquals(1000, r.spending);
    assertEquals(Map.of("Home", 1000L), r.categories);
    assertEquals(Map.of("Shop A", 10000L), r.payees);
    assertEquals(Map.of("Shop B", 9000L), r.payeeRefunds);
    // Payee shares are measured against the payees' own total, so each stays within 100%.
    for (long v : r.payees.values()) assertTrue(v <= r.payeeTotal());
    for (long v : r.categories.values()) assertTrue(v <= r.spending);
  }

  @Test
  public void aRangeWithOnlyRefundsStillReports() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2025-11-20", -5000, "Fun", "Store"));
    all.add(e("Checking", "2026-01-10", 5000, "Fun", "Store"));
    ReportData.Result r = ReportData.compute(all, YearMonth.of(2026, 1), 1, Set.of());
    assertEquals(0, r.spending);
    assertEquals(5000, r.refunds);
    assertEquals(5000, r.leftOver());
    assertTrue(r.categories.isEmpty());
    assertEquals(Map.of("Fun", 5000L), r.categoryRefunds);
    assertEquals(Map.of("Store", 5000L), r.payeeRefunds);
    assertFalse(r.empty());
  }

  @Test
  public void theCurrentMonthLeavesOutTransactionsNotYetDated() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-04-01", 200000, "", "Paycheck"));
    all.add(e("Checking", "2026-04-03", -3000, "Fun", "Cinema"));
    all.add(e("Checking", "2026-04-20", -50000, "Housing", "Landlord")); // scheduled, not yet
    all.add(e("Checking", "2026-04-30", 100000, "", "Bonus")); // not yet
    ReportData.Result r =
        ReportData.compute(all, java.time.LocalDate.of(2026, 4, 10), 1, Set.of());
    assertEquals(200000, r.income);
    assertEquals(3000, r.spending);
    assertEquals(List.of("Fun"), new ArrayList<>(r.categories.keySet()));
    assertFalse(r.payees.containsKey("Landlord"));
    assertEquals("2026-04-01", r.from);
    assertEquals("2026-04-10", r.to);
    // A past month is counted in full.
    ReportData.Result past = ReportData.compute(all, YearMonth.of(2026, 4), 1, Set.of());
    assertEquals(53000, past.spending);
    assertEquals("2026-04-30", past.to);
  }

  @Test
  public void theRangeStartsAtTheFirstRecordEvenIfItIsOnlyAStartingBalance() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-01-01", 100000, "", "Opening balance"));
    all.add(e("Checking", "2026-01-15", -2000, "", "Unsorted card payment"));
    all.add(e("Checking", "2026-02-03", 300000, "", "Paycheck"));
    ReportData.Result r = ReportData.compute(all, YearMonth.of(2026, 2), 12, Set.of());
    assertTrue(r.trimmed);
    // January has no income or spending, but it is when the records begin.
    assertEquals(YearMonth.of(2026, 1), r.months.get(0).month);
    assertEquals(2, r.months.size());
    assertEquals("2026-01-01", r.from);
  }

  @Test
  public void theTransactionsBehindAFigureMatchTheReportExactly() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-01-01", 100000, "", "Opening balance"));
    all.add(e("Checking", "2026-02-03", -1000, "Fun", "Shop"));
    all.add(e("Checking", "2026-02-04", -2000, "Fun", "Workshop")); // substring, not the payee
    all.add(e("Checking", "2026-02-05", 400, "Fun", " Shop ")); // same payee once trimmed
    all.add(e("Checking", "2025-06-01", -9000, "Fun", "Shop")); // before the range
    all.add(e("Checking", "2026-03-20", -9000, "Fun", "Shop")); // after "as of"
    all.add(e("Brokerage", "2026-02-06", -9000, "Fun", "Shop")); // tracking account
    all.add(e("Savings", "2026-02-07", -9000, "Fun", "Shop")); // chosen savings account
    Entry out = e("Checking", "2026-02-08", -9000, "Fun", "Shop"),
        in = e("Savings", "2026-02-08", 9000, "", "Shop");
    out.transfer = in.transfer = "x1"; // a transfer is never spending
    all.add(out);
    all.add(in);
    Set<String> savings = Set.of("Savings");
    java.time.LocalDate asOf = java.time.LocalDate.of(2026, 3, 10);
    ReportData.Result r = ReportData.compute(all, asOf, 3, savings);
    assertEquals("2026-01-01", r.from);
    assertEquals("2026-03-10", r.to);
    List<Entry> shop = ReportData.behind(all, r.from, r.to, savings, "", "Shop", ReportData.ALL);
    assertEquals(2, shop.size());
    long net = 0;
    for (Entry x : shop) net -= x.amount;
    assertEquals(r.payees.get("Shop").longValue(), net);
    List<Entry> fun = ReportData.behind(all, r.from, r.to, savings, "Fun", "", ReportData.SPENDING);
    long funNet = 0;
    for (Entry x : fun) funNet -= x.amount;
    assertEquals(3, fun.size());
    assertEquals(r.categories.get("Fun").longValue(), funNet);
  }

  @Test
  public void spendingAndRefundDrilldownsEachAddUpToTheirOwnFigure() {
    List<Entry> all = new ArrayList<>();
    all.add(e("Checking", "2026-01-01", 500000, "", "Opening balance"));
    all.add(e("Checking", "2026-01-10", -10000, "Groceries", "Market")); // bought in January
    all.add(e("Checking", "2026-02-10", 10000, "Groceries", "Market")); // returned in February
    all.add(e("Checking", "2026-03-03", -8000, "Groceries", "Market")); // March: spent 80,
    all.add(e("Checking", "2026-03-04", 3000, "Groceries", "Market")); // got 30 back: net 50
    ReportData.Result r =
        ReportData.compute(all, java.time.LocalDate.of(2026, 3, 31), 3, Set.of());
    assertEquals(15000, r.categories.get("Groceries").longValue());
    assertEquals(10000, r.categoryRefunds.get("Groceries").longValue());

    List<Entry> spent =
        ReportData.behind(all, r.from, r.to, Set.of(), "Groceries", "", ReportData.SPENDING);
    long spentNet = 0;
    for (Entry x : spent) spentNet -= x.amount;
    assertEquals(3, spent.size()); // January's purchase and both March entries
    assertEquals(r.categories.get("Groceries").longValue(), spentNet);

    List<Entry> back =
        ReportData.behind(all, r.from, r.to, Set.of(), "Groceries", "", ReportData.REFUNDS);
    assertEquals(1, back.size());
    assertEquals("2026-02-10", back.get(0).date);
    assertEquals(r.categoryRefunds.get("Groceries").longValue(), back.get(0).amount);

    // Every month together is the net: spending less refunds.
    long net = 0;
    for (Entry x : ReportData.behind(all, r.from, r.to, Set.of(), "Groceries", "", ReportData.ALL))
      net -= x.amount;
    assertEquals(spentNet - 10000, net);
  }

  @Test
  public void axisStepsAndLabelsAreRound() {
    assertEquals(200000, ColumnChart.niceStep(800000, 4)); // $8,000 range → $2,000 steps
    assertEquals(50000, ColumnChart.niceStep(180000, 4));
    assertEquals(1, ColumnChart.niceStep(0, 4));
    assertEquals("0", ColumnChart.compact(0));
    assertEquals("600", ColumnChart.compact(60000));
    assertEquals("2K", ColumnChart.compact(200000));
    assertEquals("1.5K", ColumnChart.compact(150000));
    assertEquals("-4K", ColumnChart.compact(-400000));
    assertEquals("25K", ColumnChart.compact(2500000));
    assertEquals("1.2M", ColumnChart.compact(120000000));
  }
}
