package com.thankmelater.app;

import com.thankmelater.app.Finance.Entry;
import java.time.YearMonth;
import java.util.*;

/**
 * Pure month cash-flow statement for the spending/savings diagram. No Android, no I/O.
 *
 * <p>The diagram follows money through one "pool": on-budget accounts that are not selected as
 * savings. Every entry in the pool during the month is classified exactly once, so the left side
 * (sources) and right side (uses) balance only through an explicit, honest reconciliation node:
 * "Left over" (the pool grew) or "From balances" (the pool shrank).
 * That node always equals the real change in pool balances; nothing is invented to balance it.
 *
 * <ul>
 *   <li>Income: uncategorized inflows into the pool (Ready to assign), excluding linked transfers
 *       and detected starting balances.
 *   <li>Spending: categorized pool activity, netted per category so refunds reduce that
 *       category. A category whose refunds exceed its spending becomes a source, never a negative
 *       width.
 *   <li>Savings: only linked transfers (paired {@code Entry.transfer}) between the pool and the
 *       accounts the user explicitly selected. Netted, so a month with more withdrawals than
 *       contributions shows a "withdrawn from savings" source rather than negative saving.
 *   <li>Linked transfers between pool accounts (including payments to on-budget credit cards) are
 *       budget-neutral and excluded.
 *   <li>Linked transfers to unselected tracking accounts are their own flows (debt payments vs
 *       other tracking), never spending or income.
 *   <li>Uncategorized outflows that are not linked transfers cannot be classified safely (often an
 *       imported card or loan payment that was not paired). They are a separate "needs review"
 *       use.
 *   <li>Activity inside tracking accounts and inside savings accounts is outside the pool; only
 *       linked boundary transfers count. Savings-side deposits that are not linked are reported
 *       for information, not counted as saving.
 * </ul>
 */
final class CashFlowData {
  private CashFlowData() {}

  // Node roles. Sources feed the pool; uses leave it.
  static final int INCOME = 0,
      REFUNDS = 1,
      FROM_SAVINGS = 2,
      FROM_DEBT = 3,
      FROM_TRACKING = 4,
      OPENING = 5,
      DRAWN = 6,
      SAVINGS = 10,
      CATEGORY = 11,
      OTHER_CATEGORIES = 12,
      TO_DEBT = 13,
      TO_TRACKING = 14,
      REVIEW = 15,
      KEPT = 16,
      OPENING_OWED = 17;

  static final int DEFAULT_MAX_CATEGORIES = 7;

  static final class Node {
    final int role;
    final String label;
    final long amount; // always > 0, in cents
    final String detail;

    Node(int role, String label, long amount, String detail) {
      if (amount <= 0) throw new IllegalArgumentException("Flow nodes must be positive.");
      this.role = role;
      this.label = label;
      this.amount = amount;
      this.detail = detail;
    }

    boolean source() {
      return role < SAVINGS;
    }
  }

  static final class Result {
    YearMonth month;
    Set<String> savingsAccounts = new TreeSet<>();
    List<Node> sources = new ArrayList<>(), uses = new ArrayList<>();

    long income, spending, refunds, opening;
    long contributed, withdrawn; // gross linked transfers across the savings boundary
    long toDebt, fromDebt, toTracking, fromTracking; // net of each other boundary
    long review; // uncategorized, unlinked outflows
    long internalTransfers; // gross amount moved between pool accounts (excluded)
    long poolChange; // real change in pool balances this month
    long unlinkedSavingsDeposits; // non-transfer inflows recorded inside savings accounts
    long savingsActivityOutside; // other non-transfer activity inside savings accounts
    int reviewCount, openingCount, internalCount, incomeCount, spendingCategories;
    Map<String, Long> categorySpend = new LinkedHashMap<>(); // positive, sorted desc
    Map<String, Long> categoryRefund = new LinkedHashMap<>(); // positive net refunds
    Map<String, Long> netBySavingsAccount = new TreeMap<>();

    long netSaved() {
      return contributed - withdrawn;
    }

    long total() {
      long s = 0;
      for (Node n : sources) s = Math.addExact(s, n.amount);
      return s;
    }

    boolean empty() {
      return sources.isEmpty() && uses.isEmpty();
    }

    /** Net savings as a share of income, or -1 when not meaningful. */
    int savingsRatePercent() {
      if (income <= 0 || netSaved() <= 0) return -1;
      return (int) Math.round(netSaved() * 100.0 / income);
    }
  }

  /**
   * Starting balances are moved to their own source: they are not earned this month. A card's
   * opening debt still counts as one after it moves into a payoff envelope.
   */
  static boolean openingEntry(Entry e, Map<String, String> firstDateByAccount) {
    return e.transfer.isEmpty()
        && e.split.isEmpty()
        && e.date.equals(firstDateByAccount.get(e.account))
        && e.payee.trim().matches("(?i)(starting|opening)\\s+balance.*");
  }

  static Result compute(List<Entry> all, YearMonth month, Set<String> savings) {
    return compute(all, month, savings, DEFAULT_MAX_CATEGORIES);
  }

  static Result compute(List<Entry> all, YearMonth month, Set<String> savings, int maxCategories) {
    Result r = new Result();
    r.month = month;
    r.savingsAccounts.addAll(savings);
    String prefix = month.toString();

    Map<String, List<Entry>> pairs = new HashMap<>();
    Map<String, String> firstDate = new HashMap<>();
    for (Entry e : all) {
      if (!e.transfer.isEmpty()) pairs.computeIfAbsent(e.transfer, k -> new ArrayList<>()).add(e);
      String first = firstDate.get(e.account);
      if (first == null || e.date.compareTo(first) < 0) firstDate.put(e.account, e.date);
    }

    Map<String, Long> categoryNet = new HashMap<>();
    for (Entry e : all) {
      if (!e.date.startsWith(prefix)) continue;
      boolean inSavings = r.savingsAccounts.contains(e.account);
      boolean inPool = !inSavings && e.accountKind.equals("budget");
      if (inSavings && e.transfer.isEmpty()) {
        if (e.amount > 0)
          r.unlinkedSavingsDeposits = Math.addExact(r.unlinkedSavingsDeposits, e.amount);
        else r.savingsActivityOutside = Math.addExact(r.savingsActivityOutside, e.amount);
      }
      if (!inPool) continue; // tracking and savings activity: only boundary transfers count
      r.poolChange = Math.addExact(r.poolChange, e.amount);
      if (!e.transfer.isEmpty()) {
        Entry other = counterpart(pairs.get(e.transfer), e);
        if (other == null) {
          // Defensive: validation forbids half transfers, but never drop money silently.
          if (e.amount < 0) {
            r.review = Math.addExact(r.review, -e.amount);
            r.reviewCount++;
          } else {
            r.income = Math.addExact(r.income, e.amount);
            r.incomeCount++;
          }
        } else if (r.savingsAccounts.contains(other.account)) {
          if (e.amount < 0) r.contributed = Math.addExact(r.contributed, -e.amount);
          else r.withdrawn = Math.addExact(r.withdrawn, e.amount);
          r.netBySavingsAccount.merge(other.account, -e.amount, Math::addExact);
        } else if (other.accountKind.equals("budget")) {
          if (e.amount < 0) {
            r.internalTransfers = Math.addExact(r.internalTransfers, -e.amount);
            r.internalCount++;
          }
        } else if (other.accountKind.equals("debt")) {
          if (e.amount < 0) r.toDebt = Math.addExact(r.toDebt, -e.amount);
          else r.fromDebt = Math.addExact(r.fromDebt, e.amount);
        } else {
          if (e.amount < 0) r.toTracking = Math.addExact(r.toTracking, -e.amount);
          else r.fromTracking = Math.addExact(r.fromTracking, e.amount);
        }
      } else if (openingEntry(e, firstDate)) {
        r.opening = Math.addExact(r.opening, e.amount); // may be negative (overdrawn card)
        r.openingCount++;
      } else if (!e.category.isEmpty()) {
        categoryNet.merge(e.category, e.amount, Math::addExact);
      } else if (e.amount > 0) {
        r.income = Math.addExact(r.income, e.amount);
        r.incomeCount++;
      } else if (e.amount < 0) {
        r.review = Math.addExact(r.review, -e.amount);
        r.reviewCount++;
      }
    }

    List<Map.Entry<String, Long>> spend = new ArrayList<>(), refund = new ArrayList<>();
    for (Map.Entry<String, Long> c : categoryNet.entrySet())
      if (c.getValue() < 0) spend.add(new AbstractMap.SimpleEntry<>(c.getKey(), -c.getValue()));
      else if (c.getValue() > 0) refund.add(c);
    Comparator<Map.Entry<String, Long>> bySize =
        (a, b) ->
            b.getValue().equals(a.getValue())
                ? a.getKey().compareToIgnoreCase(b.getKey())
                : Long.compare(b.getValue(), a.getValue());
    spend.sort(bySize);
    refund.sort(bySize);
    for (Map.Entry<String, Long> c : spend) {
      r.categorySpend.put(c.getKey(), c.getValue());
      r.spending = Math.addExact(r.spending, c.getValue());
    }
    for (Map.Entry<String, Long> c : refund) {
      r.categoryRefund.put(c.getKey(), c.getValue());
      r.refunds = Math.addExact(r.refunds, c.getValue());
    }
    r.spendingCategories = spend.size();

    // Netting each boundary keeps every width positive and every label truthful.
    long netDebt = r.toDebt - r.fromDebt, netTracking = r.toTracking - r.fromTracking;
    long netSaved = r.netSaved();

    // Sources.
    add(
        r.sources,
        INCOME,
        "Income",
        r.income,
        count(r.incomeCount, "inflow") + " to Ready to assign");
    if (r.refunds > 0)
      add(
          r.sources,
          REFUNDS,
          "Net refunds",
          r.refunds,
          "Refunds exceeded spending in " + String.join(", ", r.categoryRefund.keySet()));
    add(r.sources, FROM_SAVINGS, "From savings", -netSaved, "Withdrawn from selected savings accounts, net of contributions");
    add(r.sources, FROM_DEBT, "Borrowed", -netDebt, "Linked transfers from debt accounts, net of payments");
    add(r.sources, FROM_TRACKING, "From tracking", -netTracking, "Linked transfers from unselected tracking accounts, net");
    add(
        r.sources,
        OPENING,
        "Starting balances",
        r.opening,
        "Opening balances in budget accounts; not income");

    // Uses.
    add(r.uses, SAVINGS, "Saved", netSaved, "Linked transfers to selected savings accounts, net of withdrawals");
    int shown = 0;
    long otherAmount = 0;
    int otherCount = 0;
    boolean collapse = spend.size() > Math.max(1, maxCategories);
    int limit = collapse ? Math.max(1, maxCategories - 1) : spend.size();
    for (Map.Entry<String, Long> c : spend) {
      if (shown < limit) {
        r.uses.add(new Node(CATEGORY, c.getKey(), c.getValue(), "Net of refunds"));
        shown++;
      } else {
        otherAmount = Math.addExact(otherAmount, c.getValue());
        otherCount++;
      }
    }
    if (otherCount > 0)
      r.uses.add(
          new Node(
              OTHER_CATEGORIES,
              otherCount + " more categories",
              otherAmount,
              "Listed in the breakdown below"));
    add(r.uses, TO_DEBT, "Debt payments", netDebt, "Linked transfers to debt accounts, net");
    add(r.uses, TO_TRACKING, "To tracking", netTracking, "Linked transfers to unselected tracking accounts, net");
    add(
        r.uses,
        REVIEW,
        "Needs review",
        r.review,
        count(r.reviewCount, "uncategorized outflow")
            + ", e.g. imported card payments not linked as transfers");
    if (r.opening < 0)
      add(r.uses, OPENING_OWED, "Opening debt", -r.opening, "Negative starting balances, such as a card balance owed");

    // Reconciliation: always the real change in pool balances.
    add(r.uses, KEPT, "Left over", r.poolChange, "Stayed in budget accounts: their balances grew by this much");
    add(
        r.sources,
        DRAWN,
        "From balances",
        -r.poolChange,
        "Drawn from money already in budget accounts: their balances shrank by this much");
    return r;
  }

  private static Entry counterpart(List<Entry> pair, Entry e) {
    if (pair == null || pair.size() != 2) return null;
    return pair.get(0) == e ? pair.get(1) : pair.get(0);
  }

  private static void add(List<Node> list, int role, String label, long amount, String detail) {
    if (amount > 0) list.add(new Node(role, label, amount, detail));
  }

  private static String count(int n, String noun) {
    return n + " " + noun + (n == 1 ? "" : "s");
  }
}
