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
