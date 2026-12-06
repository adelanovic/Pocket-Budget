package com.pocketbudget.local;

import static org.junit.Assert.*;

import com.pocketbudget.local.CashFlowData.Node;
import com.pocketbudget.local.CashFlowData.Result;
import com.pocketbudget.local.Finance.Entry;
import java.time.YearMonth;
import java.util.*;
import org.junit.Test;

public class CashFlowDataTest {
  private static final YearMonth MARCH = YearMonth.of(2026, 3);
  private final Map<String, String> kinds = new HashMap<>();
  private final List<Entry> entries = new ArrayList<>();

  {
    kinds.put("Checking", "budget");
    kinds.put("Visa", "budget");
    kinds.put("HYSA", "budget");
    kinds.put("Brokerage", "investment");
    kinds.put("Car loan", "debt");
    kinds.put("Amex", "debt");
  }

  private Entry entry(String date, String account, String category, String payee, long amount) {
    Entry e = new Entry();
    e.date = date;
    e.account = account;
    e.accountKind = kinds.get(account);
    e.category = category;
    e.payee = payee;
    e.amount = amount;
    entries.add(e);
    return e;
  }

  private void transfer(String date, String from, String to, long amount) {
    Entry a = entry(date, from, "", "Transfer to " + to, -amount);
    Entry b = entry(date, to, "", "Transfer from " + from, amount);
    a.transfer = b.transfer = UUID.randomUUID().toString();
  }

  private Result run(String... savings) {
    BudgetDb.validateTransfers(entries);
    return CashFlowData.compute(entries, MARCH, new HashSet<>(Arrays.asList(savings)));
  }

  private static long sum(List<Node> nodes) {
    return nodes.stream().mapToLong(n -> n.amount).sum();
  }

  private static Node node(List<Node> nodes, int role) {
    return nodes.stream().filter(n -> n.role == role).findFirst().orElse(null);
  }

  /** Both sides always balance, every width is positive, and the plug is the real change. */
  private static void assertCoherent(Result r) {
    assertEquals(sum(r.sources), sum(r.uses));
    for (Node n : r.sources) assertTrue(n.amount > 0);
    for (Node n : r.uses) assertTrue(n.amount > 0);
    Node kept = node(r.uses, CashFlowData.KEPT), drawn = node(r.sources, CashFlowData.DRAWN);
    assertFalse(kept != null && drawn != null);
    long plug = kept != null ? kept.amount : drawn != null ? -drawn.amount : 0;
    assertEquals(r.poolChange, plug);
  }

  @Test
  public void incomeSpendingAndKeptBalance() {
    entry("2026-03-01", "Checking", "", "Employer", 500000);
    entry("2026-03-03", "Checking", "Groceries", "Market", -42000);
    entry("2026-03-04", "Visa", "Housing", "Rent", -150000);
    entry("2026-02-28", "Checking", "Groceries", "Last month", -99999);
    Result r = run();
    assertEquals(500000, r.income);
    assertEquals(192000, r.spending);
    assertEquals(308000, r.poolChange);
    assertEquals(308000, node(r.uses, CashFlowData.KEPT).amount);
    assertEquals("Housing", r.uses.get(0).label); // largest category first
    assertCoherent(r);
  }

  @Test
  public void onlyLinkedTransfersToSelectedAccountsCountAsSaving() {
    entry("2026-03-01", "Checking", "", "Employer", 400000);
    transfer("2026-03-05", "Checking", "HYSA", 50000);
    transfer("2026-03-06", "Checking", "Brokerage", 30000);
    // Without a selection nothing is "saved"; an on-budget HYSA move is internal.
    Result none = run();
    assertEquals(0, none.netSaved());
    assertEquals(50000, none.internalTransfers);
    assertEquals(30000, node(none.uses, CashFlowData.TO_TRACKING).amount);
    assertNull(node(none.uses, CashFlowData.SAVINGS));
    assertCoherent(none);
    // Explicit selection: both boundaries count, the savings side is outside the pool.
    Result chosen = run("HYSA", "Brokerage");
    assertEquals(80000, chosen.netSaved());
    assertEquals(80000, node(chosen.uses, CashFlowData.SAVINGS).amount);
    assertEquals(0, chosen.internalTransfers);
    assertEquals(20, chosen.savingsRatePercent());
    assertEquals(Long.valueOf(50000), chosen.netBySavingsAccount.get("HYSA"));
    assertEquals(320000, chosen.poolChange);
    assertCoherent(chosen);
  }

  @Test
  public void netWithdrawalIsASourceNotNegativeSaving() {
    transfer("2026-03-02", "Checking", "HYSA", 10000);
    transfer("2026-03-20", "HYSA", "Checking", 60000);
    entry("2026-03-21", "Checking", "Bills", "Insurance", -45000);
    Result r = run("HYSA");
    assertEquals(10000, r.contributed);
    assertEquals(60000, r.withdrawn);
    assertNull(node(r.uses, CashFlowData.SAVINGS));
    assertEquals(50000, node(r.sources, CashFlowData.FROM_SAVINGS).amount);
    assertEquals(-1, r.savingsRatePercent());
    assertEquals(5000, node(r.uses, CashFlowData.KEPT).amount);
    assertCoherent(r);
  }

  @Test
  public void creditCardPaymentsAreNeutralButUnlinkedPaymentsNeedReview() {
    entry("2026-03-01", "Checking", "", "Employer", 300000);
    entry("2026-03-02", "Visa", "Dining", "Cafe", -8000);
    transfer("2026-03-25", "Checking", "Visa", 8000); // on-budget card: budget-neutral
    transfer("2026-03-26", "Checking", "Car loan", 25000); // linked debt payment
    entry("2026-03-27", "Checking", "", "AMEX AUTOPAY", -12000); // imported, not linked
    entry("2026-03-27", "Amex", "", "Payment thank you", 12000); // tracking side ignored
    Result r = run();
    assertEquals(8000, r.spending); // purchase, not the payment
    assertEquals(8000, r.internalTransfers);
    assertEquals(25000, node(r.uses, CashFlowData.TO_DEBT).amount);
    assertEquals(12000, node(r.uses, CashFlowData.REVIEW).amount);
    assertEquals(1, r.reviewCount);
    assertEquals(300000, r.income); // the Amex credit is not income
    assertCoherent(r);
  }

  @Test
  public void refundsNetWithinCategoryAndSurplusRefundsBecomeASource() {
    entry("2026-03-01", "Checking", "Groceries", "Market", -10000);
    entry("2026-03-08", "Checking", "Groceries", "Market refund", 2500);
    entry("2026-03-09", "Checking", "Personal", "Returned jacket", 9000);
    entry("2026-03-10", "Checking", "Personal", "Socks", -1000);
    Result r = run();
    assertEquals(Long.valueOf(7500), r.categorySpend.get("Groceries"));
    assertFalse(r.categorySpend.containsKey("Personal"));
    assertEquals(Long.valueOf(8000), r.categoryRefund.get("Personal"));
    assertEquals(8000, node(r.sources, CashFlowData.REFUNDS).amount);
    assertEquals(0, r.income);
    assertCoherent(r);
  }

  @Test
  public void overspendingDrawsOnExistingBalances() {
    entry("2026-02-01", "Checking", "", "Employer", 900000);
    entry("2026-03-01", "Checking", "", "Employer", 100000);
    entry("2026-03-02", "Checking", "Housing", "Rent", -250000);
    Result r = run();
    assertEquals(150000, node(r.sources, CashFlowData.DRAWN).amount);
    assertNull(node(r.uses, CashFlowData.KEPT));
    assertCoherent(r);
  }

  @Test
  public void startingBalancesAreNotIncome() {
    entry("2026-03-01", "Checking", "", "Starting Balance", 200000);
    entry("2026-03-01", "Visa", "", "Starting Balance", -50000);
    entry("2026-03-15", "Checking", "", "Starting balance adjustment?", 700); // not first date
    entry("2026-03-16", "Checking", "", "Employer", 300000);
    Result r = run();
    assertEquals(150000, r.opening);
    assertEquals(2, r.openingCount);
    assertEquals(300700, r.income);
    assertEquals(150000, node(r.sources, CashFlowData.OPENING).amount);
    assertCoherent(r);
  }

  @Test
  public void negativeNetOpeningBalanceIsAUseNotNegativeWidth() {
    entry("2026-03-01", "Visa", "", "Starting Balance", -80000);
    entry("2026-03-02", "Checking", "", "Employer", 50000);
    Result r = run();
    assertEquals(80000, node(r.uses, CashFlowData.OPENING_OWED).amount);
    assertEquals(30000, node(r.sources, CashFlowData.DRAWN).amount);
    assertCoherent(r);
  }

  @Test
  public void trackingActivityIsIgnoredExceptLinkedBoundaryTransfers() {
    entry("2026-03-01", "Brokerage", "", "Market gain", 90000);
    entry("2026-03-02", "Car loan", "", "Interest", -4000);
    transfer("2026-03-03", "Brokerage", "Checking", 20000);
    Result r = run();
    assertEquals(0, r.income);
    assertEquals(20000, node(r.sources, CashFlowData.FROM_TRACKING).amount);
    assertEquals(20000, node(r.uses, CashFlowData.KEPT).amount);
    assertCoherent(r);
  }

  @Test
  public void unlinkedDepositsIntoSavingsAreReportedNotCounted() {
    entry("2026-03-01", "Checking", "", "Employer", 100000);
    entry("2026-03-02", "Checking", "Savings", "Moved to brokerage", -20000);
    entry("2026-03-02", "Brokerage", "", "Deposit", 20000);
    entry("2026-03-31", "HYSA", "", "Interest", 300);
    Result r = run("Brokerage", "HYSA");
    assertEquals(0, r.netSaved());
    assertEquals(20300, r.unlinkedSavingsDeposits);
    assertEquals(Long.valueOf(20000), r.categorySpend.get("Savings")); // stays spending
    assertEquals(100000, r.income); // HYSA interest is outside the pool once selected
    assertCoherent(r);
  }

  @Test
  public void manyCategoriesCollapseWithoutLosingMoney() {
    entry("2026-03-01", "Checking", "", "Employer", 1000000);
    for (int i = 1; i <= 12; i++)
      entry("2026-03-02", "Checking", "Cat " + i, "Shop", -1000L * i);
    Result r = CashFlowData.compute(entries, MARCH, Collections.emptySet(), 5);
    long categoryNodes =
        r.uses.stream().filter(n -> n.role == CashFlowData.CATEGORY).count();
    assertEquals(4, categoryNodes);
    Node other = node(r.uses, CashFlowData.OTHER_CATEGORIES);
    assertEquals("8 more categories", other.label);
    assertEquals(36000, other.amount); // 1..8 thousand
    assertEquals(12, r.categorySpend.size());
    assertEquals(78000, r.spending);
    assertCoherent(r);
  }

  @Test
  public void emptyMonthHasNoNodes() {
    entry("2026-04-01", "Checking", "", "Employer", 100);
    Result r = run();
    assertTrue(r.empty());
    assertEquals(0, r.total());
  }

  @Test
  public void selectedNamesAreExactNotCaseFolded() {
    kinds.put("savings", "budget");
    transfer("2026-03-02", "Checking", "savings", 5000);
    Result r = run("Savings"); // a different account name
    assertEquals(0, r.netSaved());
    assertEquals(5000, r.internalTransfers);
    assertCoherent(r);
  }

  @Test
  public void percentLabelsNeverRoundSmallFlowsToZero() {
    assertEquals("<1%", CashFlowView.percent(1, 1000));
    assertEquals("50%", CashFlowView.percent(5, 10));
    assertEquals("0%", CashFlowView.percent(0, 10));
  }
}
